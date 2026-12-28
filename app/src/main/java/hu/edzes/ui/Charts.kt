package hu.edzes.ui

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
import kotlin.math.roundToInt

/** Zónaszínek, index = zóna (0 = Z1 alatt). */
val ZONE_COLORS = listOf(Color(0xFF9E9E9E), Color(0xFF42A5F5), Color(0xFF66BB6A), Color(0xFFFFCA28), Color(0xFFFF7043), Color(0xFFE53935))

private val CHART = Modifier.fillMaxWidth().height(120.dp).padding(vertical = 4.dp)

/** Egy vagy több vonal közös függőleges skálán. invert: a kisebb érték van felül (tempónál a gyorsabb). */
@Composable
fun LineChart(series: List<Pair<Color, List<Float>>>, invert: Boolean = false) {
    val all = series.flatMap { it.second }
    if (all.size < 2) return
    val lo = all.min()
    val span = (all.max() - lo).takeIf { it > 0 } ?: 1f
    Canvas(CHART) {
        for ((color, values) in series) {
            if (values.size < 2) continue
            val path = Path()
            values.forEachIndexed { i, v ->
                val x = size.width * i / (values.size - 1)
                val f = (v - lo) / span
                val y = size.height * (if (invert) f else 1 - f)
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

/** Halmozott oszlopok (pl. hetek), az oszlopon belüli részek a megadott színekkel. */
@Composable
fun StackedBars(bars: List<List<Float>>, colors: List<Color>) {
    val top = bars.maxOfOrNull { it.sum() }?.takeIf { it > 0 } ?: return
    Canvas(CHART) {
        val slot = size.width / bars.size
        bars.forEachIndexed { i, parts ->
            var y = size.height
            parts.forEachIndexed { j, v ->
                val h = size.height * v / top
                y -= h
                drawRect(colors[j], Offset(i * slot + slot * 0.2f, y), Size(slot * 0.6f, h))
            }
        }
    }
}

private val ZONE_NAMES = listOf("Nagyon könnyű", "Könnyű", "Közepes", "Kemény", "Maximális")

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
            Text(" $label", style = MaterialTheme.typography.labelSmall)
        }
    }
}
