package hu.edzes.ui

import androidx.compose.foundation.verticalScroll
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
import hu.edzes.model.diaryStory
import hu.edzes.model.easyShare
import hu.edzes.model.formSeries
import hu.edzes.model.kmText
import hu.edzes.model.recoveryLines
import hu.edzes.model.sportName
import hu.edzes.model.sportTotals
import hu.edzes.model.dayOfMs
import hu.edzes.model.monday
import hu.edzes.model.trainingLoad
import hu.edzes.model.trainingReport
import hu.edzes.model.zoneSeconds
import hu.edzes.maxHr
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate
import java.time.temporal.ChronoUnit

private const val WEEKS = 12
private val SPORTS = listOf("run" to "Futás", "bike" to "Kerékpár", "indoor" to "Beltéri bicikli", "swim" to "Úszás", "football" to "Foci", "walk" to "Séta", "gym" to "Terem")

private fun sportBucket(sport: String) = if (SPORTS.any { it.first == sport }) sport else "gym"

@Composable
fun StatsScreen() {
    val (_, activities) = rememberData()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
        Title("Statisztika")
        val story = diaryStory(activities, LocalDate.now())
        Panel {
            Text(story.first(), style = MaterialTheme.typography.titleLarge)
            story.drop(1).forEach { Text(it, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        StatsContent(activities)
        ShareSection()
    }
}

@Composable
private fun StatsContent(activities: List<Activity>) {
    val ctx = LocalContext.current
    val maxHr = ctx.maxHr
    val feedback by remember { ctx.dao.feedbacks() }.collectAsState(emptyList())
    val difficulty = feedback.associate { it.activityId to it.difficulty }
    fun load(a: Activity) = trainingLoad(a, maxHr, difficulty[a.id])
    val health by HealthData.state.collectAsState()
    val today = LocalDate.now()
    val firstWeek = today.monday().minusWeeks(WEEKS - 1L)
    val byWeek = (0 until WEEKS).map { w -> activities.filter { dayOfMs(it.startMs).monday() == firstWeek.plusWeeks(w.toLong()) } }

    val week = byWeek.last()
    Section("Ez a hét")
    Text(
        "${week.size} edzés · ${fmtClock(week.sumOf { it.durationS }.toLong())} · " +
            "futás ${fmtKm(week.filter { it.sport == "run" }.sumOf { it.distanceM ?: 0.0 })} · terhelés ${week.sumOf { load(it) }.toInt()}",
    )

    // 180 napra visszamenőleg számolunk, hogy az edzettség görbéjének eleje ne nulláról induljon.
    val days = 180
    val daily = DoubleArray(days)
    activities.forEach { a ->
        val ago = ChronoUnit.DAYS.between(dayOfMs(a.startMs), today).toInt()
        if (ago in 0 until days) daily[days - 1 - ago] += load(a)
    }

    Section("Terhelés és regeneráció")
    Panel {
        recoveryLines(daily.reversed(), health.health, today).forEachIndexed { i, line ->
            Text(line, Modifier.padding(top = if (i == 0) 0.dp else 6.dp), style = MaterialTheme.typography.bodyMedium)
        }
    }

    SportTable(activities, today)

    val recent = activities.filter { dayOfMs(it.startMs) > today.minusDays(28) }
    Section("Könnyű és intenzív idő (utolsó 4 hét)")
    val easy = easyShare(recent, maxHr)
    if (easy == null) Text("Még nincs hozzá elég pulzusadat.", style = MaterialTheme.typography.bodyMedium)
    else {
        Row(Modifier.padding(vertical = 6.dp).fillMaxWidth().height(16.dp).clip(CircleShape)) {
            if (easy > 0) Box(Modifier.weight(easy.toFloat()).fillMaxHeight().background(ZONE_COLORS[2]))
            if (easy < 100) Box(Modifier.weight(100f - easy).fillMaxHeight().background(ZONE_COLORS[4]))
        }
        Legend(listOf(ZONE_COLORS[2] to "Könnyű (Z1–Z2) $easy%", ZONE_COLORS[4] to "Intenzív (Z3–Z5) ${100 - easy}%"))
        Text("Állóképességi edzésnél gyakori irányszám a nagyjából 80% könnyű. Az erősítés nincs benne.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
    }

    val colors = SPORTS.map { (s, _) -> sportColor(if (s == "gym") "strength" else s) }
    // Minden harmadik hét hétfője, az oszlopa alatt.
    val weekLabels = (2 until WEEKS step 3).map { (it + 0.5f) / WEEKS to firstWeek.plusWeeks(it.toLong()).format(DATE) }
    Section("Heti edzésidő (utolsó $WEEKS hét)")
    StackedBars(byWeek.map { w -> SPORTS.map { (s, _) -> w.filter { sportBucket(it.sport) == s }.sumOf { it.durationS }.toFloat() } }, colors, weekLabels)
    Legend(SPORTS.mapIndexed { i, (_, label) -> colors[i] to label })
    Text("Legtöbb: ${fmtClock(byWeek.maxOf { w -> w.sumOf { it.durationS } }.toLong())} / hét", style = MaterialTheme.typography.bodySmall)

    Section("Heti idő pulzuszónánként")
    val zones = byWeek.map { w ->
        val sum = IntArray(6)
        w.forEach { a -> zoneSeconds(a.hrHist, maxHr)?.forEachIndexed { z, s -> sum[z] += s } }
        (1..5).map { sum[it].toFloat() }
    }
    if (zones.all { it.sum() == 0f }) Text("Még nincs részletes pulzusadat (élő pulzussal mért vagy Health Connectből átvett edzés kell hozzá).", style = MaterialTheme.typography.bodyMedium)
    StackedBars(zones, ZONE_COLORS.drop(1), weekLabels)
    Legend((1..5).map { ZONE_COLORS[it] to "Z$it" })

    Section("Edzettség és fáradtság")
    val form = formSeries(daily.toList()).takeLast(WEEKS * 7)
    val fitnessColor = MaterialTheme.colorScheme.primary
    val fatigueColor = sportColor("bike")
    fun line(values: List<Double>) = values.mapIndexed { i, v -> i / (form.size - 1f) to v.toFloat() }
    LineChart(
        listOf(fitnessColor to line(form.map { it.fitness }), fatigueColor to line(form.map { it.fatigue })),
        listOf(56, 28, 0).map { ago -> 1 - ago / (form.size - 1f) to if (ago == 0) "ma" else today.minusDays(ago.toLong()).format(DATE) },
    )
    Legend(listOf(fitnessColor to "Edzettség (6 hetes átlag)", fatigueColor to "Fáradtság (1 hetes)"))
    val now = form.last()
    Text(
        "Edzettség ${now.fitness.toInt()} · fáradtság ${now.fatigue.toInt()} · forma ${now.form.toInt()}",
        Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium,
    )
    Text(
        "A terhelés a zónákban töltött percek zónaszámmal súlyozva, erősítésnél a percek az értékelt nehézséggel (1–5). Ha a fáradtság jóval az edzettség fölött van (erősen negatív forma), " +
            "ideje könnyebb napot tartani; verseny előtt a nulla körüli vagy enyhén pozitív forma az ideális.",
        Modifier.padding(bottom = 16.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline,
    )
}

/** Sportonként az edzések száma, ideje, távja és emelkedése a választott időszakban. */
@Composable
private fun SportTable(activities: List<Activity>, today: LocalDate) {
    var period by remember { mutableIntStateOf(0) }
    Section("Sportonként")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("4 hét", "12 hét", "Idén").forEachIndexed { i, label -> FilterChip(period == i, onClick = { period = i }, label = { Text(label) }) }
    }
    val from = when (period) { 0 -> today.minusDays(27); 1 -> today.minusDays(83); else -> today.withDayOfYear(1) }
    val totals = sportTotals(activities.filter { dayOfMs(it.startMs) >= from })
    if (totals.isEmpty()) Text("Ebben az időszakban nincs edzés.", style = MaterialTheme.typography.bodyMedium)
    totals.forEach { t ->
        Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            SportBadge(t.sport, 36.dp)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(sportName(t.sport), style = MaterialTheme.typography.titleSmall)
                Text("${t.count} edzés · ${fmtHours(t.durationS)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
            }
            Column(horizontalAlignment = Alignment.End) {
                if (t.distanceM > 0) Text("${kmText(t.distanceM)} km", style = MaterialTheme.typography.titleSmall)
                val extra = listOfNotNull("↑ ${t.elevM.toInt()} m".takeIf { t.elevM >= 1 }, "ebből virtuális ${kmText(t.virtualM)} km".takeIf { t.virtualM > 0 })
                if (extra.isNotEmpty()) Text(extra.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
            }
        }
    }
}

private val DATE = DateTimeFormatter.ofPattern("MMM d.", HU)

private const val CLAUDE_REQUEST = "Csatoltam az edzésnaplómat. Elemezd: hogyan alakult a terhelésem és a fejlődésem, mire figyeljek, és mit javasolsz a következő hetekre?"

/** Az edzésnapló átadása egy Claude-beszélgetésnek: fájlként megosztva, vagy vágólapra másolva. */
@Composable
private fun ShareSection() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var weeks by remember { mutableIntStateOf(12) }
    Section("Elemzés Claude-dal")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(4, 12, 26).forEach { w -> FilterChip(weeks == w, onClick = { weeks = w }, label = { Text("$w hét") }) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
