package hu.edzes.sync

import android.content.Context
import androidx.core.content.edit
import androidx.health.connect.client.records.ExerciseRoute
import androidx.health.connect.client.records.ExerciseRouteResult
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import hu.edzes.dao
import hu.edzes.data.Activity
import hu.edzes.data.DONE
import hu.edzes.data.EdzesDao
import hu.edzes.data.SKIPPED
import hu.edzes.data.Sessions
import hu.edzes.data.SetLog
import hu.edzes.data.Tracks
import hu.edzes.model.dayOfMs
import hu.edzes.model.describe
import hu.edzes.model.isCardio
import hu.edzes.model.histAvg
import hu.edzes.model.hrHistogram
import hu.edzes.model.sportGroup
import hu.edzes.model.sportName
import hu.edzes.player.PlayerService
import hu.edzes.prefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.concurrent.TimeUnit

/** Ugyanaz az edzés-e: a közös idő legalább a rövidebbik fele (az egymás után érő edzések nem számítanak annak). */
fun overlaps(aStartMs: Long, aDurS: Int, bStartMs: Long, bDurS: Int): Boolean {
    val a = maxOf(aDurS, 60) * 1000L
    val b = maxOf(bDurS, 60) * 1000L
    val common = minOf(aStartMs + a, bStartMs + b) - maxOf(aStartMs, bStartMs)
    return common * 2 >= minOf(a, b)
}

private fun Activity.sameAs(b: Activity) = overlaps(startMs, durationS, b.startMs, b.durationS)
private fun Activity.sameAs(r: StravaActivity) = overlaps(startMs, durationS, r.startMs, r.durationS)

/** A Stravában időben átfedő edzéspárok második tagjai (pl. ha a Google Health is feltölti ugyanazt). */
fun remoteDuplicates(remote: List<StravaActivity>): List<StravaActivity> {
    val sorted = remote.sortedBy { it.startMs }
    return sorted.filterIndexed { i, r -> sorted.take(i).any { overlaps(it.startMs, it.durationS, r.startMs, r.durationS) } }
}

class StravaPlan(
    val links: List<Pair<Activity, Long>>, val uploads: List<Activity>, val imports: List<StravaActivity>,
    val duplicates: List<Activity>,   // ugyanez az edzés már fent van vagy most megy fel egy másik rekordból
)

/** Mi a teendő a Stravával: időben átfedő edzéseket összekapcsol, a többit feltölti / letölti. */
fun planStrava(local: List<Activity>, remote: List<StravaActivity>): StravaPlan {
    val known = local.mapNotNull { it.stravaId }.toSet()
    val free = remote.filter { it.id !in known }.toMutableList()
    val links = mutableListOf<Pair<Activity, Long>>()
    val uploads = mutableListOf<Activity>()
    val duplicates = mutableListOf<Activity>()
    val linked = local.filter { it.stravaId != null }
    // Az appban mért edzés az első: abban van a legtöbb adat (GPS, körök).
    for (a in local.filter { it.stravaId == null }.sortedBy { it.source != "app" }) {
        val match = free.firstOrNull(a::sameAs)
        when {
            match != null -> { free -= match; links += a to match.id }
            remote.any(a::sameAs) || (linked + uploads).any(a::sameAs) -> duplicates += a
            else -> uploads += a
        }
    }
    return StravaPlan(links, uploads, free, duplicates)
}

/** A Strava-körök: szerkezetes edzésnél a szakaszok, szabad futásnál a kilométerek. */
fun segments(logs: List<SetLog>): List<Pair<Long, Long>> {
    val timed = logs.filter { it.startMs != null && it.endMs != null }
    return timed.filter { it.exercise != PlayerService.SPLIT }.ifEmpty { timed }.map { it.startMs!! to it.endMs!! }
}

/** Az edzés vége óra szerint: a mért időben a szünetek nincsenek benne, az útvonalban igen. */
fun endMs(a: Activity, points: List<TrackPoint>) = maxOf(a.startMs + a.durationS * 1000L, points.lastOrNull()?.timeMs ?: 0)

/** A tevékenységet a napi, azonos sportú, még nem párosított tervhez köti. */
suspend fun matchPlan(dao: EdzesDao, a: Activity) {
    val date = Instant.ofEpochMilli(a.startMs).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()
    val p = dao.plannedOn(date).firstOrNull {
        it.activityId == null && it.status != SKIPPED && sportGroup(it.sport) == sportGroup(a.sport)
    } ?: return
    dao.update(p.copy(status = DONE, activityId = a.id))
}

object Sync {
    val status = MutableStateFlow("")
    val running = MutableStateFlow(false)
    private val mutex = Mutex()
    private val uploadMutex = Mutex()
    private const val WINDOW_DAYS = 30L
    private const val DAY_MS = 86_400_000L

    suspend fun run(ctx: Context) {
        if (!mutex.tryLock()) return
        running.value = true
        val notes = mutableListOf<String?>()
        try {
            notes += step("Health Connect") { importHealthConnect(ctx) }
            notes += step("Strava") { syncStrava(ctx) }
            notes += step("Életem") { Sheet.sync(ctx) }
        } finally {
            status.value = LocalTime.now().truncatedTo(ChronoUnit.MINUTES).toString() + " · " +
                notes.filterNotNull().ifEmpty { listOf("nincs összekapcsolt szolgáltatás") }.joinToString(" · ")
            running.value = false
            mutex.unlock()
        }
    }

    /** A terv változása után pár másodperccel csak a táblázat; kapcsolat nélkül megvárja, amíg lesz. */
    fun tableSoon(ctx: Context) {
        if (Sheet.config(ctx) == null) return
        WorkManager.getInstance(ctx).enqueueUniqueWork(
            "table", ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<TableWorker>().setInitialDelay(2, TimeUnit.SECONDS).setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build(),
        )
    }

    private suspend fun step(name: String, block: suspend () -> String?): String? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        "$name: nincs kapcsolat"
    } catch (e: Exception) {
        "$name hiba: ${e.message}"
    }

    private suspend fun importHealthConnect(ctx: Context): String? {
        if (!Hc.available(ctx)) return null
        val hc = Hc(ctx)
        if (!hc.granted()) return null
        val dao = ctx.dao
        val since = Instant.now().minus(WINDOW_DAYS, ChronoUnit.DAYS)
        val existing = dao.activitiesSince(since.toEpochMilli() - DAY_MS).toMutableList()
        // Amit az app éppen mér (vagy félbemaradt), azt az óra saját felvételeként még nem vesszük át: mentés után párosul.
        val active = Sessions.load(ctx)
        var added = 0
        for (s in hc.sessions(since)) {
            if (existing.any { it.hcId == s.metadata.id }) continue
            val startMs = s.startTime.toEpochMilli()
            val durationS = ChronoUnit.SECONDS.between(s.startTime, s.endTime).toInt()
            if (active != null && overlaps(active.startMs, ((active.savedMs - active.startMs) / 1000).toInt(), startMs, durationS)) continue
            val i = existing.indexOfFirst { overlaps(it.startMs, it.durationS, startMs, durationS) }
            // Ugyanarról az edzésről már van Health Connect-rekordunk: a második csak dupla lenne.
            if (i >= 0 && existing[i].hcId != null) continue
            val sum = hc.summary(s)
            val hist = hrHistogram(hc.heartRates(startMs, s.endTime.toEpochMilli()).map { it.timeMs to it.hr!! })
            if (i >= 0) {
                // Ugyanaz az edzés már megvan (az appban mérve vagy Stravából): csak kiegészítjük az óra adataival.
                val e = existing[i]
                existing[i] = e.copy(
                    hcId = s.metadata.id, avgHr = e.avgHr ?: sum.avgHr,
                    calories = e.calories ?: sum.calories, distanceM = e.distanceM ?: sum.distanceM, hrHist = e.hrHist ?: hist,
                )
                dao.update(existing[i])
            } else {
                val sport = Hc.sportOf(s.exerciseType)
                val a = Activity(
                    source = "hc", sport = sport, title = s.title ?: sportName(sport), startMs = startMs, durationS = durationS,
                    distanceM = sum.distanceM, avgHr = sum.avgHr, calories = sum.calories, hcId = s.metadata.id, hrHist = hist,
                )
                val saved = a.copy(id = dao.insert(a))
                existing += saved
                matchPlan(dao, saved)
                added++
            }
        }
        // A hiányzó zónaadatok és átlagpulzus pótlása (később érkezett pulzus, régebbi verzió, vagy más app írta az edzést).
        for (e in existing.filter { (it.hrHist == null || it.avgHr == null) && it.hcId != null }) {
            val hist = e.hrHist ?: hrHistogram(hc.heartRates(e.startMs, e.startMs + e.durationS * 1000L).map { it.timeMs to it.hr!! }) ?: continue
            dao.activity(e.id)?.let { dao.update(it.copy(hrHist = hist, avgHr = it.avgHr ?: histAvg(hist))) }
        }
        return "Health Connect: $added új"
    }

    private suspend fun syncStrava(ctx: Context): String? {
        val strava = Strava(ctx)
        if (!strava.connected) return null
        val dao = ctx.dao
        val sinceMs = System.currentTimeMillis() - WINDOW_DAYS * DAY_MS
        val remote = strava.activities(sinceMs / 1000)
        val plan = planStrava(dao.activitiesSince(sinceMs - DAY_MS), remote)
        plan.links.forEach { (a, id) -> dao.update(a.copy(stravaId = id)) }
        // Az emelkedést a Strava térképadatból számolja, a telefon GPS-magasságánál pontosabban: onnan vesszük.
        val climbed = remote.filter { it.elevM != null }.associateBy { it.id }
        dao.activitiesSince(sinceMs - DAY_MS).filter { it.elevM == null }.forEach { a -> climbed[a.stravaId]?.let { dao.update(a.copy(elevM = it.elevM)) } }
        // A korábbi verzió által kétszer átvett edzések második példányát elrejtjük.
        plan.duplicates.filter { !it.hidden && it.source != "app" }.forEach { dao.update(it.copy(hidden = true)) }
        val dupes = remoteDuplicates(remote)
        for (r in plan.imports) {
            val a = Activity(
                source = "strava", sport = r.sport, title = r.name, startMs = r.startMs, durationS = r.durationS,
                distanceM = r.distanceM, avgHr = r.avgHr, stravaId = r.id, elevM = r.elevM,
            )
            matchPlan(dao, a.copy(id = dao.insert(a)))
        }
        var uploaded = 0
        if (ctx.prefs.getBoolean("auto_upload", true)) for (a in plan.uploads) {
            // Az összekapcsolás előtti edzéseket és a sétákat nem töltjük fel magunktól.
            val skip = a.hidden || a.needsRoute || a.stravaError != null || a.startMs < strava.connectedAtMs ||
                (a.sport == "walk" && !ctx.prefs.getBoolean("upload_walks", false))
            if (!skip && upload(ctx, a)) uploaded++
        }
        return "Strava: ${plan.imports.size} letöltve, $uploaded feltöltve" +
            dupes.joinToString("") { " · FIGYELEM: dupla edzés a Stravában: ${it.name} (${dayOfMs(it.startMs)})" }
    }

    /**
     * Feltölt egy edzést a Stravára. GPS-szel/pulzussal TCX-ként, különben kézi tevékenységként.
     * Ha az útvonalhoz még engedély kell, megjelöli az edzést és false-t ad vissza.
     * Hálózati hibánál IOException-t dob (később újrapróbálható).
     */
    suspend fun upload(
        ctx: Context, activity: Activity, route: ExerciseRoute? = null, routeDenied: Boolean = false, force: Boolean = false,
    ): Boolean = uploadMutex.withLock {
        val dao = ctx.dao
        // Mindig a friss állapotból indulunk: ha közben (pl. egy párhuzamos szinkron) feltöltötte, nem tesszük fel újra.
        var a = dao.activity(activity.id)?.copy(stravaError = activity.stravaError) ?: return false
        if (a.stravaId != null) return true
        try {
            // Biztonsági háló: ha a Stravában már van időben átfedő edzés (pl. egy korábbi, félbeszakadt feltöltésből),
            // ahhoz kapcsoljuk, és nem töltünk fel újat.
            val startS = a.startMs / 1000
            Strava(ctx).activities(startS - 86_400, startS + a.durationS + 86_400)
                .firstOrNull(a::sameAs)?.let {
                    if (dao.byStravaId(it.id) != null) throw StravaException("Ez az edzés már fent van a Stravában, nem töltöm fel még egyszer.")
                    dao.update(a.copy(stravaId = it.id, stravaError = null, needsRoute = false))
                    return true
                }
            val hcOk = Hc.available(ctx) && runCatching { Hc(ctx).granted() }.getOrDefault(false)
            val points = try {
                trackPoints(ctx, a, route, routeDenied, hcOk)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Az óra által mért edzést adatok nélkül nem töltjük fel; az appban mértnél a pulzus csak ráadás.
                if (a.hcId != null && a.source == "hc") return false else emptyList()
            }
            if (points == null) {
                dao.update(a.copy(needsRoute = true))
                return false
            }
            // Az appban mért edzéshez az óra pulzusa késve érkezik a Health Connectbe: fél óráig várunk rá.
            val endMs = a.startMs + a.durationS * 1000L
            if (!force && a.source == "app" && hcOk && points.none { it.hr != null } && System.currentTimeMillis() - endMs < 30 * 60_000) return false
            a = a.copy(needsRoute = false)
            val logs = dao.setLogs(a.id)
            // Erősítésnél a Stravára csak a testtájak kerülnek, a részletek (gyakorlatok, súlyok) az appban maradnak.
            val estimate = when {
                a.tour != null -> "Virtuális túra mechanikus görgőn: ${a.tour}. A táv és a sebesség becsült."
                a.estimated -> "Mechanikus görgő, a táv becsült."
                else -> null
            }
            // A kilométerek nem kerülnek a leírásba: a Strava a saját táblázatában úgyis mutatja őket.
            val description = if (isCardio(a.sport)) listOfNotNull(estimate, describe(logs.filter { it.exercise != PlayerService.SPLIT }).ifEmpty { null }).joinToString("\n")
            else strengthDescription(logs)
            val strava = Strava(ctx)
            val id = when {
                // Súlyzós / HIIT sorozatokkal: a Strava saját erőedzés-nézetébe (sorozatok, izomtérkép).
                !isCardio(a.sport) && strengthSets(logs).isNotEmpty() -> try {
                    strava.uploadFile(buildStrengthJson(a.startMs, a.durationS, a.calories, logs, points).toString(), "json", a, description)
                        .also { ctx.prefs.edit { remove("strength_err_${a.id}") } }
                } catch (e: StravaException) {
                    if (Strava.duplicateId(e.message.orEmpty()) != null) throw e
                    // Ha a sorozatos formátumot elutasítja, legalább az edzés felkerül; az okot megjegyezzük és kiírjuk.
                    ctx.prefs.edit { putString("strength_err_${a.id}", e.message) }
                    strava.createManual(a, description)
                }
                points.isEmpty() -> strava.createManual(a, description)
                else -> strava.uploadFile(buildTcx(a.sport, a.startMs, a.durationS, a.distanceM, a.calories, points, segments(logs)), "tcx", a, description)
            }
            dao.update(a.copy(stravaId = id, stravaError = null))
            return true
        } catch (e: StravaException) {
            dao.update(a.copy(stravaError = e.message))
            return false
        }
    }

    /** Az appban rögzített útvonal, kiegészítve a Health Connect adataival. null = az útvonalhoz a felhasználó engedélye kell. */
    private suspend fun trackPoints(ctx: Context, a: Activity, given: ExerciseRoute?, routeDenied: Boolean, hcOk: Boolean): List<TrackPoint>? {
        val local = Tracks.read(ctx, a.id)
        if (!hcOk || local.any { it.hr != null }) return local
        val hc = Hc(ctx)
        var route = given
        if (local.isEmpty() && route == null && a.hcId != null && !routeDenied) when (val r = hc.route(a.hcId)) {
            is ExerciseRouteResult.Data -> route = r.exerciseRoute
            is ExerciseRouteResult.ConsentRequired -> return null
            else -> {}
        }
        val gps = local.ifEmpty {
            route?.route.orEmpty().map { TrackPoint(it.time.toEpochMilli(), it.latitude, it.longitude, it.altitude?.inMeters) }
        }
        return mergePoints(gps, hc.heartRates(a.startMs, endMs(a, gps)))
    }
}

class SyncWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        Sync.run(applicationContext)
        return Result.success()
    }
}

/** Csak az Életem táblázat; hálózati hibánál később újra próbálja, más hibát a teljes szinkron ír ki. */
class TableWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result = try {
        Sheet.sync(applicationContext, quick = true)
        Result.success()
    } catch (e: IOException) {
        Result.retry()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure()
    }
}
