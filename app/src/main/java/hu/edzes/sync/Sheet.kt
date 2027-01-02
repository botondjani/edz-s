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
import hu.edzes.data.PLANNED
import hu.edzes.data.Planned
import hu.edzes.maxHr
import hu.edzes.model.Health
import hu.edzes.model.SleepStage
import hu.edzes.model.Vital
import hu.edzes.model.WorkoutParser
import hu.edzes.model.dayOfMs
import hu.edzes.model.sportName
import hu.edzes.model.zoneSeconds
import hu.edzes.prefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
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

/**
 * Kapcsolat az Életem táblázattal egy Apps Script webappon át: onnan jön a jóváhagyott edzésterv,
 * oda megy vissza, mi lett belőle. A cím és a kulcs nincs a nyilvános kódban: a saját APK
 * assets/tabla.json fájljából vagy a Beállításokból jön.
 */
object Sheet {
    @Serializable data class Config(val url: String, val kulcs: String, val nev: String = "")

    private const val DAYS = 14L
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

    suspend fun sync(ctx: Context): String? {
        val config = config(ctx) ?: return null
        val dao = ctx.dao
        val today = LocalDate.now()
        val since = System.currentTimeMillis() - DAYS * 86_400_000L
        val feedback = dao.allFeedback().associateBy { it.activityId }
        val planned = dao.allPlanned()
        val results = dao.activitiesSince(since).filter { !it.hidden }
            .map { a -> result(a, feedback[a.id], planned.firstOrNull { it.activityId == a.id }?.extId, ctx.maxHr) }
        val health = sleep(ctx)
        // Mindig az utolsó két hetet küldjük; a script azonosító alapján frissít, így ismételt küldésből sem lesz dupla sor.
        val body = buildJsonObject {
            put("kulcs", config.kulcs)
            put("app", "edzes")
            put("tol", today.minusDays(DAYS).toString())
            put("eredmenyek", JsonArray(results))
            if (health != null) put("alvas", JsonArray(nights(health, today.minusDays(DAYS))))
        }
        val answer = post(config.url, body.toString())
        val (rows, planErrors) = parsePlan(answer)
        val race = runCatching { parseRace(answer) }
        race.onSuccess { new -> if (new != null) Races.save(ctx, new, sheet = true) else Races.load(ctx)?.takeIf { it.sheet }?.let { Races.save(ctx, it.race) } }
        val errors = planErrors + listOfNotNull("verseny".takeIf { race.isFailure })
        // A válaszra várva a telefonon is változhatott a terv: a mostani állapothoz mérünk, nem a kéréskorihoz.
        val current = dao.allPlanned()
        val (upserts, deletes) = planChanges(current, rows, today.minusDays(DAYS).toEpochDay(), ctx.prefs.getStringSet("sheet_seen", emptySet())!!)
        upserts.filter { it.id == 0L }.takeIf { it.isNotEmpty() }?.let { dao.insertPlanned(it) }
        upserts.filter { it.id != 0L }.forEach { dao.update(it) }
        // Hibás sornál nem törlünk: lehet, hogy épp egy meglévő edzés sora romlott el.
        if (planErrors.isEmpty()) deletes.forEach { dao.deletePlanned(it.id) }
        ctx.prefs.edit { putStringSet("sheet_seen", rows.map(::key).toSet()) }
        // Ha az edzés már megvolt, mielőtt a terv megérkezett volna, most párosítjuk.
        if (upserts.isNotEmpty()) dao.activitiesSince(since).filter { a -> !a.hidden && current.none { it.activityId == a.id } }.forEach { matchPlan(dao, it) }
        return "Életem: ${rows.size} tervezett edzés" + if (errors.isEmpty()) "" else ". FIGYELEM, hibás sor: ${errors.joinToString("; ")}"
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

    /** A táblázat jóváhagyott sorai, és a hibás sorok oka. A hibás sort kihagyjuk, hogy a többi attól még megérkezzen. */
    fun parsePlan(answer: String): Pair<List<Planned>, List<String>> {
        val root = Json.parseToJsonElement(answer).jsonObject
        root["hiba"]?.jsonPrimitive?.contentOrNull?.let { throw IllegalStateException(it) }
        val errors = mutableListOf<String>()
        val rows = root["terv"]!!.jsonArray.mapNotNull { e ->
            val o = e.jsonObject
            fun s(key: String) = o[key]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val date = runCatching { LocalDate.parse(s("datum")) }.getOrNull() 
            if (date == null) { errors += "${s("cim")}: rossz dátum"; return@mapNotNull null }
            val workout = buildJsonObject {
                put("title", s("cim")); put("sport", s("sport").let { if (it.equals(sportName("indoor"), ignoreCase = true)) "indoor" else it })   // a script ezt a nevet még nem fordítja
                if (s("cel").isNotEmpty()) put("target", s("cel"))
                if (s("megjegyzes").isNotEmpty()) put("notes", s("megjegyzes"))
                s("szakaszok").takeIf { it.isNotEmpty() }?.let { b -> put("blocks", runCatching { Json.parseToJsonElement(b) }.getOrDefault(JsonPrimitive("hibás"))) }
            }
            val parsed = WorkoutParser.parse(workout)
            val w = parsed.workout
            if (w == null) { errors += "${s("cim")}: ${parsed.errors.first()}"; return@mapNotNull null }
            Planned(programId = null, date = date.toEpochDay(), title = w.title, sport = w.sport, workoutJson = Json.encodeToString(w), extId = s("azonosito"))
        }
        return rows to errors
    }

    private fun key(p: Planned) = "${p.extId}|${p.date}|${p.workoutJson}"

    /**
     * (beszúrandó vagy frissítendő, törlendő): csak a táblázatból jött, még el nem végzett edzésekhez nyúlunk.
     * seen: a legutóbb látott sorok. Ami azóta nem változott a táblázatban, azt békén hagyjuk, így a telefonon áthelyezett vagy törölt edzés úgy marad.
     */
    fun planChanges(local: List<Planned>, rows: List<Planned>, fromDay: Long, seen: Set<String> = emptySet()): Pair<List<Planned>, List<Planned>> {
        val byExt = local.filter { it.extId != null }.associateBy { it.extId }
        val upserts = rows.filter { key(it) !in seen }.mapNotNull { r ->
            val l = byExt[r.extId] ?: return@mapNotNull r
            r.copy(id = l.id).takeIf { l.status == PLANNED && it != l }
        }
        val ids = rows.map { it.extId }.toSet()
        return upserts to byExt.values.filter { it.status == PLANNED && it.date >= fromDay && it.extId !in ids }
    }

    private suspend fun post(url: String, body: String): String = withContext(Dispatchers.IO) {
        // Az Apps Script a választ átirányítással adja vissza; az OkHttp GET-tel követi.
        OkHttpClient().newCall(Request.Builder().url(url).post(body.toRequestBody("application/json".toMediaType())).build()).execute().use { r ->
            val text = r.body.string()
            check(r.isSuccessful && text.startsWith("{")) { "a táblázat scriptje nem válaszol jól (${r.code})" }
            text
        }
    }
}
