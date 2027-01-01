package hu.edzes.ui

import androidx.compose.foundation.layout.offset
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import hu.edzes.data.Activity
import hu.edzes.data.Tours
import hu.edzes.model.RideKind
import hu.edzes.model.Tour
import hu.edzes.model.Workout
import hu.edzes.model.buildTour
import hu.edzes.model.kmText
import hu.edzes.model.parseGpx
import hu.edzes.model.progress
import hu.edzes.model.rollerWorkout
import hu.edzes.model.ride
import hu.edzes.model.steps
import hu.edzes.model.summary
import hu.edzes.model.tourFor
import hu.edzes.maxHr
import hu.edzes.prefs
import hu.edzes.sync.TrackPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.math.roundToInt

/** Mit szeretnénk görgőzni: a tervezett edzést (ha van), vagy itt választunk. */
class RollerRequest(val workout: Workout? = null, val plannedId: Long? = null)

/** Görgőzés előtt: milyen edzés, mennyi, és melyik valódi útvonalon. */
@Composable
fun RollerScreen(request: RollerRequest, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val start = rememberStarter()
    var kind by remember { mutableStateOf(RideKind.EASY) }
    var byDistance by remember { mutableStateOf(false) }
    var amount by remember { mutableStateOf("45") }
    var warm by remember { mutableStateOf(true) }
    var tours by remember { mutableStateOf<List<Tour>>(emptyList()) }
    var tourId by remember { mutableStateOf(ctx.prefs.getString("last_tour", null)) }
    var fromRide by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { tours = withContext(Dispatchers.IO) { Tours.addSamples(ctx); Tours.all(ctx) } }
    val tour = tours.firstOrNull { it.id == tourId }

    fun add(make: suspend () -> Tour?) = scope.launch {
        busy = true
        val new = runCatching { withContext(Dispatchers.IO) { make()?.also { Tours.save(ctx, it) } } }.getOrNull()
        busy = false
        if (new == null) return@launch ctx.toast("Ebből nem lett túra: legalább 1 km-es útvonal kell hozzá")
        tours = (tours + new).sortedBy { it.name }
        tourId = new.id
        fromRide = false
    }
    val gpx = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) add {
            val (name, points) = ctx.contentResolver.openInputStream(uri)!!.use { parseGpx(it) }
            buildTour(UUID.randomUUID().toString(), name ?: "GPX-túra", points)
        }
    }

    val planned = request.workout
    val goal = amount.toIntOrNull()?.takeIf { it in 1..500 }
    // Ha az edzés hossza időben ismert, minden túránál látszik, meddig jutsz el rajta, és melyik illik hozzá a legjobban.
    val seconds = (planned ?: rollerWorkout(kind, goal ?: 0, byDistance, warm, null)).steps().map { it.durationS }.takeIf { it.isNotEmpty() && null !in it }?.sumOf { it!! }?.takeIf { it > 0 }
    val maxHr = ctx.maxHr
    val advised = remember(tours, seconds) { seconds?.let { tourFor(tours, it, maxHr) } }
    val reach = remember(tours, seconds) { tours.associate { it.id to seconds?.let { s -> reachText(it, s, maxHr) } } }
    Column {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Title("Görgőzés") }
                IconButton(onClose, Modifier.offset(x = 12.dp)) { Icon(Icons.Default.Close, "Bezárás") }
            }
            if (planned != null) Panel {
                Text(planned.title, style = MaterialTheme.typography.titleLarge)
                planned.summary().forEach { Text(it, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium) }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RideKind.entries.forEach { k -> FilterChip(kind == k, onClick = { kind = k }, label = { Text(k.label, maxLines = 1) }) }
                }
                if (kind == RideKind.EASY) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberField(if (byDistance) "Cél (km)" else "Cél (perc)", amount, Modifier.weight(1f)) { amount = it }
                    FilterChip(!byDistance, onClick = { if (byDistance) amount = "45"; byDistance = false }, label = { Text("idő") })
                    FilterChip(byDistance, onClick = { if (!byDistance) amount = "20"; byDistance = true }, label = { Text("táv") })
                }
                if (kind != RideKind.FREE) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Bemelegítéssel és levezetéssel (5-5 perc)" + (seconds?.takeIf { warm }?.let { ", összesen ${it / 60} perc" } ?: ""), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    Switch(warm, { warm = it })
                }
            }

            Section("Útvonal")
            TourRow("Útvonal nélkül", "Csak az edzés, térkép nélkül", tour == null, onDelete = null) { tourId = null }
            tours.sortedByDescending { it == advised }.forEach { t ->
                TourRow(t.name, "${t.progress()} · ${t.gain().roundToInt()} m emelkedés", t == tour, hint = reach[t.id]?.let { if (t == advised) "Ehhez az időhöz ajánlott: $it" else it }, strong = t == advised, onDelete = {
                    Tours.delete(ctx, t.id)
                    tours = tours - t
                }) { tourId = t.id }
            }
            Links {
                LinkButton("GPX-fájl betöltése", enabled = !busy) { gpx.launch(arrayOf("*/*")) }
                LinkButton(if (busy) "Betöltés…" else "Korábbi edzésből", enabled = !busy) { fromRide = !fromRide }
            }
            if (fromRide) PastRoutes { a -> add { buildTour(UUID.randomUUID().toString(), a.title, routeOf(ctx, a)) } }
            tour?.let {
                RouteMap(remember(it) { it.points.map { p -> p.lat to p.lon } }, sportColor("indoor"), marker = it.at(it.doneM).let { p -> p.lat to p.lon })
                ElevationProfile(it, 0.0, it.lengthM, it.doneM)
            }

            Text(
                "A görgő nem mér semmit, ezért a táv és a sebesség becslés: élő pulzusból, anélkül a fokozatból, emelkedőn lassabban." +
                    when (val b = ctx.prefs.getInt("gear_base", 0)) { 0 -> ""; else -> " Az értékeléseid alapján az ajánlott fokozat most ${if (Math.abs(b) == 1) "eggyel" else "kettővel"} ${if (b < 0) "könnyebb" else "nehezebb"} az alapnál." },
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline,
            )
        }
        Button(
            enabled = planned != null || kind != RideKind.EASY || goal != null,
            onClick = {
                ctx.prefs.edit { putString("last_tour", tour?.id) }
                onClose()
                start(planned?.copy(sport = "indoor", tour = tour?.id) ?: rollerWorkout(kind, goal ?: 0, byDistance, warm, tour), request.plannedId)
            },
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp).fillMaxWidth().heightIn(min = 56.dp),
        ) { Text("Indítás", style = MaterialTheme.typography.titleMedium) }
    }
}

/** Becslés könnyű tekeréssel: befér-e a túra hátralévő része az időbe, vagy meddig jutsz. */
private fun reachText(t: Tour, seconds: Int, maxHr: Int): String {
    val left = t.ride(maxHr).second
    return if (left <= seconds * 1.1) "kb. ${fmtHours(left)} a végéig" else "${seconds / 60} perc alatt kb. ${kmText(t.ride(maxHr, seconds).first)} km"
}

@Composable
private fun TourRow(title: String, info: String, selected: Boolean, onDelete: (() -> Unit)?, hint: String? = null, strong: Boolean = false, onClick: () -> Unit) = Surface(
    onClick, Modifier.fillMaxWidth().then(if (selected) Modifier.border(2.dp, sportColor("indoor"), MaterialTheme.shapes.medium) else Modifier),
    shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer,
) {
    Row(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(info, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
            hint?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = if (strong) sportColor("indoor") else MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        onDelete?.let { IconButton(onClick = it) { Icon(Icons.Default.Close, "$title törlése") } }
    }
}

/** A saját, szabadban mért edzések, amikből túra lehet. */
@Composable
private fun PastRoutes(onPick: (Activity) -> Unit) {
    val (_, activities) = rememberData()
    val rides = activities.filter { it.sport in setOf("bike", "run") && (it.distanceM ?: 0.0) >= 3000 }.sortedByDescending { it.distanceM }.take(10)
    if (rides.isEmpty()) Text("Még nincs legalább 3 km-es, szabadban mért futásod vagy bringázásod.", style = MaterialTheme.typography.bodyMedium)
    rides.forEach { a -> TourRow(a.title, "${fmtDay(dayOf(a.startMs))} · ${kmText(a.distanceM!!)} km", false, null) { onPick(a) } }
}

/** Egy edzés útvonala onnan, ahol megvan (app, Health Connect, Strava); üres, ha nincs, vagy engedély kellene hozzá. */
private suspend fun routeOf(ctx: Context, a: Activity): List<TrackPoint> {
    var points = emptyList<TrackPoint>()
    loadPoints(ctx, a) { p, _ -> points = p }
    return points
}
