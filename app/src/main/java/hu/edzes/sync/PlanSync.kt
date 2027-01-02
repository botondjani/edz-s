package hu.edzes.sync

import android.content.Context
import androidx.core.content.edit
import hu.edzes.dao
import hu.edzes.data.DONE
import hu.edzes.data.PLANNED
import hu.edzes.data.Planned
import hu.edzes.data.SKIPPED
import hu.edzes.model.Workout
import hu.edzes.model.WorkoutParser
import hu.edzes.model.sportName
import hu.edzes.model.toPlanJson
import hu.edzes.prefs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put
import java.time.LocalDate

/** Az Edzésterv lap egy sora, ahogy a script küldi. allapot üres: a régi appból átvett sor, aminél nem tudjuk, pontosan mi állt a táblázatban. */
@Serializable
data class PlanRow(
    val azonosito: String = "", val datum: String = "", val sport: String = "", val cim: String = "", val cel: String = "",
    val szakaszok: String = "", val megjegyzes: String = "", val allapot: String = "",
) {
    /** Az a terv, amelyiknek ez a másik változata: amit az appban átírtál, annak a táblázatbeli változata így érkezik javaslatként. */
    val replaces: String? get() = azonosito.substringBeforeLast('~', "").ifEmpty { null }

    /** Hibás sornál a hiba szövegével dob kivételt. */
    fun planned(): Planned {
        val date = requireNotNull(runCatching { LocalDate.parse(datum.trim()) }.getOrNull()) { "$cim: rossz dátum" }
        val parsed = WorkoutParser.parse(buildJsonObject {
            put("title", cim); put("sport", sport.trim().let { if (it.equals(sportName("indoor"), ignoreCase = true)) "indoor" else it })   // a régi script ezt a nevet nem fordította
            if (cel.isNotBlank()) put("target", cel)
            if (megjegyzes.isNotBlank()) put("notes", megjegyzes)
            if (szakaszok.isNotBlank()) put("blocks", runCatching { Json.parseToJsonElement(szakaszok) }.getOrDefault(JsonPrimitive("hibás")))
        })
        val w = requireNotNull(parsed.workout) { "$cim: ${parsed.errors.first()}" }
        return Planned(programId = null, date = date.toEpochDay(), title = w.title, sport = w.sport, workoutJson = Json.encodeToString(w), extId = azonosito.trim())
    }

    fun sameContent(o: PlanRow) = copy(allapot = "", azonosito = "") == o.copy(allapot = "", azonosito = "")
}

const val APPROVED = "Jóváhagyva"

/**
 * A terv két irányban: mit küldjünk a táblázatnak, és mit vegyünk át belőle. Az Android nélküli része itt van, hogy tesztelhető legyen.
 * known: a táblázat sorai, ahogy legutóbb egyeztek. mine: amit a telefonon átírtál vagy jóváhagytál; azt más nem írhatja felül, csak javasolhat
 * helyette. sent: amit elküldtünk, de még nem jött rá válasz; lehet, hogy már a táblázatban van, ezért a visszavonását is el kell küldeni.
 */
object PlanSync {
    @Serializable
    data class State(
        val known: Map<String, PlanRow> = emptyMap(), val mine: Set<String> = emptySet(),
        val sent: Map<String, List<PlanRow>> = emptyMap(),
        val offers: List<PlanRow> = emptyList(), val decided: Map<String, Boolean> = emptyMap(), val busy: List<String> = emptyList(),
    )
    class Merge(val insert: List<Planned>, val update: List<Planned>, val delete: List<Planned>, val state: State)

    private val STATUS = mapOf(PLANNED to APPROVED, DONE to "Kész", SKIPPED to "Kihagyva")

    /** A telefonon lévő edzés táblázatsorként. Amin nem változtattál, az betűre az marad, ami a táblázatban áll. */
    fun row(p: Planned, known: PlanRow?): PlanRow {
        val status = STATUS[p.status] ?: APPROVED
        val date = LocalDate.ofEpochDay(p.date).toString()
        if (known != null && runCatching { known.planned().workoutJson }.getOrNull() == p.workoutJson) return known.copy(datum = date, allapot = status)
        val w = Json.decodeFromString<Workout>(p.workoutJson)
        return PlanRow(p.extId.orEmpty(), date, w.sport, w.title, w.target.orEmpty(), if (w.blocks.isEmpty()) "" else w.blocks.toPlanJson().toString(), w.notes.orEmpty(), status)
    }

    private fun edited(p: Planned, known: PlanRow?): Boolean {
        if (known == null) return p.status != DONE || p.activityId == null
        val r = row(p, known)
        // A megcsinált edzést az eredménye zárja le a táblázatban, mert abból az is látszik, ha mást csináltál helyette.
        return !r.sameContent(known) || p.activityId == null && r.allapot != known.allapot.ifEmpty { APPROVED }
    }

    /** Ami a telefonon más, mint amit a táblázatról tudunk. */
    fun edits(local: List<Planned>, state: State, fromDay: Long) = local.filter { it.extId != null && it.date >= fromDay && (it.extId in state.sent || edited(it, state.known[it.extId])) }

    fun waiting(local: List<Planned>, state: State, fromDay: Long) = state.decided.isNotEmpty() || edits(local, state, fromDay).isNotEmpty()

    /** A küldendő sorok: a módosítások, és minden, ami egyszer a tiéd lett, hogy a táblázatban is a tiéd maradjon. volt: amit utoljára a táblázatban láttunk. */
    fun changes(local: List<Planned>, state: State, fromDay: Long): List<JsonObject> {
        val edits = edits(local, state, fromDay).toSet()
        return local.filter { it in edits || it.extId in state.mine && it.status == PLANNED && it.date >= fromDay }.map { p ->
            val known = state.known[p.extId]
            val row = row(p, known)
            buildJsonObject {
                put("azonosito", p.extId)
                known?.takeIf { it.allapot.isNotEmpty() }?.let { put("volt", Json.encodeToJsonElement(it)) }
                state.sent[p.extId]?.let { put("kuldve", Json.encodeToJsonElement(it)) }
                put("uj", Json.encodeToJsonElement(if (p.activityId != null) row.copy(allapot = "") else row))
            }
        }
    }

    /** Küldés előtt: ami most megy el, az a visszaigazolásig számon van tartva. */
    fun sending(local: List<Planned>, state: State, fromDay: Long): State = state.copy(sent = state.sent + edits(local, state, fromDay).associate { p ->
        p.extId!! to (state.sent[p.extId].orEmpty() + row(p, state.known[p.extId])).distinct()
    })

    /**
     * A válasz átvétele. before: a telefon terve a kérés elküldésekor; amihez azóta hozzányúltál, azt most békén hagyjuk, és a következő küldéssel megy.
     * confirmed: a script érti és beírta a módosításokat. Régi scriptnél a telefonon átírt edzés egyszerűen úgy marad.
     */
    fun merge(now: List<Planned>, before: List<Planned>, rows: List<PlanRow>, state: State, fromDay: Long, confirmed: Boolean): Merge {
        val sent = edits(before, state, fromDay)
        val sentIds = sent.mapNotNull { it.extId }.toSet()
        val good = rows.mapNotNull { r -> runCatching { r to r.planned() }.getOrNull() }
        val byId = now.filter { it.extId != null }.associateBy { it.extId }
        val same = before.toSet()
        val insert = good.filter { (r, _) -> r.azonosito !in byId && state.known[r.azonosito]?.sameContent(r) != true }.map { it.second }
        val update = good.mapNotNull { (r, p) ->
            val l = byId[r.azonosito]?.takeIf { it.status == PLANNED && it in same } ?: return@mapNotNull null
            if (r.azonosito in sentIds + state.mine && !confirmed || row(l, r).sameContent(r)) null else p.copy(id = l.id)
        }
        val ids = rows.map { it.azonosito }.toSet()
        // Hibás sornál nem törlünk: lehet, hogy épp egy meglévő edzés sora romlott el.
        val delete = if (good.size < rows.size) emptyList() else
            byId.values.filter { it.status == PLANNED && it in same && it.date >= fromDay && it.extId !in ids && it.extId in state.known }
        val known = state.known.toMutableMap()
        good.forEach { (r, _) -> if (confirmed || r.azonosito !in sentIds) known[r.azonosito] = r.copy(allapot = APPROVED) }
        if (confirmed) before.filter { it.status != PLANNED && it.extId != null && it.date >= fromDay }.forEach { known[it.extId!!] = row(it, known[it.extId]) }
        val gone = delete.mapNotNull { it.extId }.toSet()
        val from = LocalDate.ofEpochDay(fromDay).toString()
        val kept = known.filter { (id, r) -> id !in gone && (r.datum >= from || id in byId && byId[id]!!.date >= fromDay) }
        return Merge(insert, update, delete, state.copy(known = kept, sent = if (confirmed) emptyMap() else state.sent, mine = (state.mine + sentIds).filter { it in kept }.toSet()))
    }

    // A telefonon tárolt állapot

    val changed = MutableStateFlow(0)
    private val json = Json { ignoreUnknownKeys = true }

    fun load(ctx: Context): State = ctx.prefs.getString("plan_sync", null)?.let { runCatching { json.decodeFromString<State>(it) }.getOrNull() }
        ?: State(known = ctx.prefs.getStringSet("sheet_seen", emptySet())!!.mapNotNull(::fromOld).associateBy { it.azonosito })

    /** Az 1.0.59-ig tárolt alak: azonosító|nap|edzés. */
    fun fromOld(key: String): PlanRow? = runCatching {
        val (id, day, workout) = key.split('|', limit = 3)
        row(Planned(programId = null, date = day.toLong(), title = "", sport = "", workoutJson = workout, extId = id), null).copy(allapot = "")
    }.getOrNull()

    @Synchronized
    fun change(ctx: Context, f: (State) -> State) {
        ctx.prefs.edit { putString("plan_sync", json.encodeToString(f(load(ctx)))) }
        changed.value++
    }

    /** Napok, amikor a naptárad szerint nincs időd edzeni. */
    fun busy(ctx: Context): Set<LocalDate> = load(ctx).busy.mapNotNull { runCatching { LocalDate.parse(it) }.getOrNull() }.toSet()

    /** Döntés egy javaslatról. Elfogadva rögtön bekerül a tervbe, kapcsolat nélkül is; a táblázat a következő szinkronnál tudja meg. */
    suspend fun decide(ctx: Context, offer: PlanRow, yes: Boolean) {
        val target = offer.replaces
        val p = offer.planned()
        if (yes && target == null) ctx.dao.insertPlanned(listOf(p))
        else if (yes) ctx.dao.allPlanned().firstOrNull { it.extId == target && it.status == PLANNED }?.let { ctx.dao.update(p.copy(id = it.id, extId = target)) }
        change(ctx) { s ->
            s.copy(
                offers = s.offers.filter { it.azonosito != offer.azonosito }, decided = s.decided + (offer.azonosito to yes),
                // A jóváhagyott edzés úgy a tiéd, ahogy láttad: ha közben átírták, az új változat megint csak javaslat.
                mine = if (yes && target == null) s.mine + offer.azonosito else s.mine,
                known = if (yes && target == null) s.known + (offer.azonosito to offer.copy(allapot = APPROVED)) else s.known,
            )
        }
        Sync.tableSoon(ctx)
    }
}
