package com.abd.underwater

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import mysterium.WireguardTunnelSetup

/** خدمة VPN الخاصة بـ Underwater (v1.5) — محرك tun2socks.
 *
 * التوجيه (per-app): addAllowedApplication("com.abd.underwater") —
 * النفق يغطي Underwater فقط، وبقية التطبيقات تبقى على اتصالها
 * المباشر. (أندرويد يسمح بنفق واحد على الجهاز، لذلك يوقف
 * VpnEngineController كل محرك آخر قبل بدء هذا النفق.)
 *
 * المحرك: hev-socks5-tunnel (MIT) — يقرأ حزم IP من واصف TUN
 * ويعيد توجيهها عبر SOCKS5. حلقة الخطر: إذا وصل hev نفسه إلى
 * بروكسي SOCKS5 عبر TUN فسينتهي به الأمر في حلقة لا نهائية،
 * لأن واصف TUN (fd) لا يمكن حمايته بـ protect() (الحماية تعمل
 * على المقابس لا على واصف الملف). الحل المعتمد (من التطبيق
 * المرجعي الرسمي SocksTun): يُستثنى التطبيق نفسه من نفقه
 * (addDisallowedApplication)، ويوصل hev إلى مرحّل SOCKS5 محلي
 * على 127.0.0.1 (LocalSocksRelay) — الحلقة الراجعة تتجاوز TUN،
 * وكل مقبس يفتحه المرحّل نحو بروكسي SOCKS5 البعيد يُحمى
 * بـ VpnService.protect() (أو يُربط بالشبكة النشطة إن فشلت
 * الحماية، ويُسجَّل ذلك).
 *
 * DNS: لا تسريب إلى محلل النظام — البناء يضيف DNS 198.18.0.2
 * (خادم mapdns الداخلي في hev) فيعطي عناوين وهمية 100.64.0.0/10
 * ويُرسل اسم النطاق الأصلي في CONNECT إلى البروكسي البعيد. */
class UnderwaterVpnService : VpnService(), WireguardTunnelSetup {

    companion object {
        const val ACTION_CONNECT = "com.abd.underwater.TUN2SOCKS_CONNECT"
        const val ACTION_DISCONNECT = "com.abd.underwater.TUN2SOCKS_DISCONNECT"
        const val EXTRA_HOST = "host"
        const val EXTRA_PORT = "port"
        const val EXTRA_USER = "user"
        const val EXTRA_PASS = "pass"

        const val TUN_ADDRESS = "10.8.0.2"
        const val MAPDNS_ADDRESS = "198.18.0.2"
        const val CHANNEL_ID = "underwater-vpn"
        const val NOTIF_ID = 9015

        @Volatile var running = false
        @Volatile var protectionFallback = false

        // ---- وضع Mysterium (v1.7) ----
        const val ACTION_MYSTERIUM_CONNECT = "com.abd.underwater.MYSTERIUM_CONNECT"
        const val ACTION_MYSTERIUM_DISCONNECT = "com.abd.underwater.MYSTERIUM_DISCONNECT"
        const val EXTRA_MYST_PROVIDER = "myst_provider"
        const val EXTRA_MYST_SERVICE = "myst_service"
        const val EXTRA_MYST_LABEL = "myst_label"

        @Volatile var mystRunning = false
        @Volatile var mystProvider = ""
        @Volatile var mystLastError = ""

        /** طلب إيقاف Mysterium من أي مكان (بلا أثر إن لم يكن يعمل). */
        fun requestMysteriumStop(ctx: Context) {
            runCatching {
                ctx.startService(
                    Intent(ctx, UnderwaterVpnService::class.java).apply {
                        action = ACTION_MYSTERIUM_DISCONNECT
                    }
                )
            }
        }
        /** صحيح إذا رفض البروكسي البعيد UDP ASSOCIATE (يُنسخ من
         * المرحّل أثناء عمل النفق). */
        @Volatile var udpUnsupported = false
        @Volatile var lastError = ""
        @Volatile var currentServer = ""
    }

    private var tunFd: ParcelFileDescriptor? = null
    private var relay: LocalSocksRelay? = null
    private var hevThread: Thread? = null

    // ---- حالة Mysterium (v1.7) ----
    private var mystBuilder: Builder? = null
    @Volatile private var mystStopping = false
    @Volatile private var mystWasConnected = false

    /** صحيح فقط أثناء إيقاف صريح من المستخدم (فلا يُسجَّل سقوط). */
    @Volatile private var userStopping = false
    @Volatile private var wasConnected = false

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CONNECT -> {
                val host = intent.getStringExtra(EXTRA_HOST).orEmpty()
                val port = intent.getIntExtra(EXTRA_PORT, 1080)
                val user = intent.getStringExtra(EXTRA_USER).orEmpty()
                val pass = intent.getStringExtra(EXTRA_PASS).orEmpty()
                if (host.isNotBlank() && tunFd == null) {
                    Thread { startTunnel(host, port, user, pass) }.start()
                }
            }
            ACTION_DISCONNECT -> {
                Thread { stopTunnel(userInitiated = true) }.start()
            }
            ACTION_MYSTERIUM_CONNECT -> {
                val provider = intent.getStringExtra(EXTRA_MYST_PROVIDER).orEmpty()
                val service = intent.getStringExtra(EXTRA_MYST_SERVICE).orEmpty()
                val label = intent.getStringExtra(EXTRA_MYST_LABEL).orEmpty()
                if (provider.isNotBlank()) startMysterium(provider, service, label)
            }
            ACTION_MYSTERIUM_DISCONNECT -> {
                Thread { stopMysterium(userInitiated = true) }.start()
            }
        }
        return START_STICKY
    }

    // ---------- وضع Mysterium (v1.7) ----------

    /** بدء نفق Mysterium: الخدمة أمامية أولاً (مهلة النظام)،
     * ثم العقدة تتصل من خيط خلفية وتستدعي ردّ النداء أدناه
     * لبناء TUN الفعلي. */
    private fun startMysterium(provider: String, serviceType: String, label: String) {
        if (mystRunning || mystStopping) return
        mystStopping = false
        mystWasConnected = false
        mystLastError = ""
        mystProvider = label
        startForegroundSafe("Mysterium dVPN — جارٍ الاتصال بـ $label…")
        mystRunning = true
        Thread {
            MysteriumEngine.connectViaService(this, provider, serviceType, label)
        }.start()
    }

    /** تُستدعى من المحرك عندما يتصل النفق فعلاً. */
    fun onMysteriumConnected() {
        mystWasConnected = true
        startForegroundSafe("Mysterium dVPN يعمل — $mystProvider")
    }

    /** تُستدعى من المحرك عندما يفشل connect() قبل قيام النفق. */
    fun onMysteriumFailed(error: String) {
        mystLastError = error
        Thread { stopMysterium(userInitiated = false) }.start()
    }

    private fun stopMysterium(userInitiated: Boolean) {
        if (mystStopping) return
        mystStopping = true
        runCatching { MysteriumEngine.disconnectNodeOnly() }
        mystRunning = false
        mystBuilder = null
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        if (!running) runCatching { stopSelf() }
        // لا تمسح ملكية محرك آخر إن بدأ أثناء الإيقاف.
        if (UnderwaterState.read(this).vpnEngine == "mysterium") {
            if (!userInitiated && mystWasConnected) {
                VpnEngineController.markDropped(this)
            } else {
                VpnEngineController.markStopped(this)
            }
        }
    }

    /** حارس ردّ نداء أصلي (من التطبيق الرسمي): استثناء يهرب
     * من رد نداء إلى Go يُسقط العملية في المكالمة الأصلية
     * التالية — يُبتلع هنا ويُسجَّل. لا يُستخدم مع protect /
     * establish (تلكما تعلنان throws فيُحوَّل خطؤهما إلى
     * خطأ Go صحيح بدل إخفائه). */
    private inline fun guardMyst(name: String, block: () -> Unit) {
        try {
            block()
        } catch (t: Throwable) {
            android.util.Log.e(
                "MysteriumTun",
                "Exception escaped native callback '$name' (swallowed)", t
            )
        }
    }

    // رد نداء WireguardTunnelSetup — النمط مطابق للتطبيق الرسمي
    // (WireguardAndroidTunnelSetup، GPL-3.0)، مع توجيه لكل
    // تطبيق: النفق يغطي Underwater فقط.
    override fun newTunnel() {
        val b = Builder()
        b.setSession("Underwater • Mysterium")
        // خارج الحارس عمداً: إن فشل استثناء التطبيق فليفشل
        // الاتصال بصوت عالٍ بدل نفق يشمل كل التطبيقات بصمت.
        b.addAllowedApplication(packageName)
        mystBuilder = b
    }

    override fun addTunnelAddress(ip: String, prefixLength: Long) =
        guardMyst("addTunnelAddress") {
            mystBuilder?.addAddress(ip, prefixLength.toInt())
        }

    override fun addRoute(route: String, prefixLength: Long) =
        guardMyst("addRoute") {
            mystBuilder?.addRoute(route, prefixLength.toInt())
        }

    override fun addDNS(ip: String) =
        guardMyst("addDNS") { mystBuilder?.addDnsServer(ip) }

    override fun setMTU(mtu: Long) =
        guardMyst("setMTU") { mystBuilder?.setMtu(mtu.toInt()) }

    override fun setBlocking(blocking: Boolean) =
        guardMyst("setBlocking") { mystBuilder?.setBlocking(blocking) }

    override fun setSessionName(session: String) =
        guardMyst("setSessionName") { mystBuilder?.setSession(session) }

    override fun protect(socket: Long) {
        val ok = protect(socket.toInt())
        android.util.Log.i("MysteriumTun", "protect fd=$socket ok=$ok")
    }

    override fun establish(): Long {
        val fd = mystBuilder?.establish()?.detachFd()
            ?: throw IllegalStateException("تعذّر إنشاء واجهة TUN لـ Mysterium")
        mystBuilder = null
        return fd.toLong()
    }

    private fun startTunnel(host: String, port: Int, user: String, pass: String) {
        userStopping = false
        wasConnected = false
        protectionFallback = false
        lastError = ""
        currentServer = "$host:$port"
        try {
            // 1) المرحّل المحلي أولاً (hev يتصل به عند بدئه).
            val r = LocalSocksRelay(
                service = this,
                upstreamHost = host,
                upstreamPort = port,
                upstreamUser = user,
                upstreamPass = pass,
                onProtectionFallback = { protectionFallback = true }
            )
            r.start()
            relay = r

            // 2) واصف TUN + التوجيه.
            val builder = Builder()
            builder.setBlocking(false)
            builder.setMtu(1500)
            builder.addAddress(TUN_ADDRESS, 32)
            builder.addRoute("0.0.0.0", 0)
            builder.addDnsServer(MAPDNS_ADDRESS)
            // النفق يغطي Underwater فقط — وبقية التطبيقات مباشرة.
            builder.addAllowedApplication(packageName)
            builder.setSession("Underwater • SOCKS5")
            val fd = builder.establish()
                ?: throw IllegalStateException("تعذّر إنشاء واجهة TUN (establish رجّع null)")
            tunFd = fd

            // 3) ملف إعدادات hev (يُبنى سطراً بسطر — لا trimIndent
            // مع استيفاء متعدد الأسطر).
            val cfg = buildHevConfig(r.tcpPort, user, pass)
            val cfgFile = java.io.File(cacheDir, "hev-tun2socks.yml")
            cfgFile.writeText(cfg)

            // 4) إشعار الخدمة الأمامية (Android 14+: specialUse).
            startForegroundSafe()

            running = true
            wasConnected = true
            VpnEngineController.markEngine(
                this, VpnEngine.TUN2SOCKS, "connected",
                currentServer, "نفق SOCKS5 عبر tun2socks"
            )
            VpnEngineController.refreshPublicIpLater(this)

            // 5) hev يحجب هذا الخيط حتى الإيقاف.
            val t = Thread {
                runCatching {
                    hev.htproxy.TProxyService.TProxyStartService(cfgFile.absolutePath, fd.fd)
                }
                onHevExit()
            }
            t.isDaemon = true
            hevThread = t
            t.start()
            // مراقب صغير: انسخ حالة UDP من المرحّل إلى المتغير
            // المشترك كل 5 ثوانٍ أثناء عمل النفق.
            Thread {
                while (running) {
                    runCatching { Thread.sleep(5000) }
                    val r2 = relay
                    if (r2 != null) udpUnsupported = r2.udpUnsupported
                }
            }.apply { isDaemon = true }.start()
        } catch (e: Exception) {
            lastError = e.message ?: e.javaClass.simpleName
            android.util.Log.e("UnderwaterVpn", "startTunnel failed", e)
            stopTunnel(userInitiated = true)
            VpnEngineController.markStopped(this)
        }
    }

    /** يُبنى سطراً بسطر: مفاتيح YAML يحددها التطبيق المرجعي الرسمي
     * (SocksTun): tunnel.mtu + tunnel.icmp، socks5.port/address/
     * udp/username/password/mark، mapdns.address/port/network/
     * netmask/cache-size، misc.log-level. */
    private fun buildHevConfig(relayPort: Int, user: String, pass: String): String {
        val b = StringBuilder()
        b.append("tunnel:\n")
        b.append("  mtu: 1500\n")
        b.append("  icmp: 'reply'\n")
        b.append("socks5:\n")
        b.append("  port: $relayPort\n")
        b.append("  address: '127.0.0.1'\n")
        b.append("  udp: 'udp'\n")
        if (user.isNotEmpty()) b.append("  username: '$user'\n")
        if (pass.isNotEmpty()) b.append("  password: '$pass'\n")
        b.append("mapdns:\n")
        b.append("  address: '198.18.0.2'\n")
        b.append("  port: 53\n")
        b.append("  network: '100.64.0.0'\n")
        b.append("  netmask: '255.192.0.0'\n")
        b.append("  cache-size: 10000\n")
        b.append("misc:\n")
        b.append("  log-level: 'warn'\n")
        return b.toString()
    }

    /** تُستدعى عندما يخرج hev (إيقاف أو سقوط). */
    private fun onHevExit() {
        val dropped = !userStopping && wasConnected
        running = false
        cleanup()
        if (dropped) {
            VpnEngineController.markDropped(this)
        } else {
            VpnEngineController.markStopped(this)
        }
    }

    private fun stopTunnel(userInitiated: Boolean) {
        userStopping = userInitiated
        runCatching { hev.htproxy.TProxyService.TProxyStopService() }
        // أعطِ hev لحظة للخروج ثم نظّف.
        runCatching { hevThread?.join(1500) }
        running = false
        cleanup()
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        runCatching { stopSelf() }
        if (!userInitiated && wasConnected) {
            VpnEngineController.markDropped(this)
        } else {
            VpnEngineController.markStopped(this)
        }
    }

    private fun cleanup() {
        runCatching { tunFd?.close() }
        tunFd = null
        runCatching { relay?.stop() }
        relay = null
    }

    override fun onRevoke() {
        // النظام ألغى إذن VPN (مستخدم آخر فعّل VPN) — إيقاف نظيف
        // مع تسجيل سقوط إن كان Kill Switch مفعّلاً.
        if (mystRunning) Thread { stopMysterium(userInitiated = false) }.start()
        if (running) Thread { stopTunnel(userInitiated = false) }.start()
        super.onRevoke()
    }

    override fun onDestroy() {
        if (mystRunning) {
            runCatching { MysteriumEngine.disconnectNodeOnly() }
            mystRunning = false
            mystBuilder = null
            if (UnderwaterState.read(this).vpnEngine == "mysterium") {
                if (mystWasConnected) VpnEngineController.markDropped(this)
                else VpnEngineController.markStopped(this)
            }
        }
        runCatching { hev.htproxy.TProxyService.TProxyStopService() }
        cleanup()
        running = false
        super.onDestroy()
    }

    private fun startForegroundSafe(text: String? = null) {
        try {
            val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val ch = NotificationChannel(
                    CHANNEL_ID, "Underwater VPN",
                    NotificationManager.IMPORTANCE_LOW
                )
                runCatching { nm.createNotificationChannel(ch) }
            }
            val notif: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_lock_lock)
                .setContentTitle("Underwater VPN")
                .setContentText(text ?: "نفق SOCKS5 يعمل — $currentServer")
                .setOngoing(true)
                .build()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(NOTIF_ID, notif, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(NOTIF_ID, notif)
            }
        } catch (e: Exception) {
            android.util.Log.w("UnderwaterVpn", "startForeground failed", e)
        }
    }
}
