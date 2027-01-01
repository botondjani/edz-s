package hu.edzes.ui

import androidx.compose.foundation.layout.offset
import hu.edzes.widget.HealthDay
import hu.edzes.model.axis
import hu.edzes.model.DECIMAL_STEPS
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.drawBehind
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.PermissionController
import hu.edzes.model.DAY_LETTERS
import hu.edzes.app
import hu.edzes.model.HealthState
import hu.edzes.model.Night
import hu.edzes.model.Reading
import hu.edzes.model.SleepStage
import hu.edzes.model.Vital
import hu.edzes.model.bedMinutes
import hu.edzes.model.easyDayHint
import hu.edzes.model.normalRange
import hu.edzes.model.scoreLabel
import hu.edzes.model.verdict
import hu.edzes.model.weekVsBefore
import hu.edzes.sync.Hc
import hu.edzes.sync.Sync
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.roundToInt

/** Az utoljára beolvasott egészségadatok; az app fut addig, amíg kell, fülváltáskor nem olvassuk újra elölről. */
object HealthData {
    val state = MutableStateFlow(HealthState())
    private var job: Job? = null

    /** A beolvasás. (A tesztek lecserélik.) */
    var read: suspend (Context, (HealthState) -> Unit) -> Unit = { ctx, onChange ->
        if (Hc.available(ctx)) Hc(ctx).health(onChange) else onChange(HealthState(loading = false))
    }

    fun refresh(ctx: Context) {
        if (job?.isActive == true) return
        job = ctx.app.scope.launch {
            try {
                // Frissítéskor a meglévő adat marad kint, amíg az új teljesen be nem ért.
                read(ctx.applicationContext) { new ->
                    if (!new.loading || state.value.loading || state.value.health == null) state.value = new
                    if (!new.loading) new.health?.let { HealthDay.save(ctx.applicationContext, it) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                state.value = HealthState(state.value.health, loading = false, listOf(e.message ?: e.javaClass.simpleName))
            }
        }
    }
}

private val SHORT = DateTimeFormatter.ofPattern("MMM d.", HU)

/** 0 = éjfél; a negatív perc az előző este (-20 -> "23:40"). */
private fun fmtMinutes(m: Int) = Math.floorMod(m, 1440).let { "%d:%02d".format(it / 60, it % 60) }
/** Az ébredés perce a lefekvéssel közös tengelyen. */
private fun wakeMinutes(n: Night) = bedMinutes(n.startMs) + ((n.endMs - n.startMs) / 60_000).toInt()
private fun Vital.format(v: Double) = "%.${decimals}f".format(HU, v)

/** Alvásszakaszok színei, világos és sötét felületre, valamint az éjszaka kártyájára (night) külön kiválasztva. */
@Composable
private fun stageColor(s: SleepStage, night: Boolean = false): Color = if (night) when (s) {
    SleepStage.AWAKE -> Color(0xFFFF9A6B); SleepStage.REM -> Color(0xFF3FD1BC); SleepStage.LIGHT -> Color(0xFF7DB2FF); SleepStage.DEEP -> Color(0xFFB79CFF)
} else if (isSystemInDarkTheme()) when (s) {
    SleepStage.AWAKE -> Color(0xFFE8703A); SleepStage.REM -> Color(0xFF17A590); SleepStage.LIGHT -> Color(0xFF5C9DF5); SleepStage.DEEP -> Color(0xFF8650D8)
} else when (s) {
    SleepStage.AWAKE -> Color(0xFFD9541E); SleepStage.REM -> Color(0xFF0F9D8A); SleepStage.LIGHT -> Color(0xFF4C8DF0); SleepStage.DEEP -> Color(0xFF5B3FC4)
}

/** Alvás és életjelek a Health Connectből, a saját szokásos sávhoz mérve. */
@Composable
fun HealthScreen() {
    val ctx = LocalContext.current
    val syncing by Sync.running.collectAsState()
    val available = remember { Hc.available(ctx) }
    val state by HealthData.state.collectAsState()
    LaunchedEffect(syncing) { if (!syncing) HealthData.refresh(ctx) }
    var open by rememberSaveable { mutableStateOf<String?>(null) }   // "alvas" vagy egy Vital neve
    val scroll = rememberScrollState()   // hogy visszalépéskor ugyanott folytatódjon
    val nights = state.health?.nights.orEmpty()
    val vital = Vital.entries.find { it.name == open }
    val readings = vital?.let { state.health?.vitals?.get(it) }.orEmpty()
    if (open == SLEEP && nights.isNotEmpty()) return SleepDetail(nights) { open = null }
    if (vital != null && readings.isNotEmpty()) return VitalDetail(vital, readings) { open = null }
    val request = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) { HealthData.refresh(ctx) }

    Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Title("Egészség")
        if (state.problems.isNotEmpty()) Notice("Nem jött be minden adat. ${state.problems.joinToString(". ")}. Koppints ide az újrapróbáláshoz.") { HealthData.refresh(ctx) }
        val h = state.health
        if (state.loading) Text("Adatok beolvasása a Health Connectből…", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.outline)
        else if (!available && h == null) Notice("A Health Connect nem érhető el ezen a telefonon, az egészségadatok onnan jönnének.")
        else if ((h == null && state.problems.isEmpty()) || h?.missingPermission == true)
            Notice("Az alvás, a nyugalmi pulzus és a többi adat megjelenítéséhez engedély kell. Koppints ide, és engedélyezd mindet.") { request.launch(Hc.REQUEST) }
        if (h == null) return@Column

        easyDayHint(h, LocalDate.now())?.let { Notice(it) }
        if (!state.loading && h.nights.isEmpty() && h.vitals.values.all { it.isEmpty() })
            Text("Még nincs adat. A Google Health appban kapcsold be a Health Connect szinkront az alvásra és az életjelekre is.")
        if (h.nights.isNotEmpty()) SleepCard(h.nights) { open = SLEEP }
        val vitals = h.vitals.filterValues { it.isNotEmpty() }.toList()
        if (vitals.isNotEmpty()) Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.padding(vertical = 8.dp)) {
                Text("Életjelek", Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.titleMedium)
                vitals.forEachIndexed { i, (vital, readings) ->
                    if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                    VitalRow(vital, readings) { open = vital.name }
                }
            }
        }
        Text("Koppints bármelyikre a görbéért és a magyarázatért.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.outline)
    }
}

private const val SLEEP = "alvas"

@Composable
fun Modifier.opens(onOpen: () -> Unit) =
    clip(MaterialTheme.shapes.medium).clickable(onClickLabel = "Részletek", onClick = onOpen)

@Composable
fun Chevron(tint: Color = MaterialTheme.colorScheme.outline) = Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = tint)

/** A legutóbbi éjszaka lényege: mennyit, milyen jól, és miből állt. A lapozás és az időbeli ábra a részletekben van. */
@Composable
private fun SleepCard(nights: List<Night>, onOpen: () -> Unit) = Panel(Modifier.opens(onOpen), color = NightBlue, contentColor = Color.White) {
    val n = nights.last()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Alvás", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        Text(if (n.day == LocalDate.now()) "ma éjjel" else fmtDay(n.day), style = MaterialTheme.typography.bodyMedium)
        Chevron(Color.White)
    }
    Row(Modifier.padding(top = 8.dp)) {
        Stat("alvás", fmtHours(n.asleepS), Modifier.weight(1f), sizeSp = 36)
        n.score?.let { Stat("pont, ${scoreLabel(it)}", "$it", Modifier.weight(1f), sizeSp = 36) }
    }
    if (n.parts.isNotEmpty()) {
        val stages = SleepStage.entries.reversed().filter { n.seconds(it) > 0 }
        Row(Modifier.padding(top = 16.dp).fillMaxWidth().height(16.dp).clip(CircleShape), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            stages.forEach { Box(Modifier.weight(n.seconds(it).toFloat()).fillMaxHeight().background(stageColor(it, night = true))) }
        }
        Row(Modifier.padding(top = 12.dp)) {
            stages.forEach {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(10.dp).clip(CircleShape).background(stageColor(it, night = true)))
                        Text(it.label, Modifier.padding(start = 6.dp), style = MaterialTheme.typography.bodySmall)
                    }
                    Text(fmtHours(n.seconds(it)), style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
    val week = nights.filter { it.day > LocalDate.now().minusDays(7) }
    if (week.size >= 3) Text(
        "Az elmúlt 7 napban átlagosan ${fmtHours(week.map { it.asleepS }.average().toInt())}.",
        Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodyMedium,
    )
}

/** Egy életjel egy sorban: név, mit jelent a szokásoshoz képest, és az érték. */
@Composable
private fun VitalRow(vital: Vital, readings: List<Reading>, onOpen: () -> Unit) =
    Row(Modifier.clickable(onClickLabel = "Részletek", onClick = onOpen).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        val last = readings.last()
        val verdict = verdict(vital, readings, last.value)
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(vital.label, style = MaterialTheme.typography.bodyLarge)
            Text(
                listOfNotNull(last.day.takeIf { it != LocalDate.now() }?.format(SHORT), verdict ?: "30 napos átlag ${vital.format(readings.map { it.value }.average())}").joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium, color = if (verdict != null && "szokatlanul" in verdict) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.outline,
            )
        }
        Text(vital.format(last.value), style = numberStyle(26))
        Text(" ${vital.unit}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.outline)
        Chevron()
    }

/** Részletes oldal: vissza gomb és cím, alatta a kártyák. */
@Composable
fun DetailPage(title: String, scroll: ScrollState, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    BackHandler(onBack = onClose)
    Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClose, Modifier.offset(x = (-12).dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Vissza") }
            Text(title, Modifier.offset(x = (-8).dp), style = MaterialTheme.typography.headlineSmall)
        }
        content()
    }
}

/** Egy sor a részletekben: név, érték, és halványan mellette, amihez mérjük. */
@Composable
fun DetailRow(label: String, value: String, note: String? = null, modifier: Modifier = Modifier) =
    Row(modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Text(value, style = MaterialTheme.typography.titleMedium)
        if (note != null) Text(note, Modifier.width(116.dp), textAlign = TextAlign.End, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
    }

@Composable
private fun VitalDetail(vital: Vital, readings: List<Reading>, onClose: () -> Unit) = DetailPage(vital.label, rememberScrollState(), onClose) {
    VitalPanel(vital, readings)
    weekVsBefore(readings, LocalDate.now())?.let { (week, before) ->
        Panel {
            Text("Merre tart?", Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.titleMedium)
            StatRow("utolsó 7 nap" to vital.format(week), "előtte" to vital.format(before), "változás" to (if (week >= before) "+" else "−") + vital.format(abs(week - before)))
        }
    }
    Panel {
        Text("Mit jelent?", Modifier.padding(bottom = 4.dp), style = MaterialTheme.typography.titleMedium)
        Text(vital.about, style = MaterialTheme.typography.bodyMedium)
    }
    Panel {
        Text("Naponta", style = MaterialTheme.typography.titleMedium)
        readings.asReversed().forEach { r -> DetailRow(fmtDay(r.day), "${vital.format(r.value)} ${vital.unit}", verdict(vital, readings, r.value)?.replace("szokatlanul ", "")) }
    }
}

@Composable
private fun SleepDetail(nights: List<Night>, onClose: () -> Unit) {
    var back by rememberSaveable { mutableIntStateOf(0) }
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val n = nights[(nights.size - 1 - back).coerceIn(nights.indices)]
    DetailPage("Alvás", scroll, onClose) {
        SleepPanel(nights, back, { back = it })
        Panel {
            Text("Az átlagodhoz mérve", style = MaterialTheme.typography.titleMedium)
            fun avg(of: List<Night>, f: (Night) -> Int) = of.map(f).average().roundToInt()
            DetailRow("Alvás", fmtHours(n.asleepS), "átlag ${fmtHours(avg(nights) { it.asleepS })}")
            val staged = nights.filter { it.parts.isNotEmpty() }
            if (n.parts.isNotEmpty()) SleepStage.entries.forEach { s -> DetailRow(s.label, fmtHours(n.seconds(s)), "átlag ${fmtHours(avg(staged) { it.seconds(s) })}") }
            DetailRow("Ébredések (5 perctől)", "${n.awakenings}", "átlag ${"%.1f".format(HU, staged.map { it.awakenings }.ifEmpty { listOf(0) }.average())}")
            DetailRow("Lefekvés", fmtMinutes(bedMinutes(n.startMs)), "átlag ${fmtMinutes(avg(nights) { bedMinutes(it.startMs) })}")
            DetailRow("Ébredés", fmtMinutes(wakeMinutes(n)), "átlag ${fmtMinutes(avg(nights, ::wakeMinutes))}")
        }
        n.scoreParts?.let { parts ->
            Panel {
                Text("Miből áll a ${n.score} pont? (${scoreLabel(n.score!!)})", style = MaterialTheme.typography.titleMedium)
                parts.forEach { DetailRow(it.label, "${it.points} / ${it.max}") }
                Text("Saját számítás. Teljes pont 8 és fél óra alvásért, 60% mély és REM arányért, 100% hatékonyságért jár, és ha nem voltál ébren 5 percnél tovább. 90 fölött kiváló, 80-tól jó, 60-tól közepes.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
            }
        }
        if (nights.size >= 2) Panel {
            val hours = remember(nights) { nights.map { Reading(it.day, it.asleepS / 3600.0) } }
            Text("Alvásidő, utolsó 30 nap", style = MaterialTheme.typography.titleMedium)
            TrendChart(hours, null, stageColor(SleepStage.LIGHT), hours[nights.indexOf(n)], { back = nights.size - 1 - hours.indexOf(it) }, unit = " ó")
            Text("legrövidebb ${fmtHours(nights.minOf { it.asleepS })} · leghosszabb ${fmtHours(nights.maxOf { it.asleepS })}", style = MaterialTheme.typography.bodySmall)
        }
        SchedulePanel(nights)
        Panel {
            Text("Éjszakák", style = MaterialTheme.typography.titleMedium)
            nights.asReversed().forEachIndexed { i, night ->
                DetailRow(fmtDay(night.day), fmtHours(night.asleepS), night.score?.let { "$it pont" }.orEmpty(), Modifier.clickable(onClickLabel = "Megnyitás") { back = i; scope.launch { scroll.animateScrollTo(0) } })
            }
        }
    }
}

/** Egy éjszaka, lapozható: idő, pontszám, hatékonyság és az alvásszakaszok időben. */
@Composable
private fun SleepPanel(nights: List<Night>, back: Int, onBack: (Int) -> Unit) {
    val n = nights[(nights.size - 1 - back).coerceIn(nights.indices)]
    val from = bedMinutes(n.startMs)
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Éjszaka", style = MaterialTheme.typography.titleMedium)
                Text(if (n.day == LocalDate.now()) "Ma éjjel" else fmtDay(n.day), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.outline)
            }
            IconButton(enabled = back < nights.size - 1, onClick = { onBack(back + 1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Előző éjszaka") }
            IconButton(enabled = back > 0, onClick = { onBack(back - 1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Következő éjszaka") }
        }
        StatRow(*listOfNotNull(
            "alvás" to fmtHours(n.asleepS), n.score?.let { "pont, ${scoreLabel(it)}" to "$it" },
            if (n.parts.isNotEmpty()) "hatékonyság" to "${(n.efficiency * 100).roundToInt()}%" else null,
        ).toTypedArray(), modifier = Modifier.padding(vertical = 12.dp))
        if (n.parts.isNotEmpty()) Row(Modifier.height(128.dp)) {
            Column(Modifier.width(84.dp)) {
                SleepStage.entries.forEach { s ->
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(10.dp).clip(CircleShape).background(stageColor(s)))
                        Text(s.label, Modifier.padding(start = 6.dp), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            val colors = SleepStage.entries.map { stageColor(it) }
            val grid = MaterialTheme.colorScheme.outlineVariant
            Canvas(Modifier.weight(1f).height(128.dp)) {
                val lane = size.height / SleepStage.entries.size
                for (i in SleepStage.entries.indices) drawLine(grid, Offset(0f, (i + 0.5f) * lane), Offset(size.width, (i + 0.5f) * lane), 1f)
                for (m in hoursBetween(from, wakeMinutes(n))) (size.width * (m - from) / (wakeMinutes(n) - from)).let { drawLine(grid, Offset(it, 0f), Offset(it, size.height), 1f) }
                fun x(ms: Long) = size.width * (ms - n.startMs) / (n.endMs - n.startMs)
                for (p in n.parts) drawRoundRect(
                    colors[p.stage.ordinal], Offset(x(p.startMs), p.stage.ordinal * lane + lane * 0.2f),
                    Size((x(p.endMs) - x(p.startMs)).coerceAtLeast(2f), lane * 0.6f), CornerRadius(2.dp.toPx()),
                )
            }
            Column(Modifier.width(44.dp), horizontalAlignment = Alignment.End) {
                val inBed = (n.endMs - n.startMs) / 1000.0
                SleepStage.entries.forEach { s ->
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                        Text("${(n.seconds(s) * 100 / inBed).roundToInt()}%", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        HourLabels(from, wakeMinutes(n), Modifier.padding(top = 4.dp, start = if (n.parts.isEmpty()) 0.dp else 84.dp, end = if (n.parts.isEmpty()) 0.dp else 44.dp))
    }
}

/** Alvásrend: az utolsó 7 nap fekvése és ébredése egy közös időtengelyen. */
@Composable
private fun SchedulePanel(nights: List<Night>) {
    val today = LocalDate.now()
    val week = nights.filter { it.day > today.minusDays(7) }.associateBy { it.day }
    if (week.isEmpty()) return
    val list = week.values
    val from = Math.floorDiv(list.minOf { bedMinutes(it.startMs) }, 60) * 60
    val to = list.maxOf { wakeMinutes(it) }.let { Math.floorDiv(it + 59, 60) * 60 }
    val color = stageColor(SleepStage.LIGHT)
    val track = MaterialTheme.colorScheme.surfaceVariant
    val grid = MaterialTheme.colorScheme.outlineVariant
    Panel {
        Text("Alvásrend, utolsó 7 nap", style = MaterialTheme.typography.titleMedium)
        Text(
            "Átlag ${fmtHours(list.map { it.asleepS }.average().toInt())} · fekvés ${fmtMinutes(list.map { bedMinutes(it.startMs) }.average().roundToInt())} · " +
                "ébredés ${fmtMinutes(list.map { wakeMinutes(it) }.average().roundToInt())}",
            Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.outline,
        )
        for (i in 6L downTo 0L) {
            val day = today.minusDays(i)
            val n = week[day]
            Row(Modifier.height(24.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(DAY_LETTERS[day.dayOfWeek.value - 1], Modifier.width(32.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.outline)
                Canvas(Modifier.weight(1f).height(24.dp).drawBehind {
                    for (m in hoursBetween(from, to)) (size.width * (m - from) / (to - from)).let { drawLine(grid, Offset(it, 0f), Offset(it, size.height), 1f) }
                }.padding(vertical = 6.dp)) {
                    fun x(m: Int) = size.width * (m - from) / (to - from)
                    drawRoundRect(track, cornerRadius = CornerRadius(4.dp.toPx()))
                    if (n != null) bedMinutes(n.startMs).let { b ->
                        val end = wakeMinutes(n)
                        drawRoundRect(color, Offset(x(b), 0f), Size(x(end) - x(b), size.height), CornerRadius(4.dp.toPx()))
                    }
                }
                Text(n?.let { fmtHours(it.asleepS) } ?: "–", Modifier.width(72.dp).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall)
            }
        }
        HourLabels(from, to, Modifier.padding(start = 32.dp, end = 72.dp))
    }
}

/** Egy érték: a legutóbbi (a részletes oldalon a görbén megkoppintott) nap, a szokásos sávhoz mérve, és a 30 napos görbe. */
@Composable
private fun VitalPanel(vital: Vital, readings: List<Reading>) {
    var picked by remember(readings) { mutableStateOf<Reading?>(null) }
    val shown = picked ?: readings.last()
    val range = normalRange(vital, readings)
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Utolsó 30 nap", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Text(if (shown.day == LocalDate.now()) "ma" else shown.day.format(SHORT), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.outline)
        }
        Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.Bottom) {
            Text(vital.format(shown.value), style = MaterialTheme.typography.headlineMedium)
            Text(" ${vital.unit}", Modifier.padding(bottom = 4.dp).weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.outline)
            verdict(vital, readings, shown.value)?.let {
                Text(
                    it,
                    Modifier.padding(bottom = 4.dp), style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        if (readings.size >= 2) {
            TrendChart(readings, range, MaterialTheme.colorScheme.primary, picked, { r -> picked = if (r === picked) null else r }, vital.decimals)
            range?.let { DetailRow("Szokásos sáv (saját számítás)", "${vital.format(it.start)}–${vital.format(it.endInclusive)}") }
            DetailRow("Legalacsonyabb", vital.format(readings.minOf { it.value }))
            DetailRow("Legmagasabb", vital.format(readings.maxOf { it.value }))
        }
    }
}

/** Napi értékek vonala, mögötte a szokásos sávval. onPick: koppintásra a legközelebbi nap választható ki. */
@Composable
private fun TrendChart(
    readings: List<Reading>, band: ClosedFloatingPointRange<Double>?, color: Color, picked: Reading?, onPick: (Reading) -> Unit,
    decimals: Int = 1, unit: String = "",
) {
    val first = readings.first().day
    val days = ChronoUnit.DAYS.between(first, readings.last().day).coerceAtLeast(1)
    fun part(r: Reading) = ChronoUnit.DAYS.between(first, r.day).toFloat() / days
    val scale = axis(
        minOf(readings.minOf { it.value }, band?.start ?: Double.MAX_VALUE), maxOf(readings.maxOf { it.value }, band?.endInclusive ?: -Double.MAX_VALUE),
        DECIMAL_STEPS.filter { decimals > 0 || it >= 1 },
    )
    val whole = scale.ticks.all { abs(it - it.roundToInt()) < 1e-6 }
    val dates = (0..3).map { it * days / 3 }.distinct().map { it.toFloat() / days to first.plusDays(it).format(SHORT) }
    val bandColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
    val surface = MaterialTheme.colorScheme.surfaceContainer
    Plot(
        scale, { "%.${if (whole) 0 else 1}f".format(HU, it) + unit }, dates, 160.dp,
        onTap = { x -> onPick(readings.minBy { abs(part(it) - x) }) },
    ) { y ->
        fun at(r: Reading) = Offset(size.width * part(r), y(r.value))
        band?.let { drawRoundRect(bandColor, Offset(0f, y(it.endInclusive)), Size(size.width, y(it.start) - y(it.endInclusive)), CornerRadius(4.dp.toPx())) }
        val path = Path()
        readings.forEachIndexed { i, r -> at(r).let { if (i == 0) path.moveTo(it.x, it.y) else path.lineTo(it.x, it.y) } }
        drawPath(path, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        val mark = at(picked ?: readings.last())
        drawCircle(surface, 6.dp.toPx(), mark)
        drawCircle(color, 4.dp.toPx(), mark)
    }
}

/** Kerek órák egy percekben mért időszakon belül, a két szélétől legalább egy órára (ott a pontos idő áll). */
private fun hoursBetween(from: Int, to: Int) = (Math.floorDiv(from, 60)..Math.floorDiv(to, 60)).map { it * 60 }.filter { it % 120 == 0 && it - from >= 60 && to - it >= 60 }

/** Az időtengely feliratai egy sávos ábra alatt: a két széle és köztük a kerek órák. */
@Composable
private fun HourLabels(from: Int, to: Int, modifier: Modifier) {
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.outline)
    val labels = (listOf(from) + hoursBetween(from, to) + to).map { it to measurer.measure(fmtMinutes(it), style) }
    Canvas(modifier.fillMaxWidth().height(with(LocalDensity.current) { labels[0].second.size.height.toDp() })) {
        val gap = 8.dp.toPx()
        val last = labels.last().second.size.width
        labels.forEachIndexed { i, (m, text) ->
            val w = text.size.width
            val x = size.width * (m - from) / (to - from) - w / 2f
            when {
                i == 0 -> drawText(text)
                i == labels.lastIndex -> drawText(text, topLeft = Offset(size.width - w, 0f))
                // A kerek óra csak akkor kap feliratot, ha nem érne össze a szélsőkkel.
                x >= labels[0].second.size.width + gap && x + w <= size.width - last - gap -> drawText(text, topLeft = Offset(x, 0f))
            }
        }
    }
}
