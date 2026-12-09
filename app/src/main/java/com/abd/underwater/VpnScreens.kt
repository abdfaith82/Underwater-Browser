package com.abd.underwater

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Divider
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.tim.basevpn.state.ConnectionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay

/** قسم محركات VPN داخل بطاقة VPN في المدير (v1.5).
 * نفق واحد فقط على الجهاز: تشغيل أي محرك يوقف الآخرين تلقائياً. */
@Composable
fun VpnEnginesSection(
    ctx: Context,
    scope: CoroutineScope,
    onNeedPermission: (Intent) -> Unit,
    onOpenFreeServers: () -> Unit,
    onOpenMysterium: () -> Unit,
    pickWgFile: () -> Unit
) {
    // تحديث دوري كل ثانيتين لحالة tun2socks (تُكتب من الخدمة
    // في متغيرات متطايرة لا تُعيد التركيب وحدها).
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(2000)
            // v1.7: مصالحة حالة VPN المحفوظة مع النفق الحقيقي
            // (إصلاح خلل v1.3 — ملف قديم يقول «متصل» ونفق ميت).
            VpnEngineController.reconcileState(ctx)
            tick++
        }
    }
    @Suppress("UNUSED_VARIABLE")
    val tickNow = tick
    val shared = UnderwaterState.read(ctx)
    val engineOwner = vpnEngineLabelOf(shared.vpnEngine)

    Divider()
    Text("محركات VPN — نفق واحد فقط", style = MaterialTheme.typography.titleMedium)
    Text(
        "النفق الحالي: $engineOwner" +
            if (shared.vpnStatus == "connected") " — ${shared.vpnServer} (IP: ${shared.vpnIp.ifEmpty { "—" }})" else "",
        style = MaterialTheme.typography.bodyMedium
    )
    Text(
        "تشغيل أي محرك يوقف المحرك الآخر تلقائياً — أندرويد يسمح " +
            "بنفق واحد على الجهاز. والـ Kill Switch يغطي كل المحركات.",
        style = MaterialTheme.typography.bodySmall
    )

    // ---- الخوادم المجانية (v1.6: في الأعلى ليكون ظاهراً دون تمرير) ----
    Button(
        onClick = onOpenFreeServers,
        modifier = Modifier.fillMaxWidth()
    ) {
        Icon(Icons.Filled.Public, contentDescription = null, modifier = Modifier.size(18.dp))
        Text("جلب خوادم مجانية")
    }
    Text(
        "يجلب قائمة VPNGate OpenVPN + بروكسيات SOCKS5 مجانية " +
            "ويفحصها قبل عرضها — الجلب يدوي فقط بهذا الزر.",
        style = MaterialTheme.typography.bodySmall
    )

    // ---- OpenVPN (موجود) ----
    val ovpnLine = when (VpnController.state) {
        ConnectionState.CONNECTED -> "متصل"
        ConnectionState.CONNECTING, ConnectionState.READYFORCONNECT -> "جارٍ الاتصال…"
        else -> "غير متصل"
    }
    FirefoxMenuRow(
        icon = Icons.Filled.Shield,
        title = "OpenVPN — VPNGate",
        subtitle = "الحالة: $ovpnLine — الأزرار أعلاه (اتصال/قطع/تدوير)",
        onClick = null
    )

    // ---- WireGuard ----
    Divider()
    Text("WireGuard", style = MaterialTheme.typography.titleMedium)
    val wgLine = when (WireGuardEngine.status) {
        "connected" -> "متصل عبر «${WireGuardEngine.serverName}»"
        "connecting" -> "جارٍ الاتصال…"
        "error" -> "خطأ: ${WireGuardEngine.lastError}"
        else -> "غير متصل"
    }
    Text(wgLine, style = MaterialTheme.typography.bodyMedium)
    if (WireGuardEngine.lastWarning.isNotEmpty()) {
        Text("تنبيه: ${WireGuardEngine.lastWarning}", style = MaterialTheme.typography.bodySmall)
    }
    if (WireGuardEngine.importMessage.isNotEmpty()) {
        Text(WireGuardEngine.importMessage, style = MaterialTheme.typography.bodySmall)
    }
    var wgVersion by remember { mutableStateOf(0) }
    val wgConfigs = remember(wgVersion) { WireGuardEngine.listConfigs(ctx) }
    if (wgConfigs.isEmpty()) {
        Text("لا توجد إعدادات WireGuard محفوظة بعد.", style = MaterialTheme.typography.bodySmall)
    }
    wgConfigs.forEach { cfg ->
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(cfg.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            if (WireGuardEngine.status == "connected" && WireGuardEngine.serverName == cfg.name) {
                OutlinedButton(onClick = {
                    WireGuardEngine.disconnect()
                    VpnEngineController.markStopped(ctx)
                }) { Text("قطع") }
            } else {
                Button(onClick = {
                    WireGuardEngine.connect(ctx, cfg.name, onNeedPermission)
                }) { Text("اتصال") }
            }
            OutlinedButton(onClick = {
                WireGuardEngine.deleteConfig(ctx, cfg.name)
                wgVersion++
            }) { Text("حذف") }
        }
    }
    var showWgPaste by remember { mutableStateOf(false) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = pickWgFile) { Text("استيراد ملف ‎.conf") }
        OutlinedButton(onClick = { showWgPaste = true }) { Text("لصق إعداد") }
    }
    Text(
        "لا توجد خوادم WireGuard مجانية موثوقة يمكن جلبها من " +
            "التطبيق: ملف .conf يصدره مزوّد VPN أو خادمك الخاص. " +
            "المواقع التي تعد بإعدادات مجانية تطلب تحققاً بشرياً " +
            "أو حساباً مدفوعاً، لذلك لا يوجد زر جلب هنا.",
        style = MaterialTheme.typography.bodySmall
    )
    if (showWgPaste) {
        var pasteName by remember { mutableStateOf("") }
        var pasteText by remember { mutableStateOf("") }
        var pasteError by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showWgPaste = false },
            title = { Text("لصق إعداد WireGuard") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = pasteName,
                        onValueChange = { pasteName = it },
                        label = { Text("اسم الإعداد") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = pasteText,
                        onValueChange = { pasteText = it },
                        label = { Text("نص ‎.conf كاملاً") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 6
                    )
                    if (pasteError.isNotEmpty()) Text(pasteError, style = MaterialTheme.typography.bodySmall)
                    Text(
                        "يُحقن سطر IncludedApplications = com.abd.underwater " +
                            "تلقائياً عند الاتصال — فيمر عبر النفق Underwater فقط.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val err = WireGuardEngine.saveConfig(ctx, pasteName, pasteText)
                    if (err == null) {
                        WireGuardEngine.importMessage = "تم حفظ الإعداد «${pasteName.trim()}»"
                        wgVersion++
                        showWgPaste = false
                    } else {
                        pasteError = err
                    }
                }) { Text("حفظ") }
            },
            dismissButton = {
                TextButton(onClick = { showWgPaste = false }) { Text("إلغاء") }
            }
        )
    }

    // ---- tun2socks / SOCKS5 ----
    Divider()
    Text("SOCKS5 عبر tun2socks", style = MaterialTheme.typography.titleMedium)
    val prefs = remember {
        ctx.getSharedPreferences("tun2socks_last", Context.MODE_PRIVATE)
    }
    var tsHost by remember { mutableStateOf(prefs.getString("host", "") ?: "") }
    var tsPort by remember { mutableStateOf(prefs.getString("port", "1080") ?: "1080") }
    var tsUser by remember { mutableStateOf(prefs.getString("user", "") ?: "") }
    var tsPass by remember { mutableStateOf(prefs.getString("pass", "") ?: "") }
    val tsRunning = UnderwaterVpnService.running
    Text(
        if (tsRunning) "متصل عبر ${UnderwaterVpnService.currentServer}"
        else if (shared.vpnEngine == "tun2socks" && shared.vpnStatus == "connecting") "جارٍ بناء النفق…"
        else "غير متصل",
        style = MaterialTheme.typography.bodyMedium
    )
    if (UnderwaterVpnService.lastError.isNotEmpty()) {
        Text("آخر خطأ: ${UnderwaterVpnService.lastError}", style = MaterialTheme.typography.bodySmall)
    }
    if (UnderwaterVpnService.protectionFallback) {
        Text(
            "تحذير: فشلت حماية protect() لبعض المقابس فرُبطت بالشبكة " +
                "النشطة بدلاً من ذلك — النفق يعمل لكن راقب IP الظاهر.",
            style = MaterialTheme.typography.bodySmall
        )
    }
    if (UnderwaterVpnService.udpUnsupported) {
        Text(
            "ملاحظة: البروكسي البعيد رفض UDP ASSOCIATE — UDP/QUIC " +
                "لا يعمل عبر هذا البروكسي، وTCP يعمل.",
            style = MaterialTheme.typography.bodySmall
        )
    }
    OutlinedTextField(
        value = tsHost,
        onValueChange = { tsHost = it },
        label = { Text("مضيف SOCKS5 (IP أو نطاق)") },
        modifier = Modifier.fillMaxWidth()
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = tsPort,
            onValueChange = { tsPort = it.filter { c -> c.isDigit() }.take(5) },
            label = { Text("المنفذ") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.weight(1f)
        )
        OutlinedTextField(
            value = tsUser,
            onValueChange = { tsUser = it },
            label = { Text("المستخدم (اختياري)") },
            modifier = Modifier.weight(1f)
        )
        OutlinedTextField(
            value = tsPass,
            onValueChange = { tsPass = it },
            label = { Text("كلمة السر (اختياري)") },
            modifier = Modifier.weight(1f)
        )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
            onClick = {
                val port = tsPort.toIntOrNull() ?: 1080
                prefs.edit()
                    .putString("host", tsHost)
                    .putString("port", tsPort)
                    .putString("user", tsUser)
                    .putString("pass", tsPass)
                    .apply()
                VpnEngineController.connectTun2Socks(ctx, tsHost.trim(), port, tsUser, tsPass, onNeedPermission)
            },
            enabled = tsHost.isNotBlank() && !tsRunning
        ) { Text("اتصال عبر tun2socks") }
        OutlinedButton(
            onClick = { VpnEngineController.stopTun2SocksService(ctx) },
            enabled = tsRunning
        ) { Text("قطع") }
    }
    Text(
        "المصادقة (user:pass) مدعومة هنا — بخلاف بروكسي التبويب " +
            "في Gecko. وDNS يُحل عبر البروكسي نفسه (بلا تسريب " +
            "إلى محلل النظام).",
        style = MaterialTheme.typography.bodySmall
    )

    // ---- Mysterium ----
    Divider()
    val mystLine = when (MysteriumEngine.nodeState) {
        "ready" -> when (MysteriumEngine.connState) {
            "connected" -> "متصل عبر Mysterium — ${MysteriumEngine.connectedProvider}"
            "connecting" -> "جارٍ الاتصال بـ Mysterium…"
            "error" -> "خطأ اتصال: ${MysteriumEngine.connectError}"
            else -> "العقدة جاهزة — الرصيد ${MysteriumEngine.balance} MYST"
        }
        "starting" -> "جارٍ تشغيل العقدة…"
        "error" -> "خطأ: ${MysteriumEngine.lastError}"
        else -> "العقدة متوقفة"
    }
    FirefoxMenuRow(
        icon = Icons.Filled.Public,
        title = "Mysterium dVPN",
        subtitle = mystLine,
        onClick = onOpenMysterium
    )
    Text(
        "الاتصال الكامل يعمل في v1.7 عند وجود رصيد MYST في هوية " +
            "مسجَّلة — والشحن (top-up) خارج التطبيق: اشترِ MYST " +
            "وأرسله إلى عنوان هويتك في شاشة Mysterium.",
        style = MaterialTheme.typography.bodySmall
    )
}

/** شاشة نتائج «جلب الخوادم المجانية» (v1.5). */
@Composable
fun FreeServersScreen(
    ctx: Context,
    scope: CoroutineScope,
    onBack: () -> Unit,
    onNeedPermission: (Intent) -> Unit
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    Icons.Filled.Public,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp)
                )
                Text("خوادم مجانية", style = MaterialTheme.typography.titleLarge)
            }
            OutlinedButton(onClick = onBack) { Text("رجوع") }
        }
        val result = FreeServers.lastResult
        val loading = FreeServers.loading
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
            Text("آخر تحديث: ${result.fetchedAtText()}", style = MaterialTheme.typography.bodyMedium)
            Text(
                "فُحص ${result.checkedCount} بروكسي SOCKS5 — عمل منها ${result.workingCount}.",
                style = MaterialTheme.typography.bodyMedium
            )
            if (result.sourceCounts.isNotEmpty()) {
                Text(
                    "المصادر: " + result.sourceCounts.entries.joinToString(" • ") { "${it.key} ${it.value}" },
                    style = MaterialTheme.typography.bodySmall
                )
                if (result.passedBySource.isNotEmpty()) {
                    Text(
                        "عمل منها حسب المصدر: " + result.passedBySource.entries.joinToString(" • ") { "${it.key} ${it.value}" },
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
        Button(
            onClick = { FreeServers.fetchAll(ctx, scope) },
            enabled = !loading,
            modifier = Modifier.fillMaxWidth()
        ) { Text("تحديث القائمة الآن") }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("⚠ تحذيرات صادقة قبل الاتصال", style = MaterialTheme.typography.titleMedium)
                Text("• بروكسي SOCKS5 المجاني يعمل في ~5–12% من الحالات فقط ويموت خلال دقائق — فإن كانت القائمة فارغة فهذا طبيعي، جرّب لاحقاً.", style = MaterialTheme.typography.bodySmall)
                Text("• الخوادم المجانية للصفحات العامة فقط — لا تدخل أبداً حسابات أو كلمات سر أو مدفوعات عبرها.", style = MaterialTheme.typography.bodySmall)
                Text("• بروكسي SOCKS5 نفسه غير مشفّر — ما يحمي المحتوى هو TLS داخل الصفحة (https) فقط.", style = MaterialTheme.typography.bodySmall)
                Text("• يُعرض هنا فقط ما اجتاز الفحص الصحي (IP الظاهر يساوي IP البروكسي، وزمن < 3 ثوانٍ).", style = MaterialTheme.typography.bodySmall)
            }
        }

        Text("خوادم OpenVPN — VPNGate", style = MaterialTheme.typography.titleMedium)
        val ovpn = result?.ovpn ?: emptyList()
        if (ovpn.isEmpty()) {
            Text("لا توجد خوادم OpenVPN في هذه النتيجة — حدّث القائمة.", style = MaterialTheme.typography.bodySmall)
        }
        ovpn.take(10).forEach { g ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(g.displayName, style = MaterialTheme.typography.titleMedium)
                    Text(
                        "النقاط: ${g.score} — السرعة: ${"%.1f".format(g.speedMbps())} ميغابت/ث — " +
                            "البينغ: ${g.ping}ms — التشغيل: ${g.uptime} ساعة",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Button(onClick = {
                        VpnController.connect(ctx, g, onNeedPermission)
                        onBack()
                    }) { Text("اتصال") }
                }
            }
        }

        Text("بروكسيات SOCKS5 — عبر tun2socks", style = MaterialTheme.typography.titleMedium)
        val socks = result?.socks5 ?: emptyList()
        if (socks.isEmpty()) {
            Text(
                "لم يُعثر على بروكسي SOCKS5 مجاني يعمل الآن" +
                    if (result != null) " (فُحص ${result.checkedCount} مرشحاً)." else ".",
                style = MaterialTheme.typography.bodyMedium
            )
        }
        socks.forEach { s ->
            Card(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth().padding(12.dp),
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
                    Button(onClick = {
                        VpnEngineController.connectTun2Socks(ctx, s.host, s.port, "", "", onNeedPermission)
                        onBack()
                    }) { Text("اتصال") }
                }
            }
        }
    }
}

/** شاشة Mysterium dVPN (v1.5): عقدة + هوية + رصيد + اقتراحات،
 * والاتصال مُقيَّد بصراحة. */
@Composable
fun MysteriumScreen(ctx: Context, onBack: () -> Unit, onNeedPermission: (Intent) -> Unit = {}) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Mysterium dVPN", style = MaterialTheme.typography.titleLarge)
            OutlinedButton(onClick = onBack) { Text("رجوع") }
        }
        val nodeLine = when (MysteriumEngine.nodeState) {
            "ready" -> "العقدة تعمل"
            "starting" -> "جارٍ تشغيل العقدة…"
            "error" -> "خطأ: ${MysteriumEngine.lastError}"
            else -> "العقدة متوقفة"
        }
        Text(nodeLine, style = MaterialTheme.typography.bodyMedium)
        if (MysteriumEngine.identity.isNotEmpty()) {
            Text("الهوية: ${MysteriumEngine.identity}", style = MaterialTheme.typography.bodySmall)
            Text("التسجيل: ${MysteriumEngine.registration}", style = MaterialTheme.typography.bodySmall)
            Text("الرصيد: ${MysteriumEngine.balance} MYST", style = MaterialTheme.typography.bodyMedium)
        }
        if (MysteriumEngine.lastError.isNotEmpty() && MysteriumEngine.nodeState == "error") {
            Text("آخر خطأ: ${MysteriumEngine.lastError}", style = MaterialTheme.typography.bodySmall)
        }
        // v1.7: حالة الاتصال + زر قطع.
        val mystConnLine = when (MysteriumEngine.connState) {
            "connected" -> "متصل عبر Mysterium — ${MysteriumEngine.connectedProvider}"
            "connecting" -> "جارٍ الاتصال بـ Mysterium…"
            "error" -> "خطأ اتصال: ${MysteriumEngine.connectError}"
            else -> ""
        }
        if (mystConnLine.isNotEmpty()) {
            Text(mystConnLine, style = MaterialTheme.typography.bodyMedium)
        }
        if (MysteriumEngine.connState == "connected" || MysteriumEngine.connState == "connecting") {
            OutlinedButton(onClick = { MysteriumEngine.disconnect() }) { Text("قطع اتصال Mysterium") }
        }
        if (MysteriumEngine.identity.isNotEmpty()) {
            Text(
                "لشحن الرصيد: اشترِ MYST من أي منصة تداول وأرسله " +
                    "إلى عنوان هويتك أعلاه — الشحن خارج التطبيق " +
                    "(لا تدفق دفع داخل Underwater).",
                style = MaterialTheme.typography.bodySmall
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { MysteriumEngine.startNode(ctx) },
                enabled = MysteriumEngine.nodeState == "idle" || MysteriumEngine.nodeState == "error"
            ) { Text("تشغيل العقدة") }
            OutlinedButton(
                onClick = { MysteriumEngine.loadProposals() },
                enabled = MysteriumEngine.nodeState == "ready"
            ) { Text("جلب الاقتراحات") }
        }
        var countryFilter by remember { mutableStateOf("") }
        OutlinedTextField(
            value = countryFilter,
            onValueChange = { countryFilter = it.uppercase().filter { c -> c.isLetter() }.take(2) },
            label = { Text("تصفية بدولة (رمز ISO مثل US — اختياري)") },
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedButton(
            onClick = { MysteriumEngine.loadProposals(countryFilter) },
            enabled = MysteriumEngine.nodeState == "ready"
        ) { Text("جلب اقتراحات الدولة") }
        if (MysteriumEngine.proposalsLoading) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CircularProgressIndicator()
                Text("جارٍ جلب الاقتراحات…")
            }
        }
        if (MysteriumEngine.lastProposalsAt > 0L) {
            Text(
                "اقتراحات: ${MysteriumEngine.proposals.size} (أفضل 20 حسب الجودة)",
                style = MaterialTheme.typography.bodyMedium
            )
        }
        var gateMessage by remember { mutableStateOf("") }
        if (gateMessage.isNotEmpty()) {
            Card(Modifier.fillMaxWidth()) {
                Text(gateMessage, Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium)
            }
        }
        MysteriumEngine.proposals.forEach { p ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("${p.country} ${p.city} — ${p.ipType}", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "الجودة: ${"%.0f".format(p.quality * 100)}% — السعر: ${p.priceHour} MYST/ساعة — " +
                            "${p.priceGiB} MYST/غيغا",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        "المزوّد: ${p.providerId.take(12)}…",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Button(onClick = {
                        when (val g = MysteriumEngine.gateFor(p)) {
                            is MysteriumEngine.ConnectGate.Ready -> {
                                MysteriumEngine.connect(ctx, p, onNeedPermission)
                                gateMessage = "جارٍ الاتصال بـ ${p.country} ${p.city}…"
                            }
                            is MysteriumEngine.ConnectGate.NeedsBalance ->
                                gateMessage = "يحتاج رصيد MYST — رصيدك الحالي ${g.balance} MYST.\n" +
                                "اشحن هويتك (انسخ العنوان أعلاه):\n${g.identity}"
                            is MysteriumEngine.ConnectGate.NeedsRegistration ->
                                gateMessage = "هويتك غير مسجلة بعد (الحالة: ${g.status}) — سجّلها " +
                                "أولاً من تطبيق Mysterium الرسمي أو عبر بوابة الدفع."
                            MysteriumEngine.ConnectGate.NodeNotReady ->
                                gateMessage = "العقدة غير جاهزة بعد — شغّلها أولاً."
                        }
                    }) { Text("اتصال") }
                }
            }
        }
        Text(
            "عقدة Mysterium mobile-node 1.30.3 (GPL-3.0). الاتصال " +
                "الكامل مُنفَّذ في v1.7 عبر رد نداء WireguardTunnelSetup " +
                "في خدمة VPN الخاصة بالتطبيق (نفس نمط التطبيق الرسمي) — " +
                "يحتاج هوية مسجَّلة + رصيد MYST. الشحن خارج التطبيق.",
            style = MaterialTheme.typography.bodySmall
        )
    }
}
