package com.abd.underwater

import android.content.Context
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** خادم SOCKS5 مجاني تم التحقق منه (IP الظاهر يساوي IP البروكسي
 * وزمن الاستجابة أقل من 3 ثوانٍ). */
data class FreeSocks5(val host: String, val port: Int, val latencyMs: Long)

data class FreeServersResult(
    val ovpn: List<GateServer>,
    val socks5: List<FreeSocks5>,
    val fetchedAt: Long,
    val checkedCount: Int,
    val workingCount: Int
) {
    fun fetchedAtText(): String {
        val f = SimpleDateFormat("HH:mm yyyy-MM-dd", Locale.getDefault())
        return f.format(Date(fetchedAt))
    }
}

/** زر «جلب الخوادم المجانية» (v1.5).
 *
 * يجلب بالتوازي: (أ) قائمة VPNGate OpenVPN عبر VpnGateStore
 * (المصدر الأساسي + مرآة jsDelivr، مع تخزين محلي)؛ (ب) قوائم
 * SOCKS5 مجانية من ProxyScrape v4 و Geonode، تُزال مكرراتها،
 * ثم تُفحص صحتها بالتزامن: GET إلى https://api.ipify.org عبر
 * كل مرشح (مهلة 8 ثوانٍ، والتحقق من الشهادة مفعّل افتراضياً
 * في HttpsURLConnection)، ويُحتفظ فقط بمن يعيد IP يساوي IP
 * البروكسي نفسه وزمن استجابة < 3 ثوانٍ — أفضل 10.
 *
 * نتيجة قياس حقيقية (2026-12-05، من جهاز البناء): 0 من 40
 * مرشحاً عمل — قوائم SOCKS5 المجانية الآن شبه فارغة من
 * الخوادم الحقيقية (أغلبها يرد ببايتات غير SOCKS5). لذلك
 * الشاشة تعرض «لم يُعثر على خادم يعمل» بصراحة بدل عرض
 * خوادم غير مُتحقق منها.
 *
 * الجلب يدوي فقط بزر الضغط — لا جلب في الخلفية. النتائج
 * تُخزَّن في filesDir/free-servers.json. */
object FreeServers {
    private const val FILE = "free-servers.json"
    private const val MAX_CANDIDATES = 40
    private const val MAX_WORKING = 10
    private const val MAX_LATENCY_MS = 3000L

    var loading by mutableStateOf(false)
        private set
    var lastResult by mutableStateOf<FreeServersResult?>(null)
        private set
    var lastError by mutableStateOf("")
        private set

    fun loadCached(ctx: Context): FreeServersResult? {
        return runCatching {
            val f = File(ctx.filesDir, FILE)
            if (!f.exists()) return null
            val o = JSONObject(f.readText())
            val ovpn = ArrayList<GateServer>()
            val arr = o.optJSONArray("ovpn")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val s = arr.optJSONObject(i) ?: continue
                    ovpn += GateServer(
                        hostName = s.optString("hostName"),
                        ip = s.optString("ip"),
                        score = s.optLong("score"),
                        ping = s.optInt("ping"),
                        speed = s.optLong("speed"),
                        countryLong = s.optString("countryLong"),
                        countryShort = s.optString("countryShort"),
                        uptime = s.optLong("uptime"),
                        configB64 = s.optString("configB64")
                    )
                }
            }
            val socks = ArrayList<FreeSocks5>()
            val sarr = o.optJSONArray("socks5")
            if (sarr != null) {
                for (i in 0 until sarr.length()) {
                    val s = sarr.optJSONObject(i) ?: continue
                    socks += FreeSocks5(
                        host = s.optString("host"),
                        port = s.optInt("port"),
                        latencyMs = s.optLong("latencyMs")
                    )
                }
            }
            FreeServersResult(
                ovpn = ovpn,
                socks5 = socks,
                fetchedAt = o.optLong("fetchedAt"),
                checkedCount = o.optInt("checkedCount"),
                workingCount = o.optInt("workingCount")
            )
        }.getOrNull()
    }

    fun fetchAll(ctx: Context, scope: CoroutineScope) {
        if (loading) return
        loading = true
        lastError = ""
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    // (أ) VPNGate OpenVPN — قد يستغرق حتى 90 ثانية.
                    val ovpn = VpnGateStore.fetch(ctx) ?: emptyList()
                    // (ب) مرشحو SOCKS5.
                    val candidates = fetchSocksCandidates()
                    val checked = candidates.take(MAX_CANDIDATES)
                    val working = checkCandidates(checked)
                    FreeServersResult(
                        ovpn = ovpn,
                        socks5 = working,
                        fetchedAt = System.currentTimeMillis(),
                        checkedCount = checked.size,
                        workingCount = working.size
                    )
                }
                lastResult = result
                saveCached(ctx, result)
                if (result.ovpn.isEmpty() && result.socks5.isEmpty()) {
                    lastError = "لم يُعثر على أي خادم يعمل الآن — جرّب لاحقاً"
                }
            } catch (e: Exception) {
                lastError = e.message ?: e.javaClass.simpleName
                android.util.Log.e("FreeServers", "fetchAll failed", e)
            } finally {
                loading = false
            }
        }
    }

    /** جلب SOCKS5 فقط (v1.6) — لنافذة اختيار بروكسي التبويب.
     * يعيد استخدام fetchSocksCandidates + checkCandidates نفسها
     * (لا تكرار لمنطق الجلب/الفحص)، ويحتفظ بقائمة OpenVPN
     * المحفوظة/الأخيرة كما هي. */
    fun fetchSocksOnly(ctx: Context, scope: CoroutineScope) {
        if (loading) return
        loading = true
        lastError = ""
        val prevOvpn = lastResult?.ovpn
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    val candidates = fetchSocksCandidates()
                    val checked = candidates.take(MAX_CANDIDATES)
                    val working = checkCandidates(checked)
                    FreeServersResult(
                        ovpn = prevOvpn ?: loadCached(ctx)?.ovpn ?: emptyList(),
                        socks5 = working,
                        fetchedAt = System.currentTimeMillis(),
                        checkedCount = checked.size,
                        workingCount = working.size
                    )
                }
                lastResult = result
                saveCached(ctx, result)
                if (result.socks5.isEmpty()) {
                    lastError = "لا توجد خوادم مجانية تعمل الآن — جرّب لاحقاً"
                }
            } catch (e: Exception) {
                lastError = e.message ?: e.javaClass.simpleName
                android.util.Log.e("FreeServers", "fetchSocksOnly failed", e)
            } finally {
                loading = false
            }
        }
    }

    private fun saveCached(ctx: Context, r: FreeServersResult) {
        runCatching {
            val o = JSONObject().apply {
                put("fetchedAt", r.fetchedAt)
                put("checkedCount", r.checkedCount)
                put("workingCount", r.workingCount)
                val ovpnArr = JSONArray()
                r.ovpn.forEach { g ->
                    ovpnArr.put(JSONObject().apply {
                        put("hostName", g.hostName)
                        put("ip", g.ip)
                        put("score", g.score)
                        put("ping", g.ping)
                        put("speed", g.speed)
                        put("countryLong", g.countryLong)
                        put("countryShort", g.countryShort)
                        put("uptime", g.uptime)
                        put("configB64", g.configB64)
                    })
                }
                put("ovpn", ovpnArr)
                val sArr = JSONArray()
                r.socks5.forEach { s ->
                    sArr.put(JSONObject().apply {
                        put("host", s.host)
                        put("port", s.port)
                        put("latencyMs", s.latencyMs)
                    })
                }
                put("socks5", sArr)
            }
            File(ctx.filesDir, FILE).writeText(o.toString())
        }
    }

    // ---------- مصادر SOCKS5 ----------

    private fun fetchSocksCandidates(): List<String> {
        val out = LinkedHashSet<String>()
        // ProxyScrape v4 — نص عادي ip:port.
        fetchText(
            "https://api.proxyscrape.com/v4/free-proxy-list/get" +
            "?request=display_proxies&protocol=socks5&proxy_format=ipport&format=text"
        )?.lines()?.forEach { line ->
            val t = line.trim()
            if (t.contains(":") && t.matches(Regex("[0-9a-fA-F.:]+:[0-9]+"))) out += t
        }
        // Geonode — JSON.
        fetchText(
            "https://proxylist.geonode.com/api/proxy-list" +
            "?limit=100&page=1&sort_by=lastChecked&sort_type=desc&protocols=socks5"
        )?.let { body ->
            runCatching {
                val arr = JSONObject(body).optJSONArray("data")
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val ip = o.optString("ip")
                        val port = o.optInt("port", 0)
                        if (ip.isNotEmpty() && port > 0) out += "$ip:$port"
                    }
                }
            }
        }
        return out.toList()
    }

    private fun fetchText(url: String): String? = runCatching {
        val conn = URL(url).openConnection()
        conn.connectTimeout = 15_000
        conn.readTimeout = 20_000
        conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36")
        conn.getInputStream().bufferedReader().use { it.readText() }
    }.getOrNull()

    // ---------- الفحص الصحي ----------

    private suspend fun checkCandidates(candidates: List<String>): List<FreeSocks5> =
        coroutineScope {
            candidates.map { cand ->
                async(Dispatchers.IO) {
                    val parts = cand.split(":")
                    if (parts.size != 2) return@async null
                    val host = parts[0]
                    val port = parts[1].toIntOrNull() ?: return@async null
                    val t0 = SystemClock.elapsedRealtime()
                    val ip = IpCheck.fetchViaSocks(host, port)
                    val dt = SystemClock.elapsedRealtime() - t0
                    // يُقبل فقط من يعيد IP يساوي IP البروكسي نفسه
                    // وبزمن أقل من 3 ثوانٍ.
                    if (ip != null && ip == host && dt < MAX_LATENCY_MS) {
                        FreeSocks5(host, port, dt)
                    } else null
                }
            }.awaitAll().filterNotNull().sortedBy { it.latencyMs }.take(MAX_WORKING)
        }
}
