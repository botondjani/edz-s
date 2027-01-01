package hu.edzes.ui

import hu.edzes.prefs
import androidx.core.view.WindowCompat
import androidx.core.content.edit
import androidx.compose.ui.platform.LocalView
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.LocalOverscrollFactory
import android.content.Context
import android.app.Activity
import androidx.compose.material3.contentColorFor
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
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

// A gombok sötétkékek, mert a többi szín a sportoké: a narancs mindig futást jelent.
private val Dark = darkColorScheme(
    primary = Color(0xFF9CCBFF), onPrimary = Color(0xFF05223F), primaryContainer = Color(0xFF1E3F66), onPrimaryContainer = Color(0xFFD6E8FF),
    secondary = Color(0xFF9FB6D1), onSecondary = Color(0xFF0C1A2B), secondaryContainer = Color(0xFF223954), onSecondaryContainer = Color(0xFFDCE9F8),
    tertiary = Color(0xFFFFC857), onTertiary = Color(0xFF2B1D00), tertiaryContainer = Color(0xFF3D3011), onTertiaryContainer = Color(0xFFFFE6AE),
    background = Color(0xFF0A111B), onBackground = Color(0xFFEDF3FA), surface = Color(0xFF0A111B), onSurface = Color(0xFFEDF3FA),
    surfaceVariant = Color(0xFF1E2B3B), onSurfaceVariant = Color(0xFFB6C5D6), outline = Color(0xFF94A5B8), outlineVariant = Color(0xFF2E3E51),
    surfaceContainerLowest = Color(0xFF070C14), surfaceContainerLow = Color(0xFF101926), surfaceContainer = Color(0xFF141F2D),
    surfaceContainerHigh = Color(0xFF1A2737), surfaceContainerHighest = Color(0xFF223142),
    error = Color(0xFFFF8A80), onError = Color(0xFF3A0500), errorContainer = Color(0xFF5A1A14), onErrorContainer = Color(0xFFFFDAD5),
)
private val Light = lightColorScheme(
    primary = Color(0xFF173A63), onPrimary = Color.White, primaryContainer = Color(0xFFCFE2F8), onPrimaryContainer = Color(0xFF0B2442),
    secondary = Color(0xFF3F566F), onSecondary = Color.White, secondaryContainer = Color(0xFFD3E4F7), onSecondaryContainer = Color(0xFF10263F),
    tertiary = Color(0xFF7D5800), onTertiary = Color.White, tertiaryContainer = Color(0xFFFFE3A8), onTertiaryContainer = Color(0xFF2B1D00),
    background = Color(0xFFEDF3F9), onBackground = Color(0xFF0E1824), surface = Color(0xFFEDF3F9), onSurface = Color(0xFF0E1824),
    surfaceVariant = Color(0xFFDCE6F0), onSurfaceVariant = Color(0xFF40505F), outline = Color(0xFF566676), outlineVariant = Color(0xFFC6D3E0),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF9FBFD), surfaceContainer = Color.White,
    surfaceContainerHigh = Color(0xFFE6EEF6), surfaceContainerHighest = Color(0xFFDCE6F0),
    error = Color(0xFFB3261E), onError = Color.White, errorContainer = Color(0xFFFFDAD5), onErrorContainer = Color(0xFF410002),
)

/** A verseny kártyája és widgetjei: sötétkék víz, rajta a három sport világos színei. Mindkét módban ugyanaz. */
val RaceBlue = Color(0xFF10284A)
/** Az éjszaka kártyája. */
val NightBlue = Color(0xFF26265E)

/** Azonos szélességű számjegyek, hogy a másodpercek futása ne ugráltassa a szöveget. */
private const val TNUM = "tnum"

/** Rajtszámokra emlékeztető, keskenyebb betű a címekhez és a számokhoz (docs/barlow-OFL.txt); a folyó szöveg a telefon betűje marad. */
private val Barlow = FontFamily(Font(R.font.barlow_semibold, FontWeight.SemiBold), Font(R.font.barlow_bold, FontWeight.Bold))

private val Type = Typography().run {
    fun TextStyle.head(size: Int, line: Int, weight: FontWeight = FontWeight.Bold) =
        copy(fontFamily = Barlow, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp, letterSpacing = 0.sp, fontFeatureSettings = TNUM)
    copy(
        headlineLarge = headlineLarge.head(36, 42), headlineMedium = headlineMedium.head(30, 36), headlineSmall = headlineSmall.head(26, 32),
        titleLarge = titleLarge.head(23, 28), titleMedium = titleMedium.head(18, 24, FontWeight.SemiBold), titleSmall = titleSmall.head(16, 21, FontWeight.SemiBold),
        // Az alapértelmezettnél nagyobb apró betűk, hogy edzés közben és mozgásban is olvasható legyen.
        bodyLarge = bodyLarge.copy(letterSpacing = 0.1.sp, fontFeatureSettings = TNUM),
        bodyMedium = bodyMedium.copy(fontSize = 15.sp, lineHeight = 21.sp, letterSpacing = 0.1.sp, fontFeatureSettings = TNUM),
        bodySmall = bodySmall.copy(fontSize = 14.sp, lineHeight = 19.sp, letterSpacing = 0.1.sp, fontFeatureSettings = TNUM),
        labelLarge = labelLarge.copy(fontSize = 15.sp),
        labelMedium = labelMedium.copy(fontSize = 13.sp, letterSpacing = 0.1.sp),
        labelSmall = labelSmall.copy(fontSize = 12.sp, letterSpacing = 0.1.sp),
    )
}

fun numberStyle(sizeSp: Int) = TextStyle(fontFamily = Barlow, fontSize = (sizeSp * 1.1f).sp, lineHeight = (sizeSp * 1.15f).sp, fontWeight = FontWeight.Bold, fontFeatureSettings = TNUM)

/** A választott megjelenés: "" = ahogy a telefon, "light" vagy "dark". Induláskor az App tölti be. */
object Look {
    var mode by mutableStateOf("")
    fun choose(ctx: Context, new: String) { mode = new; ctx.prefs.edit { putString("theme", new) } }
}

@Composable
fun isDark() = when (Look.mode) { "dark" -> true; "light" -> false; else -> isSystemInDarkTheme() }

@Composable
fun EdzesTheme(content: @Composable () -> Unit) {
    val dark = isDark()
    // Az állapotsor ikonjai az app választott módját kövessék, ne a telefonét.
    val view = LocalView.current
    (view.context as? Activity)?.window?.let { w ->
        SideEffect { WindowCompat.getInsetsController(w, view).run { isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark } }
    }
    MaterialTheme(
        colorScheme = if (dark) Dark else Light, typography = Type,
        shapes = Shapes(small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(20.dp), large = RoundedCornerShape(20.dp)),
    ) {
        CompositionLocalProvider(LocalOverscrollFactory provides RubberFactory) { Surface(color = MaterialTheme.colorScheme.background, content = content) }
    }
}

/** Minden sportnak saját színe van, ugyanaz az egész appban és a widgeteken. */
@Composable
fun sportColor(sport: String, dark: Boolean = isDark()): Color = if (dark) when (sport) {
    "run" -> Color(0xFFFF7A4D); "bike" -> Color(0xFF5AACFF); "indoor" -> Color(0xFFFF86B5); "swim" -> Color(0xFF2FCBD1); "strength" -> Color(0xFFB59BFF)
    "football" -> Color(0xFF5BD37A); "walk" -> Color(0xFFB2CF57); "hiit" -> Color(0xFFFFC857); else -> Color(0xFF9FB2C6)
} else when (sport) {
    "run" -> Color(0xFFD4400D); "bike" -> Color(0xFF1467D2); "indoor" -> Color(0xFFC02F7C); "swim" -> Color(0xFF007F8C); "strength" -> Color(0xFF6B41DB)
    "football" -> Color(0xFF157F3C); "walk" -> Color(0xFF5A7510); "hiit" -> Color(0xFF946200); else -> Color(0xFF4A5C72)
}

/** Szöveg és ikon a teli sportszínen: világos módban fehér, sötétben majdnem fekete. */
val onSport @Composable get() = MaterialTheme.colorScheme.surfaceContainerLowest

@DrawableRes
fun sportIcon(sport: String): Int = when (sport) {
    "run" -> R.drawable.ic_run; "bike" -> R.drawable.ic_bike; "indoor" -> R.drawable.ic_indoor; "swim" -> R.drawable.ic_swim; "strength" -> R.drawable.ic_strength
    "walk" -> R.drawable.ic_walk; "football" -> R.drawable.ic_football; "hiit" -> R.drawable.ic_hiit; else -> R.drawable.ic_other
}

@Composable
fun Glyph(@DrawableRes id: Int, description: String?, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current) =
    Icon(painterResource(id), description, modifier, tint)

/** A sport ikonja a színével árnyalt körben; filled: teli kör (elvégzett). */
@Composable
fun SportBadge(sport: String, size: Dp = 44.dp, filled: Boolean = false) {
    val color = sportColor(sport)
    Box(Modifier.size(size).clip(CircleShape).background(if (filled) color else color.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
        Glyph(sportIcon(sport), null, Modifier.size(size * 0.55f), if (filled) onSport else color)
    }
}

@Composable
fun Panel(modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.surfaceContainer, contentColor: Color = contentColorFor(color), content: @Composable ColumnScope.() -> Unit) =
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = color, contentColor = contentColor) { Column(Modifier.padding(16.dp), content = content) }

/** Egy szám a mértékegységével és felirattal. */
@Composable
fun Stat(label: String, value: String, modifier: Modifier = Modifier, sizeSp: Int = 26, color: Color = LocalContentColor.current) = Column(modifier) {
    Text(value, style = numberStyle(sizeSp), color = color, maxLines = 1, softWrap = false)
    Text(label, style = MaterialTheme.typography.labelMedium, color = LocalContentColor.current.copy(alpha = 0.75f))
}

/** Három egyforma oszlop, hogy az egymás alatti sorok számai egy vonalban álljanak. */
@Composable
fun StatRow(vararg stats: Pair<String, String>, modifier: Modifier = Modifier, sizeSp: Int = 26) = Row(modifier.fillMaxWidth()) {
    stats.forEach { (label, value) -> Stat(label, value, Modifier.weight(1f).padding(end = 8.dp), sizeSp) }
    repeat(3 - stats.size) { Spacer(Modifier.weight(1f)) }
}

/** Mellékművelet szöveges gombként: a betűje a kártya többi szövegével egy vonalban kezdődik. */
@Composable
fun LinkButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, color: Color = MaterialTheme.colorScheme.primary, onClick: () -> Unit) =
    TextButton(onClick, modifier.defaultMinSize(minWidth = 1.dp), enabled, contentPadding = PaddingValues(0.dp), colors = ButtonDefaults.textButtonColors(contentColor = color)) { Text(text) }

/** Mellékműveletek egymás mellett, kis helyen több sorban. */
@Composable
fun Links(modifier: Modifier = Modifier, content: @Composable FlowRowScope.() -> Unit) = FlowRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp), content = content)
