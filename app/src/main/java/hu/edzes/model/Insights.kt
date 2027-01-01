package hu.edzes.model

import hu.edzes.data.Activity
import hu.edzes.data.DONE
import hu.edzes.data.PLANNED
import hu.edzes.data.Planned
import hu.edzes.data.SetLog
import hu.edzes.sync.TrackPoint
import java.time.LocalDate
import kotlin.math.roundToInt

/** Könnyű-e a terv: nincs benne Z2-nél erősebb cél, és ki is mondja, hogy könnyű (Z1–Z2 vagy a neve). */
fun isEasy(w: Workout): Boolean {
    val zones = (w.steps().map { it.info } + w.target + w.title).mapNotNull { targetZone(it) }
    return isCardio(w.sport) && zones.all { it <= 2 } && (zones.isNotEmpty() || w.title.contains("könnyű", ignoreCase = true))
}

/** Foci egy még nyitott könnyű edzés helyett: a héten lejátszott, terven kívüli meccs és a rá következő első könnyű terv. */
fun swapOffer(planned: List<Planned>, workouts: (Planned) -> Workout, activities: List<Activity>, today: LocalDate, refused: Set<String>): Pair<Activity, Planned>? {
    val used = planned.mapNotNull { it.activityId }.toSet()
    val game = activities.filter { it.sport == "football" && it.id !in used && it.durationS >= 30 * 60 && dayOfMs(it.startMs) >= today.monday() }.maxByOrNull { it.startMs } ?: return null
    val p = planned.filter {
        it.status == PLANNED && it.date >= maxOf(dayOfMs(game.startMs), today).toEpochDay() && it.date <= today.monday().plusDays(6).toEpochDay() && isEasy(workouts(it))
    }.minByOrNull { it.date } ?: return null
    return if (swapKey(game, p) in refused) null else game to p
}
fun swapKey(a: Activity, p: Planned) = "${a.id}:${p.id}"

/** A mai edzés könnyebb változata: kardiónál 70% hossz Z2-ben, erősítésnél gyakorlatonként egy sorozattal (körrel) kevesebb. */
fun Workout.easier(): Workout {
    val title = "$title (könnyebb)"
    if (!isCardio(sport)) return copy(title = title, blocks = blocks.map { if (it.sets > 1) it.copy(sets = it.sets - 1) else it })
    if (swimMeters() != null) return resized((minutes()!! * 0.7).roundToInt()).copy(title = title)
    val steps = steps()
    val meters = steps.sumOf { it.distanceM ?: 0 }
    val seconds = steps.sumOf { it.durationS ?: 0 }
    // Ami időre megy, abból idő lesz; a vegyes (táv és idő) edzés távja 6:30/km-rel, bringán 2:30/km-rel számít.
    val total = seconds + (meters * secondsPerMeter(sport)).roundToInt()
    return copy(title = title, target = "Z2", blocks = if (total == 0) emptyList() else listOf(Block("segment", "Könnyű", durationS = (total * 0.7 / 60).roundToInt().coerceAtLeast(1) * 60, target = "Z2")))
}

/** Gyakorlatonként: ma és legutóbb, és hogy több lett-e. */
fun strengthSummary(today: List<SetLog>, previous: Map<String, List<SetLog>>): List<String> =
    today.filter { it.reps != null }.groupBy { it.exercise }.map { (exercise, sets) ->
        val before = previous[exercise].orEmpty()
        val line = describe(sets)
        if (before.isEmpty()) return@map "$line (először)"
        val reps = sets.sumOf { it.reps!! } - before.sumOf { it.reps ?: 0 }
        val kg = (sets.maxOf { it.weightKg ?: 0.0 }) - before.maxOf { it.weightKg ?: 0.0 }
        fun signed(text: String, up: Boolean) = (if (up) "+" else "−") + text
        val change = listOfNotNull(
            signed(fmtKg(Math.abs(kg)), kg > 0).takeIf { kg != 0.0 }, signed("${Math.abs(reps)} ism.", reps > 0).takeIf { reps != 0 },
        ).joinToString(", ").ifEmpty { "ugyanannyi" }
        "$line\nLegutóbbihoz képest: $change"
    }

class SportTotal(val sport: String, val count: Int, val durationS: Int, val distanceM: Double, val elevM: Double, val virtualM: Double)

/** Sportonként mennyi: a legtöbb idővel kezdve. A virtuális (görgős túra) táv a beltéri bicikliben van, külön is jelölve. */
fun sportTotals(activities: List<Activity>): List<SportTotal> = activities.groupBy { it.sport }.map { (sport, list) ->
    SportTotal(sport, list.size, list.sumOf { it.durationS }, list.sumOf { it.distanceM ?: 0.0 }, list.sumOf { it.elevM ?: 0.0 }, list.filter { it.tour != null }.sumOf { it.distanceM ?: 0.0 })
}.sortedByDescending { it.durationS }

/** A könnyű (Z2-ig) idő aránya százalékban a pulzussal mért állóképességi edzéseken; null, ha nincs fél órányi adat. */
fun easyShare(activities: List<Activity>, maxHr: Int): Int? {
    val z = activities.filter { isCardio(it.sport) }.mapNotNull { zoneSeconds(it.hrHist, maxHr) }
    val total = z.sumOf { it.sum() }
    return if (total < 1800) null else (z.sumOf { it[0] + it[1] + it[2] } * 100.0 / total).roundToInt()
}

/**
 * Hosszú futásnál hány százalékkal kúszott fel a pulzus ugyanahhoz a tempóhoz: a (bemelegítés utáni) második fél az elsőhöz képest.
 * null, ha 40 percnél rövidebb, vagy nincs hozzá elég GPS- és pulzusadat.
 */
fun pulseDrift(points: List<TrackPoint>): Double? {
    val p = points.filter { it.lat != null && it.lon != null && it.hr != null }
    if (p.size < 100 || p.last().timeMs - p.first().timeMs < 40 * 60_000) return null
    val from = p.first().timeMs + 10 * 60_000
    val half = (from + p.last().timeMs) / 2
    /** Szívverés méterenként; a kihagyásokat és az állást nem számolja. */
    fun beats(range: LongRange): Double? {
        var meters = 0.0
        var beats = 0.0
        p.zipWithNext { a, b ->
            val ms = b.timeMs - a.timeMs
            val d = haversineM(a.lat!!, a.lon!!, b.lat!!, b.lon!!)
            if (a.timeMs in range && ms in 1..60_000 && d / ms * 1000 > 0.8) { meters += d; beats += b.hr!! * ms / 60_000.0 }
        }
        return if (meters < 1500) null else beats / meters
    }
    return ((beats(half..Long.MAX_VALUE) ?: return null) / (beats(from until half) ?: return null) - 1) * 100
}

/** now: az utolsó 7 nap, before: a megelőző hetek átlaga (null, ha nincs hozzá elég adat). */
data class RecoveryRow(val label: String, val now: String, val before: String? = null)

/** verdict: egy mondat arról, hogyan bírod; null, amíg nincs mihez mérni. */
class Recovery(val rows: List<RecoveryRow>, val verdict: String?)

/** Terhelés és regeneráció egymás mellett: az utolsó 7 nap a megelőző hetekhez képest. load: terhelés napra visszamenőleg (0 = ma). */
fun recovery(load: List<Double>, health: Health?, today: LocalDate): Recovery {
    val week = load.take(7).sum()
    val usual = load.drop(7).take(28).sum() / 4
    // Csak akkor hasonlítunk, ha mind a négy megelőző hétről van adat.
    val jump = if (usual < 20 || load.drop(28).take(7).sum() == 0.0) null else ((week / usual - 1) * 100).roundToInt()
    fun split(values: List<Pair<LocalDate, Double>>): Pair<Double, Double?>? {
        val (recent, before) = values.partition { it.first > today.minusDays(7) }
        return if (recent.size < 3) null else recent.map { it.second }.average() to before.takeIf { it.size >= 7 }?.map { it.second }?.average()
    }
    fun row(label: String, v: Pair<Double, Double?>?, format: (Double) -> String) = v?.let { (now, before) -> RecoveryRow(label, format(now), before?.let(format)) }
    val sleep = health?.nights?.let { n -> split(n.map { it.day to it.asleepS / 3600.0 }) }
    val score = health?.nights?.let { n -> split(n.mapNotNull { x -> x.score?.let { x.day to it.toDouble() } }) }
    val hrv = health?.vitals?.get(Vital.HRV)?.let { r -> split(r.map { it.day to it.value }) }
    val tired = listOf(sleep?.second?.let { sleep.first < it - 0.5 }, hrv?.second?.let { hrv.first < it * 0.9 }).count { it == true }
    return Recovery(
        listOfNotNull(
            RecoveryRow("Terhelés", "${week.roundToInt()}", jump?.let { "${usual.roundToInt()}" }),
            row("Alvás", sleep) { h -> (h * 60).roundToInt().let { "${it / 60} ó ${it % 60} p" } },
            row("Alváspont", score) { "${it.roundToInt()}" },
            row("HRV", hrv) { "${it.roundToInt()} ms" },
        ),
        if (jump == null || (sleep == null && hrv == null)) null else when {
            jump >= 30 && tired > 0 -> "Többet terheltél a szokásosnál, és gyengébben regenerálódsz. Érdemes könnyebb napokat tenni a hétbe."
            jump >= 30 -> "Többet terheltél a szokásosnál, a regenerációd egyelőre bírja."
            tired == 2 -> "A terhelésed nem nőtt, mégis gyengébben regenerálódsz. Figyelj az alvásra."
            else -> "A terhelés és a regeneráció egyensúlyban van."
        },
    )
}

/**
 * Erősítésnél a mai cél a legutóbbi alkalom ugyanilyen súlyú sorozataiból: előbb mindegyik érje utol a legjobbat, aztán eggyel több ismétlés,
 * a felső határnál (ha az összes tervezett sorozat megvolt) nehezítés. A felső határ a terv sávjának vége, egy számnál +3, „max” esetén 15.
 * Csak javaslat; null, ha nincs mihez mérni. sets: hányadik sorozat jön (0-tól) és mennyiből; kg: a mai súly; hard: a legutóbbi edzés nagyon nehéz volt.
 */
fun nextSet(last: List<SetLog>, sets: Pair<Int, Int>, planReps: String?, kg: Double?, hard: Boolean): String? {
    val reps = last.filter { (it.reps ?: 0) > 0 && (it.weightKg ?: 0.0) == (kg ?: 0.0) }.map { it.reps!! }
    if (reps.isEmpty()) return null
    val previous = reps.getOrElse(sets.first) { reps.last() }
    val plan = Regex("\\d+").findAll(planReps.orEmpty()).map { it.value.toInt() }.toList()
    val top = when (plan.size) { 0 -> 15; 1 -> plan[0] + 3; else -> plan.last() }
    return when {
        hard -> "Ma elég ugyanennyi: $previous ismétlés"
        reps.min() >= top && reps.size >= sets.second -> "Ma nehezíthetsz: " + if ((kg ?: 0.0) > 0) "nagyobb súly vagy lassabb leengedés" else "nehezebb változat vagy lassabb leengedés"
        previous < top && (reps.min() == reps.max() || previous < reps.max()) -> "Ma próbáld: ${previous + 1} ismétlés"
        else -> "Ma próbáld: $previous ismétlés"
    }
}

/** Hányadik sorozat (0-tól) és mennyiből, a lépés felirata szerint; köredzésnél a kör száma. */
fun setIndex(info: String): Pair<Int, Int> =
    (Regex("(\\d+)/(\\d+)\\. sorozat").find(info) ?: Regex("(\\d+)/(\\d+)\\. kör").find(info))?.destructured?.let { (i, of) -> i.toInt() - 1 to of.toInt() } ?: (0 to 1)
