package hu.edzes.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import hu.edzes.UiState
import hu.edzes.data.Activity
import hu.edzes.data.Races
import hu.edzes.model.Goal
import hu.edzes.model.Lane
import hu.edzes.model.RACE_TYPES
import hu.edzes.model.Race
import hu.edzes.model.countdown
import hu.edzes.model.dayOfMs
import hu.edzes.model.kmText
import hu.edzes.model.monday
import hu.edzes.model.monthLanes
import hu.edzes.model.raceHint
import hu.edzes.model.season
import hu.edzes.model.thisWeekLanes
import hu.edzes.model.weekHint
import hu.edzes.model.weekLanes
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val RACE_DAY = DateTimeFormatter.ofPattern("yyyy. MMMM d.", HU)
private val MONTH_SHORT = DateTimeFormatter.ofPattern("LLL", HU)
private val MONTH_NAME = DateTimeFormatter.ofPattern("LLLL", HU)

@Composable
fun rememberRace(): Races.Saved? {
    val ctx = LocalContext.current
    val changed by Races.changed.collectAsState()
    return remember(changed) { Races.load(ctx) }
}

/** Mennyi van még a versenyig, és hol tartasz a havi célban: három sáv, mint a pályán. */
@Composable
fun RaceCard(activities: List<Activity>, today: LocalDate, onOpen: () -> Unit) {
    val race = rememberRace()?.race
    val left = race?.let { countdown(it.day, today) }
    if (race == null || left == null) return Panel(Modifier.opens { UiState.openSetting(SettingsPage.RACE) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (race == null) "Versenyre készülsz?" else "${race.name} megvolt", style = MaterialTheme.typography.titleMedium)
                Text("Add meg a ${if (race == null) "" else "következő "}versenyt", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium)
            }
            Chevron()
        }
    }
    Surface(Modifier.opens(onOpen).fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = RaceBlue, contentColor = Color.White) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(left.first, style = numberStyle(48))
                Text(left.second, Modifier.padding(start = 6.dp, end = 16.dp), style = MaterialTheme.typography.titleLarge)
                Column(Modifier.weight(1f)) {
                    Text(race.name, style = MaterialTheme.typography.titleMedium)
                    Text(race.day.format(RACE_DAY), style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.8f))
                }
                Chevron(Color.White)
            }
            Season(race, activities, today)
            val week = thisWeekLanes(race, activities, today)
            if (week != null) WeekGoal(race, week, today) else {
                val lanes = monthLanes(race, activities, today)
                Lanes(lanes, today.dayOfMonth.toFloat() / today.lengthOfMonth())
                Text(raceHint(lanes, today), Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

/**
 * A szezon szintrajza: minden hét egy oszlop a versenyig. Halvány a terv, színes, ami megvolt belőle, sportonként.
 * A fehér jel a mostani hét, a két pont a próba és a verseny hete.
 */
@Composable
private fun Season(race: Race, activities: List<Activity>, today: LocalDate) {
    val weeks = remember(race, activities) { season(race, activities) }
    if (weeks.size < 4) return
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelSmall.copy(color = Color.White.copy(alpha = 0.8f))
    val colors = listOf("swim", "bike", "run", "other").map { it to sportColor(it, dark = true) }
    val test = race.test?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    val top = weeks.maxOf { maxOf(it.planMin, it.doneMin) }
    val now = weeks.firstOrNull { it.monday == today.monday() }
    val say = "A felkészülés ${weeks.size} hete. Terv erre a hétre: ${fmtHours(((now?.planMin ?: 0.0) * 60).toInt())}, megvan: ${fmtHours(((now?.doneMin ?: 0.0) * 60).toInt())}."
    Canvas(Modifier.padding(top = 16.dp).fillMaxWidth().height(124.dp).semantics { contentDescription = say }) {
        val label = 18.dp.toPx()
        val head = 20.dp.toPx()
        val base = size.height - label
        val step = size.width / weeks.size
        val bar = step * 0.68f
        fun h(min: Double) = (min / top * (base - head)).toFloat()
        // A legmagasabb hét órában: ehhez mérhető a többi.
        drawLine(Color.White.copy(alpha = 0.2f), Offset(0f, head), Offset(size.width, head), 1.dp.toPx())
        drawText(measurer.measure("${kmText(top / 60 * 1000)} óra", style), topLeft = Offset(0f, 0f))
        var free = 0f
        weeks.forEachIndexed { i, w ->
            val x = i * step + (step - bar) / 2
            val current = w === now
            drawRect(Color.White.copy(alpha = if (current) 0.5f else 0.2f), Offset(x, base - h(w.planMin)), Size(bar, h(w.planMin)))
            var y = base
            colors.forEach { (sport, color) -> w.done[sport]?.let { y -= h(it); drawRect(color, Offset(x, y), Size(bar, h(it))) } }
            val end = w.monday.plusDays(6)
            if (test != null && test in w.monday..end || race.day in w.monday..end)
                drawCircle(Color.White, 3.5.dp.toPx(), Offset(x + bar / 2, base - h(maxOf(w.planMin, w.doneMin)) - 7.dp.toPx()))
            if (current) drawRect(Color.White, Offset(x - 1.dp.toPx(), base + 2.dp.toPx()), Size(bar + 2.dp.toPx(), 3.dp.toPx()))
            // A hónap neve az első hetéhez kerül, ha odafér.
            if (i == 0 || w.monday.month != weeks[i - 1].monday.month) measurer.measure(w.monday.plusDays(if (i == 0) 6 else 0).format(MONTH_SHORT), style).let { t ->
                if (x >= free && x + t.size.width <= size.width) { drawText(t, topLeft = Offset(x, size.height - t.size.height)); free = x + t.size.width + 6.dp.toPx() }
            }
        }
    }
}

/** A folyó hét céljai a táblázatból, és mi hiányzik belőlük. */
@Composable
private fun WeekGoal(race: Race, lanes: List<Lane>, today: LocalDate) {
    val week = race.weekOf(today) ?: return
    Text("E heti cél" + if (week.type.isEmpty()) "" else ", ${week.type.lowercase()} hét", Modifier.padding(top = 16.dp), style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.8f))
    Lanes(lanes, null)
    Text(weekHint(lanes), Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodyLarge)
}

/** Sportonként egy sáv; expected: hol kellene most tartani (0–1), vékony jellel. */
@Composable
private fun Lanes(lanes: List<Lane>, expected: Float?) = lanes.forEach { l ->
    val color = sportColor(l.sport, dark = true)
    Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Glyph(sportIcon(l.sport), null, Modifier.size(20.dp), color)
        Text(l.name, Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.titleSmall)
        Text(l.text, style = MaterialTheme.typography.titleSmall)
    }
    if (l.goal > 0) Box(Modifier.padding(top = 6.dp).fillMaxWidth().height(12.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.16f))) {
        Box(Modifier.fillMaxWidth(l.share.toFloat()).fillMaxHeight().clip(CircleShape).background(color))
        if (expected != null) Box(Modifier.align(BiasAlignment(expected * 2 - 1, 0f)).size(3.dp, 12.dp).background(Color.White))
    }
}

@Composable
fun RaceDetail(race: Race, activities: List<Activity>, today: LocalDate, onClose: () -> Unit) = DetailPage(race.name, rememberScrollState(), onClose) {
    thisWeekLanes(race, activities, today)?.let { lanes ->
        Surface(shape = MaterialTheme.shapes.medium, color = RaceBlue, contentColor = Color.White) {
            Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
                WeekGoal(race, lanes, today)
                race.weekOf(today)?.note?.takeIf { it.isNotEmpty() }?.let { Text(it, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.8f)) }
            }
        }
    }
    Surface(shape = MaterialTheme.shapes.medium, color = RaceBlue, contentColor = Color.White) {
        Column(Modifier.padding(16.dp)) {
            CardTitle("${today.format(MONTH_NAME).replaceFirstChar { it.uppercase() }}i cél", info = "A fehér jel mutatja, hol tartanál egyenletes tempóval. A havi cél a heti cél a hónap heteire számolva, a könnyebb heteket nem vonja le.")
            val lanes = monthLanes(race, activities, today)
            Lanes(lanes, today.dayOfMonth.toFloat() / today.lengthOfMonth())
            Text(raceHint(lanes, today), Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodyLarge)
        }
    }
    Panel {
        Text("Heti átlag, utolsó négy hét", style = MaterialTheme.typography.titleMedium)
        weekLanes(race, activities, today).forEach { DetailRow(it.name, it.amount(it.done) + it.unit(), if (it.goal > 0) "cél ${it.amount(it.goal)}" else null) }
    }
    Panel {
        CardTitle("A verseny távjai", info = "Jobbra az utolsó nyolc hét leghosszabb szabadtéri vagy uszodai edzése.")
        listOf("swim" to "Úszás", "bike" to "Bringa", "run" to "Futás").forEachIndexed { i, (sport, name) ->
            val longest = activities.filter { it.sport == sport && dayOfMs(it.startMs) > today.minusDays(56) }.maxOfOrNull { it.distanceM ?: 0.0 } ?: 0.0
            DetailRow(name, "${kmText((race.legsKm.getOrNull(i) ?: 0.0) * 1000)} km", "volt ${kmText(longest)} km")
        }
    }
    Panel {
        Text("Dátumok", style = MaterialTheme.typography.titleMedium)
        race.test?.let { runCatching { LocalDate.parse(it) }.getOrNull() }?.let { d -> countdown(d, today)?.let { (n, unit) -> DetailRow("Próba", "$n $unit", d.format(DateTimeFormatter.ofPattern("MMM d.", HU))) } }
        countdown(race.day, today)?.let { (n, unit) -> DetailRow("Verseny", "$n $unit", race.day.format(DateTimeFormatter.ofPattern("MMM d.", HU))) }
    }
    LinkButton("Verseny és célok módosítása") { UiState.openSetting(SettingsPage.RACE) }
}

/** A verseny megadása kézzel. Ha a táblázat küldi, itt csak megnézhető, mert a következő szinkron úgyis felülírná. */
@Composable
fun RaceEditor(onDone: () -> Unit) {
    val ctx = LocalContext.current
    val saved = rememberRace()
    if (saved?.sheet == true) return Panel {
        Text(saved.race.name, style = MaterialTheme.typography.titleLarge)
        Text("${saved.race.day.format(RACE_DAY)} · a táblázatból jön, ott módosítsd. A következő szinkron hozza át.", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyLarge)
    }
    val old = saved?.race
    fun text(v: Double?) = v?.takeIf { it > 0 }?.let { if (it % 1.0 == 0.0) "${it.toInt()}" else "$it".replace('.', ',') }.orEmpty()
    var name by remember { mutableStateOf(old?.name.orEmpty()) }
    var day by remember { mutableStateOf(old?.day) }
    var test by remember { mutableStateOf(old?.test?.let { runCatching { LocalDate.parse(it) }.getOrNull() }) }
    var legs by remember { mutableStateOf(old?.legsKm ?: RACE_TYPES[2].second) }
    var swim by remember { mutableStateOf(text(old?.goal?.swimKm)) }
    var bike by remember { mutableStateOf(text(old?.goal?.bikeMin)) }
    var run by remember { mutableStateOf(text(old?.goal?.runKm)) }
    var picking by remember { mutableStateOf<String?>(null) }
    fun num(s: String) = s.trim().replace(',', '.').toDoubleOrNull() ?: 0.0
    Panel {
        Text("A verseny", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth().padding(top = 8.dp), label = { Text("Neve") }, singleLine = true)
        FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RACE_TYPES.forEach { (label, km) -> FilterChip(legs == km, onClick = { legs = km }, label = { Text(label) }) }
        }
        Links {
            LinkButton(day?.let { "Napja: ${it.format(RACE_DAY)}" } ?: "Nap kiválasztása") { picking = "day" }
            LinkButton(test?.let { "Próba: ${it.format(RACE_DAY)}" } ?: "Próba napja (nem kötelező)") { picking = "test" }
        }
    }
    Panel {
        CardTitle("Heti cél", info = "Ebből lesz a havi sáv. Amelyiket üresen hagyod, ott csak az látszik, mennyi volt.")
        NumberField("Úszás (km)", swim, Modifier.fillMaxWidth(), decimal = true) { swim = it }
        NumberField("Bringa és görgő (perc)", bike, Modifier.fillMaxWidth().padding(top = 8.dp)) { bike = it }
        NumberField("Futás (km)", run, Modifier.fillMaxWidth().padding(top = 8.dp), decimal = true) { run = it }
    }
    Button(
        enabled = name.isNotBlank() && day != null, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        onClick = { Races.save(ctx, Race(name.trim(), day.toString(), legs, Goal(num(swim), num(bike), num(run)), test?.toString())); onDone() },
    ) { Text("Verseny mentése", style = MaterialTheme.typography.titleMedium) }
    if (old != null) LinkButton("Verseny törlése", color = MaterialTheme.colorScheme.error) { Races.save(ctx, null); onDone() }
    picking?.let { which ->
        DatePick((if (which == "day") day else test) ?: LocalDate.now().plusMonths(3), onDismiss = { picking = null }) { if (which == "day") day = it else test = it }
    }
}
