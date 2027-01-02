package hu.edzes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import hu.edzes.model.paceUnit
import hu.edzes.player.PlayerState

/** Egy kilométer (bringán 5 km) sora. paceS: átlagtempó, mp/km; live: ez most megy, az eddigi átlagával. */
class SplitRow(val label: String, val paceS: Int, val hr: Int?, val live: Boolean = false)

/** A sáv hossza a leggyorsabbhoz képest, felnagyított különbséggel: 10% lassulás 30%-kal rövidebb sáv. */
fun splitShare(paceS: Int, fastestS: Int) = (1 - 3 * (1 - fastestS.toFloat() / paceS)).coerceIn(0.15f, 1f)

/** Edzés közben: legfelül az, ami most megy, alatta a legfrissebbek. */
fun PlayerState.splitRows(): List<SplitRow> {
    val km = splitM / 1000
    val meters = totalDistM - splits.size * splitM
    val live = SplitRow("${(splits.size + 1) * km}. km", (splitMs / meters.coerceAtLeast(1.0)).toInt(), splitHrNow, live = true)
        .takeIf { gps && splitM > 0 && meters >= 100 && it.paceS > 0 }
    return listOfNotNull(live) + splits.mapIndexed { i, s -> SplitRow("${(i + 1) * km}. km", s * 1000 / splitM, splitHr.getOrNull(i)) }.reversed()
}

/** Kilométerenként egy sor, mint a Stravában: melyik, tempó, minél gyorsabb, annál hosszabb sáv, átlagpulzus. */
@Composable
fun SplitRows(rows: List<SplitRow>, sport: String, modifier: Modifier = Modifier, sizeSp: Int = 18, header: Boolean = true, fastestS: Int? = rows.minOfOrNull { it.paceS }) {
    if (rows.isEmpty() || fastestS == null) return
    val color = sportColor(sport)
    val pulse = rows.any { it.hr != null }
    fun width(chars: Float) = (sizeSp * chars).dp
    val label = 60.dp
    val scale = LocalDensity.current.fontScale
    val small = MaterialTheme.typography.labelMedium
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (header) Row {
            Text(paceUnit(sport), Modifier.weight(1f).padding(start = label * scale), style = small, color = muted)
            if (pulse) Text("pulzus", style = small, color = muted)
        }
        rows.forEach { r ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(r.label, Modifier.width(label * scale), style = MaterialTheme.typography.bodyMedium, color = if (r.live) MaterialTheme.colorScheme.onSurface else muted, maxLines = 1, softWrap = false)
                Text(fmtPace(r.paceS, sport), Modifier.width(width(2.7f) * scale), style = numberStyle(sizeSp), maxLines = 1, softWrap = false)
                Box(Modifier.weight(1f).height(sizeSp.dp)) {
                    Box(
                        Modifier.fillMaxWidth(splitShare(r.paceS, fastestS)).fillMaxHeight().clip(RoundedCornerShape(4.dp))
                            .background(color.copy(alpha = if (r.live) 0.35f else 1f)),
                    )
                }
                if (pulse) Text(r.hr?.toString() ?: "–", Modifier.width(width(2f) * scale), style = numberStyle(sizeSp), color = muted, textAlign = TextAlign.End, maxLines = 1, softWrap = false)
            }
        }
    }
}
