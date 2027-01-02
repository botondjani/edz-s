package hu.edzes.sync

import hu.edzes.data.Races
import hu.edzes.model.Race
import hu.edzes.widget.HealthDay
import kotlinx.serialization.json.decodeFromJsonElement
import android.content.Context
import androidx.core.content.edit
import hu.edzes.dao
import hu.edzes.data.Activity
import hu.edzes.data.Feedback
import hu.edzes.maxHr
import hu.edzes.model.Health
import hu.edzes.model.SleepStage
import hu.edzes.model.Vital
import hu.edzes.model.dayOfMs
import hu.edzes.model.sportName
import hu.edzes.model.zoneSeconds
import hu.edzes.prefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.concurrent.TimeUnit

/**
 * Kapcsolat az Életem táblázattal egy Apps Script webappon át: onnan jön a jóváhagyott edzésterv és a javaslatok,
 * oda megy vissza, amit a telefonon változtattál, és hogy mi lett az edzésből. A cím és a kulcs nincs a nyilvános kódban: a saját APK
 * assets/tabla.json fájljából vagy a Beállításokból jön.
 */
object Sheet {
    @Serializable data class Config(val url: String, val kulcs: String, val nev: String = "")

    const val DAYS = 14L
    private val json = Json { ignoreUnknownKeys = true }

    fun config(ctx: Context): Config? {
        // Ami egyszer az APK-val megérkezett, az megmarad: a későbbi, nyilvánosan épülő APK-kba már nem kell beletenni.
        runCatching { json.decodeFromString<Config>(ctx.assets.open("tabla.json").use { it.reader().readText() }) }.getOrNull()?.let {
            ctx.prefs.edit { putString("sheet_url", it.url); putString("sheet_key", it.kulcs); putString("sheet_name", it.nev) }
            return it
        }
        val url = ctx.prefs.getString("sheet_url", "")!!
        return if (url.isEmpty()) null else Config(url, ctx.prefs.getString("sheet_key", "")!!, ctx.prefs.getString("sheet_name", "")!!)
    }

    private val mutex = Mutex()

    /** quick: csak a terv és az eredmények, alvás nélkül; ez fut le a terv minden változása után. */
    suspend fun sync(ctx: Context, quick: Boolean = false): String? = mutex.withLock {
        val config = config(ctx) ?: return null
        val dao = ctx.dao
        val today = LocalDate.now()
        val fromDay = today.minusDays(DAYS).toEpochDay()
        val since = System.currentTimeMillis() - DAYS * 86_400_000L
        val feedback = dao.allFeedback().associateBy { it.activityId }
        val planned = dao.allPlanned()
        val state = PlanSync.load(ctx)
        val results = dao.activitiesSince(since).filter { !it.hidden }
            .map { a -> result(a, feedback[a.id], planned.firstOrNull { it.activityId == a.id }?.extId, ctx.maxHr) }
        val health = if (quick) null else sleep(ctx)
        // Mindig az utolsó két hetet küldjük; a script azonosító alapján frissít, így ismételt küldésből sem lesz dupla sor.
        val body = buildJsonObject {
            put("kulcs", config.kulcs)
            put("app", "edzes")
            put("tol", today.minusDays(DAYS).toString())
            put("eredmenyek", JsonArray(results))
            put("valtozas", JsonArray(PlanSync.changes(planned, state, fromDay)))
            put("dontes", JsonArray(state.decided.map { (id, yes) -> buildJsonObject { put("azonosito", id); put("igen", yes) } }))
            if (health != null) put("alvas", JsonArray(nights(health, today.minusDays(DAYS))))
        }
        PlanSync.change(ctx) { it.copy(sent = PlanSync.sending(planned, state, fromDay).sent) }
        val answer = post(config.url, body.toString())
        val rows = rows(answer, "terv")
        val offers = rows(answer, "javaslat")
        val root = json.parseToJsonElement(answer).jsonObject
        val confirmed = "valtozas" in root   // a régi script csak a tervet adja
        val race = runCatching { parseRace(answer) }
        race.onSuccess { new -> if (new != null) { if (Races.load(ctx)?.takeIf { it.sheet }?.race != new) Races.save(ctx, new, sheet = true) } else Races.load(ctx)?.takeIf { it.sheet }?.let { Races.save(ctx, it.race) } }
        // A válaszra várva a telefonon is változhatott a terv: a mostani állapothoz mérünk, nem a kéréskorihoz.
        val current = dao.allPlanned()
        val merge = PlanSync.merge(current, planned, rows, state, fromDay, confirmed)
        if (merge.insert.isNotEmpty()) dao.insertPlanned(merge.insert)
        merge.update.forEach { dao.update(it) }
        merge.delete.forEach { dao.deletePlanned(it.id) }
        PlanSync.change(ctx) { s ->
            // Amiről a válaszra várva döntöttél, az megmarad a következő küldésig.
            val decided = if (confirmed) s.decided - state.decided.keys else s.decided
            merge.state.copy(
                known = merge.state.known + (s.known - state.known.keys), mine = merge.state.mine + (s.mine - state.mine),
                sent = if (confirmed) emptyMap() else s.sent, decided = decided,
                offers = offers.filter { it.azonosito !in decided && runCatching { it.planned() }.isSuccess },
                busy = root["foglalt"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull } ?: s.busy,
            )
        }
        // Ha az edzés már megvolt, mielőtt a terv megérkezett volna, most párosítjuk.
        if (merge.insert.isNotEmpty() || merge.update.isNotEmpty()) dao.activitiesSince(since).filter { a -> !a.hidden && current.none { it.activityId == a.id } }.forEach { matchPlan(dao, it) }
        val errors = (rows + offers).mapNotNull { r -> runCatching { r.planned() }.exceptionOrNull()?.message } + listOfNotNull("verseny".takeIf { race.isFailure })
        "Életem: ${rows.size} tervezett edzés" + (if (errors.isEmpty()) "" else ". FIGYELEM, hibás sor: ${errors.joinToString("; ")}") +
            (root["figyelem"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }?.let { ". FIGYELEM, $it" } ?: "")
    }

    /** Alvás a Health Connectből; ha nem olvasható, a többi attól még elmegy. */
    private suspend fun sleep(ctx: Context): Health? = try {
        var health: Health? = null
        if (Hc.available(ctx)) withContext(Dispatchers.Main) { Hc(ctx).health { health = it.health } }
        health?.let { HealthDay.save(ctx, it) }
        health
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    /** Naponként egy sor, a nap (az ébredés napja) az azonosító. */
    fun nights(h: Health, from: LocalDate): List<JsonObject> = h.nights.filter { it.day >= from }.map { n ->
        buildJsonObject {
            fun clock(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalTime().truncatedTo(ChronoUnit.MINUTES).toString()
            fun vital(key: String, v: Vital) { h.vitals[v]?.firstOrNull { it.day == n.day }?.let { put(key, Math.round(it.value)) } }
            put("datum", n.day.toString())
            put("elalvas", clock(n.startMs))
            put("ebredes", clock(n.endMs))
            put("ora", Math.round(n.asleepS / 36.0) / 100.0)
            n.score?.let { put("pont", it); put("mely", n.seconds(SleepStage.DEEP) / 60); put("rem", n.seconds(SleepStage.REM) / 60) }
            vital("nyugalmi", Vital.RESTING_HR)
            vital("hrv", Vital.HRV)
        }
    }

    fun result(a: Activity, f: Feedback?, extId: String?, maxHr: Int): JsonObject = buildJsonObject {
        put("azonosito", a.startMs.toString())
        put("terv", extId.orEmpty())
        put("datum", dayOfMs(a.startMs).toString())
        put("sport", sportName(a.sport))
        put("cim", a.title)
        put("perc", Math.round(a.durationS / 6.0) / 10.0)
        a.distanceM?.takeIf { it > 0 }?.let { put("km", Math.round(it / 10) / 100.0) }
        a.avgHr?.let { put("pulzus", it) }
        zoneSeconds(a.hrHist, maxHr)?.let { z -> put("zonak", (1..5).joinToString(" ") { "Z$it:${z[it] / 60}" }) }
        f?.let { put("nehezseg", it.difficulty); it.note?.let { n -> put("megjegyzes", n) } }
    }

    /** A verseny, ha a script küldi; a mezői ugyanazok, mint a Race-éi. Hibás adatnál kivételt dob. */
    fun parseRace(answer: String): Race? = Json.parseToJsonElement(answer).jsonObject["verseny"]?.takeIf { it is JsonObject }
        ?.let { json.decodeFromJsonElement<Race>(it) }?.also { r -> r.day; r.test?.let(LocalDate::parse); require(r.legsKm.size == 3) }

    /** A válasz egy listája; ha a script hibát jelzett, kivétel. */
    fun rows(answer: String, key: String): List<PlanRow> {
        val root = json.parseToJsonElement(answer).jsonObject
        root["hiba"]?.jsonPrimitive?.contentOrNull?.let { throw IllegalStateException(it) }
        return root[key]?.let { json.decodeFromJsonElement<List<PlanRow>>(it) }.orEmpty()
    }

    private suspend fun post(url: String, body: String): String = withContext(Dispatchers.IO) {
        // Az Apps Script a választ átirányítással adja vissza; az OkHttp GET-tel követi.
        // A script a másik futására is várhat, és a naptárakat is végigolvassa: ez akár fél perc.
        OkHttpClient.Builder().readTimeout(90, TimeUnit.SECONDS).build().newCall(Request.Builder().url(url).post(body.toRequestBody("application/json".toMediaType())).build()).execute().use { r ->
            val text = r.body.string()
            check(r.isSuccessful && text.startsWith("{")) { "a táblázat scriptje nem válaszol jól (${r.code})" }
            text
        }
    }
}
