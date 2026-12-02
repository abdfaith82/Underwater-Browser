package com.abd.underwater

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.torproject.jni.TorService
import java.io.File

/** إدارة شيطان Tor المضمّن (مكتبة tor-android).
 *
 * التصميم: شيطان Tor واحد في العملية الرئيسية يستمع على 6 منافذ
 * SOCKS (9050–9055)؛ التبويب N يستخدم المنفذ 9049+N. تيارات كل
 * منفذ معزولة عن الآخر افتراضياً في Tor، فتأخذ دوائر مختلفة وبالتالي
 * IP خروج مختلفاً غالباً.
 * ملاحظة صادقة: دائرة مختلفة لا تعني IP مختلفاً مضموناً — قد تختار
 * الدائرتان نفس عقدة الخروج صدفة؛ التطبيق يعرض الـ IP الفعلي لكل
 * تبويب حتى يقارنه المستخدم بنفسه. */
object TorManager {
    private const val TAG = "UnderwaterTor"

    val status = MutableStateFlow("متوقف")
    val ipByPort = MutableStateFlow<Map<Int, String>>(emptyMap())
    val torrcPath = MutableStateFlow("")
    val lastError = MutableStateFlow("")

    private var receiversRegistered = false

    private val statusReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            val s = intent.getStringExtra(TorService.EXTRA_STATUS) ?: return
            Log.i(TAG, "Tor status broadcast: $s")
            val running = s == TorService.STATUS_ON
            status.value = when (s) {
                TorService.STATUS_ON -> "متصل — Tor جاهز"
                TorService.STATUS_STARTING -> "جارٍ الاتصال بـ Tor… (قد يستغرق 30–60 ثانية)"
                TorService.STATUS_STOPPING -> "جارٍ الإيقاف…"
                TorService.STATUS_OFF -> "متوقف"
                else -> s
            }
            UnderwaterState.update(ctx.applicationContext) { it.copy(torRunning = running) }
        }
    }

    private val errorReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            val err = intent.getStringExtra(TorService.EXTRA_STATUS) ?: "خطأ غير معروف"
            Log.e(TAG, "Tor error broadcast: $err")
            lastError.value = err
            status.value = "خطأ: $err"
        }
    }

    private fun registerReceivers(appCtx: Context) {
        if (receiversRegistered) return
        receiversRegistered = true
        val filter = IntentFilter(TorService.ACTION_STATUS)
        val errFilter = IntentFilter(TorService.ACTION_ERROR)
        // المكتبة تعتمد localbroadcastmanager — وقد ترسل بثاً عادياً أيضاً؛
        // نسجّل في القناتين معاً حتى لا يفوتنا تحديث الحالة.
        runCatching { LocalBroadcastManager.getInstance(appCtx).registerReceiver(statusReceiver, filter) }
        runCatching { LocalBroadcastManager.getInstance(appCtx).registerReceiver(errorReceiver, errFilter) }
        runCatching {
            ContextCompat.registerReceiver(appCtx, statusReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        }
        runCatching {
            ContextCompat.registerReceiver(appCtx, errorReceiver, errFilter, ContextCompat.RECEIVER_NOT_EXPORTED)
        }
    }

    /** يكتب torrc بمنافذ SOCKS الستة ثم يشغّل خدمة Tor. حارس
     * ضد التشغيل المزدوج (v1.2): فتح تبويب احترافي ثانٍ أثناء
     * bootstrap الأول كان يعيد كتابة torrc ويعيد تشغيل الخدمة
     * فيقطع التمهيد — إن كان Tor قيد التشغيل أو متصلاً لا نفعل شيئاً. */
    fun startTor(ctx: Context) {
        if (status.value == "جارٍ التشغيل…" || status.value.startsWith("جارٍ الاتصال") ||
            status.value == "متصل — Tor جاهز") return
        if (UnderwaterState.read(ctx.applicationContext).torRunning) return
        val appCtx = ctx.applicationContext
        val torrc = TorService.getTorrc(appCtx)
        val dataDir = File(appCtx.filesDir, "tor-data").apply { mkdirs() }
        // تُبنى سطراً بسطر — الاستيفاء داخل """...""" مع trimIndent يترك
        // مسافات بادئة غير متسقة عند إدخال قيمة متعددة الأسطر.
        val torrcLines = mutableListOf("DataDirectory ${dataDir.absolutePath}")
        for (id in 1..MAX_TABS) torrcLines += "SocksPort ${tabTorPort(id)}"
        torrcLines += "Log notice file ${File(dataDir, "tor.log").absolutePath}"
        torrcLines += "RunAsDaemon 0"
        torrcLines += "ClientOnly 1"
        torrcLines += "AvoidDiskWrites 1"
        torrc.writeText(torrcLines.joinToString("\n"))
        torrcPath.value = torrc.absolutePath
        Log.i(TAG, "torrc written to ${torrc.absolutePath}")
        registerReceivers(appCtx)
        status.value = "جارٍ التشغيل…"
        lastError.value = ""
        appCtx.startService(Intent(appCtx, TorService::class.java).setAction(TorService.ACTION_START))
    }

    fun stopTor(ctx: Context) {
        ctx.applicationContext.startService(
            Intent(ctx.applicationContext, TorService::class.java).setAction(TorService.ACTION_STOP)
        )
        status.value = "جارٍ الإيقاف…"
        UnderwaterState.update(ctx.applicationContext) { it.copy(torRunning = false) }
    }

    /** يجلب IP الخروج عبر كل منفذ SOCKS على حدة (بدون متصفح) — يثبت
     * عزل المنافذ في Tor نفسه قبل اختبار GeckoView. */
    fun testSocksPorts(scope: CoroutineScope) {
        scope.launch(Dispatchers.IO) {
            val result = mutableMapOf<Int, String>()
            for (id in 1..MAX_TABS) {
                val port = tabTorPort(id)
                result[port] = IpCheck.fetchViaSocks("127.0.0.1", port) ?: "فشل"
            }
            ipByPort.value = result
        }
    }
}
