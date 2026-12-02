package com.abd.underwater

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * سجل آخر انهيار — محلي فقط، لا يُرفع ولا يُرسل لأي مكان.
 *
 * يُثبَّت معالج الاستثناءات غير المعالجة مبكراً في MainActivity
 * وTabActivity، فيكتب تتبع المكدس + الوقت في
 * filesDir/underwater_crash.txt (آخر انهيار فقط، يُستبدل كل مرة)،
 * ثم يسلَّم للمعالج الافتراضي حتى ينهار التطبيق كالمعتاد — الهدف
 * التشخيص فقط، لا إخفاء الانهيار.
 */
object CrashLog {
    private const val FILE_NAME = "underwater_crash.txt"

    @Volatile
    private var installed = false
    private var previous: Thread.UncaughtExceptionHandler? = null

    fun install(ctx: Context) {
        if (installed) return
        installed = true
        val appCtx = ctx.applicationContext
        previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, ex ->
            runCatching { File(appCtx.filesDir, FILE_NAME).writeText(format(thread, ex)) }
            val prev = previous
            if (prev != null) prev.uncaughtException(thread, ex)
            else android.os.Process.killProcess(android.os.Process.myPid())
        }
    }

    /** يكتب انهياراً معروفاً (مثل فشل إنشاء المحرك) فوراً، دون انتظار
     * معالج الاستثناءات — يُستخدم في شاشة الخطأ الآمنة. */
    fun record(ctx: Context, label: String, ex: Throwable) {
        runCatching {
            val thread = Thread.currentThread()
            val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
            val text = buildString {
                appendLine("Underwater $label $stamp thread=${thread.name}")
                appendLine(ex.toString())
                ex.stackTrace.take(25).forEach { appendLine("  at $it") }
                ex.cause?.let { appendLine("Caused by: $it") }
            }
            File(ctx.applicationContext.filesDir, FILE_NAME).writeText(text)
        }
    }

    fun readLast(ctx: Context): String = runCatching {
        val f = File(ctx.filesDir, FILE_NAME)
        if (f.exists()) f.readText() else ""
    }.getOrDefault("")

    fun clear(ctx: Context) {
        runCatching { File(ctx.filesDir, FILE_NAME).delete() }
    }

    private fun format(thread: Thread, ex: Throwable): String {
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        return buildString {
            appendLine("Underwater crash $stamp thread=${thread.name}")
            appendLine(ex.toString())
            ex.stackTrace.take(25).forEach { appendLine("  at $it") }
            ex.cause?.let { appendLine("Caused by: $it") }
        }
    }
}
