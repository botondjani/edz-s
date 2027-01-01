package hu.edzes.ui

import androidx.compose.foundation.layout.fillMaxSize
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import hu.edzes.dao
import hu.edzes.data.Activity
import hu.edzes.data.DONE
import hu.edzes.data.Planned
import hu.edzes.model.sportName
import hu.edzes.player.Player
import hu.edzes.sync.matchPlan
import hu.edzes.sync.overlaps
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

/** Edzés beírása utólag, bármelyik sporthoz. */
@Composable
fun EntryScreen(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val today = LocalDate.now()
    var sport by remember { mutableStateOf("run") }
    var date by remember { mutableStateOf(today) }
    var picking by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().pageScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Title("Edzés beírása utólag")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("run", "bike", "indoor", "swim", "strength", "football", "other").forEach { s ->
                FilterChip(sport == s, onClick = { sport = s }, label = { Text(if (s == "other") "Egyéb" else sportName(s)) })
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(date == today, onClick = { date = today }, label = { Text("Ma") })
            FilterChip(date == today.minusDays(1), onClick = { date = today.minusDays(1) }, label = { Text("Tegnap") })
            FilterChip(date < today.minusDays(1), onClick = { picking = true }, label = { Text(if (date < today.minusDays(1)) fmtDay(date) else "Más nap") })
        }
        ManualEntry(sport, measuredS = null, date = date, onDismiss = onClose) { seconds, meters, from ->
            scope.launch { if (enterActivity(ctx, sport, sportName(sport), from!!, seconds, meters, null)) onClose() }
        }
    }
    if (picking) DatePick(date, onDismiss = { picking = false }) { if (it <= today) date = it }
}

/** Utólag beírt edzés mentése; false, ha ugyanarra az időre már van edzés (pl. az óra felvette). */
suspend fun enterActivity(ctx: Context, sport: String, title: String, startMs: Long, seconds: Int, meters: Double?, plan: Planned?): Boolean {
    val dao = ctx.dao
    dao.activitiesSince(startMs - 86_400_000).firstOrNull { !it.hidden && overlaps(it.startMs, it.durationS, startMs, seconds) }?.let {
        withContext(Dispatchers.Main) { ctx.toast("Erre az időre már van edzésed: ${it.title}") }
        return false
    }
    val a = Activity(source = "app", sport = sport, title = title, startMs = startMs, durationS = seconds, distanceM = meters.takeIf { sport != "strength" && sport != "other" })
    val id = dao.insert(a)
    if (plan != null) dao.update(plan.copy(status = DONE, activityId = id)) else matchPlan(dao, a.copy(id = id))
    Player.finished.value = id
    return true
}
