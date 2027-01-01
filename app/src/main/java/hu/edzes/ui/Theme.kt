package hu.edzes.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import hu.edzes.R

private val Dark = darkColorScheme(
    primary = Color(0xFFFF7A4D), onPrimary = Color(0xFF240A00), primaryContainer = Color(0xFF4A2114), onPrimaryContainer = Color(0xFFFFDBCF),
    secondary = Color(0xFF9FB2C6), onSecondary = Color(0xFF0E1822), secondaryContainer = Color(0xFF26313D), onSecondaryContainer = Color(0xFFDCE6F0),
    tertiary = Color(0xFFFFC857), onTertiary = Color(0xFF2B1D00), tertiaryContainer = Color(0xFF3D3011), onTertiaryContainer = Color(0xFFFFE6AE),
    background = Color(0xFF0C1014), onBackground = Color(0xFFEEF2F6), surface = Color(0xFF0C1014), onSurface = Color(0xFFEEF2F6),
    surfaceVariant = Color(0xFF202832), onSurfaceVariant = Color(0xFFB4C0CC), outline = Color(0xFF93A0AE), outlineVariant = Color(0xFF313C48),
    surfaceContainerLowest = Color(0xFF090C10), surfaceContainerLow = Color(0xFF12181E), surfaceContainer = Color(0xFF161C23),
    surfaceContainerHigh = Color(0xFF1C242C), surfaceContainerHighest = Color(0xFF242D37),
    error = Color(0xFFFF8A80), onError = Color(0xFF3A0500), errorContainer = Color(0xFF5A1A14), onErrorContainer = Color(0xFFFFDAD5),
)
private val Light = lightColorScheme(
    primary = Color(0xFFC63D12), onPrimary = Color.White, primaryContainer = Color(0xFFFFDCCF), onPrimaryContainer = Color(0xFF3D1100),
    secondary = Color(0xFF45566A), onSecondary = Color.White, secondaryContainer = Color(0xFFDDE5EE), onSecondaryContainer = Color(0xFF16222F),
    tertiary = Color(0xFF7D5800), onTertiary = Color.White, tertiaryContainer = Color(0xFFFFE9BD), onTertiaryContainer = Color(0xFF2B1D00),
    background = Color(0xFFF1F4F7), onBackground = Color(0xFF11161C), surface = Color(0xFFF1F4F7), onSurface = Color(0xFF11161C),
    surfaceVariant = Color(0xFFE1E7ED), onSurfaceVariant = Color(0xFF46525F), outline = Color(0xFF5E6A77), outlineVariant = Color(0xFFCBD4DD),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFFAFBFC), surfaceContainer = Color.White,
    surfaceContainerHigh = Color(0xFFE9EEF3), surfaceContainerHighest = Color(0xFFE1E7ED),
    error = Color(0xFFB3261E), onError = Color.White, errorContainer = Color(0xFFFFDAD5), onErrorContainer = Color(0xFF410002),
)

/** Azonos szélességű számjegyek, hogy a másodpercek futása ne ugráltassa a szöveget. */
private const val TNUM = "tnum"

private val Type = Typography().run {
    copy(
        headlineLarge = headlineLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
        headlineMedium = headlineMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
        headlineSmall = headlineSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.25).sp),
        titleLarge = titleLarge.copy(fontWeight = FontWeight.Bold, fontFeatureSettings = TNUM),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = TNUM),
        titleSmall = titleSmall.copy(fontWeight = FontWeight.SemiBold),
        // Az alapértelmezettnél nagyobb apró betűk, hogy edzés közben és mozgásban is olvasható legyen.
        bodyMedium = bodyMedium.copy(fontSize = 15.sp, lineHeight = 21.sp, fontFeatureSettings = TNUM),
        bodySmall = bodySmall.copy(fontSize = 14.sp, lineHeight = 19.sp, letterSpacing = 0.1.sp, fontFeatureSettings = TNUM),
        labelMedium = labelMedium.copy(fontSize = 13.sp, letterSpacing = 0.2.sp),
        labelSmall = labelSmall.copy(fontSize = 12.sp, letterSpacing = 0.1.sp),
    )
}

fun numberStyle(sizeSp: Int) = TextStyle(fontSize = sizeSp.sp, lineHeight = (sizeSp * 1.05f).sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.03f * sizeSp).sp, fontFeatureSettings = TNUM)

@Composable
fun EdzesTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = if (isSystemInDarkTheme()) Dark else Light, typography = Type,
    shapes = Shapes(small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(20.dp), large = RoundedCornerShape(28.dp)),
) {
    Surface(color = MaterialTheme.colorScheme.background, content = content)
}

/** Minden sportnak saját színe van, ugyanaz az egész appban és a widgeteken. */
@Composable
fun sportColor(sport: String): Color = if (isSystemInDarkTheme()) when (sport) {
    "run" -> Color(0xFFFF7A4D); "bike" -> Color(0xFF5AACFF); "indoor" -> Color(0xFFFF86B5); "swim" -> Color(0xFF2FCBD1); "strength" -> Color(0xFFB59BFF)
    "football" -> Color(0xFF5BD37A); "walk" -> Color(0xFFB2CF57); "hiit" -> Color(0xFFFFC857); else -> Color(0xFF9FB2C6)
} else when (sport) {
    "run" -> Color(0xFFC63D12); "bike" -> Color(0xFF1765C0); "indoor" -> Color(0xFFA8326E); "swim" -> Color(0xFF0A757B); "strength" -> Color(0xFF6440CC)
    "football" -> Color(0xFF1B7A3A); "walk" -> Color(0xFF566F12); "hiit" -> Color(0xFF7D5800); else -> Color(0xFF45566A)
}

@DrawableRes
fun sportIcon(sport: String): Int = when (sport) {
    "run" -> R.drawable.ic_run; "bike" -> R.drawable.ic_bike; "indoor" -> R.drawable.ic_indoor; "swim" -> R.drawable.ic_swim; "strength" -> R.drawable.ic_strength
    "walk" -> R.drawable.ic_walk; "football" -> R.drawable.ic_football; "hiit" -> R.drawable.ic_hiit; else -> R.drawable.ic_other
}

@Composable
fun Glyph(@DrawableRes id: Int, description: String?, modifier: Modifier = Modifier, tint: Color = MaterialTheme.colorScheme.onSurface) =
    Icon(painterResource(id), description, modifier, tint)

/** A sport ikonja a színével árnyalt körben; filled: teli kör (elvégzett). */
@Composable
fun SportBadge(sport: String, size: Dp = 44.dp, filled: Boolean = false) {
    val color = sportColor(sport)
    Box(Modifier.size(size).clip(CircleShape).background(if (filled) color else color.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
        Glyph(sportIcon(sport), null, Modifier.size(size * 0.55f), if (filled) MaterialTheme.colorScheme.background else color)
    }
}

@Composable
fun Panel(modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.surfaceContainer, content: @Composable ColumnScope.() -> Unit) =
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = color) { Column(Modifier.padding(16.dp), content = content) }

/** Egy szám a mértékegységével és felirattal. */
@Composable
fun Stat(label: String, value: String, modifier: Modifier = Modifier, sizeSp: Int = 26, color: Color = MaterialTheme.colorScheme.onSurface) = Column(modifier) {
    Text(value, style = numberStyle(sizeSp), color = color, maxLines = 1)
    Row { Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.outline) }
}
