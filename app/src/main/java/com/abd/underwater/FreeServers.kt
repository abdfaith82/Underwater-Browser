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
data class FreeSocks5(val host: String, val port: Int, val latencyMs: Long, val source: String = "")

data class FreeServersResult(
    val ovpn: List<GateServer>,
    val socks5: List<FreeSocks5>,
    val fetchedAt: Long,
    val checkedCount: Int,
    val workingCount: Int,
    /** مرشحون في مجموعة الفحص لكل مصدر (بعد إزالة المكررات). */
    val sourceCounts: Map<String, Int> = emptyMap(),
    /** من اجتاز الفحص الصحي لكل مصدر. */
    val passedBySource: Map<String, Int> = emptyMap()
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
 * SOCKS5 مجانية من ProxyScrape v4 و Geonode و TheSpeedX
 * و monosans (v1.7)، تُزال مكرراتها عبر كل المصادر، ثم
 * تُفحص صحتها بالتزامن: GET إلى https://api.ipify.org عبر
 * كل مرشح (مهلة 8 ثوانٍ، والتحقق من الشهادة مفعّل افتراضياً
 * في HttpsURLConnection)، ويُحتفظ فقط بمن يعيد IP يساوي IP
 * البروكسي نفسه وزمن استجابة < 3 ثوانٍ — أفضل 10. اسم
 * المصدر يُحفظ مع كل خادم ويُعرض بجانبه.
 *
 * نتيجة قياس حقيقية (2026-12-07، من جهاز البناء — فاحص
 * SOCKS5 مستقل يطابق فحص التطبيق): 0 من 40 مرشحاً عمل في
 * كل مصدر (ProxyScrape 0/40، TheSpeedX 0/40، monosans
 * 0/40) — قوائم SOCKS5 المجانية الآن شبه فارغة من الخوادم
 * الحقيقية (أغلبها يرد ببايتات غير SOCKS5 أو يقطع الاتصال
 * عند المصافحة). لذلك الشاشة تعرض «لم يُعثر على خادم
 * يعمل» بصراحة بدل عرض خوادم غير مُتحقق منها. PubProxy
 * غير موصول: لم يُتحقق من نقطة نهايته (فشل الجلب بخطأ
 * شبكة من بيئة البناء).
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
                        latencyMs = s.optLong("latencyMs"),
                        source = s.optString("source", "")
                    )
                }
            }
            fun readCounts(key: String): Map<String, Int> {
                val m = LinkedHashMap<String, Int>()
                val obj = o.optJSONObject(key) ?: return m
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    m[k] = obj.optInt(k, 0)
                }
                return m
            }
            FreeServersResult(
                ovpn = ovpn,
                socks5 = socks,
                fetchedAt = o.optLong("fetchedAt"),
                checkedCount = o.optInt("checkedCount"),
                workingCount = o.optInt("workingCount"),
                sourceCounts = readCounts("sourceCounts"),
                passedBySource = readCounts("passedBySource")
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
                    // (ب) مرشحو SOCKS5 (v1.7: 4 مصادر + إحصاء لكل مصدر).
                    val fetch = fetchSocksCandidates()
                    val working = checkCandidates(fetch.candidates)
                    FreeServersResult(
                        ovpn = ovpn,
                        socks5 = working,
                        fetchedAt = System.currentTimeMillis(),
                        checkedCount = fetch.candidates.size,
                        workingCount = working.size,
                        sourceCounts = fetch.perSource,
                        passedBySource = working.groupingBy { it.source }.eachCount()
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
                    val fetch = fetchSocksCandidates()
                    val working = checkCandidates(fetch.candidates)
                    FreeServersResult(
                        ovpn = prevOvpn ?: loadCached(ctx)?.ovpn ?: emptyList(),
                        socks5 = working,
                        fetchedAt = System.currentTimeMillis(),
                        checkedCount = fetch.candidates.size,
                        workingCount = working.size,
                        sourceCounts = fetch.perSource,
                        passedBySource = working.groupingBy { it.source }.eachCount()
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
                        put("source", s.source)
                    })
                }
                put("socks5", sArr)
                fun writeCounts(key: String, m: Map<String, Int>) {
                    val obj = JSONObject()
                    m.forEach { (k, v) -> obj.put(k, v) }
                    put(key, obj)
                }
                writeCounts("sourceCounts", r.sourceCounts)
                writeCounts("passedBySource", r.passedBySource)
            }
            File(ctx.filesDir, FILE).writeText(o.toString())
        }
    }

    // ---------- مصادر SOCKS5 (v1.7: 4 مصادر) ----------

    /** مرشح مع مصدره — يُعرض اسم المصدر بجانب كل خادم يعمل. */
    data class SocksCandidate(val hostPort: String, val source: String)

    private data class SocksFetch(
        val candidates: List<SocksCandidate>,
        /** مرشحون في مجموعة الفحص لكل مصدر (بعد إزالة المكررات). */
        val perSource: Map<String, Int>
    )

    private const val URL_PROXYSCRAPE =
        "https://api.proxyscrape.com/v4/free-proxy-list/get" +
        "?request=display_proxies&protocol=socks5&proxy_format=ipport&format=text"
    private const val URL_GEONODE =
        "https://proxylist.geonode.com/api/proxy-list" +
        "?limit=100&page=1&sort_by=lastChecked&sort_type=desc&protocols=socks5"
    /** TheSpeedX/PROXY-List — نص عادي ip:port (SOCKS5 فقط؛
     * مُتحقق منه 2026-12-07: 3446 سطراً، كثير منها مكرر). */
    private const val URL_THESPEEDX =
        "https://raw.githubusercontent.com/TheSpeedX/PROXY-List/master/socks5.txt"
    /** monosans/proxy-list — نص عادي host:port (SOCKS5 فقط؛
     * مُتحقق منه 2026-12-07: 282 سطراً، وبعضها بصيغة
     * user:pass@host:port فيُتخطى — فاحصنا بلا مصادقة).
     * مخطط JSON موثّق في README (protocol/host/port/username/
     * password/timeout/exit_ip) لكن ملف socks5.txt أبسط
     * وأصغر، وهو SOCKS5 حصراً أصلاً. */
    private const val URL_MONOSANS =
        "https://raw.githubusercontent.com/monosans/proxy-list/main/proxies/socks5.txt"
    // PubProxy: لم يُتحقق منه — جلب
    // https://pubproxy.com/api/proxy?limit=5&format=json&type=socks5
    // فشل بخطأ شبكة (DNS/مهلة) من بيئة البناء 2026-12-07 ولم
    // يُعاد المحاولة، فهو غير موصول عمداً بدل تخمين نقطة نهاية.

    private fun parseIpPortList(body: String?): List<String> {
        if (body == null) return emptyList()
        val out = ArrayList<String>()
        body.lines().forEach { line ->
            val t = line.trim()
            // أسطر user:pass@host:port (monosans) تُتخطى — بلا مصادقة.
            if (t.isEmpty() || t.contains("@")) return@forEach
            if (t.contains(":") && t.matches(Regex("[0-9a-fA-F.:]+:[0-9]+"))) out += t
        }
        return out
    }

    private fun parseGeonode(body: String?): List<String> {
        if (body == null) return emptyList()
        val out = ArrayList<String>()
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
        return out
    }

    /** جلب المرشحين من كل المصادر: تُزال المكررات عبر كل
     * المصادر (أول مصدر يرى العنوان يكسبه)، ثم تُخلط
     * القوائم بالتناوب حتى MAX_CANDIDATES حتى يحصل كل
     * مصدر على حصة عادلة من الفحص بدل أن يملأ مصدر واحد
     * القائمة كلها. */
    private fun fetchSocksCandidates(): SocksFetch {
        val perSourceLists = LinkedHashMap<String, List<String>>()
        perSourceLists["ProxyScrape"] = parseIpPortList(fetchText(URL_PROXYSCRAPE))
        perSourceLists["Geonode"] = parseGeonode(fetchText(URL_GEONODE))
        perSourceLists["TheSpeedX"] = parseIpPortList(fetchText(URL_THESPEEDX))
        perSourceLists["monosans"] = parseIpPortList(fetchText(URL_MONOSANS))
        val seen = LinkedHashSet<String>()
        val deduped = LinkedHashMap<String, MutableList<String>>()
        for ((src, list) in perSourceLists) {
            for (cand in list) {
                if (seen.add(cand)) {
                    deduped.getOrPut(src) { mutableListOf() } += cand
                }
            }
        }
        val lists = deduped.entries.toList()
        val idx = IntArray(lists.size)
        val out = ArrayList<SocksCandidate>()
        var progress = true
        while (out.size < MAX_CANDIDATES && progress) {
            progress = false
            for (i in lists.indices) {
                if (out.size >= MAX_CANDIDATES) break
                val (src, list) = lists[i]
                if (idx[i] < list.size) {
                    out += SocksCandidate(list[idx[i]], src)
                    idx[i]++
                    progress = true
                }
            }
        }
        return SocksFetch(out, out.groupingBy { it.source }.eachCount())
    }

    private fun fetchText(url: String): String? = runCatching {
        val conn = URL(url).openConnection()
        conn.connectTimeout = 15_000
        conn.readTimeout = 20_000
        conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36")
        conn.getInputStream().bufferedReader().use { it.readText() }
    }.getOrNull()

    // ---------- الفحص الصحي ----------

    private suspend fun checkCandidates(candidates: List<SocksCandidate>): List<FreeSocks5> =
        coroutineScope {
            candidates.map { cand ->
                async(Dispatchers.IO) {
                    val parts = cand.hostPort.split(":")
                    if (parts.size != 2) return@async null
                    val host = parts[0]
                    val port = parts[1].toIntOrNull() ?: return@async null
                    val t0 = SystemClock.elapsedRealtime()
                    val ip = IpCheck.fetchViaSocks(host, port)
                    val dt = SystemClock.elapsedRealtime() - t0
                    // يُقبل فقط من يعيد IP يساوي IP البروكسي نفسه
                    // وبزمن أقل من 3 ثوانٍ.
                    if (ip != null && ip == host && dt < MAX_LATENCY_MS) {
                        FreeSocks5(host, port, dt, cand.source)
                    } else null
                }
            }.awaitAll().filterNotNull().sortedBy { it.latencyMs }.take(MAX_WORKING)
        }
}
