package com.abd.underwater

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.mozilla.geckoview.GeckoRuntime
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest

/** متجر إضافات فايرفوكس (v1.8).
 *
 * الحدّ المُتحقق منه (لا يُعاد النقاش فيه): محرك GeckoView لا
 * يعرف حزم كروم (.crx) أصلاً — كلمة "crx" لا تظهر إطلاقاً في
 * ملف classes الخاص بـ AAR، والتثبيت يفرض ملف ‎.xpi موقَّعاً
 * من Mozilla (ERROR_SIGNEDSTATE_REQUIRED). ومحوّل Chrome
 * Store Foxified ميت منذ 2018 (توقف مؤلفه في أيلول 2018،
 * وخدمة foxify.org أُغلقت، ويعتمد على واجهات فايرفوكس
 * المكتبي + رفع الإضافة المحوَّلة إلى AMO للتوقيع بحساب
 * مسجَّل). لذلك لا محوّل CRX ولا متجر كروم/إيدج — المتجر
 * العامل هو متجر فايرفوكس AMO وحده.
 *
 * الشاشة تعمل داخل تبويب (عملية التبويب وحدها تملك محرك
 * Gecko): تصفّح AMO في التبويب نفسه (حوار التثبيت
 * PromptDelegate من v1.7 يتدفق كما هو، وتنزيلات ‎.xpi
 * العادية تُعترض في TabActivity وتُوجَّه إلى
 * ExtStore.installLocalXpi)، وقائمة مختارة بتثبيت بنقرة
 * واحدة عبر مسار v1.7 نفسه. التثبيت لكل تبويب على حدة
 * (ملف تعريف مستقل) كما في v1.7 — بلا تغيير. */

const val AMO_ANDROID_URL = "https://addons.mozilla.org/en-US/android/"
const val AMO_API_BASE = "https://addons.mozilla.org/api/v5/addons/addon/"

/** إضافة مختارة مُتحقق منها عبر AMO API v5 بتاريخ
 * 2026-12-08 (الحالة "public" للكل). يُخزَّن الـ slug
 * ورابط الاحتياط المسجَّل في ذلك التاريخ؛ يُحلّ رابط
 * التنزيل عند الضغط عبر API (يرجع أحدث ملف حالي)، فإن
 * فشل الاستدعاء استُخدم الرابط المسجَّل. */
data class CuratedAddon(
    val slug: String,
    val nameAr: String,
    val nameEn: String,
    val descAr: String,
    val version: String,
    val sizeBytes: Long,
    val sizeLabel: String,
    val fallbackUrl: String,
    val sha256: String,
    val androidMin: String?,
    val caveat: String?
)

val CURATED_ADDONS = listOf(
    CuratedAddon(
        slug = "ublock-origin",
        nameAr = "يو بلوك أوريجن",
        nameEn = "uBlock Origin",
        descAr = "حاجب إعلانات وتتبّع خفيف وسريع — الأكثر استخداماً.",
        version = "1.77.4",
        sizeBytes = 6414243,
        sizeLabel = "6.1 م.ب",
        fallbackUrl = "https://addons.mozilla.org/firefox/downloads/file/5316374/ublock_origin-1.77.4.xpi",
        sha256 = "5ffd52b863d5a02a639423e90252f7a7f8866c5599e360970f4d1f69dfc4b74a",
        androidMin = "115.0",
        caveat = null
    ),
    CuratedAddon(
        slug = "darkreader",
        nameAr = "دارك ريدر",
        nameEn = "Dark Reader",
        descAr = "وضع ليلي لأي موقع — يحوّل الصفحات الفاتحة إلى داكنة.",
        version = "4.9.136",
        sizeBytes = 912093,
        sizeLabel = "0.9 م.ب",
        fallbackUrl = "https://addons.mozilla.org/firefox/downloads/file/5348824/darkreader-4.9.136.xpi",
        sha256 = "56062910612e7dbc40420539a0b1b9e4b84b0997da5bc4e60e057dfaf0c1050c",
        androidMin = "113.0",
        caveat = null
    ),
    CuratedAddon(
        slug = "privacy-badger17",
        nameAr = "برايفسي بادجر",
        nameEn = "Privacy Badger",
        descAr = "من EFF: يحجب المتتبّعين تلقائياً أثناء التصفح.",
        version = "2026.9.15",
        sizeBytes = 3375425,
        sizeLabel = "3.2 م.ب",
        fallbackUrl = "https://addons.mozilla.org/firefox/downloads/file/5032646/privacy_badger17-2026.9.15.xpi",
        sha256 = "97cd8911e3486da34a532a7c7f2806cd6d0cfa117a1fbe5e8747042a94442d62",
        androidMin = "128.0",
        caveat = null
    ),
    CuratedAddon(
        slug = "bitwarden-password-manager",
        nameAr = "بيت واردن",
        nameEn = "Bitwarden",
        descAr = "مدير كلمات مرور مفتوح المصدر — يملأ بيانات الدخول.",
        version = "2026.11.0",
        sizeBytes = 28129360,
        sizeLabel = "26.8 م.ب",
        fallbackUrl = "https://addons.mozilla.org/firefox/downloads/file/5278513/bitwarden_password_manager-2026.11.0.xpi",
        sha256 = "607d6433d9de151a4c51135ad9e70882460d0e0493a9b585f15a9848d5f10b97",
        androidMin = null,
        caveat = "تحذير: AMO لا تسجّل توافق أندرويد لهذه الإضافة " +
            "(فايرفوكس مكتبي 91.0 فقط) — سلوكها على أندرويد غير " +
            "مُتحقق منه، وإن رفض التثبيت ستظهر رسالة الخطأ الحقيقية."
    ),
    CuratedAddon(
        slug = "sponsorblock",
        nameAr = "سبونسر بلوك",
        nameEn = "SponsorBlock",
        descAr = "يتخطى المقاطع الدعائية داخل فيديوهات يوتيوب تلقائياً.",
        version = "6.1.7",
        sizeBytes = 1871121,
        sizeLabel = "1.8 م.ب",
        fallbackUrl = "https://addons.mozilla.org/firefox/downloads/file/4897574/sponsorblock-6.1.7.xpi",
        sha256 = "0d50e1632c6f15ee15a543e670e1c572974605a5c02622916e08e026803df83f",
        androidMin = "113.0",
        caveat = null
    ),
    CuratedAddon(
        slug = "tampermonkey",
        nameAr = "تامبر مونكي",
        nameEn = "Tampermonkey",
        descAr = "مدير سكربتات المستخدم — يشغّل سكربتات تعدّل صفحات الويب.",
        version = "5.5.0",
        sizeBytes = 1717973,
        sizeLabel = "1.6 م.ب",
        fallbackUrl = "https://addons.mozilla.org/firefox/downloads/file/4797143/tampermonkey-5.5.0.xpi",
        sha256 = "190031c78dbc5696114835601f2c8e6b855ad1e134df5df278f8fc158c065908",
        androidMin = "120.0",
        caveat = null
    )
)

/** حالة شاشة المتجر داخل عملية التبويب (تُقرأ من Compose). */
object AddonStoreUi {
    val installingSlug = MutableStateFlow<String?>(null)
    val message = MutableStateFlow("")
}

/** حلّ رابط تنزيل ‎.xpi عبر AMO API v5 (يعمل على خيط
 * خلفي فقط — استدعاء شبكي متزامن). يرجع رابط أحدث ملف
 * حالي؛ وعند أي فشل يرجع الرابط المسجَّل. */
fun resolveAmoFileUrl(slug: String, fallbackUrl: String): String {
    return runCatching {
        val conn = URL(AMO_API_BASE + slug + "/").openConnection() as HttpURLConnection
        conn.connectTimeout = 10000
        conn.readTimeout = 10000
        conn.setRequestProperty("User-Agent", "Underwater/1.9 (Android; GeckoView)")
        conn.setRequestProperty("Accept", "application/json")
        if (conn.responseCode != 200) return@runCatching fallbackUrl
        val body = conn.inputStream.bufferedReader().use { it.readText() }
        val url = JSONObject(body)
            .optJSONObject("current_version")
            ?.optJSONObject("file")
            ?.optString("url")
            ?.takeIf { it.isNotBlank() }
        if (url != null && url.endsWith(".xpi", ignoreCase = true)) url else fallbackUrl
    }.getOrDefault(fallbackUrl)
}

fun sha256Hex(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buf = ByteArray(8192)
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            digest.update(buf, 0, n)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

fun isXpiFile(file: File): Boolean {
    if (!file.exists() || file.length() < 2) return false
    return runCatching {
        file.inputStream().use { input ->
            val head = ByteArray(2)
            input.read(head) == 2 && head[0] == 0x50.toByte() && head[1] == 0x4B.toByte()
        }
    }.getOrDefault(false)
}

/** تنزيل إضافة مختارة وتثبيتها عبر مسار v1.7 نفسه
 * (ExtStore.installLocalXpi). تُستدعى من كوروتين؛ الجزء
 * الشبكي على IO والتثبيت على الخيط الرئيسي. أي فشل يظهر
 * نصه الحقيقي في رسالة المتجر — لا نجاح صامت أبداً. */
suspend fun installCuratedAddon(
    ctx: Context,
    tabId: Int,
    runtime: GeckoRuntime,
    addon: CuratedAddon
) {
    AddonStoreUi.message.value = ""
    AddonStoreUi.installingSlug.value = addon.slug
    try {
        val url = withContext(Dispatchers.IO) {
            resolveAmoFileUrl(addon.slug, addon.fallbackUrl)
        }
        val file = withContext(Dispatchers.IO) {
            val dir = File(ctx.filesDir, "extensions").apply { mkdirs() }
            val safeName = "${addon.slug}-${addon.version}.xpi"
            val target = File(dir, safeName)
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = 15000
            conn.readTimeout = 60000
            conn.setRequestProperty("User-Agent", "Underwater/1.9 (Android; GeckoView)")
            if (conn.responseCode != 200) {
                throw IllegalStateException("الخادم رد ${conn.responseCode} عند تنزيل الإضافة.")
            }
            conn.inputStream.use { input ->
                target.outputStream().use { out -> input.copyTo(out) }
            }
            // تحقق أولاً أن الملف حزمة ZIP حقيقية (‎.xpi).
            if (!isXpiFile(target)) {
                target.delete()
                throw IllegalStateException(
                    "الملف المنزَّل ليس ‎.xpi صالحاً (لا يبدأ بـ PK) — لم يُثبَّت."
                )
            }
            // بصمة SHA-256 تُتحقق فقط عندما يكون الرابط هو
            // الرابط المسجَّل؛ رابط API أحدث قد يكون إصداراً
            // أجدد ببصمة مختلفة، فيُكتفى حينها بفحص PK.
            if (url == addon.fallbackUrl) {
                val actual = sha256Hex(target)
                if (!actual.equals(addon.sha256, ignoreCase = true)) {
                    target.delete()
                    throw IllegalStateException(
                        "بصمة الملف لا تطابق المسجَّلة — لم يُثبَّت " +
                            "(قد تكون نسخة مختلفة على الخادم)."
                    )
                }
            }
            target
        }
        withContext(Dispatchers.Main) {
            ExtStore.installLocalXpi(ctx, tabId, runtime, file)
        }
    } catch (e: Exception) {
        AddonStoreUi.message.value =
            "تعذّر تثبيت «${addon.nameAr}»: ${e.message ?: e.javaClass.simpleName}"
    } finally {
        AddonStoreUi.installingSlug.value = null
    }
}

fun isCuratedInstalled(installed: List<ExtInfo>, addon: CuratedAddon): Boolean {
    return installed.any { it.name.equals(addon.nameEn, ignoreCase = true) }
}

/** شاشة «سوق الإضافات» — تُعرض تحت شريط التبويب مباشرة
 * (v1.9: لم تعد طبقة ملء شاشة فوق الشريط).
 *
 * سبب خلل v1.8 (تداخل النص): كانت الشاشة تُرسم كشقيق
 * أخير داخل Box(Modifier.fillMaxSize()) في TabActivity،
 * وجذرها Column بملء الشاشة بلا خلفية وبلا إزاحة علوية —
 * فبدأ عنوانها «سوق الإضافات» وفقرتها من y=0 فوق صف
 * شريط التبويب (الدرع + حبة العنوان + ★ + + + العدّاد + ⋮)
 * وفوق صفحة الويب معاً. الإصلاح: تُرسم الآن داخل عمود
 * التبويب نفسه، تحت الشريط وصفوف الحالة، مكان GeckoView
 * (weight 1f)، بسطح معتم خاص بها، وقائمتها LazyColumn
 * بحواف 16dp — فلا عنصر فيها يستطيع الوصول تحت الشريط.
 * والفقرة التمهيدية مقسّمة إلى فقرات قصيرة منفصلة، وكل
 * رمز لاتيني (AMO / .xpi / .crx / Gecko) في Text مستقل
 * داخل Row حتى لا يدمجه اتجاه RTL مع النص العربي. */
@Composable
fun AddonStoreScreen(
    ctx: Context,
    tabId: Int,
    runtime: GeckoRuntime,
    onBack: () -> Unit,
    onOpenAmo: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val extList by ExtUiState.extensions.collectAsState()
    val installingSlug by AddonStoreUi.installingSlug.collectAsState()
    val storeMessage by AddonStoreUi.message.collectAsState()
    val extMessage by ExtUiState.message.collectAsState()
    var searchQuery by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        AddonStoreUi.message.value = ""
        ExtStore.refreshList(ctx, tabId, runtime)
    }
    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "رجوع")
                    }
                    Text(
                        "سوق الإضافات",
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                ) {
                    Column(
                        Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            "متجر فايرفوكس هو المتجر العامل في Underwater — " +
                                "القائمة أدناه تعرض نسخ فايرفوكس من أشهر " +
                                "الإضافات، بتثبيت بنقرة واحدة.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        // رموز لاتينية في أسطر مستقلة: كل رمز في
                        // Text خاص به داخل Row، فلا يصطدم اتجاه
                        // RTL بالعربية المجاورة.
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("المتجر العامل: ", style = MaterialTheme.typography.bodyMedium)
                            Text("AMO", style = MaterialTheme.typography.bodyMedium)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("صيغة الإضافات: ", style = MaterialTheme.typography.bodyMedium)
                            Text(".xpi", style = MaterialTheme.typography.bodyMedium)
                            Text(" — موقَّعة من Mozilla", style = MaterialTheme.typography.bodyMedium)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("إضافات كروم وإيدج: ", style = MaterialTheme.typography.bodyMedium)
                            Text(".crx", style = MaterialTheme.typography.bodyMedium)
                            Text(" — لا تعمل على محرك ", style = MaterialTheme.typography.bodyMedium)
                            Text("Gecko", style = MaterialTheme.typography.bodyMedium)
                        }
                        Text(
                            "لا يوجد محوّل يعمل من إضافات كروم إلى فايرفوكس " +
                                "(المحوّل القديم متوقف منذ 2018).",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            "التثبيت في هذا التبويب فقط — كل تبويب ملف تعريف " +
                                "مستقل، والإضافة يجب أن تكون موقَّعة من Mozilla.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            if (storeMessage.isNotEmpty()) {
                item { Text(storeMessage, style = MaterialTheme.typography.bodyMedium) }
            }
            if (extMessage.isNotEmpty()) {
                item { Text(extMessage, style = MaterialTheme.typography.bodyMedium) }
            }
            item {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    leadingIcon = {
                        Icon(Icons.Filled.Search, contentDescription = null)
                    },
                    label = { Text("ابحث في متجر فايرفوكس") },
                    placeholder = { Text("مثال: ad blocker") }
                )
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            val q = searchQuery.trim()
                            val url = if (q.isEmpty()) AMO_ANDROID_URL
                            else AMO_ANDROID_URL + "search/?q=" +
                                URLEncoder.encode(q, "UTF-8")
                            onOpenAmo(url)
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("بحث في المتجر") }
                    OutlinedButton(
                        onClick = { onOpenAmo(AMO_ANDROID_URL) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            Icons.Filled.OpenInBrowser,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Text("فتح المتجر")
                    }
                }
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "في صفحة المتجر، زر التثبيت يفتح حوار التثبيت " +
                            "مباشرة، وإن بدأ تنزيل عادي يُعترض ويُثبَّت من هنا.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("اسم زر التثبيت في المتجر: ", style = MaterialTheme.typography.bodySmall)
                        Text("Add to Firefox", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            item {
                FirefoxSectionHeader(
                    "إضافات مختارة — تثبيت بنقرة واحدة",
                    Icons.Filled.Extension
                )
            }
            items(CURATED_ADDONS) { addon ->
                val installed = isCuratedInstalled(extList, addon)
                val installing = installingSlug == addon.slug
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                ) {
                    Column(
                        Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                Modifier.size(48.dp)
                                    .background(
                                        FirefoxColors.FirefoxPurple,
                                        RoundedCornerShape(12.dp)
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Filled.Extension,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                            Column(Modifier.weight(1f)) {
                                Text(
                                    addon.nameAr,
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    addon.nameEn,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Text(addon.descAr, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "الإصدار ${addon.version} • ${addon.sizeLabel}" +
                                (if (addon.androidMin != null) " • أندرويد ${addon.androidMin} فما فوق" else ""),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (addon.caveat != null) {
                            Text(
                                addon.caveat,
                                style = MaterialTheme.typography.bodySmall,
                                color = FirefoxColors.WarningAmber
                            )
                        }
                        if (installed) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    Icons.Filled.Check,
                                    contentDescription = null,
                                    tint = FirefoxColors.SuccessGreen,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    "مثبّتة في هذا التبويب ✓",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = FirefoxColors.SuccessGreen
                                )
                            }
                        } else if (installing) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                CircularProgressIndicator()
                                Text("جارٍ التنزيل والتثبيت…", style = MaterialTheme.typography.bodySmall)
                            }
                        } else {
                            Button(onClick = {
                                scope.launch {
                                    installCuratedAddon(ctx, tabId, runtime, addon)
                                }
                            }) {
                                Icon(
                                    Icons.Filled.Download,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text("تثبيت")
                            }
                        }
                    }
                }
            }
        }
    }
}
