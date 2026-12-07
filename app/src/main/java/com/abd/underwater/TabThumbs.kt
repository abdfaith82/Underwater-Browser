package com.abd.underwater

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.io.FileOutputStream

/** لقطات التبويبات الحيّة (v1.7).
 *
 * الآلية: كل تبويب يعمل في عملية أندرويد منفصلة، لكن كل
 * العمليات تشترك في filesDir نفسه. عند مغادرة التبويب
 * (onPause) يلتقط GeckoView نفسه لقطة عبر
 * `GeckoView.capturePixels()` (موجودة في GeckoView 141 —
 * على GeckoView لا على GeckoSession) ويحفظها هنا مصغّرة؛
 * ومدير التبويبات (عملية أخرى) يقرأ الصورة من الملف نفسه
 * ويعرضها على بطاقة التبويب. فشل الالتقاط لا يكسر شيئاً —
 * البطاقة تعود لعرض العنوان والرابط كما قبل.
 *
 * الحجم: عرض 360 بكسل، PNG — نحو 100–200 كيلوبايت للقطة. */
object TabThumbs {
    private const val DIR = "thumbs"
    private const val MAX_WIDTH = 360

    fun thumbFile(ctx: Context, tabId: Int): File =
        File(File(ctx.filesDir, DIR), "tab_$tabId.png")

    fun saveThumb(ctx: Context, tabId: Int, bmp: Bitmap) {
        runCatching {
            val dir = File(ctx.filesDir, DIR).apply { mkdirs() }
            val scaled = if (bmp.width > MAX_WIDTH) {
                val h = (bmp.height * MAX_WIDTH / bmp.width).coerceAtLeast(1)
                Bitmap.createScaledBitmap(bmp, MAX_WIDTH, h, true)
            } else bmp
            FileOutputStream(thumbFile(ctx, tabId)).use { out ->
                scaled.compress(Bitmap.CompressFormat.PNG, 90, out)
            }
            if (scaled !== bmp) runCatching { scaled.recycle() }
        }
    }

    fun loadThumb(ctx: Context, tabId: Int): Bitmap? {
        val f = thumbFile(ctx, tabId)
        if (!f.exists()) return null
        return runCatching { BitmapFactory.decodeFile(f.absolutePath) }.getOrNull()
    }

    fun hasThumb(ctx: Context, tabId: Int): Boolean = thumbFile(ctx, tabId).exists()

    fun deleteThumb(ctx: Context, tabId: Int) {
        runCatching { thumbFile(ctx, tabId).delete() }
    }
}
