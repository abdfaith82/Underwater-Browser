package com.abd.underwater

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** وضع البروكسي الخاص بالتبويب. DIRECT و VPN_ONLY بلا بروكسي
 * (الفرق بينهما تسمية فقط: VPN_ONLY يعني «هذا التبويب يعتمد على
 * نفق VPN الكامل ولا يمر بأي بروكسي»).
 * PROFESSIONAL («الوضع الاحترافي المدمج»): يدمج في تبويب واحد
 * VPN الكامل + Tor الخاص بالتبويب + تشديد البصمة الأقصى. تقنياً
 * هو Tor على مستوى البروكسي (إعداد بروكسي واحد لكل محرك Gecko)،
 * وVPN طبقة تحته على مستوى نظام التشغيل (Tor-over-VPN)؛ لذلك لا
 * يمكن دمجه مع SOCKS5 مخصص — التبويب إما احترافي أو SOCKS5 مخصص. */
enum class ProxyMode { DIRECT, TOR, SOCKS5, VPN_ONLY, PROFESSIONAL }

data class TabRecord(
    val id: Int,
    var title: String,
    var url: String,
    var proxyMode: ProxyMode,
    var socksHost: String,
    var socksPort: Int,
    var socksUser: String,
    var socksPass: String,
    var uaProfile: String,
    var language: String,
    var resistFingerprinting: Boolean,
    var trackingProtection: Boolean,
    var color: Long,
    /** مجموعة التبويب (v1.7): id المجموعة أو "" بلا مجموعة. */
    var groupId: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("title", title)
        put("url", url)
        put("proxyMode", proxyMode.name)
        put("socksHost", socksHost)
        put("socksPort", socksPort)
        put("socksUser", socksUser)
        put("socksPass", socksPass)
        put("uaProfile", uaProfile)
        put("language", language)
        put("resistFingerprinting", resistFingerprinting)
        put("trackingProtection", trackingProtection)
        put("color", color)
        put("groupId", groupId)
    }
}

fun tabFromJson(o: JSONObject): TabRecord = TabRecord(
    id = o.optInt("id", 1),
    title = o.optString("title", "تبويب"),
    url = o.optString("url", "https://duckduckgo.com"),
    proxyMode = runCatching { ProxyMode.valueOf(o.optString("proxyMode", "DIRECT")) }.getOrDefault(ProxyMode.DIRECT),
    socksHost = o.optString("socksHost", ""),
    socksPort = o.optInt("socksPort", 1080),
    socksUser = o.optString("socksUser", ""),
    socksPass = o.optString("socksPass", ""),
    uaProfile = o.optString("uaProfile", "android"),
    language = o.optString("language", "ar"),
    resistFingerprinting = o.optBoolean("resistFingerprinting", true),
    trackingProtection = o.optBoolean("trackingProtection", true),
    color = o.optLong("color", 0xFF1565C0L),
    groupId = o.optString("groupId", "")
)

const val MAX_TABS = 6

val TAB_COLORS = longArrayOf(
    0xFF1565C0L, 0xFF00695CL, 0xFF6A1B9AL,
    0xFFEF6C00L, 0xFF2E7D32L, 0xFFC62828L
)

/** منفذ SOCKS الخاص بتبويب Tor: التبويب N يستخدم المنفذ 9049+N. */
fun tabTorPort(id: Int): Int = 9049 + id

/** بصمات وكيل المستخدم (User-Agent) لكل تبويب.
 * "android" تعني الافتراضي الخاص بـ GeckoView (null = لا تجاوز).
 * "variant" يختار جهاز أندرويد مختلفاً لكل تبويب من قائمة ثابتة. */
fun uaForTab(tab: TabRecord): String? = when (tab.uaProfile) {
    "desktop" -> "Mozilla/5.0 (X11; Linux x86_64; rv:141.0) Gecko/20100101 Firefox/141.0"
    "variant" -> {
        val devices = listOf(
            "Pixel 8 Pro", "Pixel 7", "Galaxy S23", "Galaxy A54",
            "OnePlus 11", "Redmi Note 13"
        )
        val dev = devices[(tab.id - 1) % devices.size]
        "Mozilla/5.0 (Linux; Android 14; $dev) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
    }
    else -> null
}

fun proxyModeLabel(mode: ProxyMode): String = when (mode) {
    ProxyMode.DIRECT -> "مباشر"
    ProxyMode.TOR -> "Tor"
    ProxyMode.SOCKS5 -> "SOCKS5"
    ProxyMode.VPN_ONLY -> "VPN فقط"
    ProxyMode.PROFESSIONAL -> "احترافي • VPN+Tor"
}

/** سجل التبويبات: ملف JSON واحد في filesDir تقرأه وتكتبه كل العمليات
 * (المدير وعمليات التبويبات) — العزل الحقيقي للكوكيز والتخزين يأتي
 * من ملف تعريف Gecko المنفصل لكل عملية، لا من هذا الملف. */
object TabStore {
    private const val FILE = "tabs.json"

    fun load(ctx: Context): MutableList<TabRecord> {
        val f = File(ctx.filesDir, FILE)
        if (!f.exists()) {
            val def = mutableListOf(
                TabRecord(
                    id = 1, title = "التبويب 1", url = "https://duckduckgo.com",
                    proxyMode = ProxyMode.TOR, socksHost = "", socksPort = 1080,
                    socksUser = "", socksPass = "", uaProfile = "android",
                    language = "ar", resistFingerprinting = true,
                    trackingProtection = true, color = TAB_COLORS[0]
                )
            )
            save(ctx, def)
            return def
        }
        return runCatching {
            val arr = JSONArray(f.readText())
            val out = mutableListOf<TabRecord>()
            for (i in 0 until arr.length()) out += tabFromJson(arr.getJSONObject(i))
            if (out.isEmpty()) {
                f.delete()
                return load(ctx)
            }
            out
        }.getOrDefault(mutableListOf())
    }

    fun save(ctx: Context, tabs: List<TabRecord>) {
        runCatching {
            val arr = JSONArray()
            tabs.forEach { arr.put(it.toJson()) }
            File(ctx.filesDir, FILE).writeText(arr.toString())
        }
    }

    fun find(ctx: Context, id: Int): TabRecord? = load(ctx).firstOrNull { it.id == id }

    fun update(ctx: Context, tab: TabRecord) {
        val tabs = load(ctx)
        val idx = tabs.indexOfFirst { it.id == tab.id }
        if (idx >= 0) tabs[idx] = tab else tabs += tab
        save(ctx, tabs)
    }

    fun nextFreeId(ctx: Context): Int? {
        val used = load(ctx).map { it.id }.toSet()
        return (1..MAX_TABS).firstOrNull { it !in used }
    }

    /** يمسح بيانات التبويب: ملف تعريف Gecko وملف إعداد YAML الخاص به. */
    fun deleteProfile(ctx: Context, id: Int) {
        runCatching { File(ctx.filesDir, "gecko-profile-tab$id").deleteRecursively() }
        runCatching { File(ctx.filesDir, "geckoview-config-tab$id.yaml").delete() }
    }

    fun remove(ctx: Context, id: Int) {
        val tabs = load(ctx).filter { it.id != id }
        save(ctx, tabs)
        deleteProfile(ctx, id)
        TabThumbs.deleteThumb(ctx, id)
    }

    /** يمسح كل التبويبات وملفات تعريفها (خيار «إغلاق التبويبات
     * عند الخروج» في الإعدادات). */
    fun clearAll(ctx: Context) {
        val tabs = load(ctx)
        save(ctx, emptyList())
        tabs.forEach {
            deleteProfile(ctx, it.id)
            TabThumbs.deleteThumb(ctx, it.id)
        }
    }
}

/** حالة مشتركة بين كل العمليات عبر ملف JSON واحد (بدل
 * SharedPreferences التي تُخزَّن مؤقتاً لكل عملية):
 * حالة VPN + مفتاح Kill Switch + هل يعمل Tor. */
object UnderwaterState {
    private const val FILE = "underwater_state.json"

    data class State(
        val vpnStatus: String = "disconnected",
        val vpnDetail: String = "",
        val vpnServer: String = "",
        /** IP العام الحالي عبر VPN (يُكتب من عملية المدير عند الاتصال
         * ليقرأه التبويب في قائمته دون الاعتماد على حالة في الذاكرة). */
        val vpnIp: String = "",
        val killSwitch: Boolean = false,
        val vpnDropped: Boolean = false,
        val torRunning: Boolean = false,
        /** محرك VPN الحالي الذي يملك النفق: none | openvpn | wireguard | tun2socks | mysterium (v1.5). */
        val vpnEngine: String = "none",
        /** تدوير VPN عند فتح تبويب احترافي جديد (افتراضي OFF). */
        val rotateProOnOpen: Boolean = false
    )

    fun read(ctx: Context): State {
        val f = File(ctx.filesDir, FILE)
        if (!f.exists()) return State()
        return runCatching {
            val o = JSONObject(f.readText())
            State(
                vpnStatus = o.optString("vpnStatus", "disconnected"),
                vpnDetail = o.optString("vpnDetail", ""),
                vpnServer = o.optString("vpnServer", ""),
                vpnIp = o.optString("vpnIp", ""),
                killSwitch = o.optBoolean("killSwitch", false),
                vpnDropped = o.optBoolean("vpnDropped", false),
                torRunning = o.optBoolean("torRunning", false),
                vpnEngine = o.optString("vpnEngine", "none"),
                rotateProOnOpen = o.optBoolean("rotateProOnOpen", false)
            )
        }.getOrDefault(State())
    }

    fun write(ctx: Context, s: State) {
        runCatching {
            val o = JSONObject().apply {
                put("vpnStatus", s.vpnStatus)
                put("vpnDetail", s.vpnDetail)
                put("vpnServer", s.vpnServer)
                put("vpnIp", s.vpnIp)
                put("killSwitch", s.killSwitch)
                put("vpnDropped", s.vpnDropped)
                put("torRunning", s.torRunning)
                put("vpnEngine", s.vpnEngine)
                put("rotateProOnOpen", s.rotateProOnOpen)
            }
            File(ctx.filesDir, FILE).writeText(o.toString())
        }
    }

    fun update(ctx: Context, change: (State) -> State) {
        write(ctx, change(read(ctx)))
    }
}
