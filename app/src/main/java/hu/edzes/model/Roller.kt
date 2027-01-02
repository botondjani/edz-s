package hu.edzes.model

import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Mechanikus görgő hat fokozattal: nem ad wattot, sebességet vagy pedálfordulatot. */
const val GEARS = 6
private val ZONE_GEAR = listOf(1, 3, 4, 5, 6)
private val GEAR_WATTS = listOf(70.0, 95.0, 125.0, 155.0, 190.0, 230.0)
private const val MASS_KG = 85.0      // átlagos kerékpáros a bringával; csak a becsléshez

/**
 * Ajánlott fokozat a célzónához és a terephez. grade: emelkedő százalékban; shift: a saját eltolásod (könnyebb / nehezebb).
 * Pihenőben és Z1-ben (levezetés) a terep nem számít.
 */
fun gearFor(targetZone: Int?, rest: Boolean, grade: Double, shift: Int): Int {
    if (rest || targetZone == 1) return ((if (rest) 2 else 1) + shift.coerceAtMost(0)).coerceIn(1, GEARS)
    val base = targetZone?.let { ZONE_GEAR[it - 1] } ?: 3
    return (base + (grade / 2).roundToInt().coerceIn(-2, 2) + shift).coerceIn(1, GEARS)
}

/** "3-as fokozat" */
fun gearName(gear: Int) = "$gear-${listOf("es", "es", "as", "es", "ös", "os")[gear - 1]} fokozat"

/** Becsült teljesítmény: a pulzusból (a max pulzus 50%-ánál 40 W, 100%-ánál 280 W), pulzus nélkül a fokozatból. */
fun estimatedWatts(hr: Int?, maxHr: Int, gear: Int): Double =
    hr?.let { (40 + 480 * (it.toDouble() / maxHr - 0.5)).coerceAtLeast(40.0) } ?: GEAR_WATTS[gear - 1]

/** A teljesítményhez tartozó sebesség (m/s) a gördülési, légköri és emelkedési ellenállásból. */
fun rideSpeed(watts: Double, grade: Double): Double {
    val slope = atan(grade / 100)
    val force = MASS_KG * 9.81 * (0.005 * cos(slope) + sin(slope))
    var lo = 1.7                      // 6 km/h alatt a bringa eldőlne, emelkedőn is ennyi a legkevesebb
    var hi = 16.0                     // 58 km/h fölé lejtőn sem megyünk
    repeat(30) { val v = (lo + hi) / 2; if (v * (force + 0.21 * v * v) < watts) lo = v else hi = v }
    return lo
}

/** Mennyire kellett nehéznek lennie az edzésnek a célzónái szerint (1–5); null, ha nem volt cél. */
fun expectedDifficulty(w: Workout): Int? =
    (w.steps().mapNotNull { targetZone(it.info) } + listOfNotNull(targetZone(w.target))).maxOrNull()?.let { if (it <= 2) 2 else if (it == 3) 3 else 4 }

/** Az értékelés hogyan tolja el az ajánlott fokozatokat: +1 nehezebb, -1 könnyebb. */
fun gearCorrection(expected: Int, difficulty: Int): Int = when {
    difficulty - expected >= 2 -> -1
    difficulty == 1 || expected - difficulty >= 2 -> 1
    else -> 0
}

enum class RideKind(val label: String) { EASY("Könnyű tekerés"), INTERVAL("4×4 intervall"), FREE("Csak indítás") }

/** Görgős edzés: Z2 időre vagy távra, 4 × 4 perc Z4, vagy cél nélkül. warm: bemelegítéssel és levezetéssel. */
fun rollerWorkout(kind: RideKind, amount: Int, byDistance: Boolean, warm: Boolean, tour: Tour?): Workout {
    val main = when (kind) {
        RideKind.EASY -> Block("segment", "Tekerés", durationS = (amount * 60).takeIf { !byDistance }, distanceM = (amount * 1000).takeIf { byDistance }, target = "Z2")
        RideKind.INTERVAL -> Block("interval", "Gyors", sets = 4, durationS = 240, restS = 180, target = "Z4")
        RideKind.FREE -> return Workout(tour?.name ?: "Görgőzés", "indoor", tour = tour?.id)
    }
    val before = Block("segment", "Bemelegítés", durationS = 300, target = "Z1").takeIf { warm }
    return Workout(tour?.name ?: kind.label, "indoor", blocks = listOfNotNull(before, main, COOLDOWN.takeIf { warm }), tour = tour?.id)
}

val COOLDOWN = Block("segment", "Levezetés", durationS = 300, target = "Z1")

/** Könnyű (Z2) tekeréssel innen mennyit haladunk a túrán ennyi idő alatt: (méter, másodperc). Idő nélkül a túra végéig. */
fun Tour.ride(maxHr: Int, seconds: Int = Int.MAX_VALUE): Pair<Double, Int> {
    val watts = estimatedWatts(maxHr * 68 / 100, maxHr, 1)   // könnyű tekerés pulzusa, a Z2 alsó fele
    var m = doneM
    var t = 0.0
    while (m < lengthM && t < seconds) {
        val d = minOf(100.0, lengthM - m)
        t += d / rideSpeed(watts, grade(m))
        m += d
    }
    return m - doneM to t.toInt()
}

/** Az időhöz illő túra: ami nagyjából (−10%, +25%) ennyi idő alatt végigtekerhető; ha nincs ilyen, a legrövidebb, ami kitölti. */
fun tourFor(tours: List<Tour>, seconds: Int, maxHr: Int): Tour? {
    val times = tours.map { it to it.ride(maxHr).second }
    return (times.filter { it.second in (seconds * 0.9).toInt()..(seconds * 1.25).toInt() }.minByOrNull { Math.abs(it.second - seconds) }
        ?: times.filter { it.second > seconds }.minByOrNull { it.second })?.first
}
