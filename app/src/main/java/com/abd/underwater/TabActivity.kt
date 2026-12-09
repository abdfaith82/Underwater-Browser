package com.abd.underwater

import android.app.DownloadManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.WebResponse
import java.io.File

class Tab1Activity : TabActivity()
class Tab2Activity : TabActivity()
class Tab3Activity : TabActivity()
class Tab4Activity : TabActivity()
class Tab5Activity : TabActivity()
class Tab6Activity : TabActivity()

/** حامل محرك التبويب في هذه العملية (v1.2 — إصلاح الانهيار عند
 * إعادة الفتح).
 *
 * السبب: GeckoRuntime.create() يرمي استثناءً إن كان محرك ما زال
 * نشطاً في العملية نفسها (محرك واحد لكل عملية أندرويد — javadoc
 * موزيلا + Bug 1615292)، وأندرويد يعيد استخدام عملية :tabN عند
 * إغلاق التبويب وإعادة فتحه، فكان الإنشاء الثاني غير المشروط ينهار.
 * الحل: إعادة استخدام المحرك الحي بدل إنشاء واحد جديد، وإغلاقه في
 * onDestroy باستدعاء النسخة على المحرك نفسه (لاحظ: في GeckoView
 * 141 دالة shutdown() عامة لكنها ليست static — تحققنا من ملف
 * classes في الـ AAR نفسه بعد فشل أول بناء على استدعاء ثابت.
 * الثمن الصادق: خيارات YAML المتغيرة (بروكسي/خيارات فايرفوكس)
 * لا تسري على محرك معاد استخدامه حتى زر «إعادة تشغيل» الذي يقتل
 * العملية — الانهيار أهم من التفضيلات القديمة. */
internal object TabRuntime {
    @Volatile
    var runtime: GeckoRuntime? = null
}

/** تبويب واحد في عملية أندرويد منفصلة (:tabN).
 * كل عملية تنشئ محرك GeckoView خاصاً بها، بملف إعداد YAML خاص
 * (بروكسي + بصمة خاصة بالتبويب)، وبملف تعريف (profile) مستقل
 * فتكون الكوكيز والتخزين وتسجيلات الدخول معزولة عن باقي التبويبات. */
open class TabActivity : ComponentActivity() {
    private var session: GeckoSession? = null
    // v1.7: لقطة التبويب الحية — مرجع GeckoView + رقم التبويب.
    private var geckoViewRef: GeckoView? = null
    private var currentTabId = 1

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.install(applicationContext)
        val ctx = this
        val tabId = intent.getIntExtra("tab_id", 1)
        currentTabId = tabId
        val tab = TabStore.find(ctx, tabId)
        if (tab == null) {
            finish()
            return
        }
        // v1.4: ثيم فايرفوكس (فاتح/داكن/نظام) — يُقرأ من إعدادات التطبيق.
        val appSettings = AppSettings.load(ctx)

        // 1) خيارات فايرفوكس العامة؛ الوضع الاحترافي يفرض كل حماية.
        // الحماية تجميعية: مفتاح التبويب نفسه (من حوار التعديل) يضيف
        // حماية لتبويبه حتى لو أطفأها المفتاح العام — فلا يموت أي
        // مفتاح قديم في الواجهة.
        val rawOpts = FirefoxOptions.load(applicationContext)
        val baseOpts = if (tab.proxyMode == ProxyMode.PROFESSIONAL) rawOpts.forcedProfessional() else rawOpts
        val opts = baseOpts.copy(
            resistFingerprinting = baseOpts.resistFingerprinting || tab.resistFingerprinting,
            trackingProtection = baseOpts.trackingProtection || tab.trackingProtection
        )

        // 2) ملف إعدادات GeckoView الخاص بهذه العملية (يُقرأ عند إنشاء المحرك فقط)
        val cfgFile = File(filesDir, "geckoview-config-tab$tabId.yaml")
        val profileDir = File(filesDir, "gecko-profile-tab$tabId").apply { mkdirs() }
        cfgFile.writeText(buildYaml(tab, profileDir, opts))
        Log.i("Underwater", "tab $tabId config=${cfgFile.absolutePath} profile=${profileDir.absolutePath}")

        // 3) محرك GeckoView خاص بهذه العملية وحدها — إعادة استخدام
        // (v1.2) لا إنشاء غير مشروط: إن بقي محرك حي من فتح سابق
        // في العملية نفسها (أندرويد يعيد استخدام :tabN) فإنشاء
        // ثانٍ يرمي استثناءً وينهار التطبيق. وإن فشل الإنشاء رغم
        // ذلك، شاشة خطأ عربية بدل الانهيار.
        val settings = GeckoRuntimeSettings.Builder()
            .configFilePath(cfgFile.absolutePath)
            .build()
        val runtimeResult = runCatching {
            TabRuntime.runtime ?: GeckoRuntime.create(applicationContext, settings)
                .also { TabRuntime.runtime = it }
        }
        val runtime = runtimeResult.getOrElse { err ->
            Log.e("Underwater", "GeckoRuntime create failed for tab $tabId", err)
            CrashLog.record(ctx, "engine-create-failed", err)
            setContent {
                val darkTheme = when (appSettings.theme) {
                    "dark" -> true
                    "light" -> false
                    else -> isSystemInDarkTheme()
                }
                FirefoxTheme(darkTheme = darkTheme, textScale = 1f) {
                    Column(
                        Modifier.fillMaxSize().padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("تعذّر تشغيل محرك التبويب", style = MaterialTheme.typography.headlineSmall)
                        Text(
                            "لم يبدأ محرك فايرفوكس لهذا التبويب (${err.message ?: "خطأ غير معروف"}). " +
                                "جرّب إعادة تشغيل التبويب — فإن تكرر، صوّر بطاقة «آخر خطأ» " +
                                "في الشاشة الرئيسية وأرسلها.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Button(onClick = {
                            startActivity(
                                Intent(ctx, MainActivity::class.java)
                                    .putExtra("reopen_tab_id", tabId)
                            )
                            android.os.Process.killProcess(android.os.Process.myPid())
                        }) { Text("إعادة تشغيل التبويب") }
                        OutlinedButton(onClick = {
                            startActivity(Intent(ctx, MainActivity::class.java))
                            finish()
                        }) { Text("العودة لمدير التبويبات") }
                    }
                }
            }
            return
        }

        // v1.7: ردّا نداء الإضافات على محرك هذا التبويب
        // (حوار أذونات التثبيت + تتبّع التفعيل/التعطيل)،
        // ومشغّل اختيار ملف ‎.xpi للتثبيت.
        runtime.webExtensionController.promptDelegate = ExtPromptDelegate
        // لا خاصية Kotlin هنا — setAddonManagerDelegate بلا
        // get متناظر، فيُستدعى المثبّت مباشرة (خاصية promptDelegate
        // تعمل لأن لها get+set معاً).
        runtime.webExtensionController.setAddonManagerDelegate(
            extAddonDelegate(ctx, tabId)
        )
        val xpiLauncher = registerForActivityResult(
            ActivityResultContracts.GetContent()
        ) { uri ->
            if (uri != null) {
                val rt = TabRuntime.runtime
                if (rt != null) ExtStore.installXpi(ctx, tabId, rt, uri)
                else ExtUiState.message.value = "المحرك غير جاهز بعد."
            }
        }

        // 4) جلسة ببصمة التبويب + خيارات فايرفوكس على مستوى الجلسة.
        // الوضع الاحترافي يفرض حماية التتبع دائماً حتى لو ألغاها المستخدم.
        val sessionSettingsBuilder = GeckoSessionSettings.Builder()
            .useTrackingProtection(opts.trackingProtection)
            .allowJavascript(opts.javaScript)
            .usePrivateMode(opts.privateMode)
            .suspendMediaWhenInactive(opts.suspendMedia)
            .userAgentMode(
                if (opts.desktopUa) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP
                else GeckoSessionSettings.USER_AGENT_MODE_MOBILE
            )
        val ua = uaForTab(tab)
        if (ua != null) sessionSettingsBuilder.userAgentOverride(ua)
        val s = GeckoSession(sessionSettingsBuilder.build())
        session = s
        var currentUrl by mutableStateOf(tab.url)
        var currentTitle by mutableStateOf(tab.title)
        var canBack by mutableStateOf(false)
        var canFwd by mutableStateOf(false)
        s.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onTitleChange(session: GeckoSession, title: String?) {
                if (!title.isNullOrBlank()) {
                    currentTitle = title
                    tab.title = title
                    TabStore.update(ctx, tab)
                }
            }

            /**
             * تنزيل حقيقي (v1.3) — تم التحقق من وجود
             * onExternalResponse في GeckoView 141 من ملف classes
             * في الـ AAR نفسه.
             *
             * إن كان المحتوى يطلب تطبيقاً خارجياً يُفتح بنية عرض.
             * وإلا يُبثّ جسم الاستجابة (عبر بروكسي التبويب نفسه —
             * Tor أو SOCKS5 أو VPN) إلى مجلد التنزيلات عبر
             * MediaStore، ويُسجَّل في سجل التنزيلات. وإن لم يأتِ
             * جسم قابل للبث، يعيد مدير تنزيلات النظام جلب الرابط
             * عبر شبكة النظام (لا عبر بروكسي التبويب) — وتُذكر
             * الطريقة في السجل بصراحة.
             */
            override fun onExternalResponse(session: GeckoSession, response: WebResponse) {
                val uri = response.uri ?: return
                // v1.8: اعتراض تنزيلات ‎.xpi في التبويب — زر
                // «Add to Firefox» في متجر AMO قد يصل هنا
                // كتنزيل عادي بدل حوار التثبيت (PromptDelegate)،
                // فيُوجَّه الملف إلى installLocalXpi بدل مجلد
                // التنزيلات. وإن لم يأتِ جسم قابل للبث يُترك
                // للمسار العام أدناه (مدير التنزيلات).
                if (uri.endsWith(".xpi", ignoreCase = true) && response.body != null) {
                    val xpiBody = response.body!!
                    Thread {
                        runCatching {
                            val name = downloadFileName(uri)
                                .takeIf { it.endsWith(".xpi", ignoreCase = true) }
                                ?: "addon.xpi"
                            val dir = File(ctx.filesDir, "extensions").apply { mkdirs() }
                            val target = File(
                                dir,
                                name.replace(Regex("[^A-Za-z0-9_\\-.]"), "_").take(80)
                            )
                            xpiBody.use { input ->
                                target.outputStream().use { out -> input.copyTo(out) }
                            }
                            val rt = TabRuntime.runtime
                            ctx.runOnUiThread {
                                if (rt != null) ExtStore.installLocalXpi(ctx, tabId, rt, target)
                                else ExtUiState.message.value = "المحرك غير جاهز بعد."
                            }
                        }.onFailure {
                            runCatching { xpiBody.close() }
                            ctx.runOnUiThread {
                                ExtUiState.message.value = "تعذّر تنزيل الإضافة: ${it.message}"
                            }
                        }
                    }.start()
                    return
                }
                if (response.requestExternalApp) {
                    runCatching {
                        ctx.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse(uri))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                    return
                }
                val body = response.body
                if (body == null) {
                    runCatching {
                        val name = downloadFileName(uri)
                        val dm = ctx.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                        val req = DownloadManager.Request(Uri.parse(uri))
                            .setTitle(name)
                            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                            .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
                        dm.enqueue(req)
                        DownloadStore.record(
                            ctx,
                            DownloadRecord(name, uri, "", -1, System.currentTimeMillis(), "download-manager")
                        )
                    }
                    return
                }
                Thread {
                    runCatching {
                        val name = downloadFileName(uri)
                        val values = ContentValues().apply {
                            put(MediaStore.Downloads.DISPLAY_NAME, name)
                            put(MediaStore.Downloads.MIME_TYPE, mimeTypeForName(name))
                            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                        }
                        val resolver = ctx.contentResolver
                        val outUri = resolver.insert(
                            MediaStore.Downloads.EXTERNAL_CONTENT_URI, values
                        )
                        var size = -1L
                        if (outUri != null) {
                            resolver.openOutputStream(outUri)?.use { out ->
                                body.copyTo(out)
                            }
                            runCatching {
                                resolver.openFileDescriptor(outUri, "r")?.use { pfd ->
                                    size = pfd.statSize
                                }
                            }
                        }
                        runCatching { body.close() }
                        DownloadStore.record(
                            ctx,
                            DownloadRecord(
                                name, uri, outUri?.toString() ?: "",
                                size, System.currentTimeMillis(), "streamed"
                            )
                        )
                    }.onFailure {
                        runCatching { body.close() }
                        Log.e("Underwater", "download failed for $uri", it)
                    }
                }.start()
            }
        }
        s.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onLocationChange(
                session: GeckoSession,
                url: String?,
                perms: List<GeckoSession.PermissionDelegate.ContentPermission>,
                hasUserGesture: Boolean
            ) {
                if (url != null) {
                    currentUrl = url
                    tab.url = url
                    TabStore.update(ctx, tab)
                    // v1.3: سجل التصفح (يتجاهل التكرار المتتالي
                    // لنفس الرابط داخل السجل نفسه).
                    HistoryStore.record(ctx, currentTitle, url)
                }
            }

            override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) { canBack = canGoBack }
            override fun onCanGoForward(session: GeckoSession, canGoForward: Boolean) { canFwd = canGoForward }
        }
        s.open(runtime)
        s.loadUri(tab.url)

        setContent {
            val darkTheme = when (appSettings.theme) {
                "dark" -> true
                "light" -> false
                else -> isSystemInDarkTheme()
            }
            FirefoxTheme(darkTheme = darkTheme, textScale = 1f) {
                var addressText by remember { mutableStateOf(tab.url) }
                var tabIp by remember { mutableStateOf("…") }
                var shared by remember { mutableStateOf(UnderwaterState.read(ctx)) }
                // v1.3: قائمة ⋮ بأسلوب فايرفوكس + بحث في الصفحة +
                // مفتاح موقع سطح المكتب.
                var showMenu by remember { mutableStateOf(false) }
                var findActive by remember { mutableStateOf(false) }
                var findQuery by remember { mutableStateOf("") }
                var findStatus by remember { mutableStateOf("") }
                var desktopMode by remember { mutableStateOf(tab.uaProfile == "desktop") }
                var bookmarkNotice by remember { mutableStateOf("") }
                var extCount by remember { mutableStateOf(-1) }
                // v1.7: حوار تأكيد تثبيت إضافة (PromptDelegate).
                val installPrompt by ExtUiState.installPrompt.collectAsState()
                // v1.8: شاشة سوق الإضافات — تُفتح من المدير
                // (open_store) أو من صف الإضافات في قائمة ⋮.
                var showStore by remember {
                    mutableStateOf(intent.getBooleanExtra("open_store", false))
                }
                // v1.4: فتح/طي صفّي "الإضافات" و"المزيد" في القائمة.
                var extExpanded by remember { mutableStateOf(false) }
                var moreExpanded by remember { mutableStateOf(false) }
                val goToUrl: (String) -> Unit = { raw ->
                    val target = normalizeUrl(raw, AppSettings.load(ctx).searchEngine)
                    addressText = target
                    s.loadUri(target)
                }
                // v1.4: إعادة التشغيل وفحص IP كدالتين — تُستخدمان من
                // شريط الحالة ومن قائمة ⋮ (لا نسختين من المنطق).
                val restartTab: () -> Unit = {
                    startActivity(
                        Intent(ctx, MainActivity::class.java)
                            .putExtra("reopen_tab_id", tabId)
                    )
                    android.os.Process.killProcess(android.os.Process.myPid())
                }
                val checkIpNow: () -> Unit = {
                    tabIp = "…"
                    Thread {
                        val ip = IpCheck.fetchForTab(tab) ?: "—"
                        ctx.runOnUiThread { tabIp = ip }
                    }.start()
                }
                // عدد الإضافات المثبتة من وحدة تحكم الإضافات
                // الحقيقية (WebExtensionController.list — تم
                // التحقق من وجودها في AAR 141). لا إضافات مدمجة
                // في Underwater، فالعدد المتوقع 0 — والصف يقول
                // ذلك بصراحة بدل ادّعاء متجر.
                LaunchedEffect(showMenu, extExpanded) {
                    if (showMenu && extCount < 0) {
                        runCatching {
                            runtime.webExtensionController.list().accept { v ->
                                extCount = (v as? List<*>)?.size ?: 0
                            }
                        }.onFailure { extCount = 0 }
                    }
                }
                // البحث في الصفحة — API حقيقي في GeckoView 141:
                // SessionFinder.find(query, flags) مع ثوابت
                // FINDER_FIND_FORWARD/BACKWARDS (تم التحقق من
                // قيمها في الـ AAR: FORWARD=0 و BACKWARDS=1).
                // كل استدعاء بنفس الاستعلام ينتقل للنتيجة التالية.
                val runFind: (Int) -> Unit = { flags ->
                    if (findQuery.isBlank()) {
                        findStatus = "اكتب كلمة للبحث عنها."
                    } else {
                        s.finder.setDisplayFlags(GeckoSession.FINDER_DISPLAY_HIGHLIGHT_ALL)
                        runCatching {
                            // accept(Consumer) لا getOrAccept: onValue
                            // في OnValueListener تعيد GeckoResult (تسلسل)،
                            // أما Consumer فيقبل Unit — لذلك accept
                            // لا then (كان then يفشل في استدلال النوع).
                            s.finder.find(findQuery, flags).accept({ res ->
                                if (res == null || !res.found) {
                                    findStatus = "لا نتائج لـ «$findQuery»"
                                } else {
                                    findStatus = "النتيجة ${res.current + 1} من ${res.total}"
                                }
                            }, { _ ->
                                findStatus = "تعذّر البحث في الصفحة."
                            })
                        }.onFailure { findStatus = "تعذّر البحث في الصفحة." }
                    }
                }
                // موقع سطح المكتب — تبديل حي لإعدادات الجلسة
                // (userAgentMode + userAgentOverride ثم إعادة
                // تحميل)، ويُحفظ في سجل التبويب.
                val applyDesktop: (Boolean) -> Unit = { on ->
                    desktopMode = on
                    if (on) {
                        s.settings.userAgentMode = GeckoSessionSettings.USER_AGENT_MODE_DESKTOP
                        s.settings.userAgentOverride =
                            "Mozilla/5.0 (X11; Linux x86_64; rv:141.0) Gecko/20100101 Firefox/141.0"
                        tab.uaProfile = "desktop"
                    } else {
                        s.settings.userAgentMode = GeckoSessionSettings.USER_AGENT_MODE_MOBILE
                        s.settings.userAgentOverride = null
                        tab.uaProfile = "android"
                    }
                    TabStore.update(ctx, tab)
                    s.reload()
                }
                // IP الخروج الفعلي لهذا التبويب عبر مسار شبكته نفسه
                LaunchedEffect(tab.id) {
                    tabIp = withContext(Dispatchers.IO) { IpCheck.fetchForTab(tab) ?: "—" }
                }
                // حالة Kill Switch و Tor تُقرأ دورياً من الملف المشترك
                LaunchedEffect(tab.id) {
                    while (true) {
                        delay(3000)
                        shared = UnderwaterState.read(ctx)
                    }
                }
                val killActive = shared.killSwitch && shared.vpnDropped
                // الوضع الاحترافي + Kill Switch: إن كان النفق متوقفاً
                // (لا متصلاً ولا قيد الاتصال) يُحجب التصفح بدل المرور
                // عبر Tor وحده. حالة «جارٍ الاتصال» مهلة سماح حتى
                // يستقر النفق — فإن انتهى بلا اتصال ظهر الحجب.
                val proBlocked = tab.proxyMode == ProxyMode.PROFESSIONAL && shared.killSwitch &&
                    (shared.vpnStatus == "disconnected" || shared.vpnStatus == "error")
                val blocked = killActive || proBlocked
                val torMissing = (tab.proxyMode == ProxyMode.TOR || tab.proxyMode == ProxyMode.PROFESSIONAL) &&
                    !shared.torRunning
                val vpnBadge = if (tab.proxyMode == ProxyMode.PROFESSIONAL) {
                    if (shared.vpnStatus == "connected") "VPN متصل عبر ${shared.vpnServer} — التبويب عبر Tor فوق VPN"
                    else "VPN غير متصل — التبويب يعمل عبر Tor فقط"
                } else ""
                val uaLabel = when (tab.uaProfile) {
                    "desktop" -> "فايرفوكس سطح مكتب"
                    "variant" -> "أندرويد متنوع"
                    else -> "فايرفوكس أندرويد"
                }
                Box(Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxSize()) {
                        // v1.4: شريط علوي واحد بأسلوب فايرفوكس — درع +
                        // حبة عنوان (زر Go في لوحة المفاتيح) + نجمة
                        // الحفظ + زر + لتبويب جديد + عدّاد التبويبات +
                        // قائمة ⋮. أزرار الرجوع/التقدم/التحديث انتقلت
                        // إلى قائمة ⋮. زر "التبويبات" السابق أُزيل من
                        // الشريط — الرجوع للمدير بزر رجوع النظام.
                        // v1.9: شريط علوي بأيقونات متجهة — درع + حبة
                        // عنوان (قفل + نص) بزوايا 16dp + نجمة حفظ +
                        // زر + + شارة عدّاد تبويبات مربعة مستديرة +
                        // قائمة ⋮. الشريط فوق المحتوى دائماً: شاشة
                        // المتجر الآن تحته لا فوقه (إصلاح تداخل v1.8).
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Filled.Shield,
                                contentDescription = "الحماية",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(24.dp)
                            )
                            OutlinedTextField(
                                value = addressText,
                                onValueChange = { addressText = it },
                                modifier = Modifier.weight(1f),
                                singleLine = true,
                                shape = RoundedCornerShape(16.dp),
                                leadingIcon = {
                                    Icon(
                                        Icons.Filled.Lock,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                                keyboardActions = KeyboardActions(onGo = { goToUrl(addressText) })
                            )
                            IconButton(onClick = {
                                val added = BookmarkStore.add(ctx, currentTitle, currentUrl)
                                bookmarkNotice = if (added) "تم حفظ الصفحة في الإشارات."
                                else "الصفحة محفوظة مسبقاً في الإشارات."
                            }) {
                                Icon(Icons.Filled.StarBorder, contentDescription = "حفظ في الإشارات")
                            }
                            IconButton(onClick = {
                                startActivity(
                                    Intent(ctx, MainActivity::class.java)
                                        .putExtra("create_tab", true)
                                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
                                )
                                finish()
                            }) {
                                Icon(Icons.Filled.Add, contentDescription = "تبويب جديد")
                            }
                            FirefoxTabCountBadge("${TabStore.load(ctx).size}/$MAX_TABS")
                            IconButton(onClick = { showMenu = true }) {
                                Icon(Icons.Filled.MoreVert, contentDescription = "القائمة")
                            }
                        }
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "التبويب ${tab.id} • ${proxyModeLabel(tab.proxyMode)} • IP: $tabIp • $uaLabel" +
                                    if (tab.resistFingerprinting || tab.proxyMode == ProxyMode.PROFESSIONAL) " • مقاومة البصمة" else "",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = { restartTab() }) { Text("إعادة تشغيل") }
                            TextButton(onClick = { checkIpNow() }) { Text("فحص IP") }
                        }
                        if (vpnBadge.isNotEmpty()) {
                            Text(
                                vpnBadge,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (shared.vpnStatus == "connected") Color(0xFF2E7D32) else Color(0xFFB26A00),
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)
                            )
                        }
                        if (torMissing) {
                            Text(
                                "Tor غير مشغّل — شغّله من الشاشة الرئيسية حتى يعمل هذا التبويب.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFB26A00),
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                            )
                        }
                        if (bookmarkNotice.isNotEmpty()) {
                            Text(
                                bookmarkNotice,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)
                            )
                        }
                        if (findActive) {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = findQuery,
                                    onValueChange = { findQuery = it },
                                    modifier = Modifier.weight(1f),
                                    singleLine = true,
                                    label = { Text("البحث في الصفحة") }
                                )
                                Button(onClick = { runFind(GeckoSession.FINDER_FIND_FORWARD) }) { Text("بحث") }
                                OutlinedButton(onClick = { runFind(GeckoSession.FINDER_FIND_BACKWARDS) }) { Text("السابق") }
                                IconButton(onClick = {
                                    runCatching { s.finder.clear() }
                                    findActive = false
                                    findQuery = ""
                                }) {
                                    Icon(Icons.Filled.Close, contentDescription = "إغلاق البحث")
                                }
                            }
                            if (findStatus.isNotEmpty()) {
                                Text(
                                    findStatus,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)
                                )
                            }
                        }
                        // v1.9 (إصلاح تداخل المتجر): شاشة المتجر هنا —
                        // تحت الشريط وصفوف الحالة، مكان عرض الويب
                        // (weight 1f)، لا طبقة ملء شاشة فوقهما.
                        if (showStore) {
                            AddonStoreScreen(
                                ctx = ctx,
                                tabId = tabId,
                                runtime = runtime,
                                onBack = { showStore = false },
                                onOpenAmo = { url ->
                                    showStore = false
                                    goToUrl(url)
                                },
                                modifier = Modifier.weight(1f)
                            )
                        } else {
                            AndroidView(
                                factory = { c ->
                                    GeckoView(c).also {
                                        it.setSession(s)
                                        geckoViewRef = it
                                    }
                                },
                                modifier = Modifier.fillMaxWidth().weight(1f)
                            )
                        }
                    }
                    if (blocked) {
                        Box(
                            Modifier.fillMaxSize().background(Color(0xFF1B1B1B)),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                Modifier.padding(24.dp).verticalScroll(rememberScrollState()),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text(
                                    "VPN انقطع — التصفح متوقف",
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = Color.White
                                )
                                Text(
                                    "مفتاح Kill Switch مفعّل وانقطع نفق VPN بشكل غير متعمّد. " +
                                        "لن يتصفح هذا التبويب عبر اتصال مباشر.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Color.White
                                )
                                Button(onClick = {
                                    startActivity(
                                        Intent(ctx, MainActivity::class.java)
                                            .putExtra("reconnect_vpn", true)
                                            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
                                    )
                                    finish()
                                }) { Text("إعادة الاتصال") }
                                OutlinedButton(onClick = { finish() }) { Text("العودة لمدير التبويبات") }
                            }
                        }
                    }
                    // v1.3: قائمة ⋮ السفلية بأسلوب فايرفوكس.
                    if (showMenu) {
                        val vpnLine = when (shared.vpnStatus) {
                            "connected" -> "متصل عبر ${shared.vpnServer} • IP: ${shared.vpnIp.ifEmpty { "—" }}"
                            "connecting" -> "جارٍ الاتصال…"
                            else -> "غير متصل"
                        }
                        // v1.4: تبديل VPN من صف واحد — يُستخدم من صف
                        // VPN ومن حبة التبديل معاً (لا نسختين).
                        val toggleVpn: () -> Unit = {
                            showMenu = false
                            startActivity(
                                Intent(ctx, MainActivity::class.java)
                                    .putExtra("toggle_vpn", true)
                                    .putExtra("reopen_tab_id", tabId)
                                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
                            )
                            finish()
                        }
                        val openManagerScreen: (String?) -> Unit = { screen ->
                            val intent = Intent(ctx, MainActivity::class.java)
                                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
                            if (screen != null) intent.putExtra("open_screen", screen)
                            startActivity(intent)
                        }
                        Box(
                            Modifier.fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.45f))
                                .clickable { showMenu = false }
                        ) {
                            Card(
                                Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                                shape = RoundedCornerShape(
                                    topStart = 24.dp,
                                    topEnd = 24.dp,
                                    bottomStart = 0.dp,
                                    bottomEnd = 0.dp
                                ),
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surface
                                )
                            ) {
                                Column(
                                    Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                        .verticalScroll(rememberScrollState()),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    // v1.4: مقبض سحب أعلى الورقة بأسلوب فايرفوكس.
                                    Box(
                                        Modifier.align(Alignment.CenterHorizontally)
                                            .size(width = 40.dp, height = 4.dp)
                                            .background(
                                                MaterialTheme.colorScheme.outline,
                                                RoundedCornerShape(50)
                                            )
                                    )
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceEvenly
                                    ) {
                                        FirefoxMenuAction(Icons.Filled.ArrowBack, "رجوع", canBack) { s.goBack(); showMenu = false }
                                        FirefoxMenuAction(Icons.Filled.ArrowForward, "تقدم", canFwd) { s.goForward(); showMenu = false }
                                        FirefoxMenuAction(Icons.Filled.Share, "مشاركة", true) {
                                            val send = Intent(Intent.ACTION_SEND).apply {
                                                type = "text/plain"
                                                putExtra(Intent.EXTRA_TEXT, currentUrl)
                                            }
                                            startActivity(Intent.createChooser(send, "مشاركة الرابط"))
                                            showMenu = false
                                        }
                                        FirefoxMenuAction(Icons.Filled.Refresh, "تحديث", true) { s.reload(); showMenu = false }
                                    }
                                    // v1.4: صف VPN بأسلوب فايرفوكس — كرة أرضية +
                                    // حبة Off/متصل + سهم؛ النقرة كلها تبدّل النفق.
                                    FirefoxMenuRow(
                                        icon = Icons.Filled.VpnKey,
                                        title = "VPN",
                                        subtitle = "$vpnLine — يبدّل نفق المتصفح كله، " +
                                            "ويُنفَّذ من المدير ثم يُعاد فتح التبويب.",
                                        onClick = { toggleVpn() },
                                        trailing = {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                FirefoxTogglePill(shared.vpnStatus == "connected") { toggleVpn() }
                                                Icon(Icons.Filled.ChevronRight, contentDescription = null)
                                            }
                                        }
                                    )
                                    FirefoxMenuRow(
                                        icon = Icons.Filled.Star,
                                        title = "حفظ الصفحة في الإشارات",
                                        subtitle = null,
                                        onClick = {
                                            val added = BookmarkStore.add(ctx, currentTitle, currentUrl)
                                            bookmarkNotice = if (added) "تم حفظ الصفحة في الإشارات."
                                            else "الصفحة محفوظة مسبقاً في الإشارات."
                                            showMenu = false
                                        },
                                        trailing = { Icon(Icons.Filled.ChevronRight, contentDescription = null) }
                                    )
                                    FirefoxMenuRow(
                                        icon = Icons.Filled.Search,
                                        title = "البحث في الصفحة",
                                        subtitle = null,
                                        onClick = { findActive = true; showMenu = false },
                                        trailing = { Icon(Icons.Filled.ChevronRight, contentDescription = null) }
                                    )
                                    FirefoxMenuRow(
                                        icon = Icons.Filled.DesktopWindows,
                                        title = "موقع سطح المكتب",
                                        subtitle = if (desktopMode) "يعرض نسخة سطح المكتب"
                                        else "يعرض نسخة الهاتف",
                                        onClick = { applyDesktop(!desktopMode) },
                                        trailing = {
                                            FirefoxTogglePill(desktopMode) { applyDesktop(!desktopMode) }
                                        }
                                    )
                                    FirefoxMenuRow(
                                        icon = Icons.Filled.Extension,
                                        title = "الإضافات",
                                        subtitle = "جرّب إضافة موصى بها — المثبتة: " +
                                            if (extCount < 0) "…" else extCount.toString(),
                                        onClick = { extExpanded = !extExpanded },
                                        trailing = { Icon(if (extExpanded) Icons.Filled.ExpandLess else Icons.Filled.ChevronRight, contentDescription = null) }
                                    )
                                    if (extExpanded) {
                                        ExtensionsMenuSection(
                                            ctx = ctx,
                                            tabId = tabId,
                                            runtime = runtime,
                                            onPickXpi = { xpiLauncher.launch("*/*") },
                                            onOpenStore = { showMenu = false; showStore = true }
                                        )
                                    }
                                    Row(
                                        Modifier.fillMaxWidth()
                                            .background(
                                                MaterialTheme.colorScheme.surfaceVariant,
                                                RoundedCornerShape(16.dp)
                                            ).padding(vertical = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceEvenly
                                    ) {
                                        FirefoxMenuAction(Icons.Filled.History, "السجل", true) { openManagerScreen("history") }
                                        FirefoxMenuAction(Icons.Filled.Star, "الإشارات", true) { openManagerScreen("bookmarks") }
                                        FirefoxMenuAction(Icons.Filled.Download, "التنزيلات", true) { openManagerScreen("downloads") }
                                        FirefoxMenuAction(Icons.Filled.Key, "كلمات المرور", true) {
                                            runCatching {
                                                startActivity(Intent(AUTOFILL_SETTINGS_ACTION))
                                            }
                                            showMenu = false
                                        }
                                    }
                                    // v1.4: صف "المزيد" — يفتح الملاحظات الصادقة
                                    // (كلمات المرور من النظام، لا تخزين داخل التطبيق).
                                    FirefoxMenuRow(
                                        icon = Icons.Filled.MoreHoriz,
                                        title = "المزيد",
                                        subtitle = null,
                                        onClick = { moreExpanded = !moreExpanded },
                                        trailing = { Icon(if (moreExpanded) Icons.Filled.ExpandLess else Icons.Filled.ChevronRight, contentDescription = null) }
                                    )
                                    if (moreExpanded) {
                                        Text(
                                            "كلمات المرور تُدار من الملء التلقائي للنظام — " +
                                                "Underwater لا يخزّن كلمة مرور أبداً.",
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                    FirefoxMenuRow(
                                        icon = Icons.Filled.Settings,
                                        title = "الإعدادات",
                                        subtitle = null,
                                        onClick = {
                                            showMenu = false
                                            openManagerScreen("settings")
                                        },
                                        trailing = { Icon(Icons.Filled.ChevronRight, contentDescription = null) }
                                    )
                                }
                            }
                        }
                    }
                    // v1.9: شاشة المتجر لم تعد طبقة ملء شاشة هنا —
                    // تُرسم داخل عمود التبويب تحت الشريط (أعلاه).
                    // v1.7: حوار تأكيد تثبيت إضافة — يُكمل نتيجة
                    // Gecko عند إجابة المستخدم (سماح/رفض)؛ إغلاق
                    // الحوار نفسه رفض أيضاً حتى لا يعلق التثبيت.
                    if (installPrompt != null) {
                        val prompt = installPrompt!!
                        AlertDialog(
                            onDismissRequest = {
                                prompt.result.complete(
                                    WebExtension.PermissionPromptResponse(false, false)
                                )
                                ExtUiState.installPrompt.value = null
                            },
                            title = { Text("تثبيت إضافة؟") },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("«${prompt.name}» تطلب الأذونات التالية:")
                                    prompt.permissions.forEach {
                                        Text("• $it", style = MaterialTheme.typography.bodySmall)
                                    }
                                    prompt.origins.forEach {
                                        Text("• $it", style = MaterialTheme.typography.bodySmall)
                                    }
                                    if (prompt.permissions.isEmpty() && prompt.origins.isEmpty()) {
                                        Text(
                                            "لا أذونات خاصة.",
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                    Text(
                                        "ثبّت فقط إضافات تثق بمصدرها — الإضافة " +
                                            "تستطيع قراءة صفحاتك وتعديلها.",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            },
                            confirmButton = {
                                Button(onClick = {
                                    prompt.result.complete(
                                        WebExtension.PermissionPromptResponse(true, true)
                                    )
                                    ExtUiState.installPrompt.value = null
                                }) { Text("تثبيت") }
                            },
                            dismissButton = {
                                OutlinedButton(onClick = {
                                    prompt.result.complete(
                                        WebExtension.PermissionPromptResponse(false, false)
                                    )
                                    ExtUiState.installPrompt.value = null
                                }) { Text("إلغاء") }
                            }
                        )
                    }
                }
            }
        }
    }

    // v1.7: لقطة حية مصغّرة عند مغادرة التبويب — تُحفظ في
    // filesDir/thumbs ليقرأها مدير التبويبات (عملية أخرى)
    // ويعرضها على بطاقة التبويب. أفضل جهد: أي فشل يُتجاهل
    // بصمت وتبقى البطاقة نصية كما قبل.
    override fun onPause() {
        super.onPause()
        val gv = geckoViewRef
        if (gv != null) {
            runCatching {
                gv.capturePixels().accept(
                    { bmp ->
                        if (bmp != null) {
                            Thread {
                                runCatching {
                                    TabThumbs.saveThumb(applicationContext, currentTabId, bmp)
                                }
                            }.start()
                        }
                    },
                    { _ -> }
                )
            }
        }
    }

    override fun onDestroy() {
        runCatching { session?.close() }
        session = null
        // v1.2: إغلاق المحرك عند تدمير التبويب — كان onDestroy
        // يغلق الجلسة فقط فيبقى المحرك نشطاً في العملية، فيرمي
        // الإنشاء الثاني عند إعادة الفتح وينهار التطبيق. يُمسح
        // الحامل حتى لو رمى shutdown نفسه حتى لا يُعاد استخدام
        // محرك ميت. (لا يرمي أبداً للخارج: كله داخل runCatching.)
        if (TabRuntime.runtime != null) {
            runCatching { TabRuntime.runtime?.shutdown() }
            TabRuntime.runtime = null
        }
        super.onDestroy()
    }
}

internal fun normalizeUrl(raw: String, engine: String = "duckduckgo"): String {
    val t = raw.trim()
    if (t.isEmpty()) return "https://duckduckgo.com"
    if (t.startsWith("http://") || t.startsWith("https://")) return t
    if (t.contains(".") && !t.contains(" ")) return "https://$t"
    return searchUrl(t, engine)
}

internal fun buildYaml(tab: TabRecord, profileDir: File, opts: FirefoxOptions): String {
    // تُبنى سطراً بسطر بمسافات صريحة — الاستيفاء داخل """...""" مع
    // trimIndent يكسر مسافات YAML عند إدخال قيمة متعددة الأسطر.
    val lines = mutableListOf(
        "args:",
        "  - --profile",
        "  - \"${profileDir.absolutePath}\"",
        "prefs:"
    )
    when (tab.proxyMode) {
        ProxyMode.TOR, ProxyMode.PROFESSIONAL -> {
            // الاحترافي: البروكسي هو Tor أيضاً — VPN طبقة تحته على
            // مستوى نظام التشغيل (Tor-over-VPN)، لا إعداد بروكسي ثانٍ.
            lines += "  network.proxy.type: 1"
            lines += "  network.proxy.socks: \"127.0.0.1\""
            lines += "  network.proxy.socks_port: ${tabTorPort(tab.id)}"
            lines += "  network.proxy.socks_version: 5"
            lines += "  network.proxy.socks_remote_dns: true"
        }
        ProxyMode.SOCKS5 -> {
            lines += "  network.proxy.type: 1"
            lines += "  network.proxy.socks: \"${tab.socksHost}\""
            lines += "  network.proxy.socks_port: ${tab.socksPort}"
            lines += "  network.proxy.socks_version: 5"
            lines += "  network.proxy.socks_remote_dns: true"
        }
        else -> lines += "  network.proxy.type: 0"
    }
    val langs = when (tab.language) {
        "ar" -> "ar, en-US, en"
        "en" -> "en-US, en"
        else -> tab.language
    }
    lines += "  network.proxy.no_proxies_on: \"localhost, 127.0.0.1\""
    // خيارات فايرفوكس العامة على مستوى المحرك (الوضع الاحترافي
    // يفرض الحماية كاملة عبر forcedProfessional قبل الوصول هنا).
    // لا نكتب privacy.resistFingerprinting منفصلاً — سطرها ضمن
    // القائمة أدناه حتى لا يتكرر التفضيل نفسه مرتين.
    lines += opts.toYamlLines()
    lines += "  intl.accept_languages: \"$langs\""
    return lines.joinToString("\n")
}

/** قسم الإضافات داخل قائمة ⋮ في التبويب (v1.7): سرد المثبتة
 * في هذا التبويب فقط، تفعيل/تعطيل، إلغاء تثبيت، وتثبيت من
 * ملف ‎.xpi. لا متجر AMO — التثبيت من ملف موقَّع فقط. */
@androidx.compose.runtime.Composable
fun ExtensionsMenuSection(
    ctx: Context,
    tabId: Int,
    runtime: GeckoRuntime,
    onPickXpi: () -> Unit,
    onOpenStore: () -> Unit
) {
    val extList by ExtUiState.extensions.collectAsState()
    val extLoading by ExtUiState.loading.collectAsState()
    val extMessage by ExtUiState.message.collectAsState()
    LaunchedEffect(Unit) { ExtStore.refreshList(ctx, tabId, runtime) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            "الإضافات مثبّتة في هذا التبويب فقط — كل تبويب ملف " +
                "تعريف مستقل، فإضافة هنا لا تظهر في تبويب آخر.",
            style = MaterialTheme.typography.bodySmall
        )
        OutlinedButton(
            onClick = onOpenStore,
            modifier = Modifier.fillMaxWidth()
        ) { Text("سوق الإضافات (متجر فايرفوكس)") }
        if (extLoading) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CircularProgressIndicator()
                Text("جارٍ…", style = MaterialTheme.typography.bodySmall)
            }
        }
        if (extMessage.isNotEmpty()) {
            Text(extMessage, style = MaterialTheme.typography.bodyMedium)
        }
        if (extList.isEmpty() && !extLoading) {
            Text(
                "لا توجد إضافات مثبّتة في هذا التبويب بعد.",
                style = MaterialTheme.typography.bodyMedium
            )
        }
        extList.forEach { ext ->
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(ext.name, style = MaterialTheme.typography.titleSmall)
                    Text(
                        (if (ext.version.isNotBlank()) "${ext.version} • " else "") +
                            if (ext.enabled) "مفعّلة" else "معطّلة",
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (ext.description.isNotBlank()) {
                        Text(ext.description, style = MaterialTheme.typography.bodySmall)
                    }
                }
                OutlinedButton(onClick = {
                    ExtStore.setEnabled(ctx, tabId, runtime, ext, !ext.enabled)
                }) { Text(if (ext.enabled) "تعطيل" else "تفعيل") }
                OutlinedButton(onClick = {
                    ExtStore.uninstall(ctx, tabId, runtime, ext)
                }) { Text("إلغاء") }
            }
        }
        OutlinedButton(
            onClick = onPickXpi,
            modifier = Modifier.fillMaxWidth()
        ) { Text("تثبيت إضافة من ملف ‎.xpi") }
        Text(
            "التثبيت من متجر فايرفوكس (AMO) أو من ملف ‎.xpi " +
                "موقَّع من Mozilla فقط — إضافات كروم وإيدج (.crx) " +
                "لا تعمل على محرك Gecko ولا يوجد محوّل يعمل.",
            style = MaterialTheme.typography.bodySmall
        )
    }
}
