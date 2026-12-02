package com.abd.underwater

import android.content.Context
import android.net.Uri
import android.webkit.MimeTypeMap
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLDecoder

/**
 * إعدادات التطبيق العامة (v1.3 — شاشة الإعدادات بأسلوب فايرفوكس).
 *
 * تُحفظ في SharedPreferences «underwater_settings» فيقرأها المدير
 * وعمليات التبويبات. محرك البحث والصفحة الرئيسية وسلوك الإغلاق
 * والمظهر وحجم نص المدير ولغة التبويبات الجديدة — كلها خيارات
 * حقيقية تُطبَّق فعلاً، لا صفوف عرض فقط.
 */
data class AppSettings(
    /** محرك البحث: duckduckgo | google | bing */
    val searchEngine: String = "duckduckgo",
    /** الصفحة الرئيسية عند التشغيل: manager | last-tab */
    val homepage: String = "manager",
    /** إغلاق التبويبات عند الخروج من التطبيق */
    val closeTabsOnExit: Boolean = false,
    /** المظهر: system | light | dark */
    val theme: String = "system",
    /** حجم نص واجهة المدير: small | medium | large */
    val textSize: String = "medium",
    /** اللغة الافتراضية للتبويبات الجديدة: ar | en */
    val defaultLanguage: String = "ar",
    /** آخر تبويب فُتح (للصفحة الرئيسية «آخر تبويب») */
    val lastTabId: Int = 0
) {
    fun textScaleFactor(): Float = when (textSize) {
        "small" -> 0.9f
        "large" -> 1.15f
        else -> 1.0f
    }

    companion object {
        private const val PREFS = "underwater_settings"

        fun load(ctx: Context): AppSettings {
            val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            return AppSettings(
                searchEngine = p.getString("searchEngine", "duckduckgo") ?: "duckduckgo",
                homepage = p.getString("homepage", "manager") ?: "manager",
                closeTabsOnExit = p.getBoolean("closeTabsOnExit", false),
                theme = p.getString("theme", "system") ?: "system",
                textSize = p.getString("textSize", "medium") ?: "medium",
                defaultLanguage = p.getString("defaultLanguage", "ar") ?: "ar",
                lastTabId = p.getInt("lastTabId", 0)
            )
        }

        fun save(ctx: Context, s: AppSettings) {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("searchEngine", s.searchEngine)
                .putString("homepage", s.homepage)
                .putBoolean("closeTabsOnExit", s.closeTabsOnExit)
                .putString("theme", s.theme)
                .putString("textSize", s.textSize)
                .putString("defaultLanguage", s.defaultLanguage)
                .putInt("lastTabId", s.lastTabId)
                .apply()
        }

        fun updateLastTab(ctx: Context, tabId: Int) {
            save(ctx, load(ctx).copy(lastTabId = tabId))
        }
    }
}

/** رابط بحث محرك معيّن لاستعلام نصي. */
fun searchUrl(query: String, engine: String): String {
    val q = query.trim().replace(" ", "+")
    return when (engine) {
        "google" -> "https://www.google.com/search?q=$q"
        "bing" -> "https://www.bing.com/search?q=$q"
        else -> "https://duckduckgo.com/?q=$q"
    }
}

data class BookmarkRecord(val title: String, val url: String, val time: Long) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("title", title)
        put("url", url)
        put("time", time)
    }
}

fun bookmarkFromJson(o: JSONObject): BookmarkRecord = BookmarkRecord(
    title = o.optString("title", ""),
    url = o.optString("url", ""),
    time = o.optLong("time", 0L)
)

/** الإشارات المرجعية: ملف JSON واحد في filesDir. */
object BookmarkStore {
    private const val FILE = "bookmarks.json"

    fun load(ctx: Context): MutableList<BookmarkRecord> {
        val f = File(ctx.filesDir, FILE)
        if (!f.exists()) return mutableListOf()
        return runCatching {
            val arr = JSONArray(f.readText())
            val out = mutableListOf<BookmarkRecord>()
            for (i in 0 until arr.length()) out += bookmarkFromJson(arr.getJSONObject(i))
            out
        }.getOrDefault(mutableListOf())
    }

    fun save(ctx: Context, list: List<BookmarkRecord>) {
        runCatching {
            val arr = JSONArray()
            list.forEach { arr.put(it.toJson()) }
            File(ctx.filesDir, FILE).writeText(arr.toString())
        }
    }

    /** يضيف الإشارة إن لم تكن موجودة بنفس الرابط؛ يعيد false إن كانت موجودة. */
    fun add(ctx: Context, title: String, url: String): Boolean {
        val list = load(ctx)
        if (list.any { it.url == url }) return false
        list.add(0, BookmarkRecord(title.ifBlank { url }, url, System.currentTimeMillis()))
        save(ctx, list)
        return true
    }

    fun remove(ctx: Context, url: String) {
        save(ctx, load(ctx).filter { it.url != url })
    }
}

data class HistoryRecord(val title: String, val url: String, val time: Long) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("title", title)
        put("url", url)
        put("time", time)
    }
}

fun historyFromJson(o: JSONObject): HistoryRecord = HistoryRecord(
    title = o.optString("title", ""),
    url = o.optString("url", ""),
    time = o.optLong("time", 0L)
)

/** السجل: ملف JSON واحد، الأحدث أولاً، بحد أقصى 200 إدخال. */
object HistoryStore {
    private const val FILE = "history.json"
    const val MAX_ENTRIES = 200

    fun load(ctx: Context): MutableList<HistoryRecord> {
        val f = File(ctx.filesDir, FILE)
        if (!f.exists()) return mutableListOf()
        return runCatching {
            val arr = JSONArray(f.readText())
            val out = mutableListOf<HistoryRecord>()
            for (i in 0 until arr.length()) out += historyFromJson(arr.getJSONObject(i))
            out
        }.getOrDefault(mutableListOf())
    }

    fun save(ctx: Context, list: List<HistoryRecord>) {
        runCatching {
            val arr = JSONArray()
            list.forEach { arr.put(it.toJson()) }
            File(ctx.filesDir, FILE).writeText(arr.toString())
        }
    }

    /** يسجّل زيارة — يتجاهل التكرار المتتالي لنفس الرابط (تنقّل
     * داخل الصفحة نفسها لا يملأ السجل بإدخالات مكررة). */
    fun record(ctx: Context, title: String, url: String) {
        if (url.isBlank()) return
        val list = load(ctx)
        if (list.firstOrNull()?.url == url) return
        list.add(0, HistoryRecord(title.ifBlank { url }, url, System.currentTimeMillis()))
        save(ctx, list.take(MAX_ENTRIES))
    }

    fun clear(ctx: Context) {
        runCatching { File(ctx.filesDir, FILE).delete() }
    }
}

data class DownloadRecord(
    val name: String,
    val url: String,
    val uriString: String,
    val sizeBytes: Long,
    val time: Long,
    /** كيف نُزّل: streamed (عبر بروكسي التبويب) أو download-manager (إعادة جلب عبر شبكة النظام) */
    val via: String
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("name", name)
        put("url", url)
        put("uriString", uriString)
        put("sizeBytes", sizeBytes)
        put("time", time)
        put("via", via)
    }
}

fun downloadFromJson(o: JSONObject): DownloadRecord = DownloadRecord(
    name = o.optString("name", ""),
    url = o.optString("url", ""),
    uriString = o.optString("uriString", ""),
    sizeBytes = o.optLong("sizeBytes", -1L),
    time = o.optLong("time", 0L),
    via = o.optString("via", "")
)

/** سجل التنزيلات: ملف JSON واحد في filesDir. */
object DownloadStore {
    private const val FILE = "downloads.json"

    fun load(ctx: Context): MutableList<DownloadRecord> {
        val f = File(ctx.filesDir, FILE)
        if (!f.exists()) return mutableListOf()
        return runCatching {
            val arr = JSONArray(f.readText())
            val out = mutableListOf<DownloadRecord>()
            for (i in 0 until arr.length()) out += downloadFromJson(arr.getJSONObject(i))
            out
        }.getOrDefault(mutableListOf())
    }

    fun record(ctx: Context, rec: DownloadRecord) {
        val list = load(ctx)
        list.add(0, rec)
        runCatching {
            val arr = JSONArray()
            list.take(200).forEach { arr.put(it.toJson()) }
            File(ctx.filesDir, FILE).writeText(arr.toString())
        }
    }
}

/** اسم ملف آمن من رابط: آخر مقطع في المسار، وإلا اسم افتراضي.
 * حدّ صادق: Gecko لا يرسل اسم الملف الأصلي في WebResponse،
 * فيُشتق الاسم من الرابط نفسه. */
fun downloadFileName(uriString: String): String {
    val raw = runCatching {
        Uri.parse(uriString).lastPathSegment ?: ""
    }.getOrDefault("")
    val decoded = runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
    val clean = decoded.replace(Regex("[^A-Za-z0-9._\\- ]"), "_").trim()
    return clean.ifBlank { "download-${System.currentTimeMillis()}" }
}

fun mimeTypeForName(name: String): String {
    val ext = name.substringAfterLast(".", "").lowercase()
    return if (ext.isEmpty()) "application/octet-stream"
    else MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
        ?: "application/octet-stream"
}

/**
 * إجراء شاشة الملء التلقائي في النظام كسلسلة نصية خام.
 * الثابت Settings.ACTION_AUTOFILL_SETTINGS مخفي (@hide) في
 * AOSP فلا يراه مترجم SDK العام — والسلسلة نفسها
 * "android.settings.AUTOFILL_SETTINGS" هي الإجراء الذي
 * يعالجه تطبيق إعدادات النظام.
 */
internal const val AUTOFILL_SETTINGS_ACTION = "android.settings.AUTOFILL_SETTINGS"

/** تنسيق بشري للحجم. */
fun formatBytes(size: Long): String {
    if (size < 0) return "—"
    if (size < 1024) return "$size بايت"
    if (size < 1024 * 1024) return "%.1f ك.ب".format(size / 1024.0)
    return "%.1f م.ب".format(size / 1024.0 / 1024.0)
}
