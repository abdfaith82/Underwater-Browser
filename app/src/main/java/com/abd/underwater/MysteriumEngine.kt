package com.abd.underwater

import android.content.Context
import android.content.Intent
import android.net.VpnService
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import mysterium.ConnectRequest
import mysterium.GetBalanceRequest
import mysterium.GetIdentityRequest
import mysterium.GetProposalsRequest
import mysterium.MobileNode
import mysterium.Mysterium
import org.json.JSONObject
import java.io.File

/** محرك Mysterium dVPN (v1.7) — عقدة mobile-node 1.30.3
 * (GPL-3.0، من Maven Central). نمط التكامل مأخوذ من تطبيق
 * mysterium-vpn-mobile الرسمي:
 * newNode → overrideWireguardConnection(WireguardTunnelSetup)
 * → getIdentity → getBalance → getProposals → connect().
 *
 * v1.7: الاتصال الكامل مُنفَّذ فعلاً — رد نداء
 * WireguardTunnelSetup يعيش في UnderwaterVpnService نفسها
 * (خدمة VPN الخاصة بالتطبيق): newTunnel يبني Builder مع
 * addAllowedApplication("com.abd.underwater") (النفق يغطي
 * Underwater فقط، كباقي المحركات)، وestablish() يعيد واصف
 * TUN إلى العقدة عبر detachFd()، وprotect() يحمي مقابس
 * WireGuard. نمط الرد مطابق لكود mysterium-vpn-mobile الرسمي
 * (WireguardAndroidTunnelSetup، GPL-3.0)، مع حارس يبتلع
 * الاستثناءات الخارجة من ردّ النداء حتى لا تُسقط العملية
 * (درس رسمي موثّق في NativeCallbackGuard: استثناء يهرب إلى
 * Go يُسقط العملية في المكالمة الأصلية التالية).
 *
 * حدود صادقة باقية: الاتصال يحتاج هوية مسجَّلة + رصيد MYST
 * أكبر من صفر. شحن الرصيد (top-up) خارج التطبيق في هذه
 * الشريحة: يُعرض عنوان الهوية على الشاشة ليشتري المستخدم
 * MYST من منصة تداول ويرسله إليها — لا تدفق دفع داخل
 * التطبيق. إن كان الرصيد صفراً يبقى زر الاتصال يعرض سبب
 * القيد ولا يدّعي اتصالاً. */
object MysteriumEngine {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    var nodeState by mutableStateOf("idle") // idle | starting | ready | error
        private set
    var identity by mutableStateOf("")
        private set
    var registration by mutableStateOf("")
        private set
    var balance by mutableStateOf(0.0)
        private set
    var proposals by mutableStateOf<List<MystProposal>>(emptyList())
        private set
    var proposalsLoading by mutableStateOf(false)
        private set
    var lastError by mutableStateOf("")
        private set
    var lastProposalsAt by mutableStateOf(0L)
        private set

    /** حالة الاتصال (v1.7): idle | connecting | connected | error */
    var connState by mutableStateOf("idle")
        private set
    var connectedProvider by mutableStateOf("")
        private set
    var connectError by mutableStateOf("")
        private set

    private var node: MobileNode? = null
    @Volatile private var starting = false
    private var appCtx: Context? = null
    private var pendingProposal: MystProposal? = null
    @Volatile private var statusCallbackRegistered = false
    /** خدمة VPN التي تبني النفق (تُضبط عند بدء الاتصال). */
    @Volatile private var mystService: UnderwaterVpnService? = null

    data class MystProposal(
        val providerId: String,
        val country: String,
        val city: String,
        val ipType: String,
        val quality: Double,
        val priceHour: String,
        val priceGiB: String
    )

    sealed class ConnectGate {
        data class NeedsBalance(val identity: String, val balance: Double) : ConnectGate()
        data class NeedsRegistration(val identity: String, val status: String) : ConnectGate()
        /** الرصيد والهوية جاهزان — الاتصال مسموح. */
        object Ready : ConnectGate()
        object NodeNotReady : ConnectGate()
    }

    /** بدء العقدة (مرة واحدة؛ استدعاءات لاحقة لا تعيد التشغيل). */
    fun startNode(ctx: Context) {
        if (node != null || starting) return
        starting = true
        nodeState = "starting"
        lastError = ""
        val appCtxLocal = ctx.applicationContext
        appCtx = appCtxLocal
        scope.launch {
            try {
                Mysterium.touch()
                val dir = File(appCtxLocal.filesDir, "mysterium").apply { mkdirs() }
                val n = Mysterium.newNode(dir.absolutePath, Mysterium.defaultNodeOptions())
                node = n
                // الهوية (تُنشأ تلقائياً إن لم توجد).
                val idResp = n.getIdentity(
                    GetIdentityRequest().apply {
                        setAddress("")
                        setPassphrase("")
                    }
                )
                identity = idResp.identityAddress ?: ""
                registration = idResp.registrationStatus ?: ""
                // الرصيد.
                if (identity.isNotEmpty()) {
                    val bal = n.getBalance(
                        GetBalanceRequest().apply { setIdentityAddress(identity) }
                    )
                    balance = bal.balance
                }
                nodeState = "ready"
            } catch (e: Exception) {
                nodeState = "error"
                lastError = e.message ?: e.javaClass.simpleName
                android.util.Log.e("Mysterium", "startNode failed", e)
            } finally {
                starting = false
            }
        }
    }

    /** تحميل الاقتراحات (اختياري: تصفية بدولة ISO مثل "US"). */
    fun loadProposals(country: String = "") {
        val n = node ?: run {
            lastError = "العقدة غير جاهزة بعد"
            return
        }
        if (nodeState != "ready") return
        proposalsLoading = true
        scope.launch {
            try {
                val req = GetProposalsRequest().apply {
                    setServiceType("wireguard")
                    setLocationCountry(country)
                    setIPType("residential")
                    setRefresh(true)
                    setQualityMin(0.5f)
                }
                val bytes = n.getProposals(req)
                val json = JSONObject(String(bytes, Charsets.UTF_8))
                val arr = json.optJSONArray("proposals")
                val list = ArrayList<MystProposal>()
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val loc = o.optJSONObject("location")
                        val q = o.optJSONObject("quality")
                        val p = o.optJSONObject("price")
                        list += MystProposal(
                            providerId = o.optString("providerID", "?"),
                            country = loc?.optString("country", "?") ?: "?",
                            city = loc?.optString("city", "") ?: "",
                            ipType = loc?.optString("ipType", "") ?: "",
                            quality = q?.optDouble("quality", 0.0) ?: 0.0,
                            priceHour = priceToString(p?.opt("perHour")),
                            priceGiB = priceToString(p?.opt("perGiB"))
                        )
                    }
                }
                list.sortByDescending { it.quality }
                proposals = list.take(20)
                lastProposalsAt = System.currentTimeMillis()
                lastError = ""
            } catch (e: Exception) {
                lastError = "تعذّر جلب الاقتراحات: ${e.message ?: e.javaClass.simpleName}"
                android.util.Log.e("Mysterium", "loadProposals failed", e)
            } finally {
                proposalsLoading = false
            }
        }
    }

    private fun priceToString(v: Any?): String = when (v) {
        null -> "—"
        is Number -> v.toString()
        else -> v.toString()
    }

    /** تقييم قيد الاتصال لاقتراح ما — بلا أي اتصال فعلي. */
    fun gateFor(proposal: MystProposal): ConnectGate {
        if (node == null || nodeState != "ready") return ConnectGate.NodeNotReady
        if (identity.isEmpty() || registration != "Registered") {
            return ConnectGate.NeedsRegistration(identity, registration.ifEmpty { "غير مسجلة" })
        }
        if (balance <= 0.0) {
            return ConnectGate.NeedsBalance(identity, balance)
        }
        return ConnectGate.Ready
    }

    /** بدء الاتصال باقتراح (v1.7): يوقف المحركات الأخرى أولاً
     * (نفق واحد فقط)، ثم يتحقق من إذن VpnService، ثم يبدأ
     * خدمة VPN الخاصة بالتطبيق التي تبني النفق فعلياً. */
    fun connect(ctx: Context, proposal: MystProposal, onNeedPermission: (Intent) -> Unit) {
        if (gateFor(proposal) !is ConnectGate.Ready) return
        if (connState == "connecting" || connState == "connected") return
        appCtx = ctx.applicationContext
        connectError = ""
        connState = "connecting"
        connectedProvider = "${proposal.country} ${proposal.city}".trim()
        // نفق واحد فقط على الجهاز.
        VpnEngineController.stopOtherEngines(ctx, VpnEngine.MYSTERIUM)
        val prepare = VpnService.prepare(ctx)
        if (prepare != null) {
            pendingProposal = proposal
            onNeedPermission(prepare)
            return
        }
        startMysteriumService(ctx, proposal)
    }

    /** يُستدعى بعد منح إذن VPN (RESULT_OK) لمتابعة الاتصال. */
    fun retryPendingMysterium(ctx: Context) {
        val p = pendingProposal ?: return
        pendingProposal = null
        if (connState == "connecting") startMysteriumService(ctx, p)
    }

    private fun startMysteriumService(ctx: Context, proposal: MystProposal) {
        val i = Intent(ctx, UnderwaterVpnService::class.java).apply {
            action = UnderwaterVpnService.ACTION_MYSTERIUM_CONNECT
            putExtra(UnderwaterVpnService.EXTRA_MYST_PROVIDER, proposal.providerId)
            putExtra(UnderwaterVpnService.EXTRA_MYST_SERVICE, "wireguard")
            putExtra(
                UnderwaterVpnService.EXTRA_MYST_LABEL,
                "${proposal.country} ${proposal.city}".trim()
            )
        }
        androidx.core.content.ContextCompat.startForegroundService(ctx, i)
    }

    /** يُستدعى من خيط خدمة VPN: يربط رد نداء النفق ثم يستدعي
     * node.connect() (يحجب الخيط — لذلك يُستدعى دائماً من
     * خيط خلفية في الخدمة، لا من الخيط الرئيسي). */
    fun connectViaService(
        service: UnderwaterVpnService,
        providerId: String,
        serviceType: String,
        label: String
    ) {
        mystService = service
        val n = node
        if (n == null || nodeState != "ready" || identity.isEmpty()) {
            connState = "error"
            connectError = "العقدة غير جاهزة — شغّلها أولاً ثم أعد المحاولة."
            service.onMysteriumFailed(connectError)
            return
        }
        try {
            // رد نداء النفق قبل الاتصال (كما في التطبيق الرسمي).
            n.overrideWireguardConnection(service)
            if (!statusCallbackRegistered) {
                statusCallbackRegistered = true
                runCatching {
                    n.registerConnectionStatusChangeCallback { status ->
                        onConnStatus(status, label)
                    }
                }
            }
            val req = ConnectRequest().apply {
                setIdentityAddress(identity)
                setProviders(providerId)
                setServiceType(serviceType)
                setDNSOption("auto")
            }
            val res = n.connect(req)
            val code = res.errorCode.orEmpty()
            if (code.isNotEmpty()) {
                connState = "error"
                connectError = when (code) {
                    "InsufficientBalance" -> "رصيد MYST غير كافٍ: ${res.errorMessage.orEmpty()}"
                    "InvalidProposal" -> "الاقتراح غير صالح الآن: ${res.errorMessage.orEmpty()}"
                    else -> "فشل الاتصال ($code): ${res.errorMessage.orEmpty()}"
                }
                android.util.Log.e("Mysterium", "connect failed: $code ${res.errorMessage}")
                service.onMysteriumFailed(connectError)
            }
            // إن كان errorCode فارغاً فالاتصال قُبل، وحالة النفق
            // تأتي لاحقاً عبر رد نداء الحالة ("Connected").
        } catch (e: Exception) {
            connState = "error"
            connectError = e.message ?: e.javaClass.simpleName
            android.util.Log.e("Mysterium", "connectViaService failed", e)
            service.onMysteriumFailed(connectError)
        }
    }

    /** رد نداء حالة الاتصال من العقدة ("NotConnected" /
     * "Connecting" / "Connected" / "Disconnecting" / "OnHold"). */
    private fun onConnStatus(status: String, label: String) {
        when (status) {
            "Connected" -> {
                connState = "connected"
                connectedProvider = label
                connectError = ""
                mystService?.onMysteriumConnected()
                appCtx?.let { c ->
                    VpnEngineController.markEngine(
                        c, VpnEngine.MYSTERIUM, "connected",
                        label, "متصل عبر Mysterium"
                    )
                    VpnEngineController.refreshPublicIpLater(c)
                }
            }
            "Connecting" -> {
                if (connState != "connected") connState = "connecting"
            }
            "NotConnected", "Disconnecting" -> {
                if (connState == "connected") {
                    // سقوط غير متعمّد بعد اتصال ناجح.
                    connState = "idle"
                    connectedProvider = ""
                    appCtx?.let { c ->
                        if (UnderwaterState.read(c).vpnEngine == "mysterium") {
                            VpnEngineController.markDropped(c)
                        }
                    }
                }
            }
            else -> { /* OnHold / IPNotChanged: لا تغيير في العرض */ }
        }
    }

    /** فصل Mysterium: يوقف العقدة ويطلب من الخدمة إيقاف
     * نفسها. لا يُستدعى node.disconnect() مرتين — الخدمة
     * نفسها تستدعيه في مسار الإيقاف. */
    fun disconnect() {
        val wasConnected = connState == "connected"
        connState = "idle"
        connectedProvider = ""
        pendingProposal = null
        val ctx = appCtx
        scope.launch {
            runCatching { node?.disconnect() }
            if (wasConnected) {
                ctx?.let { c ->
                    if (UnderwaterState.read(c).vpnEngine == "mysterium") {
                        VpnEngineController.markStopped(c)
                    }
                }
            }
        }
        ctx?.let { UnderwaterVpnService.requestMysteriumStop(it) }
        mystService = null
    }

    /** فصل العقدة فقط (متزامن — يُستدعى من خيط الخدمة). */
    fun disconnectNodeOnly() {
        runCatching { node?.disconnect() }
    }

    /** إيقاف العقدة نهائياً (عند إغلاق التطبيق). */
    fun stopNode() {
        val n = node
        node = null
        nodeState = "idle"
        identity = ""
        registration = ""
        balance = 0.0
        proposals = emptyList()
        connState = "idle"
        connectedProvider = ""
        connectError = ""
        pendingProposal = null
        statusCallbackRegistered = false
        mystService = null
        scope.launch {
            runCatching { n?.shutdown() }
        }
    }
}
