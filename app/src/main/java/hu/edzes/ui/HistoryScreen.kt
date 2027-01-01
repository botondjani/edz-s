package hu.edzes.ui

import hu.edzes.model.minuteTicks
import hu.edzes.model.isRide
import hu.edzes.model.PACE_STEPS
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.health.connect.client.contracts.ExerciseRouteRequestContract
import androidx.health.connect.client.records.ExerciseRoute
import androidx.health.connect.client.records.ExerciseRouteResult
import hu.edzes.UiState
import hu.edzes.dao
import hu.edzes.data.Activity
import hu.edzes.data.SetLog
import hu.edzes.data.Tracks
import hu.edzes.model.describe
import hu.edzes.model.diaryStory
import hu.edzes.model.fmtMeters
import hu.edzes.model.hasPace
import hu.edzes.model.heatmap
import hu.edzes.model.isCardio
import hu.edzes.model.trainingLoad
import hu.edzes.model.paceUnit
import hu.edzes.model.paceSeries
import hu.edzes.model.pulseDrift
import kotlin.math.roundToInt
import hu.edzes.model.zoneSeconds
import hu.edzes.player.PlayerService
import hu.edzes.prefs
import hu.edzes.sync.Hc
import hu.edzes.sync.Strava
import hu.edzes.sync.Sync
import hu.edzes.sync.TrackPoint
import hu.edzes.sync.mergePoints
import hu.edzes.maxHr
import hu.edzes.player.Player
import androidx.compose.runtime.collectAsState
import java.time.YearMonth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy. MMM d. HH:mm", HU)

@Composable
fun HistoryScreen() {
    val (_, activities) = rememberData()
    var open by remember { mutableStateOf<Long?>(null) }
    var stats by rememberSaveable { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        item {
            Title("Naplóm")
            val story = diaryStory(activities, LocalDate.now())
            Panel(Modifier.padding(bottom = 8.dp)) {
                Text(story.first(), style = MaterialTheme.typography.titleLarge)
                story.drop(1).forEach { Text(it, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!stats, onClick = { stats = false }, label = { Text("Edzések") })
                FilterChip(stats, onClick = { stats = true }, label = { Text("Statisztika") })
            }
        }
        if (stats) item { Column { StatsContent(activities) } }
        else {
            if (activities.isEmpty()) item {
                Text("Még nincs edzés. Indíts egyet az Edzés fülről; az órával mért edzések a Health Connectből, a többi a Stravából érkezik.")
            }
            activities.groupBy { YearMonth.from(dayOf(it.startMs)) }.forEach { (month, list) ->
                item(key = month.toString()) {
                    Row(Modifier.padding(top = 20.dp, bottom = 4.dp), verticalAlignment = Alignment.Bottom) {
                        Text(month.format(MONTH).replaceFirstChar { it.uppercase() }, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        Text("${list.size} edzés, ${fmtHours(list.sumOf { it.durationS })}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
                    }
                }
                items(list, key = { it.id }) { a -> ActivityRow(a) { open = a.id } }
            }
        }
    }
    activities.firstOrNull { it.id == open }?.let { ActivityDialog(it) { open = null } }
}

private val MONTH = DateTimeFormatter.ofPattern("yyyy. LLLL", HU)
fun fmtHours(s: Int) = if (s >= 3600) "${s / 3600} ó ${s % 3600 / 60} p" else "${s / 60} p"

private fun Activity.stats() = listOfNotNull(
    fmtClock(durationS.toLong()),
    distanceM?.let(::fmtKm),
    distanceM?.takeIf { it > 0 && hasPace(sport) }?.let { fmtPace((durationS / (it / 1000)).toInt(), sport) + " " + paceUnit(sport).removePrefix("perc") },
    avgHr?.let { "♥ $it" },
    calories?.let { "$it kcal" },
).joinToString(" · ")

@Composable
fun ActivityRow(a: Activity, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        SportBadge(a.sport)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(a.title, style = MaterialTheme.typography.titleMedium)
            Text(
                fmtDay(dayOf(a.startMs)) + "\n" + a.stats(),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (a.stravaId != null) Icon(Icons.Default.CheckCircle, "Fent van a Stravában", Modifier.size(20.dp), tint = Color(0xFF2E9E44))
        else Text(
            when {
                a.stravaError != null -> "Strava ⚠"
                a.needsRoute -> "Útvonal?"
                else -> ""
            },
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline,
        )
    }
}

/** A fő számok kártyákban: idő, táv, tempó, pulzus. */
@Composable
fun StatGrid(a: Activity, modifier: Modifier = Modifier) = Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
    Stat("idő", fmtClock(a.durationS.toLong()))
    a.distanceM?.let { Stat("km", "%.2f".format(HU, it / 1000)) }
    a.distanceM?.takeIf { it > 0 && hasPace(a.sport) }?.let { Stat(paceUnit(a.sport), fmtPace((a.durationS / (it / 1000)).toInt(), a.sport)) }
    a.avgHr?.let { Stat("átlagpulzus", "$it") }
}

private fun ExerciseRoute.points() = route.map { TrackPoint(it.time.toEpochMilli(), it.latitude, it.longitude, it.altitude?.inMeters) }

/** Ami a térképhez és a görbékhez kell, előre kiszámolva (háttérszálon, hogy a képernyő ne akadjon). */
private class Curves(points: List<TrackPoint>, sport: String) {
    private val track = points.filter { it.lat != null && it.lon != null }.map { Triple(it.timeMs, it.lat!!, it.lon!!) }
    val route = track.map { it.second to it.third }
    val heat = if (sport == "football") heatmap(track) else null

    private val start = points.minOfOrNull { it.timeMs } ?: 0
    private val length = ((points.maxOfOrNull { it.timeMs } ?: 0) - start).coerceAtLeast(1)
    private fun at(ms: Long) = (ms - start).toFloat() / length

    /** A sport mértékegységében: perc/km vagy perc/100 m (másodpercben), illetve km/h. 20 perc/km fölött állásnak számít. */
    val pace = if (heat != null) emptyList() else paceSeries(track).filter { it.second < 1200 }
        .map { (ms, s) -> at(ms) to if (isRide(sport)) 3600 / s else if (sport == "swim") s / 10 else s }
    val hr = points.filter { it.hr != null }.map { at(it.timeMs) to it.hr!!.toFloat() }
    val drift = if (sport == "run") pulseDrift(points) else null
    val minutes = (length / 60_000.0).let { m -> minuteTicks(m).map { (it / m).toFloat() to "$it p" } }
}

/**
 * Az edzés GPS- és pulzuspontjai, és hogy az útvonalhoz kell-e még engedély. Az útvonalat azonnal átadja, a pulzussal kiegészítve újra. Az útvonal az appból, a Health Connectből vagy
 * a Stravából jön; a források egymástól függetlenek, így az egyik hibája nem viszi el a többit.
 */
suspend fun loadPoints(ctx: Context, a: Activity, show: suspend (List<TrackPoint>, Boolean) -> Unit) {
    suspend fun <T> attempt(block: suspend () -> T): T? = try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
    var gps = Tracks.read(ctx, a.id)
    if (gps.isNotEmpty()) show(gps, false)
    if (gps.any { it.hr != null }) return
    val hc = attempt { Hc(ctx).takeIf { Hc.available(ctx) && it.granted() } }
    var consent = false
    if (gps.isEmpty() && hc != null && a.hcId != null) when (val r = attempt { hc.route(a.hcId) }) {
        is ExerciseRouteResult.Data -> gps = r.exerciseRoute.points()
        is ExerciseRouteResult.ConsentRequired -> consent = true
        else -> {}
    }
    val strava = Strava(ctx)
    if (gps.isEmpty() && a.stravaId != null && strava.connected && isCardio(a.sport))
        gps = attempt { strava.route(a.stravaId, a.startMs) }.orEmpty().also { Tracks.write(ctx, a.id, it) }
    consent = consent && gps.isEmpty()
    show(gps, consent)
    if (gps.any { it.hr != null } || hc == null) return
    val hr = attempt { hc.heartRates(a.startMs, a.startMs + a.durationS * 1000L) }.orEmpty()
    if (hr.isEmpty()) return
    val merged = mergePoints(gps, hr)
    show(merged, consent)
    // Egy nap múlva az óra minden pulzusadata megérkezett: a kész görbét elmentjük, legközelebb azonnal megnyílik.
    if (gps.isNotEmpty() && merged.any { it.hr != null } && System.currentTimeMillis() - a.startMs > 86_400_000L) Tracks.write(ctx, a.id, merged)
}

@OptIn(ExperimentalLayoutApi::class)
/** Az edzés részletei teljes képernyőn: adatok, útvonal, tempó- és pulzusgörbe, zónaidők, részidők / sorozatok. */
@Composable
fun ActivityDialog(a: Activity, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var logs by remember(a.id) { mutableStateOf(emptyList<SetLog>()) }
    var curves by remember(a.id) { mutableStateOf<Curves?>(null) }
    var loading by remember(a.id) { mutableStateOf(true) }
    var needsConsent by remember(a.id) { mutableStateOf(false) }
    var reload by remember(a.id) { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    val stravaConnected = remember(UiState.stravaTick) { Strava(ctx).connected }
    val maxHr = ctx.maxHr
    val feedback by remember(a.id) { ctx.dao.feedback(a.id) }.collectAsState(null)
    LaunchedEffect(a.id, reload) {
        logs = ctx.dao.setLogs(a.id)
        loading = true
        withContext(Dispatchers.IO) {
            loadPoints(ctx, a) { points, consent ->
                val c = Curves(points, a.sport)
                withContext(Dispatchers.Main) { curves = c; needsConsent = consent }
            }
        }
        loading = false
    }
    val showRoute = rememberLauncherForActivityResult(ExerciseRouteRequestContract()) { route ->
        if (route != null) { Tracks.write(ctx, a.id, route.points()); reload++ }
    }

    fun upload(block: suspend () -> Boolean, onFail: suspend () -> Unit = {}) = scope.launch {
        busy = true
        try {
            if (block()) ctx.toast("Feltöltve a Stravára") else onFail()
        } catch (e: IOException) {
            ctx.toast("Nincs internetkapcsolat")
        } finally {
            busy = false
        }
    }
    // Az útvonalhoz a Health Connect saját engedélykérő ablaka kell; a válasz után töltünk fel.
    val routeConsent = rememberLauncherForActivityResult(ExerciseRouteRequestContract()) { route ->
        upload({ Sync.upload(ctx.applicationContext, a, route, routeDenied = route == null, force = true) })
    }

    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SportBadge(a.sport, 52.dp)
                    Text(a.title, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.headlineMedium)
                }
                Text(Instant.ofEpochMilli(a.startMs).atZone(ZoneId.systemDefault()).format(TIME_FORMAT), Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.outline)
                StatGrid(a, Modifier.padding(vertical = 12.dp))
                Text(
                    "Forrás: " + when (a.source) { "app" -> "ez az app"; "hc" -> "Health Connect"; else -> "Strava" } + " · terhelés: ${trainingLoad(a, maxHr, feedback?.difficulty).toInt()}" +
                        (a.elevM?.takeIf { it >= 1 }?.let { " · emelkedés: ${it.toInt()} m" } ?: ""),
                    style = MaterialTheme.typography.bodySmall,
                )

                if (a.estimated) Text(
                    (a.tour?.let { "Virtuális túra: $it. " } ?: "") + "A táv és a sebesség becslés, mert a görgő nem méri.",
                    Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline,
                )
                feedback?.let { Text("Nehézség: ${DIFFICULTY[it.difficulty - 1].lowercase()}" + (it.note?.let { n -> ". $n" } ?: ""), Modifier.padding(top = 8.dp)) }

                val c = curves
                if (c != null && c.route.size >= 2) {
                    val heat = c.heat
                    Section(if (heat != null) "Hőtérkép" else "Útvonal")
                    RouteMap(c.route, sportColor(a.sport), heat)
                    if (heat != null) Text("Minél sötétebb, annál több időt töltöttél ott.", style = MaterialTheme.typography.bodySmall)
                    val pace = c.pace
                    if (pace.size >= 2) {
                        val ride = isRide(a.sport)
                        val low = pace.minOf { it.second }
                        val high = pace.maxOf { it.second }
                        fun show(v: Float) = if (ride) "%.1f".format(HU, v) else fmtClock(v.toLong())
                        Section((if (ride) "Sebesség" else "Tempó") + " (${paceUnit(a.sport)})")
                        if (ride) LineChart(listOf(sportColor(a.sport) to pace), c.minutes)
                        else LineChart(listOf(sportColor(a.sport) to pace), c.minutes, PACE_STEPS, invert = true) { fmtClock(it.toLong()) }
                        Text(
                            "leggyorsabb ${show(if (ride) high else low)} · leglassabb ${show(if (ride) low else high)}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                else if (loading) Text("Útvonal és pulzus betöltése…", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
                else if (needsConsent) FilledTonalButton(onClick = { showRoute.launch(a.hcId!!) }, Modifier.padding(top = 12.dp)) { Text("Útvonal megjelenítése") }
                else if (a.source != "app" && !stravaConnected && a.sport in setOf("run", "bike", "walk")) Text(
                    "Ha ezt az edzést a Strava rögzítette, a térképhez kösd össze a Stravát a Beállításokban.",
                    Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline,
                )
                val hr = c?.hr.orEmpty()
                if (hr.size >= 2) {
                    Section("Pulzus (bpm)")
                    LineChart(listOf(MaterialTheme.colorScheme.error to hr), c!!.minutes)
                    Text("legalacsonyabb ${hr.minOf { it.second }.toInt()} · legmagasabb ${hr.maxOf { it.second }.toInt()}", style = MaterialTheme.typography.bodySmall)
                }
                c?.drift?.let { d ->
                    Section("Állóképesség")
                    Text(
                        if (d < 1) "A futás második felében ugyanahhoz a tempóhoz nem kellett magasabb pulzus."
                        else "A futás második felében ugyanahhoz a tempóhoz ${d.roundToInt()}%-kal magasabb pulzus kellett.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text("Minél kisebb, annál jobban bírod a távot. Dombos pályán, melegben vagy ha gyorsítottál a végén, kevésbé megbízható.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
                }
                zoneSeconds(a.hrHist, maxHr)?.let { z ->
                    Section("Idő a zónákban")
                    ZoneRows(z, maxHr)
                }

                val laps = logs.filter { it.distanceM != null && it.durationS != null }
                if (laps.isNotEmpty()) {
                    Section("Részidők")
                    var splitTotal = 0.0
                    laps.forEach { lap ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                            // A kilométeres részidőket a megtett össztávval jelöljük: "1 km", "2 km", … "5,34 km".
                            val label = if (lap.exercise != PlayerService.SPLIT) lap.exercise
                            else { splitTotal += lap.distanceM!!; "${fmtMeters(splitTotal.toInt())}-ig" }
                            Text(label, Modifier.weight(2f))
                            Text(fmtMeters(lap.distanceM!!.toInt()), Modifier.weight(1f))
                            Text(fmtClock(lap.durationS!!.toLong()), Modifier.weight(1f))
                            Text(
                                if (lap.distanceM > 0) fmtPace((lap.durationS / (lap.distanceM / 1000)).toInt(), a.sport) else "–",
                                Modifier.weight(1f),
                            )
                        }
                    }
                }
                val sets = logs - laps.toSet()
                if (sets.isNotEmpty()) {
                    Section("Sorozatok")
                    Text(describe(sets))
                }

                a.stravaError?.let { Text("Strava hiba: $it", Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.error) }
                ctx.prefs.getString("strength_err_${a.id}", null)?.let {
                    Text(
                        "A Strava nem fogadta el a sorozatokat (ezért nincs izomtérkép), sima edzésként került fel. Oka: $it",
                        Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (a.stravaId != null && a.source == "app") Text(
                    "Újrafeltöltéshez előbb töröld az edzést a Stravában, majd itt: „Strava-kapcsolat bontása”, és „Feltöltés Stravára”. " +
                        "Ha a Stravában még megvan, az app nem tölti fel újra, hanem ahhoz kapcsolja.",
                    Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline,
                )
                if (a.source != "app") Text(
                    "Törléskor csak ebből az appból tűnik el; a Stravában és a Health Connectben megmarad.",
                    Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall,
                )
                FlowRow(Modifier.padding(top = 16.dp)) {
                    when {
                        a.stravaId != null -> TextButton(onClick = {
                            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.strava.com/activities/${a.stravaId}")))
                        }) { Text("Megnyitás Stravában") }
                        stravaConnected -> TextButton(enabled = !busy, onClick = {
                            if (a.needsRoute) routeConsent.launch(a.hcId!!)
                            else upload({ Sync.upload(ctx.applicationContext, a.copy(stravaError = null), force = true) }) {
                                if (ctx.dao.activity(a.id)?.needsRoute == true) routeConsent.launch(a.hcId!!)
                            }
                        }) { Text(if (busy) "Feltöltés…" else "Feltöltés Stravára") }
                    }
                    TextButton(onClick = { onDismiss(); Player.finished.value = a.id }) { Text("Visszajelzés") }
                    if (a.stravaId != null && a.source == "app") TextButton(onClick = {
                        scope.launch { ctx.dao.update(a.copy(stravaId = null, stravaError = null)) }
                    }) { Text("Strava-kapcsolat bontása") }
                    TextButton(onClick = {
                        onDismiss()
                        scope.launch {
                            Tracks.delete(ctx, a.id)
                            if (a.source == "app") ctx.dao.deleteActivity(a.id)
                            else { ctx.dao.unlinkActivity(a.id); ctx.dao.update(a.copy(hidden = true)) }
                        }
                    }) { Text("Törlés") }
                    TextButton(onClick = onDismiss) { Text("Bezárás") }
                }
            }
        }
    }
}
