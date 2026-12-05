package com.abd.underwater

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import mysterium.GetBalanceRequest
import mysterium.GetIdentityRequest
import mysterium.GetProposalsRequest
import mysterium.MobileNode
import mysterium.Mysterium
import org.json.JSONObject
import java.io.File

/** محرك Mysterium dVPN (v1.5) — عقدة mobile-node 1.30.3
 * (GPL-3.0، من Maven Central). نمط التكامل مأخوذ من تطبيق
 * mysterium-vpn-mobile الرسمي: newNode → getIdentity →
 * getBalance → getProposals.
 *
 * نطاق v1.5 الصادق: العقدة تبدأ، والهوية والرصيد والاقتراحات
 * تُعرض، والاتصال «مُقيَّد» — إن كان الرصيد صفراً تُعرض حالة
 * «يحتاج رصيد MYST» مع عنوان الهوية للشحن. تدفق الاتصال
 * الكامل غير مُنفَّذ في هذه الشريحة: يحتاج تنفيذ رد نداء
 * WireguardTunnelSetup (يبني نفق أندرويد الفعلي — بدونه لا
 * يمكن للعقدة تمرير حركة مرور حقيقية) + تدفق شحن قناة الدفع.
 * لذلك لا يُستدعى node.connect() إطلاقاً في v1.5 — أي زر
 * اتصال يعرض سبب القيد بدلاً من ادعاء اتصال وهمي. */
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

    private var node: MobileNode? = null
    @Volatile private var starting = false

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
        /** الرصيد والهوية جاهزان لكن تدفق الاتصال الكامل غير
         * مُنفَّذ في v1.5 — يُعرض سبب القيد حرفياً. */
        data class NotImplemented(val reason: String) : ConnectGate()
        object NodeNotReady : ConnectGate()
    }

    /** بدء العقدة (مرة واحدة؛ استدعاءات لاحقة لا تعيد التشغيل). */
    fun startNode(ctx: Context) {
        if (node != null || starting) return
        starting = true
        nodeState = "starting"
        lastError = ""
        val appCtx = ctx.applicationContext
        scope.launch {
            try {
                Mysterium.touch()
                val dir = File(appCtx.filesDir, "mysterium").apply { mkdirs() }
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
        return ConnectGate.NotImplemented(
            "الاتصال الكامل غير مُنفَّذ في v1.5: يحتاج تنفيذ رد نداء " +
            "WireguardTunnelSetup لبناء نفق أندرويد الفعلي، وتدفق " +
            "شحن قناة الدفع (top-up). العقدة والاقتراحات تعمل، " +
            "لكن لا نفق Mysterium حقيقياً بعد."
        )
    }

    /** فصل (لا يوجد نفق Mysterium في v1.5 أصلاً — يوقف أي جلسة
     * عالقة إن وُجدت). */
    fun disconnect() {
        val n = node ?: return
        scope.launch {
            runCatching { n.disconnect() }
        }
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
        scope.launch {
            runCatching { n?.shutdown() }
        }
    }
}
