package com.abd.underwater

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * ثيم فايرفوكس (v1.4) — لوحتا ألوان فايرفوكس أندرويد
 * الحقيقيتان، مربوطتان بإعداد المظهر الموجود أصلاً (نظام /
 * فاتح / داكن) في AppSettings.theme، فيغيّر خيار «التخصيص»
 * التطبيق كله فعلاً. لا إعداد مظهر جديد هنا — إعادة
 * استخدام لإعداد v1.3 نفسه.
 *
 * الفاتح: خلفية #F9F9FB، سطح أبيض #FFFFFF، نص #15141A،
 * نص ثانوي #5B5B66، فواصل #E0E0E6.
 * الداكن: خلفية #2B2A33، سطح #42414D، نص #FBFBFE،
 * نص ثانوي #CFCFD8، فواصل #52525E.
 * المشترك: أزرق فايرفوكس #0060DF، بنفسجي فايرفوكس #9059FF
 * (زر + والشارة الاحترافية)، أخضر نجاح #2E7D32،
 * كهرماني تحذير #B26A00.
 */
object FirefoxColors {
    val LightBackground = Color(0xFFF9F9FB)
    val LightSurface = Color(0xFFFFFFFF)
    val LightSurfaceVariant = Color(0xFFFFFFFF)
    val LightOnSurface = Color(0xFF15141A)
    val LightSecondaryText = Color(0xFF5B5B66)
    val LightDivider = Color(0xFFE0E0E6)
    val DarkBackground = Color(0xFF2B2A33)
    val DarkSurface = Color(0xFF42414D)
    val DarkSurfaceVariant = Color(0xFF42414D)
    val DarkOnSurface = Color(0xFFFBFBFE)
    val DarkSecondaryText = Color(0xFFCFCFD8)
    val DarkDivider = Color(0xFF52525E)
    val FirefoxBlue = Color(0xFF0060DF)
    val FirefoxBlueDark = Color(0xFF0090ED)
    val FirefoxPurple = Color(0xFF9059FF)
    val FirefoxPurpleDark = Color(0xFFB79CFF)
    val SuccessGreen = Color(0xFF2E7D32)
    val WarningAmber = Color(0xFFB26A00)
}

internal fun firefoxLightScheme() = lightColorScheme(
    primary = FirefoxColors.FirefoxBlue,
    onPrimary = Color.White,
    secondary = FirefoxColors.FirefoxPurple,
    onSecondary = Color.White,
    background = FirefoxColors.LightBackground,
    onBackground = FirefoxColors.LightOnSurface,
    surface = FirefoxColors.LightSurface,
    onSurface = FirefoxColors.LightOnSurface,
    surfaceVariant = FirefoxColors.LightSurfaceVariant,
    onSurfaceVariant = FirefoxColors.LightSecondaryText,
    outline = FirefoxColors.LightDivider
)

internal fun firefoxDarkScheme() = darkColorScheme(
    primary = FirefoxColors.FirefoxBlueDark,
    onPrimary = Color.White,
    secondary = FirefoxColors.FirefoxPurpleDark,
    onSecondary = Color(0xFF1B1B1B),
    background = FirefoxColors.DarkBackground,
    onBackground = FirefoxColors.DarkOnSurface,
    surface = FirefoxColors.DarkSurface,
    onSurface = FirefoxColors.DarkOnSurface,
    surfaceVariant = FirefoxColors.DarkSurfaceVariant,
    onSurfaceVariant = FirefoxColors.DarkSecondaryText,
    outline = FirefoxColors.DarkDivider
)

internal fun firefoxShapes() = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp)
)

/** أنماط نص فايرفوكس: عناوين 16sp متوسطة، عناوين فرعية
 * 14sp، نص 14sp — مضروبة في مقياس نص المدير (إعداد
 * إمكانية الوصول) عند تمريره. */
internal fun firefoxTypography(scale: Float): Typography {
    val base = Typography()
    return Typography(
        headlineMedium = base.headlineMedium.copy(fontSize = 22.sp * scale),
        headlineSmall = base.headlineSmall.copy(fontSize = 18.sp * scale),
        titleLarge = base.titleLarge.copy(fontSize = 18.sp * scale, fontWeight = FontWeight.Medium),
        titleMedium = base.titleMedium.copy(fontSize = 16.sp * scale, fontWeight = FontWeight.Medium),
        titleSmall = base.titleSmall.copy(fontSize = 15.sp * scale, fontWeight = FontWeight.Medium),
        bodyLarge = base.bodyLarge.copy(fontSize = 15.sp * scale),
        bodyMedium = base.bodyMedium.copy(fontSize = 14.sp * scale),
        bodySmall = base.bodySmall.copy(fontSize = 13.sp * scale),
        labelLarge = base.labelLarge.copy(fontSize = 14.sp * scale, fontWeight = FontWeight.Medium),
        labelMedium = base.labelMedium.copy(fontSize = 13.sp * scale),
        labelSmall = base.labelSmall.copy(fontSize = 12.sp * scale)
    )
}

/** غلاف الثيم: ألوان فايرفوكس + أشكال مستديرة 16dp للبطاقات
 * و24dp للورقة السفلية + أنماط النص أعلاه. */
@Composable
fun FirefoxTheme(
    darkTheme: Boolean,
    textScale: Float = 1f,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) firefoxDarkScheme() else firefoxLightScheme(),
        typography = firefoxTypography(textScale),
        shapes = firefoxShapes(),
        content = content
    )
}

/** شارة عدّاد التبويبات بأسلوب فايرفوكس (v1.9): مربع
 * مستدير 8dp بخلفية سطح ثانوية يحمل العدّاد («3/6») —
 * بديل نص «3/6» العاري في v1.4–v1.8. */
@Composable
fun FirefoxTabCountBadge(countText: String) {
    Box(
        Modifier.background(
            MaterialTheme.colorScheme.surfaceVariant,
            RoundedCornerShape(8.dp)
        ).padding(horizontal = 10.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(countText, style = MaterialTheme.typography.titleMedium)
    }
}

/** عنوان قسم بأسلوب فايرفوكس (v1.9): أيقونة متجهة زرقاء +
 * عنوان + فاصل — يوحّد عناوين أقسام الإعدادات والمدير
 * والمتجر بدل نصوص عناوين مبعثرة بلا فاصل. */
@Composable
fun FirefoxSectionHeader(title: String, icon: ImageVector? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (icon != null) {
                Icon(
                    icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
            Text(title, style = MaterialTheme.typography.titleMedium)
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
    }
}

/** صف قائمة بأسلوب فايرفوكس: أيقونة متجهة + عنوان + وصف
 * رمادي + محتوى لاحق (حبة تبديل أو سهم). النقرة اختيارية.
 * v1.9: الأيقونة ImageVector بدل حرف نصي (★/◍/⌕…) — الحروف
 * النصية كانت تعتمد على الخط وتظهر بأحجام غير متسقة. */
@Composable
fun FirefoxMenuRow(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    onClick: (() -> Unit)?,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        Modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(end = 12.dp).size(24.dp)
        )
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (!subtitle.isNullOrBlank()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (trailing != null) trailing()
    }
}

/** حبة تبديل بأسلوب فايرفوكس: «Off» رمادية أو «مفعّل» زرقاء. */
@Composable
fun FirefoxTogglePill(checked: Boolean, onClick: () -> Unit) {
    val bg = if (checked) FirefoxColors.FirefoxBlue
    else MaterialTheme.colorScheme.surfaceVariant
    val fg = if (checked) Color.White else MaterialTheme.colorScheme.onSurface
    Box(
        Modifier.background(bg, RoundedCornerShape(50))
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            if (checked) "مفعّل" else "Off",
            color = fg,
            style = MaterialTheme.typography.labelLarge
        )
    }
}

/** زر فعل في صف أفعال القائمة: أيقونة فوق تسمية، بأسلوب
 * صف رجوع/تقدم/مشاركة/تحديث في فايرفوكس. v1.9: أيقونة
 * متجهة بدل حرف نصي (←/→/↗/↻…). */
@Composable
fun FirefoxMenuAction(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Column(
        Modifier.clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        val color = if (enabled) MaterialTheme.colorScheme.onSurface
        else MaterialTheme.colorScheme.onSurfaceVariant
        Icon(icon, contentDescription = label, tint = color, modifier = Modifier.size(24.dp))
        Text(label, style = MaterialTheme.typography.bodySmall, color = color)
    }
}
