package hu.edzes.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import hu.edzes.R
import hu.edzes.UiState
import hu.edzes.app
import hu.edzes.data.Activity
import hu.edzes.data.PLANNED
import hu.edzes.data.PlanEdits
import hu.edzes.data.Planned
import hu.edzes.data.SKIPPED
import hu.edzes.model.Moved
import hu.edzes.model.easyPace
import hu.edzes.model.freeDays
import hu.edzes.model.habitDays
import hu.edzes.model.minutes
import hu.edzes.model.replanWeek
import hu.edzes.model.resized
import hu.edzes.model.runNextTo
import hu.edzes.model.sportName
import hu.edzes.model.summary
import hu.edzes.model.swapTo
import hu.edzes.roller
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

/** Mit változtatnál: egy edzést (plannedId), vagy a hét hátralévő részét (null). */
class ChangeRequest(val plannedId: Long?)

private val WEEKDAY = DateTimeFormatter.ofPattern("EEEE", HU)
private val CHIP_DAY = DateTimeFormatter.ofPattern("EEE d.", HU)

private fun dayName(d: LocalDate, today: LocalDate) = when (d) { today -> "ma"; today.plusDays(1) -> "holnap"; else -> d.format(WEEKDAY) }

/** Gyors változtatás a terven. Amíg nem koppintasz az „Így legyen” gombra, semmi nem módosul, utána aznap visszavonható. */
@Composable
fun ChangeScreen(request: ChangeRequest, onClose: () -> Unit) {
    val (planned, activities) = rememberData()
    val p = planned.firstOrNull { it.id == request.plannedId }
    if (request.plannedId == null) ChangeWeek(planned, activities, onClose) else if (p != null) ChangeOne(p, planned, activities, onClose)
}

@Composable
private fun ChangeOne(p: Planned, planned: List<Planned>, activities: List<Activity>, onClose: () -> Unit) = DetailPage("Változtatnék", rememberScrollState(), onClose) {
    val ctx = LocalContext.current
    val today = LocalDate.now()
    val workout = remember(p.workoutJson) { p.workout() }
    var sport by remember { mutableStateOf(p.sport) }
    var day by remember { mutableStateOf(LocalDate.ofEpochDay(p.date)) }
    var picked by remember { mutableStateOf<Int?>(null) }
    var picking by remember { mutableStateOf(false) }
    val neighbour = runNextTo(day, planned, activities, p.id).takeIf { sport == "run" }
    val original = workout.minutes()
    // Két egymás utáni futónapnál az újonnan berakott futás rövidebb legyen.
    val suggested = if (sport == p.sport) original else (original ?: 40).let { if (neighbour != null) (it * 0.15).roundToInt() * 5 else it }
    val minutes = picked ?: suggested
    val changed = when {
        sport == "bike" && p.sport == "indoor" || sport == "indoor" && p.sport == "bike" -> workout.copy(sport = sport).let { if (minutes == null) it else it.resized(minutes) }
        sport != p.sport -> workout.swapTo(sport, minutes!!, easyPace(planned) { it.workout() })
        minutes != null -> workout.resized(minutes)
        else -> workout
    }
    fun save(text: String, after: Planned) { ctx.app.scope.launch { PlanEdits.apply(ctx.app, text, listOf(Moved(p, after))) }; onClose() }

    Panel {
        Text("Mi legyen?", style = MaterialTheme.typography.titleMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            (listOf(p.sport) + listOfNotNull("run", "bike", "indoor".takeIf { ctx.roller }, "swim").filter { it != p.sport }).forEach { s ->
                FilterChip(sport == s, onClick = { sport = s; picked = null }, label = { Text(shortName(s)) }, leadingIcon = { Glyph(sportIcon(s), null, Modifier.size(20.dp)) })
            }
        }
        if (minutes != null) Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Hossz", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            FilledTonalIconButton({ picked = (minutes - 5).coerceAtLeast(10) }) { Glyph(R.drawable.ic_minus, "Rövidebb") }
            Text("$minutes perc", Modifier.size(104.dp, 32.dp), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
            FilledTonalIconButton({ picked = (minutes + 5).coerceAtMost(600) }) { Glyph(R.drawable.ic_plus, "Hosszabb") }
        }
        Text("Mikor?", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            (0L..7L).map { today.plusDays(it) }.forEach { d ->
                FilterChip(day == d, onClick = { day = d }, label = { Text(if (d <= today.plusDays(1)) dayName(d, today).replaceFirstChar { it.uppercase() } else d.format(CHIP_DAY)) })
            }
            val far = day !in today..today.plusDays(7)
            FilterChip(far, onClick = { picking = true }, label = { Text(if (far) fmtDay(day) else "Más nap") })
        }
    }

    Panel(color = sportColor(sport), contentColor = onSport) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Glyph(sportIcon(sport), null, Modifier.size(36.dp))
            Column(Modifier.padding(start = 12.dp)) {
                Text(fmtDay(day), style = MaterialTheme.typography.labelLarge)
                Text(changed.title, style = MaterialTheme.typography.titleLarge)
                changed.summary().forEach { Text(it, style = MaterialTheme.typography.bodyLarge) }
            }
        }
    }
    if (picking) DatePick(day, onDismiss = { picking = false }) { if (it >= today) day = it }
    if (workout.blocks.isNotEmpty() && changed.blocks != workout.blocks) Notice("A szakaszok kimaradnak, egyenletes, könnyű edzés lesz belőle.")
    val sameDay = planned.firstOrNull { it.id != p.id && it.date == day.toEpochDay() && it.status == PLANNED }
    if (neighbour != null) Notice("Két egymás utáni futónap lesz (${dayName(neighbour.first, today)}: ${neighbour.second})." + if (sport != p.sport && picked == null) " Ezért rövidebbet ajánlok." else "")
    if (sameDay != null) Notice("Aznapra már van: ${sameDay.title}.")
    val after = p.copy(date = day.toEpochDay(), title = changed.title, sport = changed.sport, workoutJson = if (changed == workout) p.workoutJson else Json.encodeToString(changed))
    Button({ save(if (day.toEpochDay() == p.date) "${p.title} helyett ${changed.title}, ${changed.summary().joinToString(" · ")}".takeIf { sport != p.sport } ?: "${changed.title}: ${changed.summary().joinToString(" · ")}" else "${changed.title}: ${fmtDay(day)}", after) },
        Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = after != p) { Text("Így legyen", style = MaterialTheme.typography.titleMedium) }
    Links {
        LinkButton("Kihagyom") { save("Kihagyva: ${p.title}", p.copy(status = SKIPPED)) }
        LinkButton("Az egész hetet átrakom") { UiState.change = ChangeRequest(null) }
    }
}

/** A hét hátralévő edzései új napokra: te mondod meg, melyik nap nem jó, az app szétosztja. */
@Composable
private fun ChangeWeek(planned: List<Planned>, activities: List<Activity>, onClose: () -> Unit) = DetailPage("A hét átrakása", rememberScrollState(), onClose) {
    val ctx = LocalContext.current
    val today = LocalDate.now()
    var blocked by remember { mutableStateOf(emptySet<LocalDate>()) }
    val moves = remember(planned, activities, blocked) { replanWeek(planned, { it.workout() }, activities, today, blocked) }
    val free = freeDays(activities, today)
    Panel {
        Text("Melyik nap nem jó?", style = MaterialTheme.typography.titleMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            free.forEach { d -> FilterChip(d in blocked, onClick = { blocked = if (d in blocked) blocked - d else blocked + d }, label = { Text(d.format(WEEKDAY).replaceFirstChar { it.uppercase() }) }) }
        }
        habitDays(activities, "football", today).filter { d -> free.any { it.dayOfWeek == d } }.takeIf { it.isNotEmpty() }
            ?.let { days -> Text("Focinapod: ${days.joinToString(", ") { d -> free.first { it.dayOfWeek == d }.format(WEEKDAY) }}", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.outline) }
    }
    Panel {
        if (moves.isEmpty()) Text("A hét így is rendben van, nincs mit átrakni.", style = MaterialTheme.typography.bodyLarge)
        moves.forEach { (before, after) ->
            Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                SportBadge(before.sport)
                Column(Modifier.padding(start = 12.dp)) {
                    Text(before.title, style = MaterialTheme.typography.titleMedium)
                    Text(LocalDate.ofEpochDay(before.date).format(WEEKDAY) + if (after.status == SKIPPED) " helyett kimarad" else " helyett ${LocalDate.ofEpochDay(after.date).format(WEEKDAY)}", style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
    Button({ ctx.app.scope.launch { PlanEdits.apply(ctx.app, "Átrakva a hét: ${moves.size} edzés", moves) }; onClose() }, Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = moves.isNotEmpty()) {
        Text("Így legyen", style = MaterialTheme.typography.titleMedium)
    }
}

private fun shortName(sport: String) = when (sport) { "bike" -> "Bringa"; "indoor" -> "Görgő"; else -> sportName(sport) }

/** A mai módosítás a terven, amíg visszavonható. */
@Composable
fun UndoCard(planned: List<Planned>) {
    val ctx = LocalContext.current
    val changed by PlanEdits.changed.collectAsState()
    val edit = remember(changed) { PlanEdits.load(ctx).lastOrNull() }?.takeIf { e -> e.moves.any { it.after in planned } } ?: return
    Panel {
        Text("Módosítottad a tervet", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.outline)
        Text(edit.text, style = MaterialTheme.typography.bodyLarge)
        LinkButton("Vissza az eredetire") { ctx.app.scope.launch { if (!PlanEdits.undo(ctx.app)) ctx.toast("Ami azóta megváltozott vagy elkészült, az maradt") } }
    }
}
