package hu.edzes.ui

import hu.edzes.roller
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import hu.edzes.UiState
import hu.edzes.data.Templates
import hu.edzes.model.Workout
import hu.edzes.model.monday
import hu.edzes.model.sportName
import hu.edzes.model.steps
import hu.edzes.model.summary
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

private val MONTH = DateTimeFormatter.ofPattern("yyyy. LLLL", HU)

/** Minden edzés egy oldalon, egymás alatt: indítás, a hét terve, majd ami már megvolt. */
@Composable
fun TrainingScreen() {
    val ctx = LocalContext.current
    val (planned, activities) = rememberData()
    val start = rememberStarter()
    val today = LocalDate.now()
    var week by rememberSaveable { mutableIntStateOf(0) }   // 0 = ez a hét, 1 = jövő hét…
    var more by rememberSaveable { mutableStateOf(false) }
    var intervalDialog by remember { mutableStateOf(false) }
    var templates by remember { mutableStateOf(Templates.load(ctx)) }
    var open by remember { mutableStateOf<Long?>(null) }
    val monday = today.plusWeeks(week.toLong()).monday()
    // Ami megvolt, az lejjebb, a korábbi edzések közt látszik; itt a hét még mérés nélküli tervei vannak.
    val plans = planned.filter { LocalDate.ofEpochDay(it.date).monday() == monday && it.activityId == null }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
        item { Title("Edzések") }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Edzés indítása most", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    QuickStart("run", "Futás") { start(Workout(sportName("run"), "run"), null) }
                    QuickStart("bike", "Bringa") { start(Workout(sportName("bike"), "bike"), null) }
                    QuickStart("swim", "Úszás") { start(Workout(sportName("swim"), "swim"), null) }
                }
                Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
                    Column {
                        Surface({ more = !more }, color = Color.Transparent) {
                            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("Más edzés", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                                Icon(if (more) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown, if (more) "Bezárás" else "Lenyitás")
                            }
                        }
                        if (more) {
                            if (ctx.roller) StartRow("indoor", "Görgő") { UiState.roller = RollerRequest() }
                            StartRow("strength", "Súlyzós") { start(Workout("Súlyzós edzés", "strength"), null) }
                            StartRow("football", "Foci") { start(Workout(sportName("football"), "football"), null) }
                            StartRow("hiit", "Intervall") { intervalDialog = true }
                            if (templates.isNotEmpty()) MenuLabel("Mentett edzések")
                            templates.forEach { t ->
                                // Erősítésnél a gyakorlatok neve elég, a teljes leírás túl hosszú lenne ide.
                                val exercises = t.steps().mapNotNull { it.exercise }.distinct()
                                StartRow(t.sport, t.title, exercises.ifEmpty { t.summary() }.joinToString(", "), onDelete = { templates = templates - t; Templates.save(ctx, templates) }) { start(t, null) }
                            }
                            MenuLabel("Már megvolt")
                            StartRow("other", "Edzés beírása utólag") { UiState.entry = true }
                        }
                    }
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                WeekPanel(planned, activities, today, week) { week = it }
                UndoCard(planned)
            }
        }
        if (plans.isNotEmpty()) item(key = "terv") {
            Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
                Column { plans.forEachIndexed { i, p ->
                    if (i > 0) HorizontalDivider(Modifier.padding(start = 72.dp), color = MaterialTheme.colorScheme.outlineVariant)
                    PlannedRow(p, start, showDate = true)
                } }
            }
        }

        item { Text("Korábbi edzések", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleLarge) }
        if (activities.isEmpty()) item {
            Text("Még nincs edzés.", style = MaterialTheme.typography.bodyMedium)
        }
        activities.groupBy { YearMonth.from(dayOf(it.startMs)) }.forEach { (month, list) ->
            item(key = month.toString()) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(month.format(MONTH).replaceFirstChar { it.uppercase() }, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Text("${list.size} edzés, ${fmtHours(list.sumOf { it.durationS })}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
                }
            }
            items(list, key = { it.id }) { a -> ActivityCard(a) { open = a.id } }
        }
    }

    activities.firstOrNull { it.id == open }?.let { ActivityDialog(it) { open = null } }
    if (intervalDialog) IntervalDialog(onDismiss = { intervalDialog = false }) { workout, save ->
        if (save) { templates = templates + workout; Templates.save(ctx, templates) }
        start(workout, null)
    }
}

@Composable
private fun MenuLabel(text: String) =
    Text(text, Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.outline)

/** A legördülő lista egy sora. */
@Composable
private fun StartRow(sport: String, title: String, info: String? = null, onDelete: (() -> Unit)? = null, onClick: () -> Unit) = Surface(onClick, color = Color.Transparent) {
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        SportBadge(sport, 40.dp)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (info != null) Text(info, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
        }
        onDelete?.let { IconButton(onClick = it) { Icon(Icons.Default.Close, "$title törlése") } }
    }
}
