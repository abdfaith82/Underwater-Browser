package com.abd.underwater

import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.GeckoView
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.install(applicationContext)
        val ctx = this
        val tabId = intent.getIntExtra("tab_id", 1)
        val tab = TabStore.find(ctx, tabId)
        if (tab == null) {
            finish()
            return
        }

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
                MaterialTheme {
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
                }
            }

            override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) { canBack = canGoBack }
            override fun onCanGoForward(session: GeckoSession, canGoForward: Boolean) { canFwd = canGoForward }
        }
        s.open(runtime)
        s.loadUri(tab.url)

        setContent {
            MaterialTheme {
                var addressText by remember { mutableStateOf(tab.url) }
                var tabIp by remember { mutableStateOf("…") }
                var shared by remember { mutableStateOf(UnderwaterState.read(ctx)) }
                val goToUrl: (String) -> Unit = { raw ->
                    val target = normalizeUrl(raw)
                    addressText = target
                    s.loadUri(target)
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
                        Row(
                            Modifier.fillMaxWidth().padding(8.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(onClick = { finish() }) { Text("التبويبات") }
                            OutlinedButton(onClick = {
                                // إعادة تشغيل التبويب في عملية جديدة حتى
                                // تُطبَّق خيارات فايرفوكس (تُقرأ عند إنشاء
                                // المحرك فقط): نفتح المدير ثم نقتل هذه
                                // العملية — والمدير يعيد فتح التبويب.
                                startActivity(
                                    Intent(ctx, MainActivity::class.java)
                                        .putExtra("reopen_tab_id", tabId)
                                )
                                android.os.Process.killProcess(android.os.Process.myPid())
                            }) { Text("إعادة تشغيل") }
                            OutlinedTextField(
                                value = addressText,
                                onValueChange = { addressText = it },
                                modifier = Modifier.weight(1f),
                                singleLine = true
                            )
                            Button(onClick = { goToUrl(addressText) }) { Text("اذهب") }
                        }
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            OutlinedButton(
                                onClick = { s.goBack() },
                                enabled = canBack
                            ) { Text("رجوع") }
                            OutlinedButton(
                                onClick = { s.goForward() },
                                enabled = canFwd
                            ) { Text("تقدم") }
                            OutlinedButton(onClick = { s.reload() }) { Text("تحديث") }
                            OutlinedButton(onClick = {
                                tabIp = "…"
                                Thread {
                                    val ip = IpCheck.fetchForTab(tab) ?: "—"
                                    runOnUiThread { tabIp = ip }
                                }.start()
                            }) { Text("فحص IP") }
                        }
                        Text(
                            "التبويب ${tab.id} • ${proxyModeLabel(tab.proxyMode)} • IP: $tabIp • $uaLabel" +
                                if (tab.resistFingerprinting || tab.proxyMode == ProxyMode.PROFESSIONAL) " • مقاومة البصمة" else "",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                        )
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
                        AndroidView(
                            factory = { c -> GeckoView(c).also { it.setSession(s) } },
                            modifier = Modifier.fillMaxWidth().weight(1f)
                        )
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
                }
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

internal fun normalizeUrl(raw: String): String {
    val t = raw.trim()
    if (t.isEmpty()) return "https://duckduckgo.com"
    if (t.startsWith("http://") || t.startsWith("https://")) return t
    if (t.contains(".") && !t.contains(" ")) return "https://$t"
    return "https://duckduckgo.com/?q=" + t.replace(" ", "+")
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
