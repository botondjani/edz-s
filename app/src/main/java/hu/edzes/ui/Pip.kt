package hu.edzes.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import hu.edzes.model.Drift
import hu.edzes.model.kmText
import hu.edzes.player.PlayerState

/** A videó fölött lebegő kis ablak tartalma: fokozat, idő, pulzus. A gombjai (könnyebb, szünet, nehezebb) a rendszer ablakkeretén vannak. */
@Composable
fun PipContent(state: PlayerState) = Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
    val step = state.step
    Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.SpaceEvenly) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (state.startsInS != null) "Indulás" else if (state.paused) "Szünetel" else step?.title ?: if (state.reached != null) "Terven túl" else state.workout.title, Modifier.weight(1f).padding(end = 6.dp),
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(stepClock(state), style = numberStyle(24), maxLines = 1)
        }
        Text("${state.gear ?: "–"}. fokozat", style = numberStyle(30), color = sportColor("indoor"), maxLines = 1)
        Row {
            val (hint, color) = when (state.drift) {
                Drift.HR_HIGH, Drift.TOO_FAST -> " ↓" to MaterialTheme.colorScheme.error
                Drift.HR_LOW, Drift.TOO_SLOW -> " ↑" to MaterialTheme.colorScheme.tertiary
                null -> "" to (state.zone?.takeIf { it > 0 }?.let { ZONE_COLORS[it] } ?: Color.Unspecified)
            }
            Text("♥ ${state.heartRate ?: "–"}$hint", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = color, maxLines = 1)
            Text("${kmText(state.totalDistM)} km", style = MaterialTheme.typography.titleMedium, maxLines = 1)
        }
    }
}

/** A lépésből hátralévő idő vagy táv; a terven túl a ráadás, „+” jellel; cél nélkül az eltelt idő. */
fun stepClock(state: PlayerState): String {
    val step = state.step
    return when {
        state.startsInS != null -> "${state.startsInS}"
        step?.durationS != null -> fmtClock((step.durationS * 1000L - state.stepMs + 999) / 1000)
        step?.distanceM != null -> "${kmText((step.distanceM - state.stepDistM).coerceAtLeast(0.0))} km"
        state.reached?.distanceM != null -> "+%.2f km".format(HU, state.stepDistM / 1000)
        state.reached != null -> "+" + fmtClock(state.stepMs / 1000)
        else -> fmtClock(state.totalMs / 1000)
    }
}
