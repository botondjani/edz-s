package hu.edzes.ui

import hu.edzes.roller
import hu.edzes.UiState
import androidx.compose.ui.layout.layout
import androidx.compose.material3.LocalContentColor
import androidx.compose.material.icons.outlined.Info
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.Color
import hu.edzes.model.Step
import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import hu.edzes.dao
import hu.edzes.data.Activity
import hu.edzes.data.DONE
import hu.edzes.data.PLANNED
import hu.edzes.data.Planned
import hu.edzes.data.SKIPPED
import hu.edzes.model.Workout
import hu.edzes.model.asCircuit
import hu.edzes.model.canCircuit
import hu.edzes.model.isCardio
import hu.edzes.model.isIndoor
import hu.edzes.model.isRide
import hu.edzes.player.HeartRateMonitor
import hu.edzes.prefs
import hu.edzes.model.steps
import hu.edzes.model.summary
import hu.edzes.player.Player
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.ui.draw.clip
import hu.edzes.R
import hu.edzes.model.targetZone

val HU: Locale = Locale.forLanguageTag("hu-HU")
private val DAY_FORMAT = DateTimeFormatter.ofPattern("MMM d., EEEE", HU)

fun fmtDay(date: LocalDate): String = date.format(DAY_FORMAT)
fun dayOf(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()

/** 754 -> "12:34", 3754 -> "1:02:34" */
fun fmtClock(totalS: Long): String {
    val h = totalS / 3600
    val m = totalS % 3600 / 60
    val s = totalS % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

fun fmtKm(m: Double): String = "%.2f km".format(HU, m / 1000)

/** Tempó (mp/km) a sportnak megfelelően: futásnál perc/km, kerékpárnál km/h, úszásnál perc/100 m. */
fun fmtPace(sPerKm: Int?, sport: String): String = when {
    sPerKm == null || sPerKm <= 0 -> "–"
    isRide(sport) -> "%.1f".format(HU, 3600.0 / sPerKm)
    sport == "swim" -> fmtClock(Math.round(sPerKm / 10.0))
    else -> fmtClock(sPerKm.toLong())
}

fun Context.toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

fun Planned.workout(): Workout = Json.decodeFromString(workoutJson)

@Composable
fun rememberData(): Pair<List<Planned>, List<Activity>> {
    val dao = LocalContext.current.dao
    val planned by remember { dao.planned() }.collectAsState(emptyList())
    val activities by remember { dao.activities() }.collectAsState(emptyList())
    return planned to activities.filter { !it.hidden }
}

/** Edzésindító, ami előbb elkéri a szükséges engedélyeket (értesítés; kardióhoz GPS; élő pulzushoz Bluetooth). */
@Composable
fun rememberStarter(): (Workout, Long?) -> Unit {
    val ctx = LocalContext.current
    var pending by remember { mutableStateOf<Pair<Workout, Long?>?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        pending?.let { (w, id) -> Player.start(ctx, w, id) }
        pending = null
    }
    return { planned, plannedId ->
        // Görgő nélkül a beltéri terv is kint megy, GPS-szel, bárhonnan indul.
        val workout = if (planned.sport == "indoor" && !ctx.roller) planned.copy(sport = "bike") else planned
        val missing = buildList {
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
            if (!isIndoor(workout.sport) && (isCardio(workout.sport) || workout.steps().any { it.distanceM != null })) add(Manifest.permission.ACCESS_FINE_LOCATION)
            if (ctx.prefs.getBoolean("live_hr", true)) addAll(HeartRateMonitor.PERMISSIONS)
        }.distinct().filter { ctx.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) Player.start(ctx, workout, plannedId)
        else { pending = workout to plannedId; launcher.launch(missing.toTypedArray()) }
    }
}

@Composable
fun Title(text: String) = Text(text, style = MaterialTheme.typography.headlineLarge, modifier = Modifier.padding(top = 12.dp, bottom = 8.dp))

@Composable
fun Section(text: String, info: String? = null) = Row(Modifier.padding(top = 12.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(text, style = MaterialTheme.typography.titleMedium)
    info?.let { Info(it) }
}

/** Kártya címe; opens: koppintásra részletek nyílnak. */
@Composable
fun CardTitle(text: String, opens: Boolean = false, info: String? = null) = Row(Modifier.padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(text, Modifier.weight(1f, fill = opens), style = MaterialTheme.typography.titleMedium)
    info?.let { Info(it) }
    if (opens) Chevron()
}

/** Kis ⓘ gomb: a magyarázat csak koppintásra jelenik meg. A sort nem teszi magasabbá, a koppintható területe viszont nagy. */
@Composable
fun Info(text: String) {
    var open by remember { mutableStateOf(false) }
    Box {
        Box(
            Modifier.layout { m, c -> val p = m.measure(c.copy(minHeight = 0)); val h = 24.dp.roundToPx(); layout(p.width, h) { p.place(0, (h - p.height) / 2) } }
                .size(44.dp).clip(CircleShape).clickable(onClickLabel = "Magyarázat") { open = true },
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Outlined.Info, "Mit jelent?", Modifier.size(20.dp), tint = LocalContentColor.current.copy(alpha = 0.7f)) }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            Text(text, Modifier.padding(horizontal = 16.dp, vertical = 8.dp).widthIn(max = 280.dp), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** Az edzés szerkezete oszlopokban: szélesség = hossz, magasság = intenzitás (célzóna). color: színes kártyán a zónaszínek helyett. */
@Composable
fun WorkoutShape(workout: Workout, modifier: Modifier = Modifier, current: Int? = null, color: Color? = null) {
    val steps = remember(workout) { workout.steps().filter { !it.manual } }
    if (steps.size < 2) return
    fun zoneOf(s: Step) = if (s.rest) 1 else targetZone(s.info) ?: if (s.distanceM != null) 4 else 2
    val top = steps.maxOf(::zoneOf)   // a legkeményebb szakasz tölti ki a magasságot, így fölötte nem marad üres hely
    Row(modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        steps.forEachIndexed { i, s ->
            val zone = zoneOf(s)
            val seconds = s.durationS?.toFloat() ?: (s.distanceM!! * 0.36f)   // táv: 6:00/km-rel becsülve, csak a rajzhoz
            Box(
                Modifier.weight(seconds.coerceAtLeast(1f)).fillMaxHeight((0.2f + 0.16f * zone) / (0.2f + 0.16f * top)).clip(RoundedCornerShape(3.dp))
                    .background((color ?: ZONE_COLORS[zone]).copy(alpha = if (current != null && i < current) 0.35f else 1f)),
            )
        }
    }
}

@Composable
fun PlannedMenu(p: Planned, onStart: (Workout, Long?) -> Unit, workout: Workout) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    fun save(new: Planned) { menu = false; scope.launch { ctx.dao.update(new) } }
    Box {
        IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Műveletek") }
        DropdownMenu(menu, onDismissRequest = { menu = false }) {
            if (p.status == PLANNED) {
                // Az egymás utáni, azonos sorozatszámú gyakorlatok körökben is mehetnek (A, B, C, A, B, C…).
                if (workout.canCircuit()) DropdownMenuItem({ Text("Indítás körökben") }, onClick = { menu = false; onStart(workout.asCircuit(), p.id) })
                DropdownMenuItem({ Text("Megjelölöm késznek") }, onClick = { save(p.copy(status = DONE)) })
                DropdownMenuItem({ Text("Változtatnék") }, onClick = { menu = false; UiState.change = ChangeRequest(p.id) })
            } else DropdownMenuItem({ Text("Visszaállítás") }, onClick = { save(p.copy(status = PLANNED, activityId = null)) })
        }
    }
}

@Composable
fun PlannedCard(p: Planned, onStart: (Workout, Long?) -> Unit, showDate: Boolean = false, change: Boolean = false) =
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) { PlannedRow(p, onStart, showDate, change) }

/** Egy tervezett edzés sora, kártya nélkül: több egymás alatt egy közös kártyára kerül. */
@Composable
fun PlannedRow(p: Planned, onStart: (Workout, Long?) -> Unit, showDate: Boolean = false, change: Boolean = false) {
    val workout = remember(p.workoutJson) { p.workout() }
    Row(Modifier.padding(start = 16.dp, top = 16.dp, bottom = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        SportBadge(p.sport, filled = p.status == DONE)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            val state = when (p.status) { DONE -> "Kész"; SKIPPED -> "Kihagyva"; else -> null }
            listOfNotNull(if (showDate) fmtDay(LocalDate.ofEpochDay(p.date)) else null, state).takeIf { it.isNotEmpty() }?.let {
                Text(it.joinToString(" · "), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.outline)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(p.title, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleMedium)
                workout.notes?.takeIf { workout.summary().isNotEmpty() }?.let { Info(it) }
            }
            workout.summary().ifEmpty { listOfNotNull(workout.notes) }.forEach {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (change && p.status == PLANNED) LinkButton("Változtatnék") { UiState.change = ChangeRequest(p.id) }
        }
        if (p.status == PLANNED)
            IconButton(onClick = { onStart(workout, p.id) }) { Glyph(R.drawable.ic_play, "${p.title} indítása", tint = sportColor(p.sport)) }
        PlannedMenu(p, onStart, workout)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DatePick(initial: LocalDate, onDismiss: () -> Unit, onPick: (LocalDate) -> Unit) {
    val state = rememberDatePickerState(initial.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli())
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                state.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                onDismiss()
            }) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Mégse") } },
    ) { DatePicker(state) }
}
