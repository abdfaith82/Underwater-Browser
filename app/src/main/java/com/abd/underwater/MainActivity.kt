package com.abd.underwater

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.dp
import com.tim.basevpn.state.ConnectionState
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

    override fun onResume() {
        super.onResume()
        tabsRefresh.value++
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.install(applicationContext)
        val ctx = this
        val reconnectRequested = intent.getBooleanExtra("reconnect_vpn", false)
        val reopenTabId = intent.getIntExtra("reopen_tab_id", 0)
        val vpnLauncher = registerForActivityResult(
            ActivityResultContracts.StartActivityForResult()
        ) { result ->
            if (result.resultCode == RESULT_OK) VpnController.retryPending(ctx)
        }
        val onNeedPermission: (Intent) -> Unit = { vpnLauncher.launch(it) }
        val openTab: (Int) -> Unit = { id ->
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
            MaterialTheme {
                val scope = rememberCoroutineScope()
                val tabsVersion by tabsRefresh.collectAsState()
                val tabs = remember(tabsVersion) { TabStore.load(ctx) }
                val torStatus by TorManager.status.collectAsState()
                val torIps by TorManager.ipByPort.collectAsState()
                val torError by TorManager.lastError.collectAsState()
                var notice by remember { mutableStateOf("") }
                var tabIps by remember { mutableStateOf<Map<Int, String>>(emptyMap()) }
                // v1.2: آخر انهيار مسجّل محلياً (إن وجد) حتى يصوّره
                // المستخدم ويرسله بدل وصف الانهيار من الذاكرة.
                var lastCrash by remember(tabsVersion) { mutableStateOf(CrashLog.readLast(ctx)) }
                var killSwitch by remember { mutableStateOf(UnderwaterState.read(ctx).killSwitch) }
                var rotatePro by remember { mutableStateOf(UnderwaterState.read(ctx).rotateProOnOpen) }
                var showFirefoxOptions by remember { mutableStateOf(false) }
                var editingTab by remember { mutableStateOf<TabRecord?>(null) }
                var creatingTab by remember { mutableStateOf(false) }
                var deletingTab by remember { mutableStateOf<TabRecord?>(null) }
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
                }
                // إعادة تشغيل تبويب بعد زر «إعادة تشغيل» داخله (يفتح
                // في عملية جديدة فتُطبَّق خيارات فايرفوكس).
                LaunchedEffect(reopenTabId) {
                    if (reopenTabId in 1..MAX_TABS) openTab(reopenTabId)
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

                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("Underwater", style = MaterialTheme.typography.headlineMedium)
                    Text(
                        "متصفح على نواة فايرفوكس الحقيقية (GeckoView). كل تبويب بيئة " +
                            "منفصلة: عملية أندرويد خاصة، ملف تعريف خاص، بروكسي خاص، " +
                            "وبصمة خاصة فيه.",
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
                    OutlinedButton(onClick = { showFirefoxOptions = true }) {
                        Text("خيارات فايرفوكس")
                    }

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

                    // التبويبات
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "التبويبات (${tabs.size}/$MAX_TABS)",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Button(
                            onClick = { creatingTab = true },
                            enabled = tabs.size < MAX_TABS
                        ) { Text("تبويب جديد") }
                    }
                    tabs.forEach { tab ->
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Box(
                                    Modifier.fillMaxWidth().height(6.dp)
                                        .background(Color(tab.color))
                                )
                                Text(tab.title, style = MaterialTheme.typography.titleMedium)
                                if (tab.proxyMode == ProxyMode.PROFESSIONAL) {
                                    Text(
                                        "احترافي • VPN+Tor",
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
                                    OutlinedButton(onClick = { checkTabIp(tab) }) { Text("فحص IP") }
                                    OutlinedButton(onClick = { editingTab = tab }) { Text("تعديل") }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                                    OutlinedButton(onClick = {
                                        TabStore.deleteProfile(ctx, tab.id)
                                        notice = "تم مسح بيانات التبويب ${tab.id} (كوكيز وتخزين وملف التعريف)."
                                    }) { Text("مسح بيانات التبويب") }
                                    OutlinedButton(onClick = { deletingTab = tab }) { Text("حذف") }
                                }
                            }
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
                            "المتصفح كله وليس تبويباً واحداً.",
                        style = MaterialTheme.typography.bodySmall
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
                            language = "ar", resistFingerprinting = true,
                            trackingProtection = true, color = TAB_COLORS[(nid - 1) % TAB_COLORS.size]
                        ),
                        isNew = true,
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
    var error by remember(tab.id) { mutableStateOf("") }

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
                        url = normalizeUrl(url),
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
