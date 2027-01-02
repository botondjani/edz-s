package hu.edzes.ui

import hu.edzes.player.goalText
import hu.edzes.model.swimMeters
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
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
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.unit.Dp
import hu.edzes.R
import hu.edzes.model.Drift
import hu.edzes.MainActivity
import hu.edzes.model.COOLDOWN
import hu.edzes.model.GEARS
import hu.edzes.model.HOME_STRENGTH
import hu.edzes.model.StravaExercises
import hu.edzes.model.Tour
import hu.edzes.model.kmText
import hu.edzes.model.nextSet
import hu.edzes.model.setIndex
import hu.edzes.model.steps
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import kotlin.math.roundToInt

private fun num(d: Double) = if (d % 1.0 == 0.0) d.toInt().toString() else d.toString()
private fun String.toKg() = replace(',', '.').toDoubleOrNull()

/** Öt másodperc az indulásig: elég eltenni a telefont, de át is ugorható. */
@Composable
private fun CountdownScreen(state: PlayerState) {
    BackHandler { Player.finish(save = false) }
    Surface(Modifier.fillMaxSize(), color = sportColor(state.workout.sport).copy(alpha = 0.16f).compositeOver(MaterialTheme.colorScheme.background)) {
        Column(Modifier.safeDrawingPadding().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.weight(1f))
            SportBadge(state.workout.sport, 72.dp, filled = true)
            Text(state.workout.title, Modifier.padding(top = 16.dp), style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
            state.step?.let { Text("Kezdés: " + "${it.title} ${it.info}".trim(), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center) }
            BigNumber("${state.startsInS}")
            Text("másodperc múlva indul", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.weight(1f))
            Button(onClick = { Player.startNow() }, Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("Indítás most", style = MaterialTheme.typography.titleMedium) }
            TextButton(onClick = { Player.finish(save = false) }, Modifier.padding(top = 8.dp)) { Text("Mégse") }
        }
    }
}

@Composable
fun PlayerScreen(state: PlayerState) {
    if (state.startsInS != null) return CountdownScreen(state)
    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    var finishing by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var swapping by remember { mutableStateOf(false) }
    // Az edzés közben beírt utolsó értékek gyakorlatonként: a következő sorozat ezekkel indul.
    val entered = remember { mutableStateMapOf<String, Pair<String, String>>() }
    BackHandler { finishing = true }
    val step = state.step
    val cardio = isCardio(state.workout.sport)
    val indoor = isIndoor(state.workout.sport)
    val color = sportColor(state.workout.sport)
    // Intervallnál ránézésre látszódjon, hogy munka vagy pihenő van.
    val tint = when {
        state.reached != null -> MaterialTheme.colorScheme.tertiary.copy(alpha = 0.22f)
        step == null || step.manual -> Color.Transparent
        step.rest -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.22f)
        else -> color.copy(alpha = 0.16f)
    }

    Surface(Modifier.fillMaxSize(), color = tint.compositeOver(MaterialTheme.colorScheme.background)) {
        Column(Modifier.safeDrawingPadding().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SportBadge(state.workout.sport, 36.dp, filled = true)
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
            if (state.workout.sport in BIG_NUMBER_SPORTS) BigPages(state, Modifier.weight(1f)) { PlayerBody(state, entered) } else PlayerBody(state, entered)

            Row(Modifier.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                RoundButton(R.drawable.ic_prev, "Vissza", 60.dp, enabled = state.index > 0) { Player.prev() }
                RoundButton(if (state.paused) R.drawable.ic_play else R.drawable.ic_pause, if (state.paused) "Folytatás" else "Szünet", 88.dp, color) { Player.togglePause() }
                RoundButton(R.drawable.ic_next, "Tovább", 60.dp, enabled = step != null) { Player.next() }
            }
            Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!cardio) TextButton(onClick = { adding = true }) { Text("Új gyakorlat") }
                if (!cardio && (step?.exercise ?: state.next?.exercise) != null) TextButton(onClick = { swapping = true }) { Text("Csere") }
                if (state.gear != null) {
                    if (step?.title != COOLDOWN.name) TextButton(onClick = { Player.coolDown() }) { Text("Levezetés") }
                    TextButton(onClick = { (view.context as? MainActivity)?.shrink() }) { Text("Kis ablak") }
                }
                if (state.reached != null) Button(onClick = { finishing = true }) { Text("Befejezés") }
                else TextButton(onClick = { finishing = true }) { Text("Befejezés") }
            }
        }
    }

    if (adding) AddExerciseDialog { adding = false }
    if (swapping) (step?.exercise ?: state.next?.exercise)?.let { SwapDialog(it) { swapping = false } }
    // Virtuális túrán a táv a megtett útvonal, azt nem írjuk át kézzel.
    if (finishing && indoor && state.tour == null) Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Edzés befejezése", style = MaterialTheme.typography.headlineMedium)
            val estimate = state.totalDistM.takeIf { state.gear != null && it >= 100 }
            ManualEntry(state.workout.sport, (state.totalMs / 1000).toInt(), estimateM = estimate, plannedM = state.workout.swimMeters(), onDismiss = { finishing = false }, onDiscard = { Player.finish(save = false) }) { s, m, _ ->
                // Az átírt (vagy kitörölt) táv a becslés helyére lép.
                Player.finish(save = true, s, if (m == estimate) null else m ?: 0.0)
            }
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

/** Az edzés közepe: mi megy most, mennyi van hátra, és a mért adatok. */
@Composable
private fun ColumnScope.PlayerBody(state: PlayerState, entered: MutableMap<String, Pair<String, String>>) {
    val step = state.step
    val cardio = isCardio(state.workout.sport)
    val indoor = isIndoor(state.workout.sport)
    val tour = state.tour
    if (tour != null) TourView(tour, state.tourM, Modifier.weight(1f)) else Spacer(Modifier.weight(1f))

    StatusLine(state)
    if (tour != null) {
        // A térkép mellett kisebb számmal, hogy minden kiférjen.
        Text(stepClock(state), style = numberStyle(56), maxLines = 1)
        Text(listOfNotNull(step?.title ?: if (state.stepCount == 0) "Eltelt idő" else goalText(state.reached, state.stepCount), "terven túl".takeIf { state.reached != null }, state.next?.let { "utána ${it.title}" }).joinToString(" · "), style = MaterialTheme.typography.titleMedium, maxLines = 1)
    } else if (state.reached != null) {
        // A terv megvan, de az edzés megy tovább: a fő szám a ráadás, az összes idő fent marad.
        Text(goalText(state.reached, state.stepCount), Modifier.padding(top = 12.dp), style = MaterialTheme.typography.headlineLarge, textAlign = TextAlign.Center)
        Text(stepClock(state), style = numberStyle(if (state.reached.distanceM != null) 64 else 92), color = MaterialTheme.colorScheme.tertiary, maxLines = 1, softWrap = false)
        Text("terven túl", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.tertiary)
    } else if (step == null && cardio) {
        // Szabad futás/kerékpár, vagy a szakaszok elfogytak: a fő szám az eltelt idő.
        BigNumber(fmtClock(state.totalMs / 1000))
        Text(if (state.stepCount == 0) state.workout.swimMeters()?.let { "Terv: $it m" } ?: state.workout.target ?: "Szabad edzés" else "Minden szakasz kész", style = MaterialTheme.typography.titleMedium)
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
                    if (state.gps || state.gear != null) "hátra · eltelt ${fmtClock(state.stepMs / 1000)}" else "A szakasz végén koppints a Tovább gombra",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            else -> SetInput(state.index, step, entered)
        }
        state.next?.let {
            if (step.rest && step.durationS != null && !cardio) Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FilledTonalButton(onClick = { Player.extendRest(-15) }) { Text("−15 mp") }
                FilledTonalButton(onClick = { Player.extendRest(15) }) { Text("+15 mp") }
            }
            Text("Következő: ${it.title} ${it.info}", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
    }

    if (tour == null) Spacer(Modifier.weight(1f))
    state.gear?.let { GearRow(it) }
    if (state.workout.sport != "swim" && (cardio || state.heartRate != null)) Row(Modifier.fillMaxWidth()) {
        if (cardio && !indoor) {
            Metric("km", if (state.gps) "%.2f".format(HU, state.totalDistM / 1000) else "–", Modifier.weight(1f))
            if (hasPace(state.workout.sport)) Metric(paceUnit(state.workout.sport), fmtPace(state.paceSPerKm, state.workout.sport), Modifier.weight(1f))
        }
        if (state.gear != null) {
            Metric("km (becsült)", "%.2f".format(HU, state.totalDistM / 1000), Modifier.weight(1f))
            Metric("km/h (becsült)", state.speedKmh?.let { "%.0f".format(HU, it) } ?: "–", Modifier.weight(1f))
        }
        Metric(
            "pulzus" + (state.zone?.takeIf { it > 0 }?.let { " · Z$it" } ?: ""), state.heartRate?.toString() ?: "–", Modifier.weight(1f),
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
    if (state.gear != null) Unit else if (indoor) Text(
        "Úszás közben az időt mérem. A távot a végén írod be, a pulzust az óra adja hozzá.",
        Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
    ) else if (cardio && !state.gps) Text(
        "Nincs GPS (engedély vagy helymeghatározás kikapcsolva): táv és tempó nem mérhető.",
        Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center,
    )
}

private val BIG_NUMBER_SPORTS = setOf("run", "bike", "walk")

/** Oldalra húzva egyszerre csak egy-két óriási szám, hogy futás közben is leolvasható legyen; az első oldal a teljes nézet. */
@Composable
private fun BigPages(state: PlayerState, modifier: Modifier, full: @Composable ColumnScope.() -> Unit) {
    val pager = rememberPagerState { 4 }
    HorizontalPager(pager, modifier) { page ->
        BoxWithConstraints(Modifier.fillMaxSize()) {
            // A számok a kijelzőhöz igazodnak, így kis telefonon és nagyított betűvel sem lógnak ki.
            val size = with(LocalDensity.current) { minOf(maxWidth * 0.32f, maxHeight * 0.24f).toSp().value.toInt() }
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                if (page == 0) return@Column full()
                Text(listOfNotNull("Terven túl ${stepClock(state)}".takeIf { state.reached != null }, state.step?.title, state.step?.let { if (it.distanceM != null) "még " + fmtMeters((it.distanceM - state.stepDistM).toInt().coerceAtLeast(0)) else if (it.durationS != null) "még " + stepClock(state) else null }).joinToString(" · "), Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleLarge, maxLines = 1)
                Spacer(Modifier.height(8.dp))
                StatusLine(state)
                Spacer(Modifier.weight(1f))
                when (page) {
                    1 -> {
                        HugeNumber(size, fmtPace(state.paceSPerKm, state.workout.sport), paceUnit(state.workout.sport))
                        Spacer(Modifier.weight(1f))
                        HugeNumber(size, if (state.gps) "%.2f".format(HU, state.totalDistM / 1000) else "–", "km")
                    }
                    2 -> {
                        val zone = state.zone?.takeIf { it > 0 }
                        HugeNumber(size, state.heartRate?.toString() ?: "–", "pulzus")
                        Spacer(Modifier.weight(1f))
                        HugeNumber(size, zone?.let { "Z$it" } ?: "–", zone?.let { ZONE_NAMES[it - 1].lowercase() } ?: "zóna")
                        ZoneBar(state.zone, state.targetZone)
                    }
                    else -> {
                        val unit = state.splitM / 1000
                        if (state.splits.isEmpty()) Text("A részidők az első $unit km után jelennek meg itt.", style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                        state.splits.withIndex().toList().takeLast(4).reversed().forEach { (i, s) ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("${(i + 1) * unit}. km", Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(fmtClock(s.toLong()), style = numberStyle(size / 2), maxLines = 1)
                            }
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
            }
        }
    }
    Row(
        Modifier.padding(top = 12.dp).clearAndSetSemantics { contentDescription = "${pager.currentPage + 1}. oldal a 4-ből, oldalra húzva váltható" },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        repeat(4) { Box(Modifier.size(10.dp).clip(CircleShape).background(if (it == pager.currentPage) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outlineVariant)) }
    }
}

@Composable
private fun HugeNumber(sizeSp: Int, value: String, label: String) = Column(horizontalAlignment = Alignment.CenterHorizontally) {
    Text(value, style = numberStyle(sizeSp), maxLines = 1, softWrap = false)
    Text(label, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Szünet vagy edzői jelzés, mindkettő ugyanott. */
@Composable
private fun StatusLine(state: PlayerState) {
    if (state.paused) Text(if (state.autoPaused) "Megálltál, az óra is áll" else "Szünetel", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.tertiary)
    else if (isCardio(state.workout.sport)) CoachPill(state)
}

/**
 * Idő és táv beírása ott, ahol a telefon nem tud távot mérni. measuredS: a mért idő; ha null, az egészet utólag írjuk be,
 * ekkor a kezdés is kell, hogy az óra adataival ugyanaz az edzés legyen. estimateM: becsült táv, amit át lehet írni.
 * plannedM: a tervezett úszás, előre beírva.
 */
@Composable
fun ManualEntry(sport: String, measuredS: Int?, modifier: Modifier = Modifier, estimateM: Double? = null, plannedM: Int? = null, date: LocalDate = LocalDate.now(), onDismiss: () -> Unit, onDiscard: (() -> Unit)? = null, onSave: (Int, Double?, Long?) -> Unit) {
    val before = remember { measuredS?.let { ((it + 30) / 60).toString() }.orEmpty() }
    var minutes by remember { mutableStateOf(before) }
    val guess = remember { plannedM?.toString() ?: estimateM?.let(::kmText).orEmpty() }
    var distance by remember { mutableStateOf(guess) }
    var start by remember { mutableStateOf("") }
    val swim = sport == "swim"
    // Ha az időhöz nem nyúltak, a mért másodpercek maradnak.
    val seconds = if (measuredS != null && minutes == before) measuredS else minutes.toKg()?.takeIf { it > 0 }?.let { (it * 60).toInt() }
    val meters = if (estimateM != null && distance == guess) estimateM else distance.toKg()?.takeIf { it > 0 }?.let { if (swim) it else it * 1000 }
    val from = runCatching { LocalTime.parse(start.trim().replace('.', ':').padStart(5, '0')) }.getOrNull()
        ?.let { date.atTime(it).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() }
        ?.takeIf { seconds != null && System.currentTimeMillis() - it >= seconds * 1000L }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (measuredS == null) OutlinedTextField(start, { start = it }, Modifier.fillMaxWidth(), label = { Text("Kezdés (pl. 18:30)") }, singleLine = true)
        NumberField("Idő (perc)", minutes, Modifier.fillMaxWidth(), decimal = true) { minutes = it }
        if (isCardio(sport)) NumberField(if (swim) "Táv (méter)" else if (estimateM != null) "Táv (km, becsült)" else "Táv (km, nem kötelező)", distance, Modifier.fillMaxWidth(), decimal = !swim) { distance = it }
        if (plannedM != null) Text("A terv szerinti táv van beírva. Írd át, ha mást úsztál.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(
            onClick = { onSave(seconds!!, meters, from) }, Modifier.fillMaxWidth().heightIn(min = 56.dp),
            enabled = seconds != null && (distance.isBlank() || meters != null) && (measuredS != null || from != null),
        ) { Text("Mentés", style = MaterialTheme.typography.titleMedium) }
        Links {
            LinkButton(if (measuredS != null) "Folytatom" else "Mégse", onClick = onDismiss)
            onDiscard?.let { LinkButton("Elvetés", onClick = it) }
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
        Drift.HR_HIGH, Drift.TOO_FAST -> (if (state.gear != null) "Könnyíts" else "Lassíts") to MaterialTheme.colorScheme.error
        Drift.HR_LOW, Drift.TOO_SLOW -> (if (state.gear != null) "Nehezíts" else "Gyorsíts") to MaterialTheme.colorScheme.tertiary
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

/** Az ajánlott fokozat, és két nagy gomb, ha könnyebb vagy nehezebb kellene. */
@Composable
private fun GearRow(gear: Int) = Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    RoundButton(R.drawable.ic_minus, "Könnyebb fokozat", 60.dp, enabled = gear > 1) { Player.shiftGear(-1) }
    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("$gear. fokozat", style = numberStyle(34), color = sportColor("indoor"), maxLines = 1)
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (g in 1..GEARS) Box(Modifier.size(width = 20.dp, height = 6.dp).clip(CircleShape).background(if (g <= gear) sportColor("indoor") else MaterialTheme.colorScheme.outlineVariant))
        }
    }
    RoundButton(R.drawable.ic_plus, "Nehezebb fokozat", 60.dp, enabled = gear < GEARS) { Player.shiftGear(1) }
}

/** A túra aktuális 5 km-es szakasza térképen és magassági metszeten, a helyünkkel. */
@Composable
private fun TourView(tour: Tour, atM: Double, modifier: Modifier) = Column(modifier.padding(top = 8.dp)) {
    val part = (atM / 5000).toInt().coerceAtMost((tour.lengthM / 5000).toInt())
    // Az utolsó, rövid maradékot nem mutatjuk külön, a végén az utolsó 5 km látszik.
    val to = ((part + 1) * 5000.0).coerceAtMost(tour.lengthM)
    val from = (to - 5000).coerceAtLeast(0.0)
    val route = remember(tour.id, from, to) { listOf(tour.at(from)) + tour.points.filter { it.m > from && it.m < to } + tour.at(to) }
    val here = tour.at(atM)
    RouteMap(remember(route) { route.map { it.lat to it.lon } }, sportColor("indoor"), marker = here.lat to here.lon, ends = false, modifier = Modifier.weight(1f))
    ElevationProfile(tour, from, to, atM)
    val grade = tour.grade(atM).roundToInt()
    Text(
        "${kmText(atM)} / ${kmText(tour.lengthM)} km · ${if (grade > 0) "emelkedő $grade%" else if (grade < 0) "lejtő ${-grade}%" else "sík"}",
        Modifier.fillMaxWidth().padding(bottom = 4.dp), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
    )
}

/** Gyakorlatcsere: ugyanarra a testtájra való gyakorlatok a saját naplódból és az otthoni edzésekből. */
@Composable
private fun SwapDialog(exercise: String, onDismiss: () -> Unit) {
    val dao = LocalContext.current.dao
    var options by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(exercise) {
        val all = dao.exercises() + HOME_STRENGTH.flatMap { w -> w.steps().filter { it.reps != null }.map { it.title } }
        fun area(name: String) = StravaExercises.area(StravaExercises.of(name))
        options = all.distinct().filter { it != exercise && area(it) == area(exercise) }.take(6)
    }
    var other by remember { mutableStateOf("") }
    fun swap(name: String) { Player.swapExercise(name); onDismiss() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Mi legyen helyette?") },
        text = {
            Column {
                Text("$exercise helyett a hátralévő sorozatokban:", style = MaterialTheme.typography.bodyMedium)
                options.forEach { TextButton(onClick = { swap(it) }) { Text(it) } }
                OutlinedTextField(other, { other = it }, label = { Text("Más gyakorlat") }, singleLine = true)
            }
        },
        confirmButton = { TextButton(enabled = other.isNotBlank(), onClick = { swap(other.trim()) }) { Text("Csere") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Mégse") } },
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
private fun Metric(label: String, value: String, modifier: Modifier) = Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
    Text(value, style = numberStyle(38), maxLines = 1)
    Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun BigNumber(text: String) = Text(text, style = numberStyle(92), maxLines = 1, softWrap = false)

/** Súlyzós sorozat: ismétlés és súly beírása, előtöltve (idei edzés > terv > legutóbbi alkalom). */
@Composable
private fun SetInput(index: Int, step: Step, entered: MutableMap<String, Pair<String, String>>) {
    val dao = LocalContext.current.dao
    val exercise = step.exercise ?: return
    var reps by remember(index, exercise) { mutableStateOf(entered[exercise]?.first ?: step.reps?.toIntOrNull()?.toString() ?: "") }
    var weight by remember(index, exercise) { mutableStateOf(entered[exercise]?.second ?: step.weightKg?.let(::num) ?: "") }
    var last by remember(exercise) { mutableStateOf(emptyList<SetLog>()) }
    var hard by remember(exercise) { mutableStateOf(false) }
    LaunchedEffect(index, exercise) {
        val sets = dao.setsBefore(exercise, System.currentTimeMillis())
        last = sets.filter { it.activityId == sets.first().activityId && (it.reps ?: 0) > 0 }
        hard = last.isNotEmpty() && dao.feedback(last.first().activityId).first()?.difficulty == 5
        if (reps.isEmpty()) reps = last.lastOrNull()?.reps?.toString().orEmpty()
        if (weight.isEmpty()) weight = last.lastOrNull()?.weightKg?.let(::num).orEmpty()
    }
    if (last.isNotEmpty()) {
        val kg = last.map { it.weightKg ?: 0.0 }.distinct()
        // Eltérő súlyoknál mindegyik sorozat a sajátjával.
        Text("Legutóbb: " + if (kg.size > 1) last.joinToString(", ") { "${it.reps}×${fmtKg(it.weightKg ?: 0.0)}" } else last.joinToString(", ") { "${it.reps}" } + " ism." + if (kg[0] > 0) " × ${fmtKg(kg[0])}" else "", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyLarge)
        nextSet(last, setIndex(step.info), step.reps, weight.toKg(), hard)?.let {
            Text(it, style = MaterialTheme.typography.titleMedium, color = sportColor("strength"), textAlign = TextAlign.Center)
        }
    }
    Stepper("Ismétlés", reps, 1.0, false) { reps = it }
    Stepper("Súly (kg)", weight, 2.5, true) { weight = it }
    Button(
        onClick = { entered[exercise] = reps to weight; Player.completeSet(reps.toIntOrNull(), weight.toKg()) },
        modifier = Modifier.padding(top = 16.dp).fillMaxWidth().heightIn(min = 64.dp),
    ) { Text("Sorozat kész", style = MaterialTheme.typography.titleLarge) }
}

@Composable
private fun Stepper(label: String, value: String, step: Double, decimal: Boolean, onChange: (String) -> Unit) {
    fun bump(by: Double) = onChange(num(((value.toKg() ?: 0.0) + by).coerceAtLeast(0.0)))
    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton(onClick = { bump(-step) }, Modifier.size(72.dp, 56.dp)) { Text("−", style = MaterialTheme.typography.titleLarge) }
        OutlinedTextField(
            value, onChange, Modifier.width(140.dp), label = { Text(label) }, singleLine = true,
            textStyle = MaterialTheme.typography.titleLarge.copy(textAlign = TextAlign.Center),
            keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number),
        )
        FilledTonalButton(onClick = { bump(step) }, Modifier.size(72.dp, 56.dp)) { Text("+", style = MaterialTheme.typography.titleLarge) }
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
