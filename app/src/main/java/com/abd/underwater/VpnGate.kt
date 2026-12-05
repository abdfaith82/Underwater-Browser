package com.abd.underwater

import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.tim.basevpn.connection.VpnServiceConnection
import com.tim.basevpn.state.ConnectionState
import com.tim.openvpn.OpenVPNConfigParser
import com.tim.openvpn.service.OpenVPNService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * خادم VPNGate مجاني.
 *
 * قائمة الخوادم العامة من https://www.vpngate.net/api/iphone/ (بلا مفتاح
 * ولا حساب)؛ العمود الأخير يحمل إعداد OpenVPN كاملاً مشفّراً Base64
 * (فيه شهادة CA مدمجة فيعمل كما هو مع محرك OpenVPN3 المضمّن).
 */
data class GateServer(
    val hostName: String,
    val ip: String,
    val score: Long,
    val ping: Int,
    val speed: Long,
    val countryLong: String,
    val countryShort: String,
    val uptime: Long,
    val configB64: String
) {
    val displayName: String get() = "$countryLong ($ip)"
    fun speedMbps(): Double = speed / 1_000_000.0

    fun configText(): String = runCatching {
        String(Base64.decode(configB64, Base64.DEFAULT), Charsets.UTF_8)
    }.getOrDefault("")
}

/**
 * جلب قائمة VPNGate وتحليلها مع تخزين نسخة محلية.
 *
 * - المصدر الأساسي vpngate.net، وإن رفض الاتصال (بعض الشبكات تحجبه)
 *   يُجرَّب مرآة jsDelivr التي تعيد نسخة CSV نفسها.
 * - الاستجابة ~1.3 ميغا وقد تستغرق 30–60 ثانية؛ مهلة القراءة 90 ثانية.
 * - التحليل: السطر الأول *vpn_servers والثاني ترويسة # والذيل * يُتجاهل.
 *   الإعداد هو الحقل الأخير دائماً وBase64 لا تحوي فواصل، فيُؤخذ بـ
 *   substringAfterLast(",") (أصح من split(limit=15) لأن حقل Message
 *   نفسه قد يحوي فواصل فتزيح الأعمدة)؛ باقي الحقول بـ split(limit=14).
 */
object VpnGateStore {
    const val PRIMARY_URL = "https://www.vpngate.net/api/iphone/"
    const val MIRROR_URL =
        "https://cdn.jsdelivr.net/gh/GeorgeXie2333/vpngate-list-mirror@main/data/vpngate.csv"
    private const val CACHE_FILE = "vpngate.csv"

    fun cached(ctx: Context): List<GateServer> = runCatching {
        val f = File(ctx.filesDir, CACHE_FILE)
        if (!f.exists()) emptyList() else parseCsv(f.readText())
    }.getOrDefault(emptyList())

    /** يجلب من الشبكة (الأساسي ثم المرآة) ويحفظ نسخة؛ null عند فشل المصدرين. */
    fun fetch(ctx: Context): List<GateServer>? {
        val text = fetchText(PRIMARY_URL) ?: fetchText(MIRROR_URL) ?: return null
        runCatching { File(ctx.filesDir, CACHE_FILE).writeText(text) }
        return parseCsv(text)
    }

    private fun fetchText(url: String): String? = runCatching {
        val c = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20000
            readTimeout = 90000
            setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36"
            )
        }
        if (c.responseCode != 200) return null
        c.inputStream.bufferedReader().use { it.readText() }
            .takeIf { it.contains("OpenVPN_ConfigData_Base64") }
    }.getOrNull()

    fun parseCsv(text: String): List<GateServer> {
        val out = ArrayList<GateServer>()
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("*") || line.startsWith("#")) continue
            val cfgB64 = line.substringAfterLast(",", "").trim()
            if (cfgB64.isEmpty()) continue
            val head = line.substringBeforeLast(",")
            val p = head.split(",", limit = 14)
            if (p.size < 14) continue
            out += GateServer(
                hostName = p[0], ip = p[1],
                score = p[2].toLongOrNull() ?: 0L,
                ping = p[3].toIntOrNull() ?: 0,
                speed = p[4].toLongOrNull() ?: 0L,
                countryLong = p[5], countryShort = p[6],
                uptime = p[8].toLongOrNull() ?: 0L,
                configB64 = cfgB64
            )
        }
        return out.sortedByDescending { it.score }
    }
}

/** حالة VPN الحية التي تعرضها الشاشة. */
object VpnState {
    @Volatile var status: String = "disconnected"
    @Volatile var detail: String = ""
    @Volatile var serverName: String = ""
}

/**
 * متحكم النفق عبر محرك OpenVPN3 المضمّن (مكتبة tim06).
 *
 * يستخدم خدمة المكتبة نفسها (com.tim.openvpn.service.OpenVPNService) عبر
 * VpnServiceConnection — لا يُعاد تنفيذ IOpenVPNService (الفخ المعروف:
 * يبني لكن الاتصال ميت لأن المحرك يعمل في عملية خاصة به).
 *
 * حد صريح: النفق يبدّل IP التطبيق كله دفعة واحدة — كل التبويبات تشارك
 * IP النفق نفسه في كل لحظة. «VPN منفصل لكل تبويب في نفس الوقت» مستحيل
 * في أندرويد أصلاً (نفق واحد على مستوى الجهاز). ما يقدمه هذا المتحكم
 * هو نفق واحد للمتصفح كله + Kill Switch يوقف التصفح إن انقطع النفق.
 */
object VpnController {
    var state by mutableStateOf(ConnectionState.IDLE)
        private set
    var server by mutableStateOf<GateServer?>(null)
        private set
    var manualName by mutableStateOf("")
        private set
    var publicIp by mutableStateOf("")
        private set
    var lastError by mutableStateOf("")
        private set
    var servers by mutableStateOf<List<GateServer>>(emptyList())
        private set
    var serversLoading by mutableStateOf(false)
        private set

    private var connection: VpnServiceConnection? = null
    private var pendingGate: GateServer? = null
    private var appCtx: Context? = null
    private var userDisconnecting = false
    private var everConnected = false
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** Intent إذن النظام إن لزم، أو null إن كان الإذن ممنوحاً مسبقاً. */
    fun prepareIntent(ctx: Context): Intent? = VpnService.prepare(ctx)

    fun loadServers(ctx: Context) {
        val cached = VpnGateStore.cached(ctx)
        if (cached.isNotEmpty()) servers = cached
        if (serversLoading) return
        serversLoading = true
        scope.launch(Dispatchers.IO) {
            val fresh = VpnGateStore.fetch(ctx)
            withContext(Dispatchers.Main) {
                serversLoading = false
                if (!fresh.isNullOrEmpty()) servers = fresh
            }
        }
    }

    fun connect(ctx: Context, gate: GateServer, onNeedPermission: (Intent) -> Unit) {
        appCtx = ctx.applicationContext
        lastError = ""
        val intent = prepareIntent(ctx)
        if (intent != null) {
            pendingGate = gate
            onNeedPermission(intent)
            return
        }
        doConnect(ctx, gate.configText(), gate.displayName, gate)
    }

    /** يُستدعى بعد موافقة المستخدم على إذن VPN من النظام. */
    fun retryPending(ctx: Context) {
        appCtx = ctx.applicationContext
        val g = pendingGate
        if (g != null) {
            pendingGate = null
            doConnect(ctx, g.configText(), g.displayName, g)
        }
    }

    private fun doConnect(ctx: Context, configText: String, displayName: String, gate: GateServer?) {
        appCtx = ctx.applicationContext
        pendingGate = null
        // v1.5: نفق واحد فقط على الجهاز — أوقف محركات VPN الأخرى
        // (WireGuard / tun2socks / Mysterium) قبل تشغيل OpenVPN.
        VpnEngineController.stopOtherEngines(ctx, VpnEngine.OPENVPN)
        val cfg = runCatching { OpenVPNConfigParser.parse(configText) }.getOrNull()
        if (cfg == null || configText.isBlank()) {
            lastError = "bad_config"
            VpnState.status = "error"
            VpnState.detail = "إعداد OpenVPN غير صالح"
            writeSharedState()
            return
        }
        userDisconnecting = false
        disconnectInternal()
        server = gate
        manualName = ""
        state = ConnectionState.CONNECTING
        VpnState.status = "connecting"
        VpnState.detail = displayName
        VpnState.serverName = displayName
        writeSharedState()
        connection = object : VpnServiceConnection(
            ctx.applicationContext,
            OpenVPNService::class.java,
            { st -> onState(st) },
            scope
        ) {}
        runCatching { connection?.start(cfg, emptySet(), displayName) }.onFailure {
            lastError = "start_failed"
            VpnState.status = "error"
            VpnState.detail = "تعذّر بدء النفق: ${it.message}"
            writeSharedState()
        }
    }

    private fun onState(st: ConnectionState) {
        val wasConnected = everConnected && state == ConnectionState.CONNECTED
        state = st
        val name = server?.displayName ?: manualName
        VpnState.status = when (st) {
            ConnectionState.CONNECTED -> "connected"
            ConnectionState.CONNECTING, ConnectionState.READYFORCONNECT -> "connecting"
            ConnectionState.DISCONNECTING, ConnectionState.DISCONNECTED, ConnectionState.IDLE -> "disconnected"
            ConnectionState.PERMISSION_NOT_GRANTED -> "error"
        }
        VpnState.detail = when (st) {
            ConnectionState.CONNECTED -> "متصل عبر $name"
            ConnectionState.PERMISSION_NOT_GRANTED -> "امنح إذن VPN من النظام ثم أعد الاتصال"
            ConnectionState.CONNECTING -> name
            else -> ""
        }
        VpnState.serverName = if (st == ConnectionState.CONNECTED) name else ""
        if (st == ConnectionState.CONNECTED) {
            everConnected = true
            // إعادة الاتصال تلغي حالة «الانقطاع» التي أوقفها Kill Switch
            appCtx?.let { UnderwaterState.update(it) { s -> s.copy(vpnDropped = false) } }
            scope.launch { delay(4000); refreshPublicIp() }
        }
        if (st == ConnectionState.DISCONNECTED || st == ConnectionState.IDLE) {
            // انقطاع غير متعمّد بعد اتصال ناجح = Kill Switch يوقف التصفح
            if (wasConnected && !userDisconnecting) {
                appCtx?.let { UnderwaterState.update(it) { s -> s.copy(vpnDropped = true) } }
            }
        }
        writeSharedState()
    }

    fun disconnect() {
        userDisconnecting = true
        disconnectInternal()
        server = null
        manualName = ""
        state = ConnectionState.IDLE
        VpnState.status = "disconnected"
        VpnState.detail = ""
        VpnState.serverName = ""
        appCtx?.let { UnderwaterState.update(it) { s -> s.copy(vpnDropped = false) } }
        writeSharedState()
    }

    private fun disconnectInternal() {
        runCatching { connection?.stop() }
        runCatching { connection?.stopServiceIfNeed(true) }
        connection = null
    }

    /**
     * تدوير IP: يقطع النفق الحالي ويتصل بخادم عشوائي آخر (من أفضل 30
     * حسب النقاط، وبعنوان مختلف عن الحالي). إن لم يكن متصلاً أصلاً
     * يتصل مباشرة بخادم عشوائي.
     */
    fun rotate(ctx: Context, onNeedPermission: (Intent) -> Unit) {
        appCtx = ctx.applicationContext
        val pool = servers.sortedByDescending { it.score }.take(30)
            .filter { it.ip != server?.ip }
        val pick = pool.randomOrNull() ?: return
        scope.launch {
            disconnectInternal()
            delay(800)
            val intent = prepareIntent(ctx)
            if (intent != null) {
                pendingGate = pick
                onNeedPermission(intent)
                return@launch
            }
            doConnect(ctx, pick.configText(), pick.displayName, pick)
        }
    }

    fun connectBest(ctx: Context, onNeedPermission: (Intent) -> Unit) {
        val best = servers.maxByOrNull { it.score } ?: return
        connect(ctx, best, onNeedPermission)
    }

    /**
     * الوضع الاحترافي: عند فتح تبويب احترافي، يتصل بأفضل خادم VPN
     * تلقائياً إن لم يكن النفق متصلاً أو قيد الاتصال. ينتظر قائمة
     * الخوادم حتى 45 ثانية (قد يكون أول جلب من الشبكة)؛ إن لم تصل
     * القائمة أو فشل الاتصال، يبقى التبويب يعمل عبر Tor فقط ويعرض
     * شارة «VPN غير متصل» — ولا يدّعي أبداً أن VPN متصل وهو ليس كذلك.
     */
    fun ensureConnectedForProfessional(ctx: Context, onNeedPermission: (Intent) -> Unit) {
        appCtx = ctx.applicationContext
        if (state == ConnectionState.CONNECTED || state == ConnectionState.CONNECTING ||
            state == ConnectionState.READYFORCONNECT
        ) return
        loadServers(ctx)
        scope.launch {
            var waited = 0
            while (servers.isEmpty() && waited < 45) {
                delay(1000)
                waited++
            }
            if (servers.isEmpty()) {
                lastError = "no_servers"
                return@launch
            }
            if (state != ConnectionState.CONNECTED && state != ConnectionState.CONNECTING) {
                connectBest(ctx, onNeedPermission)
            }
        }
    }

    private var lastProRotateMs = 0L

    /**
     * تدوير VPN عند فتح تبويب احترافي جديد (مهلة 20 ثانية بين كل
     * تدوير وآخر حتى لا يُغرق النفق بإعادة اتصال متكررة). يعيد true
     * إن بدأ التدوير فعلاً، وfalse إن كان النفق غير متصل أو لم تنتهِ
     * المهلة بعد — وفي الحالتين لا يُعاد الاتصال خفيةً.
     * ملاحظة صادقة: التدوير يبدّل IP المتصفح كله دفعة واحدة (نفق
     * واحد على مستوى الجهاز)، وليس IP تبويب واحد فقط.
     */
    fun rotateProfessional(ctx: Context, onNeedPermission: (Intent) -> Unit): Boolean {
        if (state != ConnectionState.CONNECTED) return false
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastProRotateMs < 20_000L) return false
        lastProRotateMs = now
        rotate(ctx, onNeedPermission)
        return true
    }

    /** يقرأ عنوان IP العام الحالي (قبل VPN أو بعده) من ipify. */
    fun refreshPublicIp() {
        scope.launch(Dispatchers.IO) {
            val ip = runCatching {
                val c = (URL("https://api.ipify.org").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10000
                    readTimeout = 10000
                    setRequestProperty("User-Agent", "Underwater/1.0")
                }
                if (c.responseCode != 200) return@runCatching ""
                c.inputStream.bufferedReader().use { it.readText().trim() }
            }.getOrNull().orEmpty()
            if (ip.matches(Regex("[0-9a-fA-F:.]{7,45}"))) {
                withContext(Dispatchers.Main) {
                    publicIp = ip
                    // v1.3: يُكتب IP العام في الملف المشترك حتى تقرأه
                    // عمليات التبويبات (صف VPN في قائمة ⋮).
                    appCtx?.let { c ->
                        UnderwaterState.update(c) { s -> s.copy(vpnIp = ip) }
                    }
                }
            }
        }
    }

    /** يكتب حالة VPN في الملف المشترك حتى تقرأه عمليات التبويبات
     * (Kill Switch يعتمد عليه لإيقاف التصفح عند الانقطاع).
     * v1.5: يملك حقل المحرك أيضاً — OpenVPN متصل/يتصل يعني
     * المحرك openvpn؛ ومنقطع يعني none فقط إن كان المحرك
     * الحالي openvpn (حتى لا يمحو ملكية محرك آخر). */
    private fun writeSharedState() {
        val ctx = appCtx ?: return
        UnderwaterState.update(ctx) { s ->
            val engine = when (VpnState.status) {
                "connected", "connecting" -> "openvpn"
                "disconnected" -> if (s.vpnEngine == "openvpn") "none" else s.vpnEngine
                else -> s.vpnEngine
            }
            s.copy(
                vpnStatus = VpnState.status,
                vpnDetail = VpnState.detail,
                vpnServer = VpnState.serverName,
                vpnEngine = engine
            )
        }
    }
}
