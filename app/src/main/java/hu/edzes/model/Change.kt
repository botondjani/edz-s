package hu.edzes.model

import hu.edzes.data.Activity
import hu.edzes.data.PLANNED
import hu.edzes.data.Planned
import hu.edzes.data.SKIPPED
import kotlinx.serialization.Serializable
import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt

/** A terv egy sora a változtatás előtt és után. */
@Serializable
data class Moved(val before: Planned, val after: Planned)

private val PACE = Regex("\\d{1,2}:\\d\\d(?:\\s*–\\s*\\d{1,2}:\\d\\d)?\\s*/km")
private val SWIM_AMOUNT = Regex("\\d[\\d ]*(?:,\\d+)?\\s*k?m")

/** Ennyi másodperc egy méter könnyű tempóban; csak becsléshez. */
fun secondsPerMeter(sport: String) = if (isRide(sport)) 0.15 else if (sport == "swim") 1.5 else 0.39

/** Kb. hány perc az edzés; null, ha a tervből nem derül ki (erősítés, szabad edzés). */
fun Workout.minutes(): Int? {
    if (!isCardio(sport)) return null
    val meters = swimMeters() ?: steps().sumOf { it.distanceM ?: 0 }
    return ((steps().sumOf { it.durationS ?: 0 } + meters * secondsPerMeter(sport)) / 60).roundToInt().takeIf { it > 0 }
}

/** Ugyanennyi idő egy másik sportban, könnyen. pace: a könnyű futótempó, ha a tervből ismert. */
fun Workout.swapTo(sport: String, minutes: Int, pace: String?): Workout = Workout(
    when (sport) { "run" -> "Könnyű futás"; "swim" -> "Laza úszás"; else -> "Könnyű tekerés" }, sport, notes = "Eredetileg: $title",
    target = when (sport) { "swim" -> "${swimRound(minutes * 60 / secondsPerMeter("swim"))} m"; "run" -> "$minutes perc · ${pace ?: "Z2"}"; else -> "$minutes perc · Z2" },
)

private fun swimRound(meters: Double) = (meters / 100).roundToInt().coerceAtLeast(1) * 100

/** Ugyanaz az edzés más hosszal. Az egy célból álló edzés célja marad, a szakaszokból állóból könnyű Z2 lesz. */
fun Workout.resized(minutes: Int): Workout {
    val old = minutes() ?: return this
    if (old == minutes) return this
    val swim = swimMeters()
    val goal = steps().singleOrNull()?.takeIf { blocks.isEmpty() }
    return when {
        swim != null -> "${swimRound(swim * minutes.toDouble() / old)} m".let { m -> copy(target = if (blocks.isEmpty()) target!!.replaceFirst(SWIM_AMOUNT, m) else m, blocks = emptyList()) }
        goal?.distanceM != null -> copy(target = listOf(fmtMeters((goal.distanceM * minutes / 500.0 / old).roundToInt().coerceAtLeast(1) * 500), goal.info).filter { it.isNotEmpty() }.joinToString(" · "))
        goal != null -> copy(target = listOf("$minutes perc", goal.info).filter { it.isNotEmpty() }.joinToString(" · "))
        else -> copy(title = title.removeSuffix(" (könnyű)") + " (könnyű)", target = "Z2", blocks = listOf(Block("segment", "Könnyű", durationS = minutes * 60, target = "Z2")))
    }
}

private val EASY = Regex("könny|laza|hossz", RegexOption.IGNORE_CASE)

/** A könnyű futótempód a saját tervedből: a könnyű vagy hosszú futások leglassabb céltempója. Tempófutásé nem lehet; ha nincs ilyen, null. */
fun easyPace(planned: List<Planned>, workouts: (Planned) -> Workout): String? = planned.filter { it.sport == "run" && EASY.containsMatchIn(it.title) }
    .mapNotNull { p -> workouts(p).target?.let { PACE.find(it)?.value } }.maxByOrNull { it.substringBefore(':').toInt() * 60 + it.substringAfter(':').take(2).toInt() }

/** Futás a megelőző vagy a következő napon (terv vagy megvolt edzés): melyik nap és mi az. */
fun runNextTo(day: LocalDate, planned: List<Planned>, activities: List<Activity>, except: Long): Pair<LocalDate, String>? =
    planned.filter { it.id != except && it.sport == "run" && it.status != SKIPPED && abs(it.date - day.toEpochDay()) == 1L }.map { LocalDate.ofEpochDay(it.date) to it.title }.firstOrNull()
        ?: activities.firstOrNull { it.sport == "run" && dayOfMs(it.startMs) == day.minusDays(1) }?.let { dayOfMs(it.startMs) to it.title }

/** Azok a napok, amikor az utolsó nyolc hétből legalább háromszor ezt a sportot űzted. */
fun habitDays(activities: List<Activity>, sport: String, today: LocalDate): Set<DayOfWeek> = activities.filter { it.sport == sport }.map { dayOfMs(it.startMs) }
    .filter { it > today.minusWeeks(8) && it <= today }.distinct().groupingBy { it.dayOfWeek }.eachCount().filterValues { it >= 3 }.keys

/** A hét még használható napjai; ahol ma már volt (legalább negyedórás) edzés, az nem szabad. */
fun freeDays(activities: List<Activity>, today: LocalDate): List<LocalDate> {
    val trained = activities.any { dayOfMs(it.startMs) == today && it.sport != "walk" && it.durationS >= 15 * 60 }
    return generateSequence(today) { it.plusDays(1) }.takeWhile { it <= today.monday().plusDays(6) }.filter { it != today || !trained }.toList()
}

/**
 * A hét elmaradt vagy rossz napra eső edzéseinek új helye. Ami jó napon van, ahhoz nem nyúl (két edzés egy napon is maradhat). A többi üres napra kerül,
 * minél közelebb az eredetihez, lehetőleg nem két futás egymás mellé és nem a megszokott focinapra. Ha nincs elég üres nap, a legrövidebbek kimaradnak.
 * Csak javaslat: amit visszaad, azt még jóvá kell hagyni.
 */
fun replanWeek(planned: List<Planned>, workouts: (Planned) -> Workout, activities: List<Activity>, today: LocalDate, blocked: Set<LocalDate> = emptySet()): List<Moved> {
    val monday = today.monday().toEpochDay()
    val good = freeDays(activities, today).filter { it !in blocked }.map { it.toEpochDay() }
    val (fixed, moving) = planned.filter { it.status == PLANNED && it.date in monday..monday + 6 }.partition { it.date in good }
    val days = good.filter { d -> fixed.none { it.date == d } }
    val kept = moving.sortedByDescending { workouts(it).minutes() ?: 40 }.take(days.size).sortedBy { it.date }
    val football = habitDays(activities, "football", today)
    val moved = moving.map { it.id }.toSet()
    val otherRuns = (planned.filter { it.sport == "run" && it.status != SKIPPED && it.id !in moved }.map { it.date } +
        activities.filter { it.sport == "run" }.map { dayOfMs(it.startMs).toEpochDay() }).toSet()
    fun cost(at: List<Long>): Int {
        val runs = at.filterIndexed { i, _ -> kept[i].sport == "run" }
        return at.withIndex().sumOf { (i, d) -> abs(d - maxOf(kept[i].date, today.toEpochDay())).toInt() + if (LocalDate.ofEpochDay(d).dayOfWeek in football) 2 else 0 } +
            3 * runs.sumOf { r -> (if (r + 1 in runs) 1 else 0) + listOf(r - 1, r + 1).count { it in otherRuns } }
    }
    var best: List<Long> = emptyList()
    var least = Int.MAX_VALUE
    fun place(at: List<Long>) {
        if (at.size == kept.size) { val c = cost(at); if (c < least) { least = c; best = at }; return }
        days.forEach { if (it !in at) place(at + it) }
    }
    place(emptyList())
    return kept.mapIndexed { i, p -> Moved(p, p.copy(date = best[i])) }.filter { it.before != it.after } + (moving - kept.toSet()).map { Moved(it, it.copy(status = SKIPPED)) }
}

/** A legutóbbi elmaradt edzés (legfeljebb hat napja) és az új napja; a nap null, ha erre a hétre már nem fér be. */
fun missed(planned: List<Planned>, workouts: (Planned) -> Workout, activities: List<Activity>, today: LocalDate, busy: Set<LocalDate>): Pair<Planned, Long?>? {
    val p = planned.filter { it.status == PLANNED && it.date in today.toEpochDay() - 6 until today.toEpochDay() }.maxByOrNull { it.date } ?: return null
    if (p.date < today.monday().toEpochDay()) return p to null
    val move = replanWeek(planned, workouts, activities, today, busy).firstOrNull { it.before.id == p.id }?.after
    return p to move?.takeIf { it.status == PLANNED }?.date
}
