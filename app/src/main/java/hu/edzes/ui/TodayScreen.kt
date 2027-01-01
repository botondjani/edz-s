package hu.edzes.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.PermissionController
import hu.edzes.data.DONE
import hu.edzes.data.SKIPPED
import hu.edzes.data.Templates
import hu.edzes.model.intervalWorkout
import hu.edzes.model.Workout
import hu.edzes.model.sportName
import hu.edzes.model.steps
import hu.edzes.model.summary
import hu.edzes.sync.Hc
import hu.edzes.sync.Sheet
import hu.edzes.sync.Sync
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.text.font.FontWeight
import hu.edzes.R
import hu.edzes.UiState
import hu.edzes.dao
import hu.edzes.data.Activity
import hu.edzes.data.PLANNED
import hu.edzes.data.Planned
import hu.edzes.data.Sessions
import hu.edzes.model.DAY_LETTERS
import androidx.compose.foundation.layout.FlowRow
import androidx.core.content.edit
import hu.edzes.model.easier
import hu.edzes.model.easyDayHint
import hu.edzes.model.isCardio
import hu.edzes.model.isEasy
import hu.edzes.model.isRide
import hu.edzes.model.swapKey
import hu.edzes.model.swapOffer
import hu.edzes.prefs
import kotlinx.serialization.json.Json
import hu.edzes.model.greeting
import hu.edzes.model.monday
import hu.edzes.model.weekSummary
import hu.edzes.player.Player
import hu.edzes.player.store
import java.time.format.DateTimeFormatter

@Composable
fun TodayScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val (planned, activities) = rememberData()
    val start = rememberStarter()
    val today = LocalDate.now()
    val syncing by Sync.running.collectAsState()
    val health by HealthData.state.collectAsState()
    LaunchedEffect(syncing) { if (!syncing) HealthData.refresh(ctx) }
    val name = remember { Sheet.config(ctx)?.nev.orEmpty() }
    val syncStatus by Sync.status.collectAsState()
    var intervalDialog by remember { mutableStateOf(false) }
    var openActivity by remember { mutableStateOf<Long?>(null) }
    var week by rememberSaveable { mutableIntStateOf(0) }   // 0 = ez a hét, 1 = jövő hét…
    var templates by remember { mutableStateOf(Templates.load(ctx)) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(greeting(LocalTime.now().hour, name), style = MaterialTheme.typography.headlineLarge)
                Text(today.format(WEEKDAY_DATE).replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.outline)
            }
            if (syncing) CircularProgressIndicator(Modifier.padding(12.dp).size(24.dp), strokeWidth = 2.dp)
            else IconButton(onClick = { scope.launch { Sync.run(ctx.applicationContext) } }) { Glyph(R.drawable.ic_sync, "Szinkronizálás") }
            IconButton(onClick = { UiState.settings = true }) { Glyph(R.drawable.ic_settings, "Beállítások") }
        }

        LeftoverCard()
        HealthConnectCard()
        // Csak a baj látszik itt; a rendben lefutott szinkron részletei a Beállításokban vannak.
        if ("hiba" in syncStatus || "FIGYELEM" in syncStatus) Notice(syncStatus)
        val todays = planned.filter { it.date == today.toEpochDay() }
        health.health?.let { easyDayHint(it, today) }?.let { EasyDayCard(it, todays.firstOrNull { p -> p.status == PLANNED }) }
        SwapCard(planned, activities, today)
        val waiting = activities.filter { it.needsRoute }
        if (waiting.isNotEmpty())
            Notice("${waiting.size} edzés útvonalának feltöltéséhez engedély kell. Koppints ide, és válaszd a „Minden útvonal engedélyezése” lehetőséget.") { openActivity = waiting.first().id }

        val next = planned.firstOrNull { it.date > today.toEpochDay() && it.status == PLANNED }
        todays.forEach { HeroCard(it, start) }
        if (todays.isEmpty()) Panel {
            Text("Mára nincs terv", style = MaterialTheme.typography.titleLarge)
            Text(
                next?.let { "A következő: ${it.title}, ${fmtDay(LocalDate.ofEpochDay(it.date))}" } ?: "Pihenj, vagy indíts egy szabad edzést lent.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.outline,
            )
        }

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

        WeekPanel(planned, activities, today, week) { week = it }
        val monday = today.plusWeeks(week.toLong()).monday()
        for (i in 0L..6L) {
            val day = monday.plusDays(i)
            // A mai terv felül látszik; amihez van mért edzés, annak az eredménye szerepel itt.
            if (day != today) planned.filter { it.date == day.toEpochDay() && it.activityId == null }.forEach { PlannedCard(it, start, showDate = true) }
            activities.filter { dayOf(it.startMs) == day }.forEach { a ->
                Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
                    Box(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) { ActivityRow(a) { openActivity = a.id } }
                }
            }
        }
    }

    if (intervalDialog) IntervalDialog(onDismiss = { intervalDialog = false }) { workout, save ->
        if (save) { templates = templates + workout; Templates.save(ctx, templates) }
        start(workout, null)
    }
    activities.firstOrNull { it.id == openActivity }?.let { ActivityDialog(it) { openActivity = null } }
}

private val WEEKDAY_DATE = DateTimeFormatter.ofPattern("EEEE, MMMM d.", HU)
private val SHORT_DAY = DateTimeFormatter.ofPattern("MMM d.", HU)

/** Figyelmeztetés vagy teendő, ami csak akkor látszik, ha tényleg van. */
@Composable
fun Notice(text: String, onClick: (() -> Unit)? = null) = Surface(
    Modifier.fillMaxWidth().let { if (onClick != null) it.clickable(onClick = onClick) else it },
    shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.tertiaryContainer,
) { Text(text, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium) }

/** Két rossz jelnél: a javaslat, és egy gomb, ami könnyít a mai edzésen. Magától semmi nem változik. */
@Composable
private fun EasyDayCard(hint: String, p: Planned?) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val today = LocalDate.now().toString()
    var refused by remember { mutableStateOf(ctx.prefs.getString("easy_refused", "") == today) }
    val workout = p?.let { remember(it.workoutJson) { it.workout() } }
    if (p == null || workout == null || workout.title.endsWith("(könnyebb)") || isEasy(workout) && isCardio(p.sport)) return Notice(hint)
    if (refused) return
    Panel(color = MaterialTheme.colorScheme.tertiaryContainer) {
        Text(hint, style = MaterialTheme.typography.bodyMedium)
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                val easier = workout.easier()
                ctx.prefs.edit { putString("eased", "${p.id}|${p.workoutJson}") }
                scope.launch { ctx.dao.update(p.copy(title = easier.title, workoutJson = Json.encodeToString(easier))) }
            }) { Text("Könnyítek") }
            TextButton(onClick = { ctx.prefs.edit { putString("easy_refused", today) }; refused = true }) { Text("Marad az eredeti") }
        }
    }
}

/** Ha fociztál, kiválthat egy könnyű edzést a hétből; ezt te döntöd el. */
@Composable
private fun SwapCard(planned: List<Planned>, activities: List<Activity>, today: LocalDate) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var refused by remember { mutableStateOf(ctx.prefs.getStringSet("swap_refused", emptySet())!!) }
    val (game, p) = remember(planned, activities, today, refused) { swapOffer(planned, { it.workout() }, activities, today, refused) } ?: return
    Panel(color = MaterialTheme.colorScheme.tertiaryContainer) {
        Text("Fociztál (${fmtDay(dayOf(game.startMs))}). Kiváltsa ezt: ${p.title}, ${fmtDay(LocalDate.ofEpochDay(p.date))}?", style = MaterialTheme.typography.bodyMedium)
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { scope.launch { ctx.dao.update(p.copy(status = DONE, activityId = game.id)) } }) { Text("Igen, kiváltja") }
            TextButton(onClick = { refused = refused + swapKey(game, p); ctx.prefs.edit { putStringSet("swap_refused", refused) } }) { Text("Nem") }
        }
    }
}

/** Összeomlás vagy lemerülés után félbemaradt edzés: folytatható, vagy menthető addig, ameddig eljutott. */
@Composable
private fun LeftoverCard() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val starter = rememberStarter()
    var s by remember { mutableStateOf(Sessions.load(ctx)) }
    val left = s ?: return
    Panel(color = MaterialTheme.colorScheme.tertiaryContainer) {
        Text("Félbemaradt edzés", style = MaterialTheme.typography.titleMedium)
        Text("${left.workout.title}, ${fmtClock(left.totalMs / 1000)}" + if (left.totalDistM > 0) ", ${fmtKm(left.totalDistM)}" else "", style = MaterialTheme.typography.bodyMedium)
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { s = null; Player.restore = true; starter(left.workout, left.plannedId) }) { Text("Folytatom") }
            TextButton(onClick = {
                s = null
                scope.launch {
                    val hr = Sessions.heartRates(ctx).mapNotNull { p -> p.hr?.let { p.timeMs to it } }
                    Player.finished.value = store(ctx.applicationContext, left, Sessions.points(ctx), hr)
                    Sessions.clear(ctx)
                }
            }) { Text("Mentem") }
            TextButton(onClick = { s = null; Sessions.clear(ctx) }) { Text("Eldobom") }
        }
    }
}

/** A mai edzés: ez a képernyő legfontosabb eleme, a sport színével. */
@Composable
private fun HeroCard(p: Planned, onStart: (Workout, Long?) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val workout = remember(p.workoutJson) { p.workout() }
    val color = sportColor(p.sport)
    var entering by remember { mutableStateOf(false) }
    val original = remember(p.workoutJson) { ctx.prefs.getString("eased", null)?.split('|', limit = 2)?.takeIf { it[0] == "${p.id}" && it[1] != p.workoutJson }?.get(1) }
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = color.copy(alpha = 0.16f).compositeOver(MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SportBadge(p.sport, 48.dp, filled = p.status == DONE)
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(if (p.status == DONE) "Mára kész" else if (p.status == SKIPPED) "Mára kihagyva" else "Mai edzés", style = MaterialTheme.typography.labelLarge, color = color)
                    Text(p.title, style = MaterialTheme.typography.headlineSmall)
                }
                PlannedMenu(p, onStart, workout)
            }
            WorkoutShape(workout, Modifier.padding(top = 16.dp))
            workout.summary().forEach { Text(it, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyLarge) }
            workout.notes?.let { Text(it, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (entering) ManualEntry(p.sport, measuredS = null, Modifier.padding(top = 16.dp), onDismiss = { entering = false }) { seconds, meters, from ->
                scope.launch { if (enterActivity(ctx, p.sport, p.title, from!!, seconds, meters, p)) entering = false }
            } else if (p.status == PLANNED) {
                val colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = MaterialTheme.colorScheme.surfaceContainerLowest)
                Button({ onStart(workout, p.id) }, Modifier.padding(top = 16.dp).fillMaxWidth().height(56.dp), colors = colors) {
                    Glyph(R.drawable.ic_play, null, tint = MaterialTheme.colorScheme.surfaceContainerLowest)
                    Text(if (p.sport == "bike") "Indítás a szabadban" else "Indítás", Modifier.padding(start = 8.dp), style = MaterialTheme.typography.titleMedium)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (isRide(p.sport)) TextButton({ UiState.roller = RollerRequest(workout, p.id) }) { Text(if (p.sport == "bike") "Inkább görgőn" else "Útvonallal") }
                    if (p.sport == "indoor") TextButton({ onStart(workout.copy(sport = "bike"), p.id) }) { Text("Inkább a szabadban") }
                    TextButton({ entering = true }) { Text("Már megcsináltam") }
                    original?.let { json -> TextButton({ scope.launch { ctx.dao.update(p.copy(title = Json.decodeFromString<Workout>(json).title, workoutJson = json)) } }) { Text("Vissza az eredetire") } }
                }
            }
        }
    }
}

/** Egy hét egy pillantásra, lapozható: naponként a sport ikonja (teli = kész), alatta az összesítő. */
@Composable
private fun WeekPanel(planned: List<Planned>, activities: List<Activity>, today: LocalDate, offset: Int, onOffset: (Int) -> Unit) {
    val monday = today.plusWeeks(offset.toLong()).monday()
    val week = weekSummary(planned, activities, monday)
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(when (offset) { 0 -> "Ez a hét"; 1 -> "Jövő hét"; -1 -> "Múlt hét"; else -> "${monday.format(SHORT_DAY)} – ${monday.plusDays(6).format(SHORT_DAY)}" }, style = MaterialTheme.typography.titleMedium)
                Text(week.progress, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            }
            IconButton(onClick = { onOffset(offset - 1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Előző hét") }
            IconButton(onClick = { onOffset(offset + 1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Következő hét") }
        }
        Row(Modifier.padding(vertical = 12.dp)) {
            week.days.forEachIndexed { i, d ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    val isToday = offset == 0 && i == today.dayOfWeek.value - 1
                    Text(DAY_LETTERS[i], style = MaterialTheme.typography.labelMedium, fontWeight = if (isToday) FontWeight.Bold else null,
                        color = if (isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline)
                    Box(Modifier.padding(top = 6.dp).size(36.dp), contentAlignment = Alignment.Center) {
                        if (d.sport != null) SportBadge(d.sport, 36.dp, filled = d.done)
                        else Box(Modifier.size(6.dp).clip(CircleShape).background(MaterialTheme.colorScheme.outlineVariant))
                    }
                }
            }
        }
        if (offset == 0 || week.days.any { it.done }) Text(week.totals, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.outline)
    }
}

@Composable
private fun RowScope.QuickStart(sport: String, label: String, onClick: () -> Unit) = Surface(
    onClick, Modifier.weight(1f), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer,
) {
    Column(Modifier.padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        SportBadge(sport, 40.dp)
        Text(label, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}

/** Amíg a Health Connect nincs összekapcsolva, a főképernyőn is szólunk, egy gombnyomásos beállítással. */
@Composable
private fun HealthConnectCard() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    if (!remember { Hc.available(ctx) }) return
    var tick by remember { mutableIntStateOf(0) }
    val granted by produceState(true, tick) { value = runCatching { Hc(ctx).granted() }.getOrDefault(false) }
    val request = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) {
        tick++
        scope.launch { Sync.run(ctx.applicationContext) }
    }
    if (!granted) Notice("A Health Connect nincs összekapcsolva, ezért az órával (Fitbit / Google Health) mért edzések és a pulzus nem jelennek meg. Koppints ide az engedélyek megadásához.") {
        request.launch(Hc.REQUEST)
    }
}

/** Intervall edzés összeállítása: bemelegítés, N × (munka idő vagy táv szerint + pihenő), levezetés. */
@Composable
private fun IntervalDialog(onDismiss: () -> Unit, onStart: (Workout, save: Boolean) -> Unit) {
    var sport by remember { mutableStateOf("run") }
    var name by remember { mutableStateOf("") }
    var warmup by remember { mutableStateOf("10") }
    var work by remember { mutableStateOf("400") }
    var byDistance by remember { mutableStateOf(true) }
    var rest by remember { mutableStateOf("90") }
    var rounds by remember { mutableStateOf("6") }
    var cooldown by remember { mutableStateOf("5") }
    var save by remember { mutableStateOf(false) }
    val gym = sport == "hiit"
    val w = work.toIntOrNull()?.takeIf { it > 0 }
    val r = rest.toIntOrNull()?.takeIf { it >= 0 }
    val n = rounds.toIntOrNull()?.takeIf { it > 0 }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Intervall edzés") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("run" to "Futás", "bike" to "Kerékpár", "hiit" to "Terem").forEach { (s, label) ->
                        FilterChip(sport == s, onClick = { sport = s; if (s == "hiit") byDistance = false }, label = { Text(label) })
                    }
                }
                if (!gym) NumberField("Bemelegítés (perc)", warmup) { warmup = it }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    NumberField(if (byDistance) "Munka (m)" else "Munka (mp)", work, Modifier.weight(1f)) { work = it }
                    if (!gym) {
                        FilterChip(byDistance, onClick = { byDistance = true }, label = { Text("táv") })
                        FilterChip(!byDistance, onClick = { byDistance = false }, label = { Text("idő") })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberField("Pihenő (mp)", rest, Modifier.weight(1f)) { rest = it }
                    NumberField("Körök", rounds, Modifier.weight(1f)) { rounds = it }
                }
                if (!gym) NumberField("Levezetés (perc)", cooldown) { cooldown = it }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(save, { save = it })
                    Text("Mentés a gyors indításhoz")
                }
                if (save) OutlinedTextField(name, { name = it }, label = { Text("Név (nem kötelező)") }, singleLine = true)
            }
        },
        confirmButton = {
            TextButton(enabled = w != null && r != null && n != null, onClick = {
                onDismiss()
                onStart(intervalWorkout(sport, name, warmup.toIntOrNull() ?: 0, w!!, byDistance, r!!, n!!, cooldown.toIntOrNull() ?: 0), save)
            }) { Text("Indítás") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Mégse") } },
    )
}

@Composable
fun NumberField(label: String, value: String, modifier: Modifier = Modifier, decimal: Boolean = false, onChange: (String) -> Unit) =
    OutlinedTextField(
        value, onChange, modifier, label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number),
    )
