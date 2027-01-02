package hu.edzes.ui

import hu.edzes.roller
import hu.edzes.model.countdown
import hu.edzes.model.Moved
import hu.edzes.data.Profiles
import hu.edzes.data.PlanEdits
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.saveable.rememberSaveable
import hu.edzes.model.swimMeters
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.PermissionController
import hu.edzes.data.DONE
import hu.edzes.data.SKIPPED
import hu.edzes.model.Health
import hu.edzes.model.Vital
import hu.edzes.model.scoreLabel
import hu.edzes.model.verdict
import androidx.compose.material3.FilledTonalButton
import kotlin.math.roundToInt
import hu.edzes.model.intervalWorkout
import hu.edzes.model.Workout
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.res.painterResource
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
fun TodayScreen(onTraining: () -> Unit, onHealth: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val (planned, activities) = rememberData()
    val start = rememberStarter()
    val today = LocalDate.now()
    val syncing by Sync.running.collectAsState()
    val health by HealthData.state.collectAsState()
    LaunchedEffect(syncing) { if (!syncing) HealthData.refresh(ctx) }
    val name = remember { ctx.prefs.getString("sheet_name", "")!! }
    val syncStatus by Sync.status.collectAsState()
    var openActivity by remember { mutableStateOf<Long?>(null) }
    var raceOpen by rememberSaveable { mutableStateOf(false) }
    var weekOpen by rememberSaveable { mutableStateOf(false) }
    val scroll = rememberScrollState()   // hogy visszalépéskor ugyanott folytatódjon
    val race = rememberRace()?.race
    if (raceOpen && race != null) return RaceDetail(race, activities, today) { raceOpen = false }
    if (weekOpen) return WeekDetail(planned, activities, today) { weekOpen = false }

    Column(
        Modifier.fillMaxSize().pageScroll(scroll).padding(horizontal = 16.dp).padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(today.format(WEEKDAY_DATE).replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.headlineLarge)
                Text(greeting(LocalTime.now().hour, name) + (race?.let { countdown(it.day, today) }?.let { (n, unit) -> " $n $unit a versenyig." } ?: ""), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.outline)
            }
            if (syncing) CircularProgressIndicator(Modifier.offset(x = 12.dp).padding(12.dp).size(24.dp), strokeWidth = 2.dp)
            else IconButton(modifier = Modifier.offset(x = 12.dp), onClick = { scope.launch { Sync.run(ctx.applicationContext) } }) { Glyph(R.drawable.ic_sync, "Szinkronizálás") }
            IconButton(modifier = Modifier.offset(x = 12.dp), onClick = { UiState.settings = true }) { Glyph(R.drawable.ic_settings, "Beállítások") }
        }

        LeftoverCard()
        HealthConnectCard()
        // Csak a baj látszik itt; a rendben lefutott szinkron részletei a Beállításokban vannak.
        if ("hiba" in syncStatus || "FIGYELEM" in syncStatus) Notice(syncStatus)
        val todays = planned.filter { it.date == today.toEpochDay() }
        health.health?.let { easyDayHint(it, today) }?.let { EasyDayCard(it, todays.firstOrNull { p -> p.status == PLANNED }) }
        UndoCard(planned)
        OfferCard(planned)
        MissedCard(planned, activities)
        SwapCard(planned, activities, today)
        val waiting = activities.filter { it.needsRoute }
        if (waiting.isNotEmpty())
            Notice("${waiting.size} edzés útvonala engedélyre vár. Koppints ide, és válaszd: „Minden útvonal engedélyezése”.") { openActivity = waiting.first().id }

        val next = planned.firstOrNull { it.date > today.toEpochDay() && it.status == PLANNED }
        todays.forEach { HeroCard(it, start) }
        if (todays.isEmpty()) Text("Ma nincs terv, pihenhetsz.", style = MaterialTheme.typography.titleLarge)
        if (next != null) {
            Section("Következő edzés")
            PlannedCard(next, start, showDate = true, change = true)
        }
        FilledTonalButton(onTraining, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Más edzés indítása vagy beírása") }
        TodoCard(today)
        WeekPanel(planned, activities, today, 0, onOpen = { weekOpen = true })
        HealthToday(health.health, today, onHealth)
        RaceCard(activities, today) { raceOpen = true }
    }
    activities.firstOrNull { it.id == openActivity }?.let { ActivityDialog(it) { openActivity = null } }
}

/** A mai alvás és életjelek röviden; csak mai mérés látszik, régi adat nem. */
@Composable
private fun HealthToday(h: Health?, today: LocalDate, onOpen: () -> Unit) {
    val night = h?.nights?.lastOrNull()?.takeIf { it.day == today }
    val vitals = listOf(Vital.RESTING_HR, Vital.HRV).mapNotNull { v -> h?.vitals?.get(v)?.takeIf { it.lastOrNull()?.day == today }?.let { v to it } }
    if (night == null && vitals.isEmpty()) return
    Panel(Modifier.clip(MaterialTheme.shapes.medium).clickable(onClickLabel = "Egészség megnyitása", onClick = onOpen)) {
        Row(Modifier.padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Hogy vagy ma?", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Chevron()
        }
        StatRow(*listOfNotNull(
            night?.let { "alvás" + (it.score?.let { s -> ", $s pont" } ?: "") to fmtHours(it.asleepS) },
            *vitals.map { (v, r) -> (if (v == Vital.HRV) "HRV" else "nyugalmi pulzus") to "${r.last().value.roundToInt()}" }.toTypedArray(),
        ).toTypedArray(), sizeSp = 24)
        val notes = listOfNotNull(night?.score?.let { "Alvás: ${scoreLabel(it)}" }) + vitals.mapNotNull { (v, r) -> verdict(v, r, r.last().value)?.let { "${if (v == Vital.HRV) "HRV" else "Pulzus"}: $it" } }
        if (notes.isNotEmpty()) Text(notes.joinToString(" · "), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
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
                scope.launch { PlanEdits.apply(ctx, easier.title, listOf(Moved(p, p.copy(title = easier.title, workoutJson = Json.encodeToString(easier))))) }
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

private val AMOUNT = Regex("^\\d+(?:[ ,–]\\d+)* ?(?:perc|km|m)(?= ·|$)")

/** A mai edzés: ez a képernyő legfontosabb eleme. Amíg hátravan, teli sportszínnel; utána ugyanolyan csendes, mint a többi kártya. */
@Composable
private fun HeroCard(p: Planned, onStart: (Workout, Long?) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val workout = remember(p.workoutJson) { p.workout() }
    val color = sportColor(p.sport)
    var entering by remember { mutableStateOf(false) }
    val solid = p.status == PLANNED && !entering
    val art = painterResource(sportIcon(p.sport))
    val outside = p.sport == "bike" || p.sport == "indoor" && !ctx.roller
    val ink = if (solid) onSport else MaterialTheme.colorScheme.onSurface
    // A cél eleje („8 km”, „40 perc”) a plakát nagy száma, a többi alatta.
    val amount = if (solid) workout.target?.let { AMOUNT.find(it) } else null
    Panel(Modifier.clip(MaterialTheme.shapes.medium).let { m ->
        if (!solid || entering) m.background(MaterialTheme.colorScheme.surfaceContainer) else m.background(color).drawBehind {
            // Óriás piktogram, a jobb szélen kilógva, mint egy versenyplakáton.
            val side = 210.dp.toPx()
            translate(size.width - side * 0.74f, 20.dp.toPx()) { with(art) { draw(Size(side, side), alpha = 0.16f, colorFilter = ColorFilter.tint(ink)) } }
        }
    }, color = Color.Transparent, contentColor = ink) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (!solid) SportBadge(p.sport, filled = p.status == DONE)
            Column(Modifier.weight(1f).padding(start = if (solid) 0.dp else 12.dp, end = 12.dp)) {
                Text(if (p.status == DONE) "Mára kész" else if (p.status == SKIPPED) "Mára kihagyva" else "Mai edzés", style = MaterialTheme.typography.labelLarge)
                Text(p.title, style = if (amount != null) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall)
            }
            Box(Modifier.offset(x = 12.dp)) { PlannedMenu(p, onStart, workout) }
        }
        if (amount != null) Text(amount.value, style = numberStyle(60))
        WorkoutShape(workout, Modifier.padding(top = 12.dp, bottom = 4.dp), color = ink.takeIf { solid })
        val lines = if (amount == null) workout.summary() else listOf(workout.target!!.removePrefix(amount.value).removePrefix(" · ")).filter { it.isNotBlank() } + workout.summary().drop(1)
        lines.forEach { Text(it, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyLarge) }
        workout.notes?.let { Text(it, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium) }
        if (entering) ManualEntry(p.sport, measuredS = null, Modifier.padding(top = 16.dp), plannedM = workout.swimMeters(), onDismiss = { entering = false }) { seconds, meters, from ->
            scope.launch { if (enterActivity(ctx, p.sport, p.title, from!!, seconds, meters, p)) entering = false }
        } else if (solid) {
            Button({ onStart(workout, p.id) }, Modifier.padding(top = 16.dp).fillMaxWidth().heightIn(min = 56.dp), colors = ButtonDefaults.buttonColors(containerColor = ink, contentColor = color)) {
                Glyph(R.drawable.ic_play, null)
                Text(if (outside && ctx.roller) "Indítás a szabadban" else "Indítás", Modifier.padding(start = 8.dp), style = MaterialTheme.typography.titleMedium)
            }
            Links(Modifier.padding(top = 4.dp)) {
                LinkButton("Változtatnék", color = ink) { UiState.change = ChangeRequest(p.id) }
                if (isRide(p.sport) && ctx.roller) LinkButton(if (p.sport == "bike") "Inkább görgőn" else "Útvonallal", color = ink) { UiState.roller = RollerRequest(workout, p.id) }
                if (p.sport == "indoor" && ctx.roller) LinkButton("Inkább a szabadban", color = ink) { onStart(workout.copy(sport = "bike"), p.id) }
                LinkButton("Már megcsináltam", color = ink) { entering = true }
            }
        }
    }
}

/** Egy hét egy pillantásra, lapozható (ha van onOffset): naponként a sport ikonja (teli = kész), alatta az összesítő. */
@Composable
fun WeekPanel(planned: List<Planned>, activities: List<Activity>, today: LocalDate, offset: Int, onOpen: (() -> Unit)? = null, onOffset: ((Int) -> Unit)? = null) {
    val monday = today.plusWeeks(offset.toLong()).monday()
    val week = weekSummary(planned, activities, monday)
    Panel(if (onOpen != null) Modifier.opens(onOpen) else Modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(when (offset) { 0 -> "Ez a hét"; 1 -> "Jövő hét"; -1 -> "Múlt hét"; else -> "${monday.format(SHORT_DAY)} – ${monday.plusDays(6).format(SHORT_DAY)}" }, style = MaterialTheme.typography.titleMedium)
                Text(week.progress, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            }
            if (onOffset != null) IconButton(onClick = { onOffset(offset - 1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Előző hét") }
            if (onOffset != null) IconButton(onClick = { onOffset(offset + 1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Következő hét") }
            if (onOpen != null) Chevron()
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

/** A legközelebbi teendő a felkészüléshez (nevezés, orvosi…), három héttel a határidő előtt jelenik meg. */
@Composable
private fun TodoCard(today: LocalDate) {
    val ctx = LocalContext.current
    val changed by Profiles.changed.collectAsState()
    var sure by remember(changed) { mutableStateOf(false) }   // egy véletlen koppintás ne tüntesse el a határidőt
    val todo = remember(changed, today) { Profiles.todos(ctx).firstOrNull() }?.takeIf { it.day <= today.plusDays(21) } ?: return
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text("Teendő, ${todo.day.format(SHORT_DAY).removeSuffix(".")}-ig", style = MaterialTheme.typography.labelLarge, color = if (todo.day < today) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline)
                Text(todo.title, style = MaterialTheme.typography.titleMedium)
            }
            FilledTonalButton({ if (sure) Profiles.finish(ctx, todo) else sure = true }) { Text(if (sure) "Biztos?" else "Megvan") }
        }
    }
}

@Composable
fun RowScope.QuickStart(sport: String, label: String, onClick: () -> Unit) = Surface(
    onClick, Modifier.weight(1f), shape = MaterialTheme.shapes.medium, color = sportColor(sport), contentColor = onSport,
) {
    Column(Modifier.padding(vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Glyph(sportIcon(sport), null, Modifier.size(36.dp))
        Text(label, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.titleSmall, maxLines = 1)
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
    if (!granted) Notice("Az órával mért edzésekhez és a pulzushoz koppints ide, és engedélyezd a Health Connectet.") {
        request.launch(Hc.REQUEST)
    }
}

/** Intervall edzés összeállítása: bemelegítés, N × (munka idő vagy táv szerint + pihenő), levezetés. */
@Composable
fun IntervalDialog(onDismiss: () -> Unit, onStart: (Workout, save: Boolean) -> Unit) {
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
