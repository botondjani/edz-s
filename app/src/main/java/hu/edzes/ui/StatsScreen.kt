package hu.edzes.ui

import hu.edzes.model.withKnown
import hu.edzes.data.Profiles
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.fillMaxSize
import java.time.format.DateTimeFormatter
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import hu.edzes.dao
import hu.edzes.data.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.produceState
import hu.edzes.data.Tracks
import hu.edzes.model.Best
import hu.edzes.model.records
import hu.edzes.model.diaryStory
import hu.edzes.model.easyShare
import hu.edzes.model.formSeries
import hu.edzes.model.kmText
import hu.edzes.model.Form
import hu.edzes.model.Recovery
import hu.edzes.model.recovery
import hu.edzes.model.sportName
import hu.edzes.model.sportTotals
import hu.edzes.model.dayOfMs
import hu.edzes.model.monday
import hu.edzes.model.trainingLoad
import hu.edzes.model.trainingReport
import hu.edzes.model.zoneSeconds
import hu.edzes.maxHr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.temporal.ChronoUnit

private const val WEEKS = 12

/** Felül a hét, lejjebb a részletek; minden kártya egy kérdésre felel, a magyarázat és a többi diagram koppintásra nyílik. */
@Composable
fun StatsScreen() {
    val ctx = LocalContext.current
    val (_, activities) = rememberData()
    val maxHr = ctx.maxHr
    val feedback by remember { ctx.dao.feedbacks() }.collectAsState(emptyList())
    val health by HealthData.state.collectAsState()
    val today = LocalDate.now()
    val difficulty = feedback.associate { it.activityId to it.difficulty }
    // 180 napra visszamenőleg számolunk, hogy az edzettség görbéjének eleje ne nulláról induljon.
    val days = 180
    val daily = DoubleArray(days)
    activities.forEach { a ->
        val ago = ChronoUnit.DAYS.between(dayOfMs(a.startMs), today).toInt()
        if (ago in 0 until days) daily[days - 1 - ago] += trainingLoad(a, maxHr, difficulty[a.id])
    }
    val form = formSeries(daily.toList())
    val firstWeek = today.monday().minusWeeks(WEEKS - 1L)
    val byWeek = (0 until WEEKS).map { w -> activities.filter { dayOfMs(it.startMs).monday() == firstWeek.plusWeeks(w.toLong()) } }

    var open by rememberSaveable { mutableStateOf<String?>(null) }
    val best by produceState<List<Best>?>(null, activities) {
        val logs = ctx.dao.allSetLogs()
        value = withContext(Dispatchers.IO) { withKnown(records(activities, logs) { Tracks.read(ctx, it.id) }, Profiles.bests(ctx)) }
    }
    val scroll = rememberScrollState()   // hogy visszalépéskor ugyanott folytatódjon
    if (open == ZONES) return ZoneDetail(byWeek, firstWeek, maxHr) { open = null }
    if (open == RECORDS) return RecordsDetail(best.orEmpty(), activities.count { it.sport == "run" && !Tracks.exists(ctx, it.id) }) { open = null }
    if (open == FORM) return FormDetail(form.takeLast(WEEKS * 7), today) { open = null }

    Column(Modifier.fillMaxSize().pageScroll(scroll).padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Title("Statisztika")
        if (activities.isNotEmpty()) Text(diaryStory(activities, today).let { (it.first() + ".") + it.drop(1).joinToString("") { s -> " $s" } }, style = MaterialTheme.typography.bodyLarge)
        WeekCard(byWeek, firstWeek)
        RecoveryCard(recovery(daily.reversed(), health.health, today))
        // Hat hétnél rövidebb múltból az edzettség még félrevezetően alacsony lenne.
        FormCard(form.last().takeIf { activities.any { dayOfMs(it.startMs) <= today.minusDays(42) } }) { open = FORM }
        IntensityCard(easyShare(activities.filter { dayOfMs(it.startMs) > today.minusDays(28) }, maxHr)) { open = ZONES }
        SportsCard(activities, today)
        RecordsCard(best) { open = RECORDS }
        ShareCard()
    }
}

private const val ZONES = "zonak"
private const val FORM = "forma"
private const val RECORDS = "rekordok"

@Composable
private fun Note(text: String) = Text(text, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.outline)

/** Egy hét idővel, edzésszámmal és távokkal; az oszlopra koppintva másik hét. Alapból a folyó hét. */
@Composable
private fun WeekCard(byWeek: List<List<Activity>>, firstWeek: LocalDate) = Panel {
    var picked by rememberSaveable { mutableIntStateOf(WEEKS - 1) }
    val monday = firstWeek.plusWeeks(picked.toLong())
    val week = byWeek[picked]
    CardTitle("Edzésidő hetente", info = "Koppints egy oszlopra, és annak a hétnek a számai jelennek meg.")
    Row {
        Stat(if (picked == WEEKS - 1) "ezen a héten" else "${monday.format(DATE)} – ${monday.plusDays(6).format(DATE)}", fmtHours(week.sumOf { it.durationS }), Modifier.weight(2f), sizeSp = 34)
        Stat("edzés", "${week.size}", Modifier.weight(1f), sizeSp = 34)
    }
    val sports = sportTotals(byWeek.flatten()).map { it.sport }   // alul a legtöbb idővel bíró sport
    StackedBars(byWeek.map { w -> sports.map { s -> w.filter { it.sport == s }.sumOf { it.durationS }.toFloat() } }, sports.map { sportColor(it) }, weekLabels(firstWeek), picked) { picked = it }
    val distances = listOf("swim" to "km úszás", "bike" to "km bringa", "run" to "km futás").mapNotNull { (sport, label) ->
        week.filter { it.sport == sport }.sumOf { it.distanceM ?: 0.0 }.takeIf { it > 0 }?.let { Triple(sport, label, kmText(it)) }
    }
    if (distances.isNotEmpty()) Row(Modifier.padding(top = 8.dp)) {
        distances.forEach { (sport, label, km) -> Stat(label, km, Modifier.weight(1f).padding(end = 8.dp), color = sportColor(sport)) }
        repeat(3 - distances.size) { Spacer(Modifier.weight(1f)) }
    }
    // Csak akkor hasonlítunk, ha a megelőző négy hétnél régebbről is van adat.
    val before = byWeek.dropLast(1).takeLast(4)
    if (byWeek.dropLast(5).any { it.isNotEmpty() })
        Note("Az előző négy hétben átlagosan ${fmtHours(before.sumOf { w -> w.sumOf { it.durationS } } / 4)}.")
}

/** Minden harmadik hét hétfője, az oszlopa alatt. */
private fun weekLabels(firstWeek: LocalDate) = (2 until WEEKS step 3).map { (it + 0.5f) / WEEKS to firstWeek.plusWeeks(it.toLong()).format(DATE) }

@Composable
private fun RecoveryCard(r: Recovery) = Panel {
    CardTitle("Terhelés és regeneráció", info = "Az utolsó 7 nap, mellette a megelőző hetek átlaga.")
    Text(r.verdict ?: "Még gyűlik az adat.", Modifier.padding(bottom = 4.dp), style = MaterialTheme.typography.bodyLarge)
    r.rows.forEach { DetailRow(it.label, it.now, it.before?.let { b -> "előtte $b" } ?: "".takeIf { r.rows.any { row -> row.before != null } }) }
}

@Composable
private fun FormCard(now: Form?, onOpen: () -> Unit) = Panel(Modifier.opens(onOpen)) {
    CardTitle("Forma", opens = true)
    Text(now?.label?.first ?: "Gyűlik az adat", style = MaterialTheme.typography.headlineSmall)
    Text(now?.label?.second ?: "Hat hét edzés után látszik.", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyLarge)
}

@Composable
private fun IntensityCard(easy: Int?, onOpen: () -> Unit) = Panel(Modifier.opens(onOpen)) {
    CardTitle("Könnyű és intenzív idő", opens = true, info = "Az utolsó négy hét, erősítés nélkül. Gyakori irányszám a nagyjából 80% könnyű.")
    if (easy == null) return@Panel Text("Még kevés a pulzusadat.", style = MaterialTheme.typography.bodyLarge)
    Row {
        Stat("könnyű (Z1–Z2)", "$easy%", Modifier.weight(1f), sizeSp = 32)
        Stat("intenzív (Z3–Z5)", "${100 - easy}%", Modifier.weight(1f), sizeSp = 32)
    }
    Row(Modifier.padding(top = 12.dp).fillMaxWidth().height(16.dp).clip(CircleShape)) {
        if (easy > 0) Box(Modifier.weight(easy.toFloat()).fillMaxHeight().background(ZONE_COLORS[2]))
        if (easy < 100) Box(Modifier.weight(100f - easy).fillMaxHeight().background(ZONE_COLORS[4]))
    }
}

/** Sportonként az edzések száma, ideje, távja és emelkedése a választott időszakban. */
@Composable
private fun SportsCard(activities: List<Activity>, today: LocalDate) = Panel {
    var period by rememberSaveable { mutableIntStateOf(0) }
    CardTitle("Sportonként")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("4 hét", "12 hét", "Idén").forEachIndexed { i, label -> FilterChip(period == i, onClick = { period = i }, label = { Text(label) }) }
    }
    val from = when (period) { 0 -> today.minusDays(27); 1 -> today.minusDays(83); else -> today.withDayOfYear(1) }
    val totals = sportTotals(activities.filter { dayOfMs(it.startMs) >= from })
    if (totals.isEmpty()) Note("Ebben az időszakban nincs edzés.")
    totals.forEach { t ->
        Row(Modifier.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            SportBadge(t.sport, 40.dp, filled = true)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(sportName(t.sport), style = MaterialTheme.typography.titleMedium)
                val extra = listOfNotNull("${t.count} edzés", "${t.elevM.toInt()} m emelkedés".takeIf { t.elevM >= 1 }, "${kmText(t.virtualM)} km virtuális".takeIf { t.virtualM > 0 })
                Text(extra.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(if (t.distanceM > 0) "${kmText(t.distanceM)} km" else fmtHours(t.durationS), style = MaterialTheme.typography.titleMedium)
                if (t.distanceM > 0) Text(fmtHours(t.durationS), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
            }
        }
    }
}

/** Elöl a négy legfontosabb rekord, a többi koppintásra. */
@Composable
private fun RecordsCard(best: List<Best>?, onOpen: () -> Unit) = Panel(if (best.isNullOrEmpty()) Modifier else Modifier.opens(onOpen)) {
    CardTitle("Saját rekordok", opens = !best.isNullOrEmpty())
    if (best == null) return@Panel Text("Számolom…", style = MaterialTheme.typography.bodyLarge)
    if (best.isEmpty()) return@Panel Text("Az első mért futás után jelenik meg.", style = MaterialTheme.typography.bodyLarge)
    best.take(4).forEach { DetailRow(it.label, it.value) }
}

@Composable
private fun RecordsDetail(best: List<Best>, withoutRoute: Int, onClose: () -> Unit) = DetailPage("Saját rekordok", rememberScrollState(), onClose) {
    best.groupBy { it.group }.forEach { (group, list) ->
        Panel {
            CardTitle(group, info = if (group != "Futás") null else "A telefonon lévő edzésekből és a személyes beállítófájlból. A gyors kilométerek az útvonalból számolódnak, ha az nincs meg, az egész futás átlagából. Becsült táv (görgő, GPS nélküli óra) nem számít." +
                if (withoutRoute > 0) " $withoutRoute futásnak még nincs itt az útvonala: a Stravából az edzés megnyitásakor töltődik le." else "")
            list.forEach { DetailRow(it.label, it.value, listOfNotNull(dayOfMs(it.startMs).let { d -> d.format(if (d.year == LocalDate.now().year) DATE else DATE_YEAR) }, it.note).joinToString(", ")) }
        }
    }
}

@Composable
private fun ZoneDetail(byWeek: List<List<Activity>>, firstWeek: LocalDate, maxHr: Int, onClose: () -> Unit) = DetailPage("Pulzuszónák", rememberScrollState(), onClose) {
    val weeks = byWeek.map { w -> IntArray(6).also { sum -> w.forEach { a -> zoneSeconds(a.hrHist, maxHr)?.forEachIndexed { z, s -> sum[z] += s } } } }
    if (weeks.all { it.sum() == 0 }) return@DetailPage Text("Még nincs részletes pulzusadat.", style = MaterialTheme.typography.bodyLarge)
    Panel {
        CardTitle("Utolsó négy hét")
        ZoneRows(IntArray(6) { z -> weeks.takeLast(4).sumOf { it[z] } }, maxHr)
    }
    Panel {
        CardTitle("Hetente")
        StackedBars(weeks.map { w -> (1..5).map { w[it].toFloat() } }, ZONE_COLORS.drop(1), weekLabels(firstWeek))
        Legend((1..5).map { ZONE_COLORS[it] to "Z$it ${ZONE_NAMES[it - 1].lowercase()}" })
    }
}

@Composable
private fun FormDetail(form: List<Form>, today: LocalDate, onClose: () -> Unit) = DetailPage("Forma", rememberScrollState(), onClose) {
    val fitnessColor = MaterialTheme.colorScheme.primary
    val fatigueColor = MaterialTheme.colorScheme.tertiary
    val now = form.last()
    Panel {
        CardTitle("Edzettség és fáradtság", info = "Az edzettség az utolsó hat hét, a fáradtság az utolsó hét átlagos napi terhelése; a forma a kettő különbsége. Ha a fáradtság jóval nagyobb, ideje könnyebb napot tartani. " +
            "Verseny előtt a nulla körüli vagy enyhén pozitív forma az ideális. A terhelés a zónákban töltött perc szorozva a zóna számával, erősítésnél az általad adott nehézséggel.")
        Row(Modifier.padding(bottom = 8.dp)) {
            Stat("edzettség", "${now.fitness.toInt()}", Modifier.weight(1f), color = fitnessColor)
            Stat("fáradtság", "${now.fatigue.toInt()}", Modifier.weight(1f), color = fatigueColor)
            Stat("forma", "${now.form.toInt()}".replace('-', '−'), Modifier.weight(1f))
        }
        fun line(values: List<Double>) = values.mapIndexed { i, v -> i / (form.size - 1f) to v.toFloat() }
        LineChart(
            listOf(fitnessColor to line(form.map { it.fitness }), fatigueColor to line(form.map { it.fatigue })),
            listOf(56, 28, 0).map { ago -> 1 - ago / (form.size - 1f) to if (ago == 0) "ma" else today.minusDays(ago.toLong()).format(DATE) },
        )
        Legend(listOf(fitnessColor to "Edzettség", fatigueColor to "Fáradtság"))
    }
}

private val DATE_YEAR = DateTimeFormatter.ofPattern("yyyy. MMM", HU)
private val DATE = DateTimeFormatter.ofPattern("MMM d.", HU)

private const val CLAUDE_REQUEST = "Csatoltam az edzésnaplómat. Elemezd: hogyan alakult a terhelésem és a fejlődésem, mire figyeljek, és mit javasolsz a következő hetekre?"

/** Az edzésnapló átadása egy Claude-beszélgetésnek: fájlként megosztva, vagy vágólapra másolva. */
@Composable
private fun ShareCard() = Panel {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var weeks by remember { mutableIntStateOf(12) }
    CardTitle("Elemzés Claude-dal")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(4, 12, 26).forEach { w -> FilterChip(weeks == w, onClick = { weeks = w }, label = { Text("$w hét") }) }
    }
    FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { scope.launch { shareReport(ctx, buildReport(ctx, weeks)) } }) { Text("Megosztás Claude-dal") }
        FilledTonalButton(onClick = {
            scope.launch {
                val text = CLAUDE_REQUEST + "\n\n" + buildReport(ctx, weeks)
                ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Edzésnapló", text))
                ctx.toast("Az edzésnapló a vágólapon – illeszd be egy Claude-beszélgetésbe")
            }
        }) { Text("Másolás") }
    }
}

suspend fun buildReport(ctx: Context, weeks: Int): String {
    val dao = ctx.dao
    return trainingReport(
        dao.activitiesSince(0), dao.allSetLogs().groupBy { it.activityId }, dao.allPlanned(),
        ctx.maxHr, LocalDate.now(), weeks, dao.allFeedback().associateBy { it.activityId },
    )
}

private fun shareReport(ctx: Context, report: String) {
    val file = File(ctx.cacheDir, "share/edzesnaplo.md")
    file.parentFile!!.mkdirs()
    file.writeText(report)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_STREAM, FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", file))
        putExtra(Intent.EXTRA_TEXT, CLAUDE_REQUEST)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    // Ha a Claude app telepítve van és fogadja, közvetlenül oda megy; különben a megosztási lista jön fel.
    runCatching { ctx.startActivity(Intent(send).setPackage("com.anthropic.claude")) }
        .onFailure { ctx.startActivity(Intent.createChooser(send, "Edzésnapló megosztása")) }
}
