package hu.edzes.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import hu.edzes.UiState
import hu.edzes.data.Activity
import hu.edzes.data.Planned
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

/** Minden edzés egy helyen: ami jön (indítás, a hét terve), és ami megvolt. */
@Composable
fun TrainingScreen() {
    val (planned, activities) = rememberData()
    var past by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Title("Edzések")
        Row(Modifier.padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(!past, onClick = { past = false }, label = { Text("Indítás és terv") })
            FilterChip(past, onClick = { past = true }, label = { Text("Korábbi edzések") })
        }
        if (past) PastActivities(activities) else StartAndPlan(planned, activities)
    }
}

@Composable
private fun PastActivities(activities: List<Activity>) {
    var open by remember { mutableStateOf<Long?>(null) }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
        if (activities.isEmpty()) item {
            Text("Még nincs edzés. Az órával mért edzések a Health Connectből, a többi a Stravából érkezik.")
        }
        activities.groupBy { YearMonth.from(dayOf(it.startMs)) }.forEach { (month, list) ->
            item(key = month.toString()) {
                Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.Bottom) {
                    Text(month.format(MONTH).replaceFirstChar { it.uppercase() }, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Text("${list.size} edzés, ${fmtHours(list.sumOf { it.durationS })}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
                }
            }
            items(list, key = { it.id }) { a -> ActivityCard(a) { open = a.id } }
        }
    }
    activities.firstOrNull { it.id == open }?.let { ActivityDialog(it) { open = null } }
}

@Composable
private fun StartAndPlan(planned: List<Planned>, activities: List<Activity>) {
    val ctx = LocalContext.current
    val start = rememberStarter()
    val today = LocalDate.now()
    var intervalDialog by remember { mutableStateOf(false) }
    var week by rememberSaveable { mutableIntStateOf(0) }   // 0 = ez a hét, 1 = jövő hét…
    var templates by remember { mutableStateOf(Templates.load(ctx)) }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Section("Edzés indítása most")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QuickStart("run", "Futás") { start(Workout(sportName("run"), "run"), null) }
            QuickStart("bike", "Bringa") { start(Workout(sportName("bike"), "bike"), null) }
            QuickStart("indoor", "Görgő") { UiState.roller = RollerRequest() }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QuickStart("swim", "Úszás") { start(Workout(sportName("swim"), "swim"), null) }
            QuickStart("strength", "Súlyzós") { start(Workout("Súlyzós edzés", "strength"), null) }
            QuickStart("football", "Foci") { start(Workout(sportName("football"), "football"), null) }
            QuickStart("hiit", "Intervall") { intervalDialog = true }
        }

        TextButton(onClick = { UiState.entry = true }) { Text("Edzés beírása utólag") }

        WeekPanel(planned, activities, today, week) { week = it }
        // Ami megvolt, az a Korábbi edzések közt látszik; itt a hét még mérés nélküli tervei vannak.
        val monday = today.plusWeeks(week.toLong()).monday()
        planned.filter { LocalDate.ofEpochDay(it.date).monday() == monday && it.activityId == null }.forEach { PlannedCard(it, start, showDate = true) }

        if (templates.isNotEmpty()) Section("Mentett edzések")
        templates.forEach { t ->
            Surface(onClick = { start(t, null) }, shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    SportBadge(t.sport)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(t.title, style = MaterialTheme.typography.titleMedium)
                        // Erősítésnél a gyakorlatok neve elég, a teljes leírás túl hosszú lenne ide.
                        val exercises = t.steps().mapNotNull { it.exercise }.distinct()
                        Text(exercises.ifEmpty { null }?.joinToString(", ") ?: t.summary().joinToString(" · "), maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
                    }
                    IconButton(onClick = { templates = templates - t; Templates.save(ctx, templates) }) { Icon(Icons.Default.Close, "Törlés") }
                }
            }
        }
    }

    if (intervalDialog) IntervalDialog(onDismiss = { intervalDialog = false }) { workout, save ->
        if (save) { templates = templates + workout; Templates.save(ctx, templates) }
        start(workout, null)
    }
}
