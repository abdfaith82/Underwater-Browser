package com.abd.underwater

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Checkbox
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tab
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.tim.basevpn.state.ConnectionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** الشاشة الرئيسية: مدير التبويبات المعزولة + بطاقة VPN الكامل +
 * بطاقة Tor + ملاحظة الحدود الصادقة. هذه العملية لا تنشئ أي
 * محرك GeckoView — كل تبويب يعمل في عملية أندرويد منفصلة. */
class MainActivity : ComponentActivity() {
    private val tabsRefresh = MutableStateFlow(0)

    /** هل انطلق هذا النشاط من مشغّل التطبيق (لا من تبويب داخلي)؟
     * يُستخدم لخيار «إغلاق التبويبات عند الخروج»: لا يُمسح شيء
     * عند إعادة إنشاء المدير داخلياً (CLEAR_TOP من تبويب). */
    private var launchedFromLauncher = false

    override fun onResume() {
        super.onResume()
        tabsRefresh.value++
    }

    override fun onDestroy() {
        // v1.3: إغلاق التبويبات عند الخروج — فقط عند خروج حقيقي
        // (رجوع المستخدم من المدير بعد تشغيل من المشغّل)، لا عند
        // إعادة إنشاء داخلية.
        if (isFinishing && launchedFromLauncher) {
            val s = AppSettings.load(this)
            if (s.closeTabsOnExit) TabStore.clearAll(this)
        }
        super.onDestroy()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.install(applicationContext)
        launchedFromLauncher = intent.action == Intent.ACTION_MAIN
        val ctx = this
        val reconnectRequested = intent.getBooleanExtra("reconnect_vpn", false)
        val toggleVpnRequested = intent.getBooleanExtra("toggle_vpn", false)
        val reopenTabId = intent.getIntExtra("reopen_tab_id", 0)
        val vpnLauncher = registerForActivityResult(
            ActivityResultContracts.StartActivityForResult()
        ) { result ->
            if (result.resultCode == RESULT_OK) {
                VpnController.retryPending(ctx)
                // v1.5: متابعة الاتصالات المعلّقة للمحركات الأخرى
                // (WireGuard / tun2socks) بعد منح إذن VPN.
                WireGuardEngine.connectPending(ctx)
                VpnEngineController.retryPendingTun2Socks(ctx)
                MysteriumEngine.retryPendingMysterium(ctx)
            }
        }
        // v1.5: استيراد ملف إعداد WireGuard (.conf) من الملفات.
        val wgImportLauncher = registerForActivityResult(
            ActivityResultContracts.GetContent()
        ) { uri ->
            if (uri == null) return@registerForActivityResult
            runCatching {
                val name = runCatching {
                    contentResolver.query(uri, null, null, null, null)?.use { c ->
                        val idx = c.getColumnIndex(
                            android.provider.OpenableColumns.DISPLAY_NAME
                        )
                        if (c.moveToFirst() && idx >= 0) c.getString(idx) else null
                    }
                }.getOrNull()?.removeSuffix(".conf")?.takeIf { it.isNotBlank() }
                    ?: "wg-import"
                val text = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
                val err = WireGuardEngine.saveConfig(ctx, name, text)
                WireGuardEngine.importMessage =
                    err ?: "تم استيراد الإعداد «$name» — اضغط «اتصال» بجانبه"
            }.onFailure {
                WireGuardEngine.importMessage = "تعذّر قراءة الملف: ${it.message}"
            }
        }
        val onNeedPermission: (Intent) -> Unit = { vpnLauncher.launch(it) }
        val openTab: (Int) -> Unit = { id ->
            AppSettings.updateLastTab(ctx, id)
            val rec = TabStore.find(ctx, id)
            if (rec != null && rec.proxyMode == ProxyMode.PROFESSIONAL) {
                // الوضع الاحترافي المدمج: Tor يعمل أولاً، ثم VPN يتصل
                // تلقائياً (أو يُدوَّر إن كان متصلاً وكان التدوير مفعّلاً).
                // إن فشل VPN يبقى التبويب عبر Tor فقط مع شارة صادقة فيه.
                if (!UnderwaterState.read(ctx).torRunning) TorManager.startTor(ctx)
                if (UnderwaterState.read(ctx).rotateProOnOpen &&
                    VpnController.state == ConnectionState.CONNECTED
                ) {
                    VpnController.rotateProfessional(ctx, onNeedPermission)
                } else {
                    VpnController.ensureConnectedForProfessional(ctx, onNeedPermission)
                }
            }
            val cls = when (id) {
                1 -> Tab1Activity::class.java
                2 -> Tab2Activity::class.java
                3 -> Tab3Activity::class.java
                4 -> Tab4Activity::class.java
                5 -> Tab5Activity::class.java
                else -> Tab6Activity::class.java
            }
            // v1.2: CLEAR_TOP حتى لا توجد نسختان حيّتان من التبويب
            // نفسه في العملية نفسها — نسخة قديمة خلف الجديدة تعني
            // أن onDestroy للأولى قد يغلق محرك الثانية أثناء عملها.
            startActivity(
                Intent(ctx, cls)
                    .putExtra("tab_id", id)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
            )
        }

        setContent {
            // v1.3: مظهر الإعدادات (فاتح/داكن/نظام) + حجم نص المدير.
            var appSettings by remember { mutableStateOf(AppSettings.load(ctx)) }
            // v1.3: شاشات المدير (الإعدادات/السجل/الإشارات/التنزيلات)
            // — تُفتح من قائمة ⋮ داخل التبويب عبر open_screen.
            var managerScreen by remember {
                mutableStateOf(
                    intent.getStringExtra("open_screen")
                        ?: if (intent.getBooleanExtra("open_settings", false)) "settings" else null
                )
            }
            val darkTheme = when (appSettings.theme) {
                "dark" -> true
                "light" -> false
                else -> isSystemInDarkTheme()
            }
            FirefoxTheme(
                darkTheme = darkTheme,
                textScale = appSettings.textScaleFactor()
            ) {
                val scope = rememberCoroutineScope()
                val tabsVersion by tabsRefresh.collectAsState()
                val tabs = remember(tabsVersion) { TabStore.load(ctx) }
                val torStatus by TorManager.status.collectAsState()
                val torIps by TorManager.ipByPort.collectAsState()
                val torError by TorManager.lastError.collectAsState()
                var notice by remember { mutableStateOf("") }
                var tabIps by remember { mutableStateOf<Map<Int, String>>(emptyMap()) }
                // v1.3: بحث في نظرة التبويبات (بالعنوان أو الرابط).
                var tabQuery by remember { mutableStateOf("") }
                // v1.4: تبديل شبكة/قائمة في نظرة التبويبات + طي قسم VPN و Tor.
                var gridMode by remember { mutableStateOf(true) }
                var vpnTorExpanded by remember { mutableStateOf(true) }
                // v1.2: آخر انهيار مسجّل محلياً (إن وجد) حتى يصوّره
                // المستخدم ويرسله بدل وصف الانهيار من الذاكرة.
                var lastCrash by remember(tabsVersion) { mutableStateOf(CrashLog.readLast(ctx)) }
                var killSwitch by remember { mutableStateOf(UnderwaterState.read(ctx).killSwitch) }
                var rotatePro by remember { mutableStateOf(UnderwaterState.read(ctx).rotateProOnOpen) }
                var showFirefoxOptions by remember { mutableStateOf(false) }
                var editingTab by remember { mutableStateOf<TabRecord?>(null) }
                // v1.4: زر + داخل التبويب يفتح المدير مع حوار تبويب جديد.
                var creatingTab by remember { mutableStateOf(intent.getBooleanExtra("create_tab", false)) }
                var deletingTab by remember { mutableStateOf<TabRecord?>(null) }
                // v1.7: مجموعات التبويبات + التصفية بها.
                var groups by remember(tabsVersion) { mutableStateOf(TabGroupStore.load(ctx)) }
                var selectedGroup by remember { mutableStateOf("") }
                var showGroupsDialog by remember { mutableStateOf(false) }
                val vpnConnState = VpnController.state
                val vpnServer = VpnController.server
                val vpnIp = VpnController.publicIp
                val vpnServers = VpnController.servers
                val vpnServersLoading = VpnController.serversLoading
                val vpnError = VpnController.lastError

                val refreshTabs: () -> Unit = { tabsRefresh.value++ }
                val checkTabIp: (TabRecord) -> Unit = { tab ->
                    scope.launch(Dispatchers.IO) {
                        val ip = IpCheck.fetchForTab(tab) ?: "—"
                        withContext(Dispatchers.Main) { tabIps = tabIps + (tab.id to ip) }
                    }
                }

                LaunchedEffect(Unit) {
                    VpnController.loadServers(ctx)
                    VpnController.refreshPublicIp()
                    // v1.7: مصالحة حالة VPN المحفوظة مع النفق الحقيقي
                    // (إصلاح خلل v1.3 — ملف قديم يقول «متصل» ونفق ميت).
                    if (VpnEngineController.reconcileState(ctx)) {
                        notice = "حالة VPN المحفوظة كانت قديمة (النفق متوقف فعلاً) — تم تصحيحها."
                    }
                }
                // إعادة تشغيل تبويب بعد زر «إعادة تشغيل» داخله (يفتح
                // في عملية جديدة فتُطبَّق خيارات فايرفوكس).
                // v1.3: وإن جاء الطلب من مفتاح VPN في قائمة ⋮ داخل
                // التبويب، يُبدَّل النفق أولاً (قطع إن كان متصلاً،
                // وإلا اتصال بأفضل خادم بعد جلب القائمة)، ثم يُعاد
                // فتح التبويب. القرار من الملف المشترك لا من حالة
                // الذاكرة المحلية — فحالة الذاكرة قد تكون قديمة إن
                // أُعيد إنشاء عملية المدير.
                LaunchedEffect(reopenTabId) {
                    if (toggleVpnRequested) {
                        val sharedNow = UnderwaterState.read(ctx)
                        if (sharedNow.vpnStatus == "connected") {
                            VpnController.disconnect()
                            notice = "تم قطع VPN."
                        } else {
                            VpnController.loadServers(ctx)
                            var waited = 0
                            while (VpnController.servers.isEmpty() && waited < 45) {
                                delay(1000)
                                waited++
                            }
                            if (VpnController.servers.isNotEmpty()) {
                                VpnController.connectBest(ctx, onNeedPermission)
                                notice = "جارٍ الاتصال بأفضل خادم VPN…"
                            } else {
                                notice = "تعذّر جلب قائمة خوادم VPN — تحقق من الإنترنت ثم أعد المحاولة."
                            }
                        }
                    }
                    if (reopenTabId in 1..MAX_TABS) openTab(reopenTabId)
                }
                // v1.3: الصفحة الرئيسية «فتح آخر تبويب» — فقط عند
                // تشغيل جديد من المشغّل، لا عند العودة من تبويب
                // أو عند فتح شاشة من القائمة.
                LaunchedEffect(Unit) {
                    if (savedInstanceState == null && reopenTabId == 0 &&
                        !reconnectRequested && !toggleVpnRequested &&
                        intent.getStringExtra("open_screen") == null &&
                        !intent.getBooleanExtra("open_settings", false)
                    ) {
                        val s = AppSettings.load(ctx)
                        if (s.homepage == "last-tab") {
                            val last = s.lastTabId
                            if (last in 1..MAX_TABS && TabStore.find(ctx, last) != null) {
                                openTab(last)
                            }
                        }
                    }
                }
                LaunchedEffect(reconnectRequested) {
                    if (!reconnectRequested) return@LaunchedEffect
                    VpnController.loadServers(ctx)
                    var waited = 0
                    while (VpnController.servers.isEmpty() && waited < 60) {
                        delay(1000)
                        waited++
                    }
                    if (VpnController.servers.isNotEmpty()) {
                        VpnController.connectBest(ctx, onNeedPermission)
                        notice = "جارٍ إعادة الاتصال بأفضل خادم VPN…"
                    } else {
                        notice = "تعذّر جلب قائمة خوادم VPN — تحقق من الإنترنت ثم أعد المحاولة."
                    }
                }

                // v1.8: فتح سوق الإضافات في تبويب — يعيد استخدام
                // تبويب يحمل رابط AMO نفسه، وإلا ينشئ تبويباً
                // جديداً، ويمرّر open_store فيفتح التبويب شاشة
                // السوق فوق الصفحة (التثبيت يحتاج محرك تبويب،
                // والمدير نفسه بلا محرك GeckoView).
                val openStoreTab: () -> Unit = {
                    val amoUrl = AMO_ANDROID_URL
                    val existing = TabStore.load(ctx).firstOrNull { it.url == amoUrl }
                    val storeId = if (existing != null) {
                        existing.id
                    } else {
                        val nid = TabStore.nextFreeId(ctx)
                        if (nid == null) {
                            notice = "لا توجد خانة تبويب فارغة (الحد $MAX_TABS)."
                            null
                        } else {
                            val created = TabRecord(
                                id = nid, title = "سوق الإضافات",
                                url = amoUrl,
                                proxyMode = ProxyMode.TOR, socksHost = "", socksPort = 1080,
                                socksUser = "", socksPass = "", uaProfile = "android",
                                language = appSettings.defaultLanguage,
                                resistFingerprinting = true, trackingProtection = true,
                                color = TAB_COLORS[(nid - 1) % TAB_COLORS.size]
                            )
                            TabStore.update(ctx, created)
                            refreshTabs()
                            nid
                        }
                    }
                    if (storeId != null) {
                        AppSettings.updateLastTab(ctx, storeId)
                        val cls = when (storeId) {
                            1 -> Tab1Activity::class.java
                            2 -> Tab2Activity::class.java
                            3 -> Tab3Activity::class.java
                            4 -> Tab4Activity::class.java
                            5 -> Tab5Activity::class.java
                            else -> Tab6Activity::class.java
                        }
                        startActivity(
                            Intent(ctx, cls)
                                .putExtra("tab_id", storeId)
                                .putExtra("open_store", true)
                                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
                        )
                    }
                }
                // v1.3: فتح رابط من السجل/الإشارات في تبويب — يعيد
                // استخدام تبويب يحمل الرابط نفسه، وإلا ينشئ تبويباً
                // جديداً إن وُجدت خانة فارغة.
                val openUrlInTab: (String) -> Unit = { url ->
                    val existing = TabStore.load(ctx).firstOrNull { it.url == url }
                    if (existing != null) {
                        openTab(existing.id)
                    } else {
                        val nid = TabStore.nextFreeId(ctx)
                        if (nid == null) {
                            notice = "لا توجد خانة تبويب فارغة (الحد $MAX_TABS)."
                        } else {
                            val created = TabRecord(
                                id = nid, title = url,
                                url = normalizeUrl(url, appSettings.searchEngine),
                                proxyMode = ProxyMode.TOR, socksHost = "", socksPort = 1080,
                                socksUser = "", socksPass = "", uaProfile = "android",
                                language = appSettings.defaultLanguage,
                                resistFingerprinting = true, trackingProtection = true,
                                color = TAB_COLORS[(nid - 1) % TAB_COLORS.size]
                            )
                            TabStore.update(ctx, created)
                            refreshTabs()
                            openTab(created.id)
                        }
                    }
                }
                // v1.3: شاشات المدير — الإعدادات والسجل والإشارات
                // والتنزيلات (تُفتح من قائمة ⋮ داخل التبويب).
                if (managerScreen == "settings") {
                    FirefoxSettingsScreen(
                        ctx = ctx,
                        onBack = { managerScreen = null },
                        onSaved = { appSettings = it }
                    )
                } else if (managerScreen == "history") {
                    HistoryScreen(
                        ctx = ctx,
                        onBack = { managerScreen = null },
                        onOpenUrl = { openUrlInTab(it) }
                    )
                } else if (managerScreen == "bookmarks") {
                    BookmarksScreen(
                        ctx = ctx,
                        onBack = { managerScreen = null },
                        onOpenUrl = { openUrlInTab(it) }
                    )
                } else if (managerScreen == "downloads") {
                    DownloadsScreen(ctx = ctx, onBack = { managerScreen = null })
                } else if (managerScreen == "free-servers") {
                    // v1.5: شاشة الخوادم المجانية (VPNGate + SOCKS5).
                    FreeServersScreen(
                        ctx = ctx,
                        scope = scope,
                        onBack = { managerScreen = null },
                        onNeedPermission = onNeedPermission
                    )
                } else if (managerScreen == "mysterium") {
                    // v1.5: شاشة Mysterium dVPN (عقدة + اقتراحات).
                    MysteriumScreen(ctx = ctx, onBack = { managerScreen = null }, onNeedPermission = onNeedPermission)
                } else {
                Column(Modifier.fillMaxSize()) {
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // v1.4: شريط علوي بأسلوب فايرفوكس — مؤشر خاص، عدّاد
                    // التبويبات في مربع مستدير، تبديل شبكة/قائمة،
                    // وأيقونة مجموعات (تعرض ملاحظة صادقة فقط).
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (FirefoxOptions.load(ctx).privateMode) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    modifier = Modifier.background(
                                        FirefoxColors.FirefoxPurple,
                                        RoundedCornerShape(8.dp)
                                    ).padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Icon(
                                        Icons.Filled.VisibilityOff,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        "خاص",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = Color.White
                                    )
                                }
                            }
                            FirefoxTabCountBadge("${tabs.size}/$MAX_TABS")
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            IconButton(onClick = { gridMode = !gridMode }) {
                                Icon(
                                    if (gridMode) Icons.Filled.ViewList else Icons.Filled.GridView,
                                    contentDescription = if (gridMode) "عرض قائمة" else "عرض شبكة"
                                )
                            }
                            IconButton(onClick = { showGroupsDialog = true }) {
                                Icon(Icons.Filled.Folder, contentDescription = "المجموعات")
                            }
                        }
                    }
                    Text(
                        "Underwater — متصفح على نواة فايرفوكس الحقيقية (GeckoView). " +
                            "كل تبويب بيئة منفصلة: عملية خاصة، ملف تعريف خاص، " +
                            "بروكسي خاص، وبصمة خاصة فيه.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    if (notice.isNotEmpty()) {
                        Text(notice, style = MaterialTheme.typography.bodyMedium)
                    }
                    if (lastCrash.isNotEmpty()) {
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("آخر خطأ مسجّل", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    lastCrash.lines().take(4).joinToString("\n"),
                                    style = MaterialTheme.typography.bodySmall
                                )
                                OutlinedButton(onClick = {
                                    CrashLog.clear(ctx)
                                    lastCrash = ""
                                }) { Text("مسح سجل الخطأ") }
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { showFirefoxOptions = true }) {
                            Text("خيارات فايرفوكس")
                        }
                        OutlinedButton(onClick = { openStoreTab() }) {
                            Text("سوق الإضافات")
                        }
                    }

                    // v1.4: قسم VPN و Tor قابل للطي (افتراضياً مفتوح).
                    Row(
                        Modifier.fillMaxWidth().clickable { vpnTorExpanded = !vpnTorExpanded },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("VPN و Tor", style = MaterialTheme.typography.titleMedium)
                        Icon(
                            if (vpnTorExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                            contentDescription = null
                        )
                    }
                    if (vpnTorExpanded) {
                    // بطاقة VPN الكامل
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("VPN المتصفح كله", style = MaterialTheme.typography.titleMedium)
                            val vpnLine = when (vpnConnState) {
                                ConnectionState.CONNECTED -> "متصل عبر ${vpnServer?.displayName ?: ""}"
                                ConnectionState.CONNECTING, ConnectionState.READYFORCONNECT -> "جارٍ الاتصال…"
                                else -> "غير متصل"
                            }
                            Text(vpnLine, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "IP العام الحالي: ${vpnIp.ifEmpty { "—" }}",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            if (vpnServersLoading) Text("جارٍ جلب قائمة الخوادم…", style = MaterialTheme.typography.bodySmall)
                            if (vpnError.isNotEmpty()) Text("آخر خطأ: $vpnError", style = MaterialTheme.typography.bodySmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        if (vpnServers.isEmpty()) {
                                            VpnController.loadServers(ctx)
                                            notice = "جارٍ جلب قائمة الخوادم — أعد الضغط بعد لحظات."
                                        } else {
                                            VpnController.connectBest(ctx, onNeedPermission)
                                        }
                                    },
                                    enabled = vpnConnState != ConnectionState.CONNECTING
                                ) { Text("اتصال") }
                                OutlinedButton(
                                    onClick = { VpnController.disconnect() },
                                    enabled = vpnConnState == ConnectionState.CONNECTED ||
                                        vpnConnState == ConnectionState.CONNECTING
                                ) { Text("قطع") }
                                OutlinedButton(
                                    onClick = { VpnController.rotate(ctx, onNeedPermission) },
                                    enabled = vpnServers.isNotEmpty()
                                ) { Text("تدوير IP") }
                            }
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Kill Switch (إيقاف التصفح عند انقطاع VPN)", style = MaterialTheme.typography.bodyMedium)
                                Switch(
                                    checked = killSwitch,
                                    onCheckedChange = {
                                        killSwitch = it
                                        UnderwaterState.update(ctx) { s -> s.copy(killSwitch = it) }
                                    }
                                )
                            }
                            OutlinedButton(onClick = {
                                startActivity(Intent(Settings.ACTION_VPN_SETTINGS))
                            }) { Text("فتح إعدادات VPN في النظام") }
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("تدوير VPN عند فتح تبويب احترافي جديد", style = MaterialTheme.typography.bodyMedium)
                                Switch(
                                    checked = rotatePro,
                                    onCheckedChange = {
                                        rotatePro = it
                                        UnderwaterState.update(ctx) { s -> s.copy(rotateProOnOpen = it) }
                                    }
                                )
                            }
                            Text(
                                "التدوير يبدّل IP المتصفح كله دفعة واحدة — نفق VPN واحد " +
                                    "على مستوى الجهاز، فلا يوجد VPN لكل تبويب. ومهلة 20 ثانية " +
                                    "بين كل تدوير وآخر. افتراضياً متوقف.",
                                style = MaterialTheme.typography.bodySmall
                            )
                            Text(
                                "الـ Kill Switch الحقيقي في أندرويد هو خيار النظام " +
                                    "«Always-on VPN + حظر الاتصالات بدون VPN» — فعّله من " +
                                    "إعدادات النظام. ومفتاح التطبيق هنا يوقف واجهة التصفح " +
                                    "ويعرض شاشة انقطاع إن سقط النفق فجأة، ولا يعود للاتصال " +
                                    "المباشر بصمت أبداً.",
                                style = MaterialTheme.typography.bodySmall
                            )
                            // v1.5: محركات VPN الإضافية (WireGuard +
                            // tun2socks + Mysterium) وزر الخوادم المجانية.
                            VpnEnginesSection(
                                ctx = ctx,
                                scope = scope,
                                onNeedPermission = onNeedPermission,
                                onOpenFreeServers = {
                                    FreeServers.fetchAll(ctx, scope)
                                    managerScreen = "free-servers"
                                },
                                onOpenMysterium = { managerScreen = "mysterium" },
                                pickWgFile = { wgImportLauncher.launch("*/*") }
                            )
                        }
                    }

                    // بطاقة Tor
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Tor — IP مختلف لكل تبويب", style = MaterialTheme.typography.titleMedium)
                            Text("حالة Tor: $torStatus", style = MaterialTheme.typography.bodyMedium)
                            if (torError.isNotEmpty()) Text("آخر خطأ: $torError", style = MaterialTheme.typography.bodySmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { TorManager.startTor(ctx) }) { Text("تشغيل Tor") }
                                OutlinedButton(onClick = { TorManager.stopTor(ctx) }) { Text("إيقاف Tor") }
                                OutlinedButton(onClick = { TorManager.testSocksPorts(scope) }) { Text("اختبر المنافذ") }
                            }
                            torIps.entries.sortedBy { it.key }.forEach { (port, ip) ->
                                Text("المنفذ $port: $ip", style = MaterialTheme.typography.bodySmall)
                            }
                            Text(
                                "الاتصال الأول بـ Tor يستغرق 30–60 ثانية. ومواقع كثيرة " +
                                    "(منها Cloudflare) تحجب مخارج Tor أو تتحداها — فإن فشل " +
                                    "تحميل صفحة ما فهذا متوقع من Tor نفسه.",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                    }

                    // v1.3: نظرة التبويبات — شبكة بعمودين بأسلوب
                    // فايرفوكس: بطاقة لكل تبويب (عنوان + رابط +
                    // شارات الوضع وIP والبصمة)، نقرة تفتح، وزر X
                    // يحذف. v1.7: البطاقة تعرض لقطة حية مصغّرة عند
                    // توفرها (تُلتقط عند مغادرة التبويب عبر
                    // GeckoView.capturePixels)، وإلا تعرض النص فقط.
                    val privateModeOn = remember(tabsVersion) {
                        FirefoxOptions.load(ctx).privateMode
                    }
                    // v1.7: شرائط تصفية بالمجموعة + حالة VPN/Tor
                    // الحية لشارة الوضع الاحترافي.
                    val sharedNow = remember(tabsVersion) { UnderwaterState.read(ctx) }
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        GroupChip("الكل", null, selectedGroup.isBlank()) { selectedGroup = "" }
                        groups.forEach { g ->
                            GroupChip(g.name, g.color, selectedGroup == g.id) { selectedGroup = g.id }
                        }
                    }
                    val shownTabs = tabs.filter { tab ->
                        (selectedGroup.isBlank() || tab.groupId == selectedGroup) &&
                            (tabQuery.isBlank() ||
                                tab.title.contains(tabQuery, ignoreCase = true) ||
                                tab.url.contains(tabQuery, ignoreCase = true))
                    }
                    // v1.4: عنوان القسم فقط — العدّاد في الشريط العلوي،
                    // والبحث وزر + في الشريط السفلي الثابت أسفل الشاشة.
                    FirefoxSectionHeader("التبويبات", Icons.Filled.Tab)
                    if (shownTabs.isEmpty() && tabQuery.isNotBlank()) {
                        Text("لا توجد تبويبات مطابقة للبحث.", style = MaterialTheme.typography.bodyMedium)
                    }
                    shownTabs.chunked(if (gridMode) 2 else 1).forEach { rowTabs ->
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            rowTabs.forEach { tab ->
                                Card(
                                        Modifier.weight(1f),
                                        colors = CardDefaults.cardColors(
                                            containerColor = MaterialTheme.colorScheme.surface
                                        )
                                    ) {
                                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        // v1.7: لقطة حية مصغّرة عند توفرها.
                                        val thumbBitmap = remember(tabsVersion, tab.id) {
                                            TabThumbs.loadThumb(ctx, tab.id)?.asImageBitmap()
                                        }
                                        if (thumbBitmap != null) {
                                            Image(
                                                thumbBitmap,
                                                contentDescription = null,
                                                modifier = Modifier.fillMaxWidth().height(110.dp),
                                                contentScale = ContentScale.Crop
                                            )
                                        }
                                        Box(
                                            Modifier.fillMaxWidth().height(6.dp)
                                                .background(Color(tab.color))
                                        )
                                        // v1.7: نقطة اسم المجموعة.
                                        val tabGroup = groups.firstOrNull { it.id == tab.groupId }
                                        if (tabGroup != null) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Box(
                                                    Modifier.background(
                                                        Color(tabGroup.color),
                                                        RoundedCornerShape(50)
                                                    ).padding(5.dp)
                                                ) {}
                                                Text(tabGroup.name, style = MaterialTheme.typography.bodySmall)
                                            }
                                        }
                                        Row(
                                            Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                tab.title,
                                                style = MaterialTheme.typography.titleMedium,
                                                modifier = Modifier.weight(1f)
                                            )
                                            IconButton(onClick = { deletingTab = tab }) {
                                                Icon(Icons.Filled.Close, contentDescription = "حذف التبويب")
                                            }
                                        }
                                        if (privateModeOn) {
                                            Text(
                                                "خاص",
                                                color = Color.White,
                                                style = MaterialTheme.typography.bodySmall,
                                                modifier = Modifier.background(Color(0xFF424242))
                                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                                            )
                                        }
                                        if (tab.proxyMode == ProxyMode.PROFESSIONAL) {
                                            Text(
                                                "احترافي • VPN+Tor — VPN: " +
                                                    if (sharedNow.vpnStatus == "connected") "متصل" else "غير متصل" +
                                                    " • Tor: " +
                                                    if (sharedNow.torRunning) "يعمل" else "متوقف",
                                                color = Color.White,
                                                style = MaterialTheme.typography.bodySmall,
                                                modifier = Modifier.background(Color(0xFF6A1B9A))
                                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                                            )
                                        }
                                        Text(tab.url, style = MaterialTheme.typography.bodySmall)
                                        Text(
                                            "الوضع: ${proxyModeLabel(tab.proxyMode)}" +
                                                if (tab.proxyMode == ProxyMode.TOR) " (المنفذ ${tabTorPort(tab.id)})" else "" +
                                                " • IP: ${tabIps[tab.id] ?: "—"}",
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                        if (tab.socksUser.isNotBlank()) {
                                            Text(
                                                "تنبيه: بيانات SOCKS محفوظة لكن Gecko لا يدعم مصادقة " +
                                                    "SOCKS5 — لن تُستخدم في v1.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = Color(0xFFB26A00)
                                            )
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Button(onClick = { openTab(tab.id) }) { Text("فتح") }
                                            OutlinedButton(onClick = { editingTab = tab }) { Text("تعديل") }
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            OutlinedButton(onClick = { checkTabIp(tab) }) { Text("فحص IP") }
                                            OutlinedButton(onClick = {
                                                val nid = TabStore.nextFreeId(ctx)
                                                if (nid == null) {
                                                    notice = "وصلت للحد الأقصى: $MAX_TABS تبويبات."
                                                } else {
                                                    val copy = tab.copy(
                                                        id = nid,
                                                        title = tab.title + " (نسخة)",
                                                        color = TAB_COLORS[(nid - 1) % TAB_COLORS.size]
                                                    )
                                                    TabStore.update(ctx, copy)
                                                    refreshTabs()
                                                }
                                            }) { Text("نسخ") }
                                        }
                                        OutlinedButton(onClick = {
                                            TabStore.deleteProfile(ctx, tab.id)
                                            notice = "تم مسح بيانات التبويب ${tab.id} (كوكيز وتخزين وملف التعريف)."
                                        }) { Text("مسح بيانات التبويب") }
                                    }
                                }
                            }
                            if (gridMode && rowTabs.size == 1) Box(Modifier.weight(1f))
                        }
                    }

                    Text(
                        "حدود صادقة في v1: حد أقصى 6 تبويبات (كل تبويب محرك GeckoView " +
                            "كامل في عملية منفصلة فيستهلك ذاكرة كبيرة). الـ VPN نفق واحد " +
                            "للمتصفح كله — IP مختلف لكل تبويب في نفس اللحظة يأتي فقط " +
                            "من Tor أو من SOCKS5 خاص بكل تبويب. مصادقة SOCKS5 (اسم " +
                            "مستخدم وكلمة مرور) غير مدعومة في Gecko — تُحفظ ولا تُستخدم. " +
                            "البروكسيات العامة المجانية غير آمنة للجلسات المسجّلة — " +
                            "استخدمها للصفحات العامة فقط. تعدد عمليات GeckoView غير " +
                            "مدعوم رسمياً من Mozilla وقد يكون غير مستقر على بعض الأجهزة. " +
                            "الوضع الاحترافي (v1.1) يدمج VPN + Tor + بصمة مشددة في تبويب " +
                            "واحد، لكنه لا يقبل SOCKS5 مخصصاً (إعداد بروكسي واحد لكل " +
                            "محرك)، وهو أبطأ بقفزتين (VPN ثم Tor)، وتدوير VPN يبدّل IP " +
                            "المتصفح كله وليس تبويباً واحداً. " +
                            "v1.3: نظرة تبويبات شبكية، وقائمة ⋮ داخل التبويب " +
                            "(مشاركة، بحث في الصفحة عبر API حقيقي، موقع سطح " +
                            "مكتب حي، إشارات وسجل وتنزيلات)، وشاشة إعدادات " +
                            "كاملة. لا مزامنة ولا ترجمات ولا ملخصات صفحات — " +
                            "انظر أسفل شاشة الإعدادات. " +
                            "v1.5: خدمة VPN خاصة بالتطبيق بتوجيه لكل تطبيق " +
                            "(النفق يغطي Underwater فقط) + WireGuard (استيراد " +
                            "‎.conf، ويُحقن IncludedApplications تلقائياً) + " +
                            "SOCKS5 عبر tun2socks (مع مصادقة، وDNS عبر " +
                            "البروكسي) + عقدة Mysterium مع اتصال كامل (v1.7 — " +
                            "يحتاج هوية مسجَّلة + رصيد MYST، والشحن خارج " +
                            "التطبيق) + مجموعات تبويبات + تثبيت إضافات من " +
                            "ملف ‎.xpi (لكل تبويب على حدة) + لقطات حية " +
                            "مصغّرة على بطاقات التبويبات + مصادر SOCKS5 " +
                            "إضافية (TheSpeedX و monosans — PubProxy لم " +
                            "يُتحقق منه فلم يُوصَل) + إصلاح حالة VPN " +
                            "القديمة عند إعادة تشغيل المدير + فحص ذاتي " +
                            "في الإعدادات. " +
                            "+ زر جلب خوادم مجانية (VPNGate + SOCKS5 مع فحص " +
                            "صحي — قوائم SOCKS5 المجانية الآن شبه فارغة، " +
                            "فُحص 40 مرشحاً وعمل منها 0 في آخر قياس). نفق " +
                            "واحد فقط في كل لحظة: تشغيل محرك يوقف الآخر. " +
                            "الـ APK كبر بنحو 55 ميغا بسبب مكتبة Mysterium. " +
                            "v1.8: سوق إضافات (متجر فايرفوكس AMO + قائمة " +
                            "مختارة بتثبيت بنقرة) — إضافات كروم/إيدج (.crx) " +
                            "لا تعمل على Gecko ولا يوجد محوّل يعمل.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                // v1.4: شريط سفلي ثابت بأسلوب فايرفوكس — حبة بحث
                // على اليسار وزر + بلون لافندر على اليمين.
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = tabQuery,
                        onValueChange = { tabQuery = it },
                        placeholder = { Text("بحث في التبويبات") },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        shape = RoundedCornerShape(24.dp)
                    )
                    Button(
                        onClick = { creatingTab = true },
                        enabled = tabs.size < MAX_TABS,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = FirefoxColors.FirefoxPurple,
                            contentColor = Color.White
                        ),
                        shape = RoundedCornerShape(16.dp)
                    ) { Icon(Icons.Filled.Add, contentDescription = "تبويب جديد") }
                }
                }
                }

                if (showGroupsDialog) {
                    TabGroupsDialog(
                        ctx = ctx,
                        groups = groups,
                        onChanged = {
                            groups = TabGroupStore.load(ctx)
                            if (selectedGroup.isNotBlank() && groups.none { it.id == selectedGroup }) {
                                selectedGroup = ""
                            }
                            refreshTabs()
                        },
                        onDismiss = { showGroupsDialog = false }
                    )
                }
                if (showFirefoxOptions) {
                    FirefoxOptionsDialog(
                        ctx = ctx,
                        onDismiss = { showFirefoxOptions = false }
                    )
                }
                if (editingTab != null) {
                    TabEditDialog(
                        tab = editingTab!!,
                        searchEngine = appSettings.searchEngine,
                        groups = groups,
                        onDismiss = { editingTab = null },
                        onSave = { updated ->
                            TabStore.update(ctx, updated)
                            editingTab = null
                            refreshTabs()
                        }
                    )
                }
                if (creatingTab) {
                    val nid = TabStore.nextFreeId(ctx) ?: 1
                    TabEditDialog(
                        tab = TabRecord(
                            id = nid, title = "التبويب $nid", url = "https://duckduckgo.com",
                            proxyMode = ProxyMode.TOR, socksHost = "", socksPort = 1080,
                            socksUser = "", socksPass = "", uaProfile = "android",
                            language = appSettings.defaultLanguage, resistFingerprinting = true,
                            trackingProtection = true, color = TAB_COLORS[(nid - 1) % TAB_COLORS.size]
                        ),
                        isNew = true,
                        searchEngine = appSettings.searchEngine,
                        groups = groups,
                        onDismiss = { creatingTab = false },
                        onSave = { created ->
                            TabStore.update(ctx, created)
                            creatingTab = false
                            refreshTabs()
                            openTab(created.id)
                        }
                    )
                }
                if (deletingTab != null) {
                    AlertDialog(
                        onDismissRequest = { deletingTab = null },
                        title = { Text("حذف التبويب؟") },
                        text = { Text("سيُحذف التبويب «${deletingTab!!.title}» مع كل بياناته (كوكيز وتخزين وملف تعريف).") },
                        confirmButton = {
                            Button(onClick = {
                                TabStore.remove(ctx, deletingTab!!.id)
                                deletingTab = null
                                refreshTabs()
                            }) { Text("حذف") }
                        },
                        dismissButton = {
                            OutlinedButton(onClick = { deletingTab = null }) { Text("إلغاء") }
                        }
                    )
                }
            }
        }
    }
}

/** حوار تعديل/إنشاء تبويب: الوضع والبروكسي والبصمة واللغة. */
@androidx.compose.runtime.Composable
fun TabEditDialog(
    tab: TabRecord,
    isNew: Boolean = false,
    searchEngine: String = "duckduckgo",
    groups: List<TabGroup> = emptyList(),
    onDismiss: () -> Unit,
    onSave: (TabRecord) -> Unit
) {
    var title by remember(tab.id) { mutableStateOf(tab.title) }
    var url by remember(tab.id) { mutableStateOf(tab.url) }
    var mode by remember(tab.id) { mutableStateOf(tab.proxyMode) }
    var socksHost by remember(tab.id) { mutableStateOf(tab.socksHost) }
    var socksPortText by remember(tab.id) { mutableStateOf(tab.socksPort.toString()) }
    var socksUser by remember(tab.id) { mutableStateOf(tab.socksUser) }
    var socksPass by remember(tab.id) { mutableStateOf(tab.socksPass) }
    var uaProfile by remember(tab.id) { mutableStateOf(tab.uaProfile) }
    var language by remember(tab.id) { mutableStateOf(tab.language) }
    var resistFp by remember(tab.id) { mutableStateOf(tab.resistFingerprinting) }
    var tracking by remember(tab.id) { mutableStateOf(tab.trackingProtection) }
    // v1.7: مجموعة التبويب.
    var groupId by remember(tab.id) { mutableStateOf(tab.groupId) }
    var error by remember(tab.id) { mutableStateOf("") }
    // v1.6: جلب خوادم SOCKS5 مجانية لملء حقلي المضيف والمنفذ.
    val ctx = LocalContext.current
    val dialogScope = rememberCoroutineScope()
    var showSocksPicker by remember(tab.id) { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isNew) "تبويب جديد" else "تعديل التبويب") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = title, onValueChange = { title = it },
                    label = { Text("الاسم") }, modifier = Modifier.fillMaxWidth(), singleLine = true
                )
                OutlinedTextField(
                    value = url, onValueChange = { url = it },
                    label = { Text("الرابط") }, modifier = Modifier.fillMaxWidth(), singleLine = true
                )
                Text("المجموعة", style = MaterialTheme.typography.titleSmall)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = groupId.isBlank(), onClick = { groupId = "" })
                    Text("بلا مجموعة")
                }
                groups.forEach { g ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = groupId == g.id, onClick = { groupId = g.id })
                        Box(
                            Modifier.background(Color(g.color), RoundedCornerShape(50)).padding(5.dp)
                        ) {}
                        Text(g.name)
                    }
                }
                Text("وضع البروكسي", style = MaterialTheme.typography.titleSmall)
                ProxyMode.values().forEach { m ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = mode == m, onClick = { mode = m })
                        Text(proxyModeLabel(m))
                    }
                }
                if (mode == ProxyMode.PROFESSIONAL) {
                    Text(
                        "الوضع الاحترافي المدمج: VPN + Tor + بصمة مشددة + عزل " +
                            "كامل — أبطأ بسبب القفزتين (VPN ثم Tor)، وقد تتحدى " +
                            "Cloudflare مخارج Tor. يفرض: مقاومة البصمة، حماية " +
                            "التتبع، وحظر WebRTC. ولا يمكن دمجه مع SOCKS5 مخصص: " +
                            "التبويب إما احترافي (VPN+Tor) أو SOCKS5 مخصص.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                if (mode == ProxyMode.SOCKS5) {
                    OutlinedTextField(
                        value = socksHost, onValueChange = { socksHost = it },
                        label = { Text("مضيف SOCKS5 (مثال: 203.0.113.10)") },
                        modifier = Modifier.fillMaxWidth(), singleLine = true
                    )
                    OutlinedTextField(
                        value = socksPortText, onValueChange = { socksPortText = it },
                        label = { Text("المنفذ") },
                        modifier = Modifier.fillMaxWidth(), singleLine = true
                    )
                    OutlinedTextField(
                        value = socksUser, onValueChange = { socksUser = it },
                        label = { Text("اسم المستخدم (اختياري)") },
                        modifier = Modifier.fillMaxWidth(), singleLine = true
                    )
                    OutlinedTextField(
                        value = socksPass, onValueChange = { socksPass = it },
                        label = { Text("كلمة المرور (اختياري)") },
                        modifier = Modifier.fillMaxWidth(), singleLine = true
                    )
                    // v1.6: جلب خوادم SOCKS5 مجانية من الإنترنت واختيار
                    // أحدها لملء المضيف والمنفذ (نفس جلب وفحص v1.5).
                    OutlinedButton(
                        onClick = {
                            FreeServers.fetchSocksOnly(ctx, dialogScope)
                            showSocksPicker = true
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            Icons.Filled.Public,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Text("جلب خوادم مجانية")
                    }
                    Text(
                        "تحذير: البروكسيات العامة المجانية غير آمنة للجلسات " +
                            "المسجّلة — استخدمها للصفحات العامة فقط.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                if (socksUser.isNotBlank()) {
                    Text(
                        "تنبيه صادق: Gecko لا يدعم مصادقة SOCKS5 — اسم المستخدم " +
                            "وكلمة المرور سيُحفظان لكنهما لن يُستخدما في v1.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFB26A00)
                    )
                }
                Text("بصمة وكيل المستخدم", style = MaterialTheme.typography.titleSmall)
                listOf("android" to "فايرفوكس أندرويد", "desktop" to "فايرفوكس سطح مكتب", "variant" to "أندرويد متنوع").forEach { (v, label) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = uaProfile == v, onClick = { uaProfile = v })
                        Text(label)
                    }
                }
                Text("اللغة", style = MaterialTheme.typography.titleSmall)
                listOf("ar" to "العربية", "en" to "English").forEach { (v, label) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = language == v, onClick = { language = v })
                        Text(label)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = resistFp, onCheckedChange = { resistFp = it })
                    Text("مقاومة البصمة (privacy.resistFingerprinting)")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = tracking, onCheckedChange = { tracking = it })
                    Text("حماية من التتبع")
                }
                if (error.isNotEmpty()) Text(error, color = Color(0xFFC62828))
            }
        },
        confirmButton = {
            Button(onClick = {
                val port = socksPortText.toIntOrNull()
                if (mode == ProxyMode.SOCKS5 && (socksHost.isBlank() || port == null || port !in 1..65535)) {
                    error = "أدخل مضيف SOCKS5 ومنفذاً صحيحاً (1–65535)."
                    return@Button
                }
                onSave(
                    tab.copy(
                        title = title.ifBlank { "التبويب ${tab.id}" },
                        url = normalizeUrl(url, searchEngine),
                        groupId = groupId,
                        proxyMode = mode,
                        socksHost = socksHost.trim(),
                        socksPort = port ?: 1080,
                        socksUser = socksUser,
                        socksPass = socksPass,
                        uaProfile = uaProfile,
                        language = language,
                        // الوضع الاحترافي يفرض تشديد البصمة كاملاً عند الحفظ
                        resistFingerprinting = resistFp || mode == ProxyMode.PROFESSIONAL,
                        trackingProtection = tracking || mode == ProxyMode.PROFESSIONAL
                    )
                )
            }) { Text("حفظ") }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) { Text("إلغاء") }
        }
    )
    // v1.6: نافذة اختيار بروكسي SOCKS5 مجاني لهذا التبويب.
    if (showSocksPicker) {
        SocksPickerDialog(
            ctx = ctx,
            scope = dialogScope,
            onPick = { host, port ->
                socksHost = host
                socksPortText = port.toString()
                showSocksPicker = false
            },
            onDismiss = { showSocksPicker = false }
        )
    }
}

/** نافذة اختيار بروكسي SOCKS5 مجاني لتبويب واحد (v1.6).
 * تعيد استخدام FreeServers.fetchSocksOnly (نفس جلب وفحص v1.5) —
 * لا منطق جلب مكرر هنا. الاختيار يملأ حقلي المضيف والمنفذ في
 * حوار التبويب؛ التطبيق يتم عند حفظ التبويب وإعادة فتحه،
 * كالإدخال اليدوي تماماً. */
@Composable
fun SocksPickerDialog(
    ctx: Context,
    scope: CoroutineScope,
    onPick: (String, Int) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("خوادم SOCKS5 مجانية") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val loading = FreeServers.loading
                val result = FreeServers.lastResult
                val socks = result?.socks5 ?: emptyList()
                if (loading) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator()
                        Text("جارٍ الجلب والفحص… قد يستغرق دقيقة.")
                    }
                }
                if (FreeServers.lastError.isNotEmpty()) {
                    Text(FreeServers.lastError, style = MaterialTheme.typography.bodyMedium)
                }
                if (result != null) {
                    Text(
                        "فُحص ${result.checkedCount} مرشحاً — عمل منها ${result.workingCount} " +
                            "(آخر تحديث: ${result.fetchedAtText()}).",
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (result.sourceCounts.isNotEmpty()) {
                        Text(
                            "المصادر: " + result.sourceCounts.entries.joinToString(" • ") { "${it.key} ${it.value}" },
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
                if (!loading && socks.isEmpty()) {
                    Text(
                        "لا توجد خوادم مجانية تعمل الآن — جرّب لاحقاً.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                socks.forEach { s ->
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("${s.host}:${s.port}", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "زمن الاستجابة: ${s.latencyMs}ms" +
                                    if (s.source.isNotEmpty()) " • المصدر: ${s.source}" else "",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        OutlinedButton(onClick = { onPick(s.host, s.port) }) { Text("اختيار") }
                    }
                }
                Text(
                    "⚠ تحذيرات صادقة: بروكسي SOCKS5 المجاني يعمل في ~5–12% " +
                        "من الحالات فقط ويموت خلال دقائق (قيس 0 من 40 يعمل " +
                        "في كل مصدر في 2026-12-07) — فإن كانت القائمة فارغة " +
                        "فهذا طبيعي. " +
                        "للصفحات العامة فقط — لا تدخل أبداً حسابات أو كلمات " +
                        "سر أو مدفوعات عبرها. والبروكسي نفسه غير مشفّر — ما " +
                        "يحمي المحتوى هو TLS داخل الصفحة (https) فقط.",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { FreeServers.fetchSocksOnly(ctx, scope) },
                enabled = !FreeServers.loading
            ) { Text("تحديث القائمة") }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) { Text("إغلاق") }
        }
    )
}

/** صف مفتاح واحد في شاشة خيارات فايرفوكس: الشرح العربي + اسم
 * التفضيل الحقيقي في فايرفوكس. */
@androidx.compose.runtime.Composable
fun FirefoxOptionRow(
    title: String,
    pref: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit
) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(pref, style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

/**
 * شاشة «خيارات فايرفوكس»: كل خيار حقيقي على مستوى محرك GeckoView.
 * تُحفظ عامةً وتسري عند فتح التبويب التالي (تفضيلات YAML تُقرأ
 * عند إنشاء المحرك فقط) — وللتبويبات المفتوحة زر «إعادة تشغيل»
 * داخل التبويب يعيد فتحه في عملية جديدة.
 */
@androidx.compose.runtime.Composable
fun FirefoxOptionsDialog(
    ctx: android.content.Context,
    onDismiss: () -> Unit
) {
    var opts by remember { mutableStateOf(FirefoxOptions.load(ctx)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("خيارات فايرفوكس") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "تسري التغييرات عند فتح التبويب التالي — وللتبويبات " +
                        "المفتوحة اضغط زر «إعادة تشغيل» داخل التبويب. " +
                        "الوضع الاحترافي يفرض كل حماية أدناه تشغيلها " +
                        "حتى لو أطفأتها هنا.",
                    style = MaterialTheme.typography.bodySmall
                )
                Text("الخصوصية والأمان", style = MaterialTheme.typography.titleSmall)
                FirefoxOptionRow("مقاومة البصمة", "privacy.resistFingerprinting", opts.resistFingerprinting) { opts = opts.copy(resistFingerprinting = it) }
                FirefoxOptionRow("حماية من التتبع (محرك + جلسة)", "privacy.trackingprotection.enabled", opts.trackingProtection) { opts = opts.copy(trackingProtection = it) }
                FirefoxOptionRow("وضع HTTPS فقط", "dom.security.https_only_mode", opts.httpsOnly) { opts = opts.copy(httpsOnly = it) }
                FirefoxOptionRow("إرسال رأس «عدم التتبع»", "privacy.donottrackheader.enabled", opts.doNotTrack) { opts = opts.copy(doNotTrack = it) }
                FirefoxOptionRow("رفض كوكيز الطرف الثالث", "network.cookie.cookieBehavior = 1", opts.rejectThirdPartyCookies) { opts = opts.copy(rejectThirdPartyCookies = it) }
                FirefoxOptionRow("حظر WebRTC (منع تسرب IP)", "media.peerconnection.enabled = false", opts.blockWebRtc) { opts = opts.copy(blockWebRtc = it) }
                FirefoxOptionRow("تعطيل القياس عن بعد", "toolkit.telemetry.enabled = false", opts.disableTelemetry) { opts = opts.copy(disableTelemetry = it) }
                FirefoxOptionRow("حظر التشغيل التلقائي المسموع", "media.autoplay.default = 1", opts.blockAutoplay) { opts = opts.copy(blockAutoplay = it) }
                FirefoxOptionRow("تعطيل Pocket", "extensions.pocket.enabled = false", opts.disablePocket) { opts = opts.copy(disablePocket = it) }
                FirefoxOptionRow("التصفح الآمن (برمجيات خبيثة + تصيّد)", "browser.safebrowsing.malware/phishing.enabled", opts.safeBrowsing) { opts = opts.copy(safeBrowsing = it) }
                FirefoxOptionRow("وضع القراءة", "reader.parse-on-load.enabled", opts.readerMode) { opts = opts.copy(readerMode = it) }
                Text("خيارات الجلسة", style = MaterialTheme.typography.titleSmall)
                FirefoxOptionRow("JavaScript", "allowJavascript", opts.javaScript) { opts = opts.copy(javaScript = it) }
                FirefoxOptionRow("الوضع الخاص لكل تبويب", "usePrivateMode", opts.privateMode) { opts = opts.copy(privateMode = it) }
                FirefoxOptionRow("وكيل مستخدم سطح المكتب", "userAgentMode = DESKTOP", opts.desktopUa) { opts = opts.copy(desktopUa = it) }
                FirefoxOptionRow("إيقاف الوسائط عند عدم النشاط", "suspendMediaWhenInactive", opts.suspendMedia) { opts = opts.copy(suspendMedia = it) }
                Text(
                    "غير مشمول — بصراحة: Firefox Sync، متجر الإضافات، " +
                        "واجهة Pocket، Firefox View، ومدير كلمات المرور " +
                        "المدمج. هذه ميزات تطبيق فايرفوكس نفسه وليست " +
                        "تفضيلات محرك، ولا يمكن تفعيلها من GeckoView.",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        },
        confirmButton = {
            Button(onClick = {
                FirefoxOptions.save(ctx, opts)
                onDismiss()
            }) { Text("حفظ") }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) { Text("إلغاء") }
        }
    )
}

/** نسخة مكبّرة/مصغّرة من أنماط النص الافتراضية لحجم نص
 * واجهة المدير (v1.3 — إعداد إمكانية الوصول). تُطبَّق على
 * المدير فقط؛ نص صفحات الويب لا يتحكم به GeckoView من هنا. */
internal fun scaledTypography(scale: Float): Typography {
    val base = Typography()
    return base.copy(
        headlineMedium = base.headlineMedium.copy(fontSize = base.headlineMedium.fontSize * scale),
        headlineSmall = base.headlineSmall.copy(fontSize = base.headlineSmall.fontSize * scale),
        titleLarge = base.titleLarge.copy(fontSize = base.titleLarge.fontSize * scale),
        titleMedium = base.titleMedium.copy(fontSize = base.titleMedium.fontSize * scale),
        titleSmall = base.titleSmall.copy(fontSize = base.titleSmall.fontSize * scale),
        bodyLarge = base.bodyLarge.copy(fontSize = base.bodyLarge.fontSize * scale),
        bodyMedium = base.bodyMedium.copy(fontSize = base.bodyMedium.fontSize * scale),
        bodySmall = base.bodySmall.copy(fontSize = base.bodySmall.fontSize * scale),
        labelLarge = base.labelLarge.copy(fontSize = base.labelLarge.fontSize * scale),
        labelMedium = base.labelMedium.copy(fontSize = base.labelMedium.fontSize * scale),
        labelSmall = base.labelSmall.copy(fontSize = base.labelSmall.fontSize * scale)
    )
}
