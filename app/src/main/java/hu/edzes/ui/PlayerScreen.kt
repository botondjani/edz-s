package hu.edzes.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import hu.edzes.dao
import hu.edzes.data.SetLog
import hu.edzes.model.Block
import hu.edzes.model.Step
import hu.edzes.model.flatten
import hu.edzes.model.fmtKg
import hu.edzes.model.fmtMeters
import hu.edzes.model.hasPace
import hu.edzes.model.isCardio
import hu.edzes.model.isIndoor
import hu.edzes.model.paceUnit
import hu.edzes.player.Player
import hu.edzes.player.PlayerState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.unit.Dp
import hu.edzes.R
import hu.edzes.model.Drift
import java.time.LocalTime

private fun num(d: Double) = if (d % 1.0 == 0.0) d.toInt().toString() else d.toString()
private fun String.toKg() = replace(',', '.').toDoubleOrNull()

@Composable
fun PlayerScreen(state: PlayerState) {
    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    var finishing by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    // Az edzés közben beírt utolsó értékek gyakorlatonként: a következő sorozat ezekkel indul.
    val entered = remember { mutableStateMapOf<String, Pair<String, String>>() }
    BackHandler { finishing = true }
    val step = state.step
    val cardio = isCardio(state.workout.sport)
    val indoor = isIndoor(state.workout.sport)
    val color = sportColor(state.workout.sport)
    // Intervallnál ránézésre látszódjon, hogy munka vagy pihenő van.
    val tint = when {
        step == null || step.manual -> Color.Transparent
        step.rest -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.22f)
        else -> color.copy(alpha = 0.16f)
    }

    Surface(Modifier.fillMaxSize(), color = tint.compositeOver(MaterialTheme.colorScheme.background)) {
        Column(Modifier.safeDrawingPadding().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SportBadge(state.workout.sport, 36.dp)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(state.workout.title, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                    state.remainingS?.let { Text("még ${fmtClock(it)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline) }
                }
                Text(fmtClock(state.totalMs / 1000), style = MaterialTheme.typography.titleLarge)
            }
            if (cardio) WorkoutShape(state.workout, Modifier.padding(top = 16.dp), current = state.index)
            else if (state.stepCount > 0) LinearProgressIndicator(
                progress = { state.index.toFloat() / state.stepCount }, modifier = Modifier.fillMaxWidth().padding(top = 16.dp), color = color,
            )
            Spacer(Modifier.weight(1f))

            if (state.paused) Text("Szünetel", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.tertiary)
            else if (cardio) CoachPill(state)
            if (step == null && cardio) {
                // Szabad futás/kerékpár, vagy a szakaszok elfogytak: a fő szám az eltelt idő.
                BigNumber(fmtClock(state.totalMs / 1000))
                Text(if (state.stepCount == 0) state.workout.target ?: "Szabad edzés" else "Minden szakasz kész", style = MaterialTheme.typography.titleMedium)
            } else if (step == null) {
                Text(
                    if (state.stepCount == 0) "Szabad edzés" else "Minden lépés kész",
                    style = MaterialTheme.typography.headlineLarge, textAlign = TextAlign.Center,
                )
                Text("Adj hozzá gyakorlatot, vagy fejezd be az edzést.", Modifier.padding(top = 8.dp))
            } else {
                Text(step.title, Modifier.padding(top = 12.dp), style = MaterialTheme.typography.headlineLarge, textAlign = TextAlign.Center)
                if (step.info.isNotEmpty()) Text(step.info, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                when {
                    step.durationS != null -> BigNumber(fmtClock((step.durationS * 1000L - state.stepMs + 999) / 1000))
                    step.distanceM != null -> {
                        BigNumber(fmtMeters((step.distanceM - state.stepDistM).toInt().coerceAtLeast(0)))
                        Text(
                            if (state.gps) "hátra · eltelt ${fmtClock(state.stepMs / 1000)}" else "A szakasz végén koppints a Tovább gombra",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    else -> SetInput(state.index, step, entered)
                }
                state.next?.let {
                    Text("Következő: ${it.title} ${it.info}", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                }
            }

            Spacer(Modifier.weight(1f))
            if (state.workout.sport != "swim" && (cardio || state.heartRate != null)) Row(Modifier.fillMaxWidth()) {
                if (cardio && !indoor) {
                    Metric("km", if (state.gps) "%.2f".format(HU, state.totalDistM / 1000) else "–", Modifier.weight(1f))
                    if (hasPace(state.workout.sport)) Metric(paceUnit(state.workout.sport), fmtPace(state.paceSPerKm, state.workout.sport), Modifier.weight(1f))
                }
                Metric(
                    "pulzus" + (state.zone?.takeIf { it > 0 }?.let { " · Z$it" } ?: ""), state.heartRate?.toString() ?: "–", Modifier.weight(1f),
                    state.zone?.takeIf { it > 0 }?.let { ZONE_COLORS[it] } ?: Color.Unspecified,
                )
            }
            if (state.heartRate != null) ZoneBar(state.zone, state.targetZone)
            else state.hrStatus?.let { Text("Pulzusmérő: $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline) }
            if (state.splits.isNotEmpty()) {
                val unit = state.splitM / 1000
                Text(
                    state.splits.withIndex().toList().takeLast(3).joinToString("   ") { (i, s) -> "${(i + 1) * unit}. km  ${fmtClock(s.toLong())}" },
                    Modifier.fillMaxWidth().padding(top = 12.dp), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
                )
            }
            if (indoor) Text(
                if (state.workout.sport == "swim") "Úszás közben az időt mérem. A távot a végén írod be, a pulzust az óra adja hozzá." else "Az időt és a pulzust mérem. A távot a végén beírhatod.",
                Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
            ) else if (cardio && !state.gps) Text(
                "Nincs GPS (engedély vagy helymeghatározás kikapcsolva): táv és tempó nem mérhető.",
                Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center,
            )

            Row(Modifier.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                RoundButton(R.drawable.ic_prev, "Vissza", 60.dp, enabled = state.index > 0) { Player.prev() }
                RoundButton(if (state.paused) R.drawable.ic_play else R.drawable.ic_pause, if (state.paused) "Folytatás" else "Szünet", 88.dp, color) { Player.togglePause() }
                RoundButton(R.drawable.ic_next, "Tovább", 60.dp, enabled = step != null) { Player.next() }
            }
            Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!cardio) TextButton(onClick = { adding = true }) { Text("Új gyakorlat") }
                TextButton(onClick = { finishing = true }) { Text("Befejezés") }
            }
        }
    }

    if (adding) AddExerciseDialog { adding = false }
    if (finishing && indoor) Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding().padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Edzés befejezése", style = MaterialTheme.typography.headlineMedium)
            ManualEntry(state.workout.sport, (state.totalMs / 1000).toInt(), onDismiss = { finishing = false }, onDiscard = { Player.finish(save = false) }) { s, m, _ -> Player.finish(save = true, s, m) }
        }
    } else if (finishing) AlertDialog(
        onDismissRequest = { finishing = false },
        title = { Text("Edzés befejezése") },
        text = { Text("Eltelt idő: ${fmtClock(state.totalMs / 1000)}. Mented az edzést?") },
        confirmButton = { TextButton(onClick = { Player.finish(save = true) }) { Text("Mentés") } },
        dismissButton = {
            Row {
                TextButton(onClick = { Player.finish(save = false) }) { Text("Elvetés") }
                TextButton(onClick = { finishing = false }) { Text("Folytatom") }
            }
        },
    )
}

/**
 * Idő és táv beírása ott, ahol a telefon nem tud távot mérni. measuredS: a mért idő; ha null, az egészet utólag írjuk be,
 * ekkor a kezdés is kell, hogy az óra adataival ugyanaz az edzés legyen.
 */
@Composable
fun ManualEntry(sport: String, measuredS: Int?, modifier: Modifier = Modifier, onDismiss: () -> Unit, onDiscard: (() -> Unit)? = null, onSave: (Int, Double?, LocalTime?) -> Unit) {
    val before = remember { measuredS?.let { ((it + 30) / 60).toString() }.orEmpty() }
    var minutes by remember { mutableStateOf(before) }
    var distance by remember { mutableStateOf("") }
    var start by remember { mutableStateOf("") }
    val swim = sport == "swim"
    // Ha az időhöz nem nyúltak, a mért másodpercek maradnak.
    val seconds = if (measuredS != null && minutes == before) measuredS else minutes.toKg()?.takeIf { it > 0 }?.let { (it * 60).toInt() }
    val meters = distance.toKg()?.takeIf { it > 0 }?.let { if (swim) it else it * 1000 }
    val from = runCatching { LocalTime.parse(start.trim().replace('.', ':').padStart(5, '0')) }.getOrNull()
        ?.takeIf { seconds != null && LocalTime.now().toSecondOfDay() - it.toSecondOfDay() >= seconds }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (measuredS == null) OutlinedTextField(start, { start = it }, Modifier.fillMaxWidth(), label = { Text("Kezdés (pl. 18:30)") }, singleLine = true)
        NumberField("Idő (perc)", minutes, Modifier.fillMaxWidth(), decimal = true) { minutes = it }
        NumberField(if (swim) "Táv (méter)" else "Táv (km, nem kötelező)", distance, Modifier.fillMaxWidth(), decimal = !swim) { distance = it }
        Button(
            onClick = { onSave(seconds!!, meters, from) }, Modifier.fillMaxWidth().height(56.dp),
            enabled = seconds != null && (distance.isBlank() || meters != null) && (measuredS != null || from != null),
        ) { Text("Mentés", style = MaterialTheme.typography.titleMedium) }
        Row {
            TextButton(onClick = onDismiss) { Text(if (measuredS != null) "Folytatom" else "Mégse") }
            onDiscard?.let { TextButton(onClick = it) { Text("Elvetés") } }
        }
    }
}

/** A cél és hogy épp hol tartasz hozzá képest: ugyanaz, amit a hang mond, de azonnal. */
@Composable
private fun CoachPill(state: PlayerState) {
    val goal = when {
        state.targetZone != null -> "Cél: Z${state.targetZone}"
        state.targetPace != null -> "Cél: " + listOf(state.targetPace.first, state.targetPace.last).distinct().joinToString("–") { fmtClock(it.toLong()) } + "/km"
        else -> return
    }
    val measured = if (state.targetZone != null && state.zone != null) true else state.targetPace != null && state.paceSPerKm != null
    val (text, color) = when (state.drift) {
        Drift.HR_HIGH, Drift.TOO_FAST -> "Lassíts" to MaterialTheme.colorScheme.error
        Drift.HR_LOW, Drift.TOO_SLOW -> "Gyorsíts" to MaterialTheme.colorScheme.tertiary
        null -> (if (measured) "Jó így" else "Mérésre vár") to if (measured) sportColor("football") else MaterialTheme.colorScheme.outline
    }
    Surface(shape = CircleShape, color = color.copy(alpha = 0.18f)) {
        Row(Modifier.padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(text, style = MaterialTheme.typography.titleLarge, color = color)
            Text(goal, style = MaterialTheme.typography.titleMedium)
        }
    }
}

/** Az öt zóna egy sávban: a pillanatnyi teli, a cél keretes. */
@Composable
private fun ZoneBar(zone: Int?, target: Int?) = Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
    for (z in 1..5) Box(
        Modifier.weight(1f).height(12.dp).clip(CircleShape).background(ZONE_COLORS[z].copy(alpha = if (z == zone) 1f else 0.25f))
            .then(if (z == target) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier),
    )
}

@Composable
private fun RoundButton(icon: Int, label: String, size: Dp, color: Color? = null, enabled: Boolean = true, onClick: () -> Unit) = Surface(
    onClick, Modifier.size(size), enabled, CircleShape, color ?: MaterialTheme.colorScheme.surfaceContainerHighest,
) {
    val on = if (color != null) MaterialTheme.colorScheme.surfaceContainerLowest else MaterialTheme.colorScheme.onSurface
    Box(contentAlignment = Alignment.Center) { Glyph(icon, label, Modifier.size(size * 0.5f), on.copy(alpha = if (enabled) 1f else 0.3f)) }
}

@Composable
private fun Metric(label: String, value: String, modifier: Modifier, color: Color = Color.Unspecified) = Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
    Text(value, style = numberStyle(38), color = color, maxLines = 1)
    Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun BigNumber(text: String) = Text(text, style = numberStyle(92), maxLines = 1, softWrap = false)

/** Súlyzós sorozat: ismétlés és súly beírása, előtöltve (idei edzés > terv > legutóbbi alkalom). */
@Composable
private fun SetInput(index: Int, step: Step, entered: MutableMap<String, Pair<String, String>>) {
    val dao = LocalContext.current.dao
    val exercise = step.exercise ?: return
    var reps by remember(index) { mutableStateOf(entered[exercise]?.first ?: step.reps?.toIntOrNull()?.toString() ?: "") }
    var weight by remember(index) { mutableStateOf(entered[exercise]?.second ?: step.weightKg?.let(::num) ?: "") }
    var last by remember(exercise) { mutableStateOf<SetLog?>(null) }
    LaunchedEffect(index) {
        last = dao.lastSet(exercise)
        if (reps.isEmpty()) reps = last?.reps?.toString().orEmpty()
        if (weight.isEmpty()) weight = last?.weightKg?.let(::num).orEmpty()
    }
    last?.let {
        Text("Legutóbb: ${it.reps} ism." + (it.weightKg?.let { kg -> " × ${fmtKg(kg)}" } ?: ""), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium)
    }
    Stepper("Ismétlés", reps, 1.0, false) { reps = it }
    Stepper("Súly (kg)", weight, 2.5, true) { weight = it }
    Button(
        onClick = { entered[exercise] = reps to weight; Player.completeSet(reps.toIntOrNull(), weight.toKg()) },
        modifier = Modifier.padding(top = 16.dp).fillMaxWidth().height(64.dp),
    ) { Text("Sorozat kész", style = MaterialTheme.typography.titleLarge) }
}

@Composable
private fun Stepper(label: String, value: String, step: Double, decimal: Boolean, onChange: (String) -> Unit) {
    fun bump(by: Double) = onChange(num(((value.toKg() ?: 0.0) + by).coerceAtLeast(0.0)))
    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton(onClick = { bump(-step) }) { Text("−") }
        OutlinedTextField(
            value, onChange, Modifier.width(140.dp), label = { Text(label) }, singleLine = true,
            textStyle = MaterialTheme.typography.titleLarge.copy(textAlign = TextAlign.Center),
            keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number),
        )
        FilledTonalButton(onClick = { bump(step) }) { Text("+") }
    }
}

@Composable
private fun AddExerciseDialog(onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var sets by remember { mutableStateOf("3") }
    var reps by remember { mutableStateOf("10") }
    var weight by remember { mutableStateOf("") }
    var rest by remember { mutableStateOf("90") }
    val setCount = sets.toIntOrNull()?.takeIf { it > 0 }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Gyakorlat hozzáadása") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Gyakorlat") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberField("Sorozat", sets, Modifier.weight(1f)) { sets = it }
                    NumberField("Ismétlés", reps, Modifier.weight(1f)) { reps = it }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberField("Súly (kg)", weight, Modifier.weight(1f), decimal = true) { weight = it }
                    NumberField("Pihenő (mp)", rest, Modifier.weight(1f)) { rest = it }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank() && setCount != null && reps.isNotBlank(), onClick = {
                Player.append(flatten(listOf(Block("sets", name.trim(), setCount!!, reps, weight.toKg(), rest.toIntOrNull() ?: 0))))
                onDismiss()
            }) { Text("Hozzáadás") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Mégse") } },
    )
}
