package com.abd.underwater

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** تنسيق وقت عربي مختصر لسجلات المكتبة. */
internal fun formatTime(time: Long): String {
    if (time <= 0) return ""
    return SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(time))
}

/** صف خيار منفرد (راديو) داخل شاشة الإعدادات. */
@androidx.compose.runtime.Composable
fun SettingsRadioRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

/** صف إعداد يفتح إعدادات النظام (كلمات المرور / الملء التلقائي).
 * Underwater لا يخزّن كلمات مرور أبداً — يستخدم الملء التلقائي
 * للنظام فقط، والصف يفتح شاشة النظام نفسها. */
@androidx.compose.runtime.Composable
fun SettingsSystemRow(
    title: String,
    subtitle: String,
    ctx: Context
) {
    // v1.4: صف عادي بعنوان + وصف رمادي (بلا بطاقة) بأسلوب فايرفوكس.
    Column(
        Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(
            subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlinedButton(onClick = {
            runCatching {
                ctx.startActivity(Intent(AUTOFILL_SETTINGS_ACTION))
            }
        }) { Text("فتح إعدادات الملء التلقائي في النظام") }
    }
}

/**
 * شاشة الإعدادات الكاملة بأسلوب فايرفوكس (v1.3).
 *
 * الأقسام بترتيب فايرفوكس: عام، التبويبات، الصفحة الرئيسية،
 * التخصيص، كلمات المرور، الملء التلقائي، إمكانية الوصول، اللغة.
 * كل خيار هنا حقيقي ويُطبَّق فعلاً (يُحفظ في AppSettings).
 * لا توجد صفوف «الترجمات» و«ملخصات الصفحات» عمداً — انظر
 * الملاحظة الصادقة في أسفل الشاشة وفي README.
 */
@androidx.compose.runtime.Composable
fun FirefoxSettingsScreen(
    ctx: Context,
    onBack: () -> Unit,
    onSaved: (AppSettings) -> Unit
) {
    var settings by remember { mutableStateOf(AppSettings.load(ctx)) }
    // v1.4: بحث يصفّي صفوف الإعدادات بالنص (مطابقة بالعنوان/الوصف).
    var settingsQuery by remember { mutableStateOf("") }
    var settingsSearchOpen by remember { mutableStateOf(false) }
    val showSection: (String) -> Boolean = { keys ->
        settingsQuery.isBlank() ||
            keys.split("|").any { it.contains(settingsQuery, ignoreCase = true) }
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(onClick = onBack) { Text("←") }
            Text(
                "الإعدادات",
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
            )
            OutlinedButton(onClick = { settingsSearchOpen = !settingsSearchOpen }) { Text("⌕") }
        }
        if (settingsSearchOpen) {
            OutlinedTextField(
                value = settingsQuery,
                onValueChange = { settingsQuery = it },
                placeholder = { Text("بحث في الإعدادات") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = RoundedCornerShape(24.dp)
            )
        }
        Text(
            "حساب: لا يوجد حساب فايرفوكس في Underwater — لا مزامنة " +
                "ولا حساب Mozilla في هذا التطبيق.",
            style = MaterialTheme.typography.bodySmall
        )

        if (showSection("عام|الصفحة الرئيسية|محرك البحث|Google|DuckDuckGo|Bing")) {
        Text("عام", style = MaterialTheme.typography.titleMedium)
        Text("الصفحة الرئيسية عند تشغيل التطبيق", style = MaterialTheme.typography.titleSmall)
        SettingsRadioRow(
            "فتح مدير التبويبات",
            settings.homepage == "manager"
        ) { settings = settings.copy(homepage = "manager") }
        SettingsRadioRow(
            "فتح آخر تبويب",
            settings.homepage == "last-tab"
        ) { settings = settings.copy(homepage = "last-tab") }
        Text("محرك البحث (لشريط العناوين)", style = MaterialTheme.typography.titleSmall)
        SettingsRadioRow(
            "Google",
            settings.searchEngine == "google"
        ) { settings = settings.copy(searchEngine = "google") }
        SettingsRadioRow(
            "DuckDuckGo",
            settings.searchEngine == "duckduckgo"
        ) { settings = settings.copy(searchEngine = "duckduckgo") }
        SettingsRadioRow(
            "Bing",
            settings.searchEngine == "bing"
        ) { settings = settings.copy(searchEngine = "bing") }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        }
        if (showSection("التبويبات|إغلاق")) {
        Text("التبويبات", style = MaterialTheme.typography.titleMedium)
        SettingsRadioRow(
            "إغلاق التبويبات يدوياً",
            !settings.closeTabsOnExit
        ) { settings = settings.copy(closeTabsOnExit = false) }
        SettingsRadioRow(
            "إغلاق التبويبات عند الخروج من التطبيق",
            settings.closeTabsOnExit
        ) { settings = settings.copy(closeTabsOnExit = true) }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        }
        if (showSection("الصفحة الرئيسية|آخر تبويب")) {
        Text("الصفحة الرئيسية", style = MaterialTheme.typography.titleMedium)
        Text(
            "نفس إعداد «عام» أعلاه — يعرضه فايرفوكس في المكانين " +
                "وهو إعداد واحد.",
            style = MaterialTheme.typography.bodySmall
        )
        SettingsRadioRow(
            "فتح مدير التبويبات",
            settings.homepage == "manager"
        ) { settings = settings.copy(homepage = "manager") }
        SettingsRadioRow(
            "فتح آخر تبويب",
            settings.homepage == "last-tab"
        ) { settings = settings.copy(homepage = "last-tab") }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        }
        if (showSection("التخصيص|المظهر|فاتح|داكن|النظام")) {
        Text("التخصيص", style = MaterialTheme.typography.titleMedium)
        Text("المظهر", style = MaterialTheme.typography.titleSmall)
        SettingsRadioRow(
            "حسب النظام",
            settings.theme == "system"
        ) { settings = settings.copy(theme = "system") }
        SettingsRadioRow(
            "فاتح",
            settings.theme == "light"
        ) { settings = settings.copy(theme = "light") }
        SettingsRadioRow(
            "داكن",
            settings.theme == "dark"
        ) { settings = settings.copy(theme = "dark") }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        }
        if (showSection("كلمات المرور")) {
        Text("كلمات المرور", style = MaterialTheme.typography.titleMedium)
        SettingsSystemRow(
            "كلمات المرور",
            "Underwater لا يخزّن كلمات مرور أبداً. تُدار كلمات " +
                "المرور من الملء التلقائي للنظام (مدير كلمات مرور " +
                "الهاتف) — والصف يفتح شاشته.",
            ctx
        )

        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        }
        if (showSection("الملء التلقائي")) {
        Text("الملء التلقائي", style = MaterialTheme.typography.titleMedium)
        SettingsSystemRow(
            "الملء التلقائي",
            "إعدادات الملء التلقائي للنظام (العناوين، البطاقات، " +
                "كلمات المرور) — تُدار من النظام لا من المتصفح.",
            ctx
        )

        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        }
        if (showSection("إمكانية الوصول|حجم النص")) {
        Text("إمكانية الوصول", style = MaterialTheme.typography.titleMedium)
        Text(
            "حجم النص (لواجهة مدير التبويبات فقط — لا يتحكم " +
                "GeckoView بتكبير نص صفحات الويب من هنا).",
            style = MaterialTheme.typography.bodySmall
        )
        SettingsRadioRow(
            "صغير",
            settings.textSize == "small"
        ) { settings = settings.copy(textSize = "small") }
        SettingsRadioRow(
            "متوسط",
            settings.textSize == "medium"
        ) { settings = settings.copy(textSize = "medium") }
        SettingsRadioRow(
            "كبير",
            settings.textSize == "large"
        ) { settings = settings.copy(textSize = "large") }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        }
        if (showSection("اللغة|العربية|English")) {
        Text("اللغة", style = MaterialTheme.typography.titleMedium)
        Text(
            "اللغة الافتراضية للتبويبات الجديدة (تُطبَّق على " +
                "لغة القبول في المتصفح).",
            style = MaterialTheme.typography.bodySmall
        )
        SettingsRadioRow(
            "العربية",
            settings.defaultLanguage == "ar"
        ) { settings = settings.copy(defaultLanguage = "ar") }
        SettingsRadioRow(
            "English",
            settings.defaultLanguage == "en"
        ) { settings = settings.copy(defaultLanguage = "en") }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        }

        Button(
            onClick = {
                AppSettings.save(ctx, settings)
                onSaved(settings)
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text("حفظ الإعدادات") }

        Text(
            "غير مشمول — بصراحة: لا حساب فايرفوكس ولا مزامنة " +
                "(Sync)، ولا متجر إضافات (GeckoView لا يثبّت من " +
                "متجر AMO)، ولا ترجمات ولا ملخصات صفحات مدمجة " +
                "(ميزات ذكاء اصطناعي في تطبيق فايرفوكس نفسه " +
                "وليست في محرك GeckoView)، ولا تخزين كلمات مرور " +
                "داخل المتصفح (الملء التلقائي للنظام فقط). بطاقات " +
                "التبويبات في نظرة التبويبات هي بطاقات بالعنوان " +
                "والروابط والشارات — ليست لقطات حية للصفحات، لأن " +
                "لقطة حية لكل تبويب غير ممكنة عبر العمليات " +
                "المنفصلة في v1.3.",
            style = MaterialTheme.typography.bodySmall
        )
    }
}

/** شاشة السجل: الأحدث أولاً، نقرة تفتح الرابط في تبويب. */
@androidx.compose.runtime.Composable
fun HistoryScreen(
    ctx: Context,
    onBack: () -> Unit,
    onOpenUrl: (String) -> Unit
) {
    var entries by remember { mutableStateOf(HistoryStore.load(ctx)) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("السجل", style = MaterialTheme.typography.headlineMedium)
            OutlinedButton(onClick = onBack) { Text("رجوع") }
        }
        OutlinedButton(onClick = {
            HistoryStore.clear(ctx)
            entries = mutableListOf()
        }) { Text("مسح السجل") }
        if (entries.isEmpty()) {
            Text("لا توجد زيارات مسجلة بعد.", style = MaterialTheme.typography.bodyMedium)
        }
        entries.forEach { e ->
            Card(Modifier.fillMaxWidth()) {
                Column(
                    Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(e.title, style = MaterialTheme.typography.titleMedium)
                    Text(e.url, style = MaterialTheme.typography.bodySmall)
                    Text(formatTime(e.time), style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = { onOpenUrl(e.url) }) { Text("فتح") }
                }
            }
        }
    }
}

/** شاشة الإشارات المرجعية: نقرة تفتح، وزر حذف لكل إشارة. */
@androidx.compose.runtime.Composable
fun BookmarksScreen(
    ctx: Context,
    onBack: () -> Unit,
    onOpenUrl: (String) -> Unit
) {
    var entries by remember { mutableStateOf(BookmarkStore.load(ctx)) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("الإشارات المرجعية", style = MaterialTheme.typography.headlineMedium)
            OutlinedButton(onClick = onBack) { Text("رجوع") }
        }
        if (entries.isEmpty()) {
            Text(
                "لا توجد إشارات بعد — احفظ صفحة من قائمة ⋮ داخل أي تبويب.",
                style = MaterialTheme.typography.bodyMedium
            )
        }
        entries.forEach { e ->
            Card(Modifier.fillMaxWidth()) {
                Column(
                    Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(e.title, style = MaterialTheme.typography.titleMedium)
                    Text(e.url, style = MaterialTheme.typography.bodySmall)
                    Text(formatTime(e.time), style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { onOpenUrl(e.url) }) { Text("فتح") }
                        OutlinedButton(onClick = {
                            BookmarkStore.remove(ctx, e.url)
                            entries = BookmarkStore.load(ctx)
                        }) { Text("حذف") }
                    }
                }
            }
        }
    }
}

/** شاشة التنزيلات: سجل التنزيلات المسجلة + فتح تطبيق التنزيلات. */
@androidx.compose.runtime.Composable
fun DownloadsScreen(
    ctx: Context,
    onBack: () -> Unit
) {
    val entries = remember { DownloadStore.load(ctx) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("التنزيلات", style = MaterialTheme.typography.headlineMedium)
            OutlinedButton(onClick = onBack) { Text("رجوع") }
        }
        Text(
            "الملفات التي نُزّلت عبر بروكسي التبويب تظهر هنا. " +
                "إن فشل تمرير الملف عبر التبويب، يعيد مدير تنزيلات " +
                "النظام جلبه عبر شبكة النظام (لا عبر بروكسي التبويب) " +
                "— وتُذكر طريقة كل تنزيل أدناه.",
            style = MaterialTheme.typography.bodySmall
        )
        OutlinedButton(onClick = {
            runCatching {
                ctx.startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS))
            }
        }) { Text("فتح تطبيق التنزيلات في النظام") }
        if (entries.isEmpty()) {
            Text("لا توجد تنزيلات مسجلة بعد.", style = MaterialTheme.typography.bodyMedium)
        }
        entries.forEach { e ->
            Card(Modifier.fillMaxWidth()) {
                Column(
                    Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(e.name, style = MaterialTheme.typography.titleMedium)
                    Text(e.url, style = MaterialTheme.typography.bodySmall)
                    Text(
                        "${formatBytes(e.sizeBytes)} • ${formatTime(e.time)} • " +
                            if (e.via == "streamed") "عبر بروكسي التبويب"
                            else "عبر مدير تنزيلات النظام",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
    }
}
