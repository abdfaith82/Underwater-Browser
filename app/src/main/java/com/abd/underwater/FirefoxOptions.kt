package com.abd.underwater

import android.content.Context

/**
 * خيارات فايرفوكس على مستوى المحرك (GeckoView).
 *
 * حدّ صادق: GeckoView هو محرك فايرفوكس فقط، وليس تطبيق فايرفوكس —
 * فلا Sync ولا متجر إضافات ولا Pocket UI ولا Firefox View ولا مدير
 * كلمات المرور المدمج؛ هذه ميزات تطبيق فايرفوكس نفسه ولا يمكن
 * تفعيلها بتفضيلات. ما هنا هو كل خيار حقيقي على مستوى المحرك،
 * وكل اسم تفضيل أدناه اسم فايرفوكس الحقيقي.
 *
 * التخزين: SharedPreferences «firefox_options» تقرأها كل عملية
 * (المدير وعمليات التبويبات) من الملف عند فتح التبويب. تفضيلات
 * ملف الإعداد YAML تُقرأ عند إنشاء المحرك فقط، لذلك تسري
 * التغييرات عند فتح التبويب التالي — لا على التبويبات المفتوحة.
 */
data class FirefoxOptions(
    val resistFingerprinting: Boolean = true,
    val trackingProtection: Boolean = true,
    val httpsOnly: Boolean = true,
    val doNotTrack: Boolean = true,
    val rejectThirdPartyCookies: Boolean = true,
    val blockWebRtc: Boolean = true,
    val disableTelemetry: Boolean = true,
    val blockAutoplay: Boolean = true,
    val disablePocket: Boolean = true,
    val safeBrowsing: Boolean = true,
    val readerMode: Boolean = true,
    val javaScript: Boolean = true,
    val privateMode: Boolean = false,
    val desktopUa: Boolean = false,
    val suspendMedia: Boolean = false
) {
    /** الوضع الاحترافي يفرض كل حماية تشغيلها (لا يفرض JavaScript
     * ولا الوضع الخاص ولا وكيل سطح المكتب — هذه خيار المستخدم). */
    fun forcedProfessional(): FirefoxOptions = copy(
        resistFingerprinting = true,
        trackingProtection = true,
        httpsOnly = true,
        doNotTrack = true,
        rejectThirdPartyCookies = true,
        blockWebRtc = true,
        disableTelemetry = true,
        blockAutoplay = true,
        disablePocket = true,
        safeBrowsing = true,
        readerMode = true
    )

    /** أسطر YAML (بمسافات صريحة) تُلحق بملف إعداد المحرك. */
    fun toYamlLines(): List<String> = listOf(
        "  privacy.resistFingerprinting: $resistFingerprinting",
        "  privacy.trackingprotection.enabled: $trackingProtection",
        "  dom.security.https_only_mode: $httpsOnly",
        "  privacy.donottrackheader.enabled: $doNotTrack",
        "  network.cookie.cookieBehavior: ${if (rejectThirdPartyCookies) 1 else 0}",
        "  media.peerconnection.enabled: ${!blockWebRtc}",
        "  toolkit.telemetry.enabled: ${!disableTelemetry}",
        "  datareporting.healthreport.uploadEnabled: ${!disableTelemetry}",
        "  media.autoplay.default: ${if (blockAutoplay) 1 else 0}",
        "  extensions.pocket.enabled: ${!disablePocket}",
        "  browser.safebrowsing.malware.enabled: $safeBrowsing",
        "  browser.safebrowsing.phishing.enabled: $safeBrowsing",
        "  reader.parse-on-load.enabled: $readerMode"
    )

    companion object {
        private const val PREFS = "firefox_options"

        fun load(ctx: Context): FirefoxOptions {
            val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            return FirefoxOptions(
                resistFingerprinting = p.getBoolean("resistFingerprinting", true),
                trackingProtection = p.getBoolean("trackingProtection", true),
                httpsOnly = p.getBoolean("httpsOnly", true),
                doNotTrack = p.getBoolean("doNotTrack", true),
                rejectThirdPartyCookies = p.getBoolean("rejectThirdPartyCookies", true),
                blockWebRtc = p.getBoolean("blockWebRtc", true),
                disableTelemetry = p.getBoolean("disableTelemetry", true),
                blockAutoplay = p.getBoolean("blockAutoplay", true),
                disablePocket = p.getBoolean("disablePocket", true),
                safeBrowsing = p.getBoolean("safeBrowsing", true),
                readerMode = p.getBoolean("readerMode", true),
                javaScript = p.getBoolean("javaScript", true),
                privateMode = p.getBoolean("privateMode", false),
                desktopUa = p.getBoolean("desktopUa", false),
                suspendMedia = p.getBoolean("suspendMedia", false)
            )
        }

        fun save(ctx: Context, o: FirefoxOptions) {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean("resistFingerprinting", o.resistFingerprinting)
                .putBoolean("trackingProtection", o.trackingProtection)
                .putBoolean("httpsOnly", o.httpsOnly)
                .putBoolean("doNotTrack", o.doNotTrack)
                .putBoolean("rejectThirdPartyCookies", o.rejectThirdPartyCookies)
                .putBoolean("blockWebRtc", o.blockWebRtc)
                .putBoolean("disableTelemetry", o.disableTelemetry)
                .putBoolean("blockAutoplay", o.blockAutoplay)
                .putBoolean("disablePocket", o.disablePocket)
                .putBoolean("safeBrowsing", o.safeBrowsing)
                .putBoolean("readerMode", o.readerMode)
                .putBoolean("javaScript", o.javaScript)
                .putBoolean("privateMode", o.privateMode)
                .putBoolean("desktopUa", o.desktopUa)
                .putBoolean("suspendMedia", o.suspendMedia)
                .apply()
        }
    }
}
