package hu.edzes.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Normalizált blokk. type: sets | timed | interval | segment | repeat */
@Serializable
data class Block(
    val type: String,
    val name: String = "",
    val sets: Int = 1,            // sorozat / kör / ismétlésszám (repeat)
    val reps: String? = null,
    val weightKg: Double? = null,
    val restS: Int = 0,
    val durationS: Int? = null,
    val distanceM: Int? = null,
    val target: String? = null,
    val blocks: List<Block> = emptyList(),
    val strava: String? = null,   // Strava gyakorlatazonosító (pl. BARBELL_BENCH_PRESS), ha a terv megadja
)

@Serializable
data class Workout(
    val title: String,
    val sport: String,
    val notes: String? = null,
    val target: String? = null,
    val blocks: List<Block> = emptyList(),
    val strava: String? = null,   // Strava gyakorlatazonosító (pl. BARBELL_BENCH_PRESS), ha a terv megadja
    val tour: String? = null,     // virtuális túra azonosítója (görgőn), lásd Tours
)

/** Egy edzés beolvasása és ellenőrzése a táblázat egy sorából. */
object WorkoutParser {
    val SPORTS = listOf("run", "bike", "indoor", "swim", "strength", "hiit", "walk", "football", "other")

    class Result(val workout: Workout?, val errors: List<String>)

    fun parse(o: JsonObject): Result = Validator().let { v -> Result(v.workout(o, "edzés").takeIf { v.errors.isEmpty() }, v.errors) }

    private class Validator {
        val errors = mutableListOf<String>()

        private fun prim(o: JsonObject, path: String, key: String, required: Boolean): JsonPrimitive? {
            val p = o[key]
            if (p is JsonPrimitive && p !is JsonNull) return p
            if (p != null && p !is JsonNull) errors += "$path.$key: egyszerű érték kell"
            else if (required) errors += "$path: hiányzik a \"$key\" mező"
            return null
        }

        fun str(o: JsonObject, path: String, key: String, required: Boolean = true): String? =
            prim(o, path, key, required)?.content?.trim()?.also {
                if (it.isEmpty()) errors += "$path.$key: nem lehet üres"
            }

        fun num(o: JsonObject, path: String, key: String, required: Boolean = true, min: Double = 0.0): Double? {
            val p = prim(o, path, key, required) ?: return null
            val d = p.content.toDoubleOrNull()?.takeIf { !p.isString && it >= min }
            if (d == null) errors += "$path.$key: szám kell (legalább ${min.toInt()}), de \"${p.content}\" van"
            return d
        }

        fun int(o: JsonObject, path: String, key: String, required: Boolean = true, min: Int = 0): Int? {
            val d = num(o, path, key, required, min.toDouble()) ?: return null
            if (d % 1.0 != 0.0) { errors += "$path.$key: egész szám kell"; return null }
            return d.toInt()
        }

        fun workout(o: JsonObject, path: String): Workout? {
            val title = str(o, path, "title")
            val sport = str(o, path, "sport")?.lowercase()
            if (sport != null && sport !in SPORTS) errors += "$path.sport: ${SPORTS.joinToString("/")} egyike kell, de \"$sport\" van"
            val blocks = blocks(o, path)
            return if (title != null && sport != null && blocks != null)
                Workout(title, sport, str(o, path, "notes", required = false), target(o, path), blocks) else null
        }

        /** A target lehet szöveg vagy objektum (duration_min, distance_km, hr_zone, pace, note). */
        private fun target(o: JsonObject, path: String): String? = when (val t = o["target"]) {
            is JsonObject -> listOfNotNull(
                num(t, "$path.target", "duration_min", required = false)?.let { "${fmt(it)} perc" },
                num(t, "$path.target", "distance_km", required = false)?.let { "${fmt(it)} km" },
                str(t, "$path.target", "hr_zone", required = false)?.let { "Z${it.removePrefix("Z").removePrefix("z")}" },
                str(t, "$path.target", "pace", required = false),
                str(t, "$path.target", "note", required = false),
            ).joinToString(" · ").ifEmpty { null }
            null, is JsonNull -> null
            else -> str(o, path, "target", required = false)
        }

        private fun blocks(o: JsonObject, path: String): List<Block>? {
            val arr = when (val b = o["blocks"]) {
                null, is JsonNull -> return emptyList()
                is JsonArray -> b
                else -> { errors += "$path.blocks: lista kell"; return null }
            }
            val out = arr.mapIndexed { i, b -> block(b as? JsonObject, "$path.blocks[$i]") }
            return if (out.any { it == null }) null else out.filterNotNull()
        }

        private fun stravaId(o: JsonObject, path: String): String? = str(o, path, "strava_exercise", required = false)?.uppercase()?.also {
            if (it !in StravaExercises.ALL) errors += "$path.strava_exercise: ismeretlen Strava gyakorlat: \"$it\""
        }

        private fun block(o: JsonObject?, path: String): Block? {
            if (o == null) { errors += "$path: objektum kell"; return null }
            val before = errors.size
            val block = when (val type = str(o, path, "type")) {
                "sets" -> Block(
                    "sets", str(o, path, "exercise").orEmpty(), int(o, path, "sets", min = 1) ?: 1,
                    reps = str(o, path, "reps"), weightKg = num(o, path, "weight_kg", required = false),
                    restS = int(o, path, "rest_s", required = false) ?: 0, strava = stravaId(o, path),
                )
                "timed" -> Block(
                    "timed", str(o, path, "exercise").orEmpty(), int(o, path, "sets", required = false, min = 1) ?: 1,
                    durationS = int(o, path, "duration_s", min = 1), restS = int(o, path, "rest_s", required = false) ?: 0,
                    strava = stravaId(o, path),
                )
                "interval" -> {
                    val dur = int(o, path, "work_s", required = false, min = 1)
                    val dist = int(o, path, "work_m", required = false, min = 1)
                    if ((dur == null) == (dist == null)) errors += "$path: a \"work_s\" és a \"work_m\" közül pontosan egy kell"
                    Block(
                        "interval", str(o, path, "name", required = false) ?: "Intervall", int(o, path, "rounds", min = 1) ?: 1,
                        durationS = dur, distanceM = dist, restS = int(o, path, "rest_s") ?: 0,
                        target = str(o, path, "target", required = false),
                    )
                }
                "segment" -> {
                    val dur = int(o, path, "duration_s", required = false, min = 1)
                    val dist = int(o, path, "distance_m", required = false, min = 1)
                    if ((dur == null) == (dist == null)) errors += "$path: a \"duration_s\" és a \"distance_m\" közül pontosan egy kell"
                    Block("segment", str(o, path, "name").orEmpty(), durationS = dur, distanceM = dist, target = str(o, path, "target", required = false))
                }
                "repeat" -> {
                    val inner = blocks(o, path)
                    if (inner != null && inner.isEmpty()) errors += "$path: hiányzik vagy üres a \"blocks\" lista"
                    Block(
                        "repeat", sets = int(o, path, "times", min = 1) ?: 1, blocks = inner.orEmpty(),
                        restS = int(o, path, "rest_s", required = false) ?: 0,
                    )
                }
                null -> null
                else -> { errors += "$path.type: sets/timed/interval/segment/repeat egyike kell, de \"$type\" van"; null }
            }
            return block.takeIf { errors.size == before }
        }
    }
}

private fun fmt(d: Double) = if (d % 1.0 == 0.0) d.toInt().toString() else d.toString().replace('.', ',')

fun fmtKg(kg: Double) = fmt(kg) + " kg"

/** Időtartam bemondható/olvasható formában: "45 mp", "5 perc", "1 perc 30 mp". */
fun fmtSecs(s: Int) = when {
    s < 60 -> "$s mp"
    s % 60 == 0 -> "${s / 60} perc"
    else -> "${s / 60} perc ${s % 60} mp"
}

fun fmtMeters(m: Int) = if (m >= 1000) fmt(m / 1000.0) + " km" else "$m m"

/** Egy sor blokkonként, az edzés előnézetéhez. */
fun Workout.summary(): List<String> = listOfNotNull(target) + blocks.map { it.summary() }

private fun Block.summary(): String = when (type) {
    "sets" -> "$name — $sets × $reps" + (weightKg?.let { " @ ${fmtKg(it)}" } ?: "") + restText()
    "timed" -> "$name — $sets × ${fmtSecs(durationS ?: 0)}" + restText()
    "interval" -> "$name — $sets × ${length()} / pihenő ${fmtSecs(restS)}" + targetText()
    "segment" -> "$name — ${length()}" + targetText()
    else -> "$sets kör: [" + blocks.joinToString(" + ") { it.summary() } + "]" + if (restS > 0) ", körök közt ${fmtSecs(restS)}" else ""
}

private fun Block.length() = durationS?.let(::fmtSecs) ?: fmtMeters(distanceM ?: 0)
private fun Block.targetText() = target?.let { " · $it" } ?: ""
private fun Block.restText() = if (restS > 0) ", pihenő ${fmtSecs(restS)}" else ""

/** A lejátszó egy lépése (a félbemaradt edzés mentéséhez szerializálható). Ha nincs időtartam és táv, a felhasználó lépteti (súlyzós sorozat). */
@Serializable
data class Step(
    val title: String,
    val info: String = "",
    val rest: Boolean = false,
    val durationS: Int? = null,
    val distanceM: Int? = null,
    val exercise: String? = null,   // naplózandó gyakorlat
    val reps: String? = null,
    val weightKg: Double? = null,
    val strava: String? = null,
) {
    val manual get() = durationS == null && distanceM == null
}

fun Workout.steps(): List<Step> = flatten(blocks, "").let { if (it.lastOrNull()?.rest == true) it.dropLast(1) else it }.ifEmpty { listOfNotNull(goalStep()) }

private const val NUMBER = "(\\d+(?:[.,]\\d+)?)"
private val GOAL = Regex("(?:$NUMBER\\s*óra)?\\s*(?:$NUMBER\\s*perc)?(?:$NUMBER\\s*km)?(\\s+Z[1-5])?")
private val AMOUNT = Regex("\\d\\s*(?:óra|perc|km\\b|m\\b)")

/**
 * A csak céllal megadott edzés ("40 perc · Z2", "8 km · 6:45–7:00/km") egyetlen szakasz, hogy legyen visszaszámlálás és jelzés a végén.
 * Csak akkor, ha egy teljes rész maga az idő vagy a táv, és másik mennyiség nincs benne ("10 perc + 5 km", "4×8 perc" marad szabad edzés).
 * Úszásnál nincs, mert ott a telefon nem méri a távot.
 */
private fun Workout.goalStep(): Step? {
    if (target == null || !isCardio(sport) || sport == "swim") return null
    val parts = target.trim().split(Regex("\\s*·\\s*|,\\s+"))
    val (amounts, rest) = parts.partition { it.isNotEmpty() && GOAL.matches(it) }
    if (amounts.size != 1 || rest.any { AMOUNT.containsMatchIn(it) }) return null
    val (hours, minutes, km, zone) = GOAL.matchEntire(amounts[0])!!.destructured
    fun num(s: String) = s.replace(',', '.').toDoubleOrNull() ?: 0.0
    val seconds = (num(hours) * 3600 + num(minutes) * 60).toInt()
    val meters = (num(km) * 1000).toInt()
    if ((seconds > 0) == (meters > 0)) return null
    return Step(title, (listOf(zone.trim()) + rest).filter { it.isNotEmpty() }.joinToString(" · "), durationS = seconds.takeIf { it > 0 }, distanceM = meters.takeIf { it > 0 })
}

/** "1/3. kör · " + "2/4. sorozat" + "8 ism." – a hiányzó részek nélkül, egy sorozatnál a sorozatszámot elhagyva. */
private fun info(prefix: String, i: Int, of: Int, extra: String?) =
    listOfNotNull(prefix.removeSuffix(" · ").ifEmpty { null }, "$i/$of. sorozat".takeIf { of > 1 }, extra).joinToString(" · ")

fun flatten(blocks: List<Block>, prefix: String = ""): List<Step> = blocks.flatMap { b ->
    val rest = if (b.restS > 0) Step("Pihenő", rest = true, durationS = b.restS) else null
    when (b.type) {
        "sets" -> (1..b.sets).flatMap { i ->
            val plan = b.reps + " ism." + (b.weightKg?.let { " × ${fmtKg(it)}" } ?: "")
            listOfNotNull(Step(b.name, info(prefix, i, b.sets, plan), exercise = b.name, reps = b.reps, weightKg = b.weightKg, strava = b.strava), rest)
        }
        "timed" -> (1..b.sets).flatMap { i ->
            listOfNotNull(Step(b.name, info(prefix, i, b.sets, null), durationS = b.durationS, exercise = b.name, strava = b.strava), rest)
        }
        "interval" -> (1..b.sets).flatMap { i ->
            listOfNotNull(Step(b.name, "$prefix$i/${b.sets}. kör" + (b.target?.let { " · $it" } ?: ""), durationS = b.durationS, distanceM = b.distanceM), rest)
        }
        "segment" -> listOf(Step(b.name, prefix + b.target.orEmpty(), durationS = b.durationS, distanceM = b.distanceM))
        "repeat" -> (1..b.sets).flatMap { i ->
            val round = flatten(b.blocks, "$prefix$i/${b.sets}. kör · ")
            // Körök közti pihenő: az utolsó gyakorlat saját pihenője helyett, az utolsó kör után nincs.
            if (b.restS <= 0) round
            else (if (round.lastOrNull()?.rest == true) round.dropLast(1) else round) +
                listOfNotNull(Step("Pihenő", "$i. kör vége", rest = true, durationS = b.restS).takeIf { i < b.sets })
        }
        else -> emptyList()
    }
}

/**
 * Köredzés: az egymást követő, azonos sorozatszámú (legalább 2) gyakorlatot körökbe szervezi – A, B, C, majd újra A, B, C –
 * ahelyett, hogy egy gyakorlat összes sorozata menne egymás után. Ha nincs ilyen csoport, változatlan.
 */
fun Workout.asCircuit(): Workout {
    val out = mutableListOf<Block>()
    var i = 0
    while (i < blocks.size) {
        val b = blocks[i]
        var j = i
        if (b.type in setOf("sets", "timed") && b.sets > 1)
            while (j + 1 < blocks.size && blocks[j + 1].type in setOf("sets", "timed") && blocks[j + 1].sets == b.sets) j++
        if (j > i) out += Block("repeat", sets = b.sets, blocks = blocks.subList(i, j + 1).map { it.copy(sets = 1) })
        else out += b
        i = j + 1
    }
    return copy(blocks = out)
}

fun Workout.canCircuit() = asCircuit() != this

/** Az intervall-szerkesztő edzése: bemelegítés, N × (munka idő vagy táv szerint + pihenő), levezetés. Teremben csak a körök. */
fun intervalWorkout(
    sport: String, name: String, warmupMin: Int, work: Int, byDistance: Boolean, restS: Int, rounds: Int, cooldownMin: Int,
): Workout {
    val gym = !isCardio(sport)
    fun easy(label: String, minutes: Int) = if (minutes > 0 && !gym) Block("segment", label, durationS = minutes * 60) else null
    val interval = Block(
        "interval", if (gym) "Munka" else "Gyors", sets = rounds, restS = restS,
        durationS = work.takeIf { !byDistance }, distanceM = work.takeIf { byDistance },
    )
    val title = name.trim().ifEmpty { "$rounds × $work ${if (byDistance) "m" else "mp"} / $restS mp" }
    return Workout(title, sport, blocks = listOfNotNull(easy("Bemelegítés", warmupMin), interval, easy("Levezetés", cooldownMin)))
}

/** A blokkok abban az alakban, ahogy a táblázat „Szakaszok” oszlopa várja; a WorkoutParser visszaolvassa. */
fun List<Block>.toPlanJson(): JsonArray = JsonArray(map { b ->
    buildJsonObject {
        put("type", b.type)
        when (b.type) {
            "sets" -> { put("exercise", b.name); put("sets", b.sets); b.reps?.let { r -> r.toIntOrNull()?.let { put("reps", it) } ?: put("reps", r) }; b.weightKg?.let { put("weight_kg", it) } }
            "timed" -> { put("exercise", b.name); put("duration_s", b.durationS); put("sets", b.sets) }
            "interval" -> { put("name", b.name); b.durationS?.let { put("work_s", it) }; b.distanceM?.let { put("work_m", it) }; put("rounds", b.sets); put("rest_s", b.restS) }
            "segment" -> { put("name", b.name); b.durationS?.let { put("duration_s", it) }; b.distanceM?.let { put("distance_m", it) } }
            "repeat" -> { put("times", b.sets); put("blocks", b.blocks.toPlanJson()) }
        }
        if (b.restS > 0 && b.type != "interval") put("rest_s", b.restS)
        b.target?.let { put("target", it) }
        b.strava?.let { put("strava_exercise", it) }
    }
})
