package com.abd.underwater

import android.content.Context
import android.net.ConnectivityManager
import android.net.VpnService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.coroutineContext

/** مرحّل SOCKS5 محلي (v1.5) على الحلقة الراجعة 127.0.0.1.
 *
 * لماذا هو موجود: hev-socks5-tunnel يقرأ حزم IP من واصف TUN
 * ويحتاج بروكسي SOCKS5 صاعداً. لو اتصل hev بالبروكسي البعيد
 * مباشرة لعاد اتصاله إلى نفقه نفسه (حلقة لا نهائية) — واصف
 * TUN لا يمكن حمايته بـ protect(). الحل (من التطبيق المرجعي
 * الرسمي SocksTun): hev يتصل بهذا المرحّل على 127.0.0.1
 * (الحلقة الراجعة تتجاوز TUN)، والمرحّل هو الذي يفتح المقابس
 * إلى البروكسي البعيد، وكل مقبس منها يُحمى بـ
 * VpnService.protect() (أو يُربط بالشبكة النشطة إن فشلت
 * الحماية، ويُبلَّغ عن ذلك).
 *
 * يدعم: CONNECT (مع حفظ اسم النطاق الأصلي ليحلّه البروكسي
 * البعيد — بلا تسريب DNS إلى محلل النظام) و UDP ASSOCIATE
 * (لـ QUIC/DNS-over-UDP؛ إن رفضه البروكسي البعيد يتعطل UDP
 * فقط ويبقى TCP يعمل). مصادقة SOCKS5 الصاعدة (user:pass)
 * مدعومة هنا — بخلاف تفضيلات Gecko التي لا تعرفها. */
class LocalSocksRelay(
    private val service: VpnService,
    private val upstreamHost: String,
    private val upstreamPort: Int,
    private val upstreamUser: String,
    private val upstreamPass: String,
    private val onProtectionFallback: () -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var tcpServer: ServerSocket? = null
    private var udpSocket: DatagramSocket? = null
    private val udpSessions = ConcurrentHashMap<String, UdpSession>()

    /** صحيح إذا رفض البروكسي البعيد UDP ASSOCIATE. */
    @Volatile var udpUnsupported = false

    var tcpPort: Int = 0
        private set
    var udpPort: Int = 0
        private set

    @Volatile var running = false
        private set

    fun start() {
        val tcp = ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1"))
        val udp = DatagramSocket(0, java.net.InetAddress.getByName("127.0.0.1"))
        tcpServer = tcp
        udpSocket = udp
        tcpPort = tcp.localPort
        udpPort = udp.localPort
        running = true
        scope.launch { acceptLoop(tcp) }
        scope.launch { udpLoop(udp) }
        scope.launch { sweepLoop() }
    }

    fun stop() {
        running = false
        runCatching { tcpServer?.close() }
        runCatching { udpSocket?.close() }
        udpSessions.values.forEach { it.close() }
        udpSessions.clear()
        scope.cancel()
    }

    // ---------- TCP ----------

    private suspend fun acceptLoop(server: ServerSocket) {
        while (coroutineContext.isActive && running) {
            val client = try {
                withContext(Dispatchers.IO) { server.accept() }
            } catch (e: IOException) {
                break
            }
            scope.launch { handleTcpClient(client) }
        }
    }

    private suspend fun handleTcpClient(client: Socket) {
        withContext(Dispatchers.IO) {
            runCatching {
                client.use { c ->
                    val `in` = c.getInputStream()
                    val out = c.getOutputStream()
                    // التحية: [VER, NMETHODS, METHODS...]
                    val greet = readExact(`in`, 2) ?: return@use
                    if (greet[0] != 5.toByte()) return@use
                    val nMethods = greet[1].toInt() and 0xFF
                    readExact(`in`, nMethods) ?: return@use
                    // المرحّل لا يطلب مصادقة من hev (المصادقة
                    // للبروكسي الصاعد فقط).
                    out.write(byteArrayOf(5, 0))
                    out.flush()
                    // الطلب: [VER, CMD, RSV, ATYP, DST..., PORT]
                    val head = readExact(`in`, 4) ?: return@use
                    if (head[0] != 5.toByte()) return@use
                    val cmd = head[1].toInt() and 0xFF
                    val atyp = head[3].toInt() and 0xFF
                    val dst = readAddress(`in`, atyp) ?: run {
                        writeReply(out, 0x08)
                        return@use
                    }
                    val portBytes = readExact(`in`, 2) ?: return@use
                    val dstPort = ((portBytes[0].toInt() and 0xFF) shl 8) or (portBytes[1].toInt() and 0xFF)
                    when (cmd) {
                        1 -> handleConnect(c, `in`, out, atyp, dst, dstPort)
                        3 -> handleUdpAssociate(c, out)
                        else -> writeReply(out, 0x07)
                    }
                }
            }
        }
    }

    /** [VER=5, REP, RSV=0, ATYP=1, 0.0.0.0, port=0] */
    private fun writeReply(out: OutputStream, rep: Int) {
        out.write(byteArrayOf(5, rep.toByte(), 0, 1, 0, 0, 0, 0, 0, 0))
        out.flush()
    }

    private suspend fun handleConnect(
        client: Socket, clientIn: InputStream, clientOut: OutputStream,
        atyp: Int, dst: ByteArray, dstPort: Int
    ) {
        val upstream = openUpstreamSocket() ?: run {
            writeReply(clientOut, 0x05)
            return
        }
        try {
            upstream.use { up ->
                val upIn = up.getInputStream()
                val upOut = up.getOutputStream()
                if (!upstreamHandshake(upIn, upOut)) {
                    writeReply(clientOut, 0x05)
                    return
                }
                // CONNECT نحو الهدف الأصلي (اسم النطاق يُرسل كما هو
                // ليحلّه البروكسي البعيد — بلا DNS محلي).
                val req = ByteArrayOutputStream2()
                req.write(5); req.write(1); req.write(0); req.write(atyp)
                req.write(dst)
                req.write((dstPort shr 8) and 0xFF); req.write(dstPort and 0xFF)
                upOut.write(req.toByteArray())
                upOut.flush()
                val rep = readExact(upIn, 4) ?: run {
                    writeReply(clientOut, 0x05)
                    return
                }
                val repCode = rep[1].toInt() and 0xFF
                val repAtyp = rep[3].toInt() and 0xFF
                val bnd = readAddress(upIn, repAtyp)
                readExact(upIn, 2)
                if (repCode != 0 || bnd == null) {
                    writeReply(clientOut, if (repCode != 0) repCode else 0x05)
                    return
                }
                writeReply(clientOut, 0)
                // أنبوب ثنائي الاتجاه.
                val j1 = scope.launch(Dispatchers.IO) {
                    runCatching { clientIn.copyTo(upOut, 8192) }
                    runCatching { up.shutdownOutput() }
                }
                val j2 = scope.launch(Dispatchers.IO) {
                    runCatching { upIn.copyTo(clientOut, 8192) }
                    runCatching { client.shutdownOutput() }
                }
                j1.join()
                j2.join()
            }
        } catch (e: Exception) {
            runCatching { writeReply(clientOut, 0x05) }
        }
    }

    private suspend fun handleUdpAssociate(client: Socket, out: OutputStream) {
        if (udpUnsupported) {
            writeReply(out, 0x05)
            return
        }
        // نرد بعنوان UDP الخاص بالمرحّل؛ الجلسة تُنشأ عند وصول
        // أول حزمة UDP من hev (نعرف منها مصدره).
        out.write(byteArrayOf(5, 0, 0, 1, 127, 0, 0, 1,
            ((udpPort shr 8) and 0xFF).toByte(), (udpPort and 0xFF).toByte()))
        out.flush()
    }

    // ---------- UDP ----------

    private data class UdpSession(
        val control: Socket,
        val udpSocket: DatagramSocket,
        val relayAddr: InetSocketAddress,
        val hevSource: InetSocketAddress,
        var lastActivity: Long = System.currentTimeMillis()
    ) {
        fun close() {
            runCatching { control.close() }
            runCatching { udpSocket.close() }
        }
    }

    private suspend fun udpLoop(udp: DatagramSocket) {
        val buf = ByteArray(65507)
        while (coroutineContext.isActive && running) {
            val pkt = DatagramPacket(buf, buf.size)
            try {
                withContext(Dispatchers.IO) { udp.receive(pkt) }
            } catch (e: IOException) {
                break
            }
            val data = pkt.data.copyOfRange(0, pkt.length)
            scope.launch { handleUdpPacket(udp, pkt.socketAddress as InetSocketAddress, data) }
        }
    }

    private suspend fun handleUdpPacket(udp: DatagramSocket, src: InetSocketAddress, data: ByteArray) {
        withContext(Dispatchers.IO) {
            if (data.size < 10) return@withContext
            if (data[2] != 0.toByte()) return@withContext // لا دعم للتجزئة
            val atyp = data[3].toInt() and 0xFF
            val parsed = parseAddress(data, 4) ?: return@withContext
            val (dstBytes, dstPort, headerLen) = parsed
            val payload = data.copyOfRange(headerLen, data.size)
            val key = "${src.address.hostAddress}:${src.port}"
            var session = udpSessions[key]
            if (session == null) {
                session = createUdpSession(src) ?: run {
                    udpUnsupported = true
                    return@withContext
                }
                udpSessions[key] = session
            }
            session.lastActivity = System.currentTimeMillis()
            // أعد تغليف الحمولة برأس SOCKS5 UDP نحو البروكسي.
            val out = ByteArrayOutputStream2()
            out.write(0); out.write(0); out.write(0); out.write(atyp)
            out.write(dstBytes)
            out.write((dstPort shr 8) and 0xFF); out.write(dstPort and 0xFF)
            out.write(payload)
            val bytes = out.toByteArray()
            runCatching {
                session.udpSocket.send(DatagramPacket(bytes, bytes.size, session.relayAddr))
            }
        }
    }

    /** أنشئ جلسة UDP صاعدة: اتصال تحكم TCP + ASSOCIATE. */
    private fun createUdpSession(hevSource: InetSocketAddress): UdpSession? {
        val control = openUpstreamSocket() ?: return null
        return try {
            val `in` = control.getInputStream()
            val out = control.getOutputStream()
            if (!upstreamHandshake(`in`, out)) {
                control.close()
                return null
            }
            // UDP ASSOCIATE نحو 0.0.0.0:0
            out.write(byteArrayOf(5, 3, 0, 1, 0, 0, 0, 0, 0, 0))
            out.flush()
            val rep = readExact(`in`, 4) ?: run { control.close(); return null }
            if (rep[1].toInt() and 0xFF != 0) {
                control.close()
                return null
            }
            val repAtyp = rep[3].toInt() and 0xFF
            val bnd = readAddress(`in`, repAtyp) ?: run { control.close(); return null }
            val portBytes = readExact(`in`, 2) ?: run { control.close(); return null }
            val bndPort = ((portBytes[0].toInt() and 0xFF) shl 8) or (portBytes[1].toInt() and 0xFF)
            val bndHost = when (repAtyp) {
                1 -> bnd.joinToString(".") { (it.toInt() and 0xFF).toString() }
                3 -> String(bnd, Charsets.UTF_8)
                else -> return null
            }
            val relayAddr = InetSocketAddress(bndHost, bndPort)
            val udpSock = DatagramSocket()
            if (!protectDatagram(udpSock)) {
                udpSock.close()
                control.close()
                return null
            }
            val session = UdpSession(control, udpSock, relayAddr, hevSource)
            // حلقة استقبال ردود UDP الصاعدة.
            scope.launch(Dispatchers.IO) {
                val buf = ByteArray(65507)
                while (running && !udpSock.isClosed) {
                    val pkt = DatagramPacket(buf, buf.size)
                    try {
                        udpSock.receive(pkt)
                    } catch (e: IOException) {
                        break
                    }
                    val d = pkt.data.copyOfRange(0, pkt.length)
                    if (d.size < 10 || d[2] != 0.toByte()) continue
                    val parsed = parseAddress(d, 4) ?: continue
                    val (dstBytes, dstPort, headerLen) = parsed
                    val payload = d.copyOfRange(headerLen, d.size)
                    val out2 = ByteArrayOutputStream2()
                    out2.write(0); out2.write(0); out2.write(0)
                    out2.write(d[3].toInt() and 0xFF)
                    out2.write(dstBytes)
                    out2.write((dstPort shr 8) and 0xFF); out2.write(dstPort and 0xFF)
                    out2.write(payload)
                    val bytes = out2.toByteArray()
                    runCatching {
                        udpSocket?.send(DatagramPacket(bytes, bytes.size, session.hevSource))
                    }
                }
            }
            session
        } catch (e: Exception) {
            runCatching { control.close() }
            null
        }
    }

    private suspend fun sweepLoop() {
        while (coroutineContext.isActive && running) {
            delay(30_000)
            val now = System.currentTimeMillis()
            val it = udpSessions.entries.iterator()
            while (it.hasNext()) {
                val e = it.next()
                if (now - e.value.lastActivity > 120_000) {
                    e.value.close()
                    it.remove()
                }
            }
        }
    }

    // ---------- الصاعد + الحماية ----------

    /** افتح مقبساً نحو البروكسي البعيد واحمِه من النفق. */
    private fun openUpstreamSocket(): Socket? {
        return try {
            val s = Socket()
            s.soTimeout = 0
            s.connect(InetSocketAddress(upstreamHost, upstreamPort), 8000)
            if (!protectSocket(s)) {
                s.close()
                return null
            }
            s
        } catch (e: Exception) {
            null
        }
    }

    /** مصافحة SOCKS5 الصاعدة (بلا مصادقة أو user:pass). */
    private fun upstreamHandshake(`in`: InputStream, out: OutputStream): Boolean {
        return try {
            if (upstreamUser.isNotEmpty()) {
                out.write(byteArrayOf(5, 2, 0, 2))
            } else {
                out.write(byteArrayOf(5, 1, 0))
            }
            out.flush()
            val sel = readExact(`in`, 2) ?: return false
            if (sel[0] != 5.toByte()) return false
            val method = sel[1].toInt() and 0xFF
            if (method == 0xFF) return false
            if (method == 0x02) {
                val u = upstreamUser.toByteArray(Charsets.UTF_8)
                val p = upstreamPass.toByteArray(Charsets.UTF_8)
                val req = ByteArrayOutputStream2()
                req.write(1)
                req.write(u.size); req.write(u)
                req.write(p.size); req.write(p)
                out.write(req.toByteArray())
                out.flush()
                val resp = readExact(`in`, 2) ?: return false
                if (resp[1].toInt() and 0xFF != 0) return false
            }
            true
        } catch (e: Exception) {
            false
        }
    }

    /** حماية مقبس TCP: إن فشل protect() اربطه بالشبكة النشطة
     * (يمنع الحلقة أيضاً) وبلّغ عن البديل. */
    private fun protectSocket(s: Socket): Boolean {
        return try {
            if (service.protect(s)) return true
            fallbackBind(s)
        } catch (e: Exception) {
            fallbackBind(s)
        }
    }

    private fun protectDatagram(s: DatagramSocket): Boolean {
        return try {
            if (service.protect(s)) return true
            fallbackBindDatagram(s)
        } catch (e: Exception) {
            fallbackBindDatagram(s)
        }
    }

    private fun fallbackBind(s: Socket): Boolean {
        return try {
            val cm = service.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val net = cm.activeNetwork ?: return false
            net.bindSocket(s)
            onProtectionFallback()
            true
        } catch (e: Exception) {
            false
        }
    }

    private fun fallbackBindDatagram(s: DatagramSocket): Boolean {
        return try {
            val cm = service.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val net = cm.activeNetwork ?: return false
            net.bindSocket(s)
            onProtectionFallback()
            true
        } catch (e: Exception) {
            false
        }
    }

    // ---------- أدوات بايتات ----------

    private fun readExact(`in`: InputStream, n: Int): ByteArray? {
        if (n <= 0) return ByteArray(0)
        val buf = ByteArray(n)
        var off = 0
        while (off < n) {
            val r = `in`.read(buf, off, n - off)
            if (r < 0) return null
            off += r
        }
        return buf
    }

    /** اقرأ عنواناً حسب ATYP من الدفق؛ يرجع البايتات الخام للعنوان
     * (للنطاق: بايت الطول + بايتات النطاق). */
    private fun readAddress(`in`: InputStream, atyp: Int): ByteArray? {
        return when (atyp) {
            1 -> readExact(`in`, 4)
            3 -> {
                val len = readExact(`in`, 1) ?: return null
                val n = len[0].toInt() and 0xFF
                val body = readExact(`in`, n) ?: return null
                byteArrayOf(len[0]) + body
            }
            4 -> readExact(`in`, 16)
            else -> null
        }
    }

    /** حلّل عنواناً من مصفوفة بدءاً من [off]: (بايتات العنوان،
     * المنفذ، طول الرأس الكلي). */
    private fun parseAddress(d: ByteArray, off: Int): Triple<ByteArray, Int, Int>? {
        val atyp = d[off].toInt() and 0xFF
        return when (atyp) {
            1 -> {
                if (d.size < off + 7) return null
                val addr = d.copyOfRange(off + 1, off + 5)
                val port = ((d[off + 5].toInt() and 0xFF) shl 8) or (d[off + 6].toInt() and 0xFF)
                Triple(addr, port, off + 7)
            }
            3 -> {
                if (d.size < off + 2) return null
                val n = d[off + 1].toInt() and 0xFF
                if (d.size < off + 2 + n + 2) return null
                val addr = d.copyOfRange(off + 1, off + 2 + n)
                val p = off + 2 + n
                val port = ((d[p].toInt() and 0xFF) shl 8) or (d[p + 1].toInt() and 0xFF)
                Triple(addr, port, p + 2)
            }
            4 -> {
                if (d.size < off + 19) return null
                val addr = d.copyOfRange(off + 1, off + 17)
                val port = ((d[off + 17].toInt() and 0xFF) shl 8) or (d[off + 18].toInt() and 0xFF)
                Triple(addr, port, off + 19)
            }
            else -> null
        }
    }

    /** بديل صغير عن ByteArrayOutputStream لتجنب استيراد java.io
     * إضافي في أعلى الملف (الاسم مختلف عن java.util). */
    private class ByteArrayOutputStream2 {
        private val buf = java.io.ByteArrayOutputStream()
        fun write(b: Int) = buf.write(b)
        fun write(bytes: ByteArray) = buf.write(bytes)
        fun toByteArray(): ByteArray = buf.toByteArray()
    }
}
