package hu.edzes.ui

import hu.edzes.model.axis
import hu.edzes.model.HOUR_STEPS
import hu.edzes.model.DECIMAL_STEPS
import hu.edzes.model.Axis
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import hu.edzes.model.zoneFrom
import kotlin.math.ceil
import kotlin.math.roundToInt
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.drawscope.clipRect
import hu.edzes.model.Tour
import hu.edzes.model.kmText

/** Zónaszínek, index = zóna (0 = Z1 alatt). */
val ZONE_COLORS = listOf(Color(0xFF9E9E9E), Color(0xFF42A5F5), Color(0xFF66BB6A), Color(0xFFFFCA28), Color(0xFFFF7043), Color(0xFFE53935))

/**
 * Egy diagram kerete: oldalt az értékek, alul az idő beosztása, halvány vízszintes vonalakkal.
 * xLabels: hol (0–1) és mi álljon alul. A draw a rajzterületen belül kapja meg, melyik érték milyen magasra esik.
 */
@Composable
fun Plot(
    axis: Axis, yLabel: (Double) -> String, xLabels: List<Pair<Float, String>>, height: Dp = 120.dp, invert: Boolean = false,
    onTap: ((Float) -> Unit)? = null, draw: DrawScope.(y: (Double) -> Float) -> Unit,
) {
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.outline)
    val grid = MaterialTheme.colorScheme.outlineVariant
    val values = axis.ticks.map { measurer.measure(yLabel(it), style) }
    val times = xLabels.map { (at, text) -> at to measurer.measure(text, style) }
    val line = values[0].size.height
    val left = with(LocalDensity.current) { values.maxOf { it.size.width } + 8.dp.toPx() }
    val total = height + with(LocalDensity.current) { (line * 1.5f).toDp() } + 4.dp
    val tap by rememberUpdatedState(onTap)
    Canvas(
        Modifier.padding(vertical = 4.dp).fillMaxWidth().height(total).then(
            if (onTap == null) Modifier else Modifier.pointerInput(left) { detectTapGestures { p -> tap?.invoke(((p.x - left) / (size.width - left)).coerceIn(0f, 1f)) } },
        ),
    ) {
        val top = line / 2f
        val bottom = line + 4.dp.toPx()
        val h = size.height - top - bottom
        fun y(v: Double) = (h * ((v - axis.lo) / (axis.hi - axis.lo)).let { if (invert) it else 1 - it }).toFloat()
        axis.ticks.forEachIndexed { i, v ->
            drawLine(grid, Offset(left, top + y(v)), Offset(size.width, top + y(v)), 1f)
            drawText(values[i], topLeft = Offset(left - 8.dp.toPx() - values[i].size.width, top + y(v) - line / 2f))
        }
        // Jobbról balra: a legfrissebb felirat mindig látszik, ami nagy betűnél ráérne, az kimarad.
        var free = Float.MAX_VALUE
        for ((at, text) in times.sortedByDescending { it.first }) {
            val w = text.size.width
            val x = (left + at * (size.width - left) - w / 2f).coerceAtMost(size.width - w).coerceAtLeast(left)
            if (x + w > free) continue
            drawText(text, topLeft = Offset(x, size.height - text.size.height))
            free = x - 6.dp.toPx()
        }
        inset(left, top, 0f, bottom) { draw { v -> y(v) } }
    }
}

/** Egy vagy több vonal közös skálán; a pontok (hol: 0–1, érték). invert: a kisebb érték van felül (tempónál a gyorsabb). */
@Composable
fun LineChart(
    series: List<Pair<Color, List<Pair<Float, Float>>>>, xLabels: List<Pair<Float, String>>,
    steps: List<Double> = DECIMAL_STEPS.filter { it >= 1 }, invert: Boolean = false, yLabel: (Double) -> String = { "${it.roundToInt()}" },
) {
    val all = series.flatMap { it.second }
    if (all.size < 2) return
    Plot(axis(all.minOf { it.second }.toDouble(), all.maxOf { it.second }.toDouble(), steps), yLabel, xLabels, invert = invert) { y ->
        for ((color, points) in series) {
            val path = Path()
            points.forEachIndexed { i, (x, v) -> if (i == 0) path.moveTo(x * size.width, y(v.toDouble())) else path.lineTo(x * size.width, y(v.toDouble())) }
            drawPath(path, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

/** A túra magassági metszete két pont között (méterben), a már megtett rész teli színnel, skálával. */
@Composable
fun ElevationProfile(tour: Tour, fromM: Double, toM: Double, atM: Double) {
    val points = remember(tour, fromM, toM) { listOf(tour.at(fromM)) + tour.points.filter { it.m > fromM && it.m < toM } + tour.at(toM) }
    val length = toM - fromM
    val step = DECIMAL_STEPS.first { length / 1000 / it <= 5 }
    val labels = generateSequence(ceil((fromM / 1000 / step - 1e-9).coerceAtLeast(0.0)) * step) { it + step }.takeWhile { it * 1000 <= toM + 1 }
        .map { ((it * 1000 - fromM) / length).toFloat() to "${kmText(it * 1000).removeSuffix(",0")} km" }.toList()
    val color = sportColor("indoor")
    val line = MaterialTheme.colorScheme.onSurface
    // Sík útvonalon se nézzen ki hegynek a pár méteres hullámzás.
    val low = points.minOf { it.ele }
    Plot(axis(low, maxOf(points.maxOf { it.ele }, low + 20), DECIMAL_STEPS.filter { it >= 5 }), { "${it.roundToInt()} m" }, labels, height = 72.dp) { y ->
        fun x(m: Double) = ((m - fromM) / length * size.width).toFloat()
        val area = Path().apply {
            moveTo(0f, size.height)
            points.forEach { lineTo(x(it.m), y(it.ele)) }
            lineTo(size.width, size.height)
            close()
        }
        val now = x(atM.coerceIn(fromM, toM))
        drawPath(area, color.copy(alpha = 0.3f))
        clipRect(right = now) { drawPath(area, color) }
        drawLine(line, Offset(now, 0f), Offset(now, size.height), 2.dp.toPx())
    }
}

/** Halmozott oszlopok hetenként, másodpercben; az oszlopon belüli részek a megadott színekkel. onPick: koppintásra választható oszlop, a többi halványabb. */
@Composable
fun StackedBars(bars: List<List<Float>>, colors: List<Color>, xLabels: List<Pair<Float, String>>, picked: Int? = null, onPick: ((Int) -> Unit)? = null) {
    val top = bars.maxOfOrNull { it.sum() }?.takeIf { it > 0 } ?: return
    Plot(axis(0.0, top.toDouble(), HOUR_STEPS), { fmtAxisHours(it.toInt()) }, xLabels, 140.dp, onTap = onPick?.let { pick -> { x: Float -> pick((x * bars.size).toInt().coerceIn(bars.indices)) } }) { yOf ->
        val slot = size.width / bars.size
        bars.forEachIndexed { i, parts ->
            var sum = 0.0
            parts.forEachIndexed { j, v ->
                val base = yOf(sum)
                sum += v
                drawRect(colors[j].copy(alpha = if (picked == null || picked == i) 1f else 0.4f), Offset(i * slot + slot * 0.2f, yOf(sum)), Size(slot * 0.6f, base - yOf(sum)))
            }
        }
    }
}

private fun fmtAxisHours(s: Int) = if (s == 0) "0" else if (s % 3600 == 0) "${s / 3600} ó" else fmtHours(s)

val ZONE_NAMES = listOf("Nagyon könnyű", "Könnyű", "Közepes", "Kemény", "Maximális")

/** Idő a zónákban: soronként a zóna neve, pulzustartománya, ideje és aránya. A Z1 alatti idő a Z1-be számít. */
@Composable
fun ZoneRows(seconds: IntArray, maxHr: Int) {
    val zones = (1..5).map { it to if (it == 1) seconds[0] + seconds[1] else seconds[it] }
    val total = zones.sumOf { it.second }.coerceAtLeast(1)
    val top = zones.maxOf { it.second }.coerceAtLeast(1)
    Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        zones.reversed().forEach { (zone, s) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(36.dp).clip(CircleShape).background(ZONE_COLORS[zone].copy(alpha = 0.22f)), contentAlignment = Alignment.Center) {
                    Text("Z$zone", style = MaterialTheme.typography.labelLarge)
                }
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Row {
                        Text(ZONE_NAMES[zone - 1], Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        Text(
                            when (zone) { 1 -> "${zoneFrom(2, maxHr)} alatt"; 5 -> "${zoneFrom(5, maxHr)} fölött"; else -> "${zoneFrom(zone, maxHr)}–${zoneFrom(zone + 1, maxHr) - 1}" },
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline,
                        )
                    }
                    Box(Modifier.padding(top = 4.dp).fillMaxWidth().height(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant)) {
                        Box(Modifier.fillMaxWidth(s.toFloat() / top).fillMaxHeight().clip(CircleShape).background(ZONE_COLORS[zone]))
                    }
                }
                Column(Modifier.width(64.dp), horizontalAlignment = Alignment.End) {
                    Text(fmtClock(s.toLong()), style = MaterialTheme.typography.titleSmall)
                    Text("${(s * 100f / total).roundToInt()}%", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
                }
            }
        }
    }
}

@Composable
fun Legend(items: List<Pair<Color, String>>) = FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    items.forEach { (color, label) ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(color))
            Text(" $label", style = MaterialTheme.typography.bodySmall)
        }
    }
}
