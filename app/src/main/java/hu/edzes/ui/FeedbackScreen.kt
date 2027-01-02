package hu.edzes.ui

import hu.edzes.model.planResult
import hu.edzes.model.PlanResult
import hu.edzes.data.Profiles
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import hu.edzes.app
import hu.edzes.dao
import hu.edzes.data.Activity
import hu.edzes.data.Feedback
import hu.edzes.data.Tracks
import hu.edzes.model.Best
import hu.edzes.model.newRecords
import hu.edzes.maxHr
import android.content.Context
import androidx.core.content.edit
import hu.edzes.model.gearCorrection
import hu.edzes.model.isCardio
import hu.edzes.model.strengthSummary
import hu.edzes.model.zoneSeconds
import hu.edzes.prefs
import hu.edzes.sync.Sync
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Görgőzés után az értékelés eggyel eltolhatja az ajánlott fokozatokat; edzésenként egyszer. */
private fun learnGear(ctx: Context, activityId: Long, difficulty: Int) {
    val (id, expected) = ctx.prefs.getString("gear_expected", null)?.split(':') ?: return
    if (id != "$activityId") return
    ctx.prefs.edit {
        remove("gear_expected")
        putInt("gear_base", (ctx.prefs.getInt("gear_base", 0) + gearCorrection(expected.toInt(), difficulty)).coerceIn(-2, 2))
    }
}

/** Az edzéshez tartozó terv és ami lett belőle; null, ha terv nélkül ment. */
suspend fun planResult(ctx: Context, a: Activity): PlanResult? =
    ctx.dao.allPlanned().firstOrNull { it.activityId == a.id }?.let { planResult(it.workout(), a, ctx.maxHr) }

val DIFFICULTY = listOf("Nagyon könnyű", "Könnyű", "Közepes", "Nehéz", "Nagyon nehéz")

/** Edzés után: mi lett belőle, és milyen nehéz volt. Egy koppintás elég, a szöveg nem kötelező. */
@Composable
fun FeedbackScreen(activityId: Long, onDone: () -> Unit) {
    val ctx = LocalContext.current
    var activity by remember(activityId) { mutableStateOf<Activity?>(null) }
    var difficulty by remember(activityId) { mutableIntStateOf(0) }
    var note by remember(activityId) { mutableStateOf("") }
    LaunchedEffect(activityId) {
        activity = ctx.dao.activity(activityId)
        ctx.dao.feedback(activityId).first()?.let { difficulty = it.difficulty; note = it.note.orEmpty() }
    }
    var result by remember(activityId) { mutableStateOf<PlanResult?>(null) }
    LaunchedEffect(activity) { result = activity?.let { planResult(ctx, it) } }
    var sets by remember(activityId) { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(activity) {
        val a = activity?.takeIf { !isCardio(it.sport) } ?: return@LaunchedEffect
        val logs = ctx.dao.setLogs(a.id)
        sets = strengthSummary(logs, logs.map { it.exercise }.distinct().associateWith { e -> ctx.dao.setsBefore(e, a.startMs).run { filter { it.activityId == first().activityId } } })
    }
    var records by remember(activityId) { mutableStateOf(emptyList<Pair<Best, Best>>()) }
    LaunchedEffect(activityId) {
        val all = ctx.dao.activitiesSince(0)
        val logs = ctx.dao.allSetLogs()
        records = withContext(Dispatchers.IO) { newRecords(activityId, all, logs, Profiles.bests(ctx)) { Tracks.read(ctx, it.id) } }
    }
    BackHandler(onBack = onDone)
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.safeDrawingPadding().fillMaxSize().pageScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            activity?.let { a ->
                SportBadge(a.sport, 72.dp, filled = true)
                Text(a.title, style = MaterialTheme.typography.headlineMedium)
                Panel(Modifier.padding(top = 8.dp)) {
                    StatGrid(a)
                    zoneSeconds(a.hrHist, ctx.maxHr)?.let { z ->
                        val times = (1..5).filter { z[it] >= 30 }.joinToString(" · ") { "Z$it ${fmtClock(z[it].toLong())}" }
                        if (times.isNotEmpty()) Text(times, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
                    }
                }
            }
            result?.let {
                Panel {
                    Text(it.title, style = MaterialTheme.typography.titleLarge)
                    Text(it.text, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyLarge)
                }
            }
            if (records.isNotEmpty()) Panel(color = MaterialTheme.colorScheme.tertiaryContainer) {
                Text(if (records.size == 1) "Új rekord" else "Új rekordok", style = MaterialTheme.typography.titleLarge)
                records.forEach { (now, old) -> DetailRow(now.label, now.value, "eddig ${old.value}") }
            }
            if (sets.isNotEmpty()) Panel {
                Text("A sorozataid", style = MaterialTheme.typography.titleMedium)
                sets.forEach { Text(it, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium) }
            }
            Text("Milyen nehéz volt?", Modifier.padding(top = 16.dp, bottom = 4.dp), style = MaterialTheme.typography.titleLarge)
            DIFFICULTY.forEachIndexed { i, label ->
                val selected = difficulty == i + 1
                val color = ZONE_COLORS[i + 1]
                Surface(
                    { difficulty = i + 1 },
                    Modifier.fillMaxWidth().heightIn(min = 52.dp).then(if (selected) Modifier.border(2.dp, color, MaterialTheme.shapes.medium) else Modifier),
                    shape = MaterialTheme.shapes.medium, color = if (selected) color.copy(alpha = 0.25f) else MaterialTheme.colorScheme.surfaceContainer,
                ) { Box(contentAlignment = Alignment.Center) { Text(label, style = MaterialTheme.typography.titleMedium) } }
            }
            OutlinedTextField(note, { note = it }, Modifier.fillMaxWidth().padding(top = 8.dp), label = { Text("Megjegyzés (nem kötelező)") })
            Button(
                onClick = {
                    val app = ctx.app
                    learnGear(app, activityId, difficulty)
                    app.scope.launch {
                        app.dao.save(Feedback(activityId, difficulty, note.trim().ifEmpty { null }))
                        Sync.run(app)
                    }
                    onDone()
                },
                Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = difficulty > 0,
            ) { Text("Kész", style = MaterialTheme.typography.titleMedium) }
            TextButton(onClick = onDone) { Text("Most nem") }
        }
    }
}
