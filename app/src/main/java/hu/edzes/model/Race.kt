package hu.edzes.model

import hu.edzes.data.Activity
import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/** Egy hétre szóló cél a három sportban; 0 = nincs cél. */
@Serializable data class Goal(val swimKm: Double = 0.0, val bikeMin: Double = 0.0, val runKm: Double = 0.0)

/** Egy naptári hét a táblázat heti tervéből. type: "Könnyű", "Építő"…; count: hány edzés. */
@Serializable data class RaceWeek(val goal: Goal = Goal(), val count: Int = 0, val hours: Double = 0.0, val type: String = "", val note: String = "")

/** A verseny, amire készülsz. legsKm: úszás, bringa, futás. months: "2027-01" -> heti cél abban a hónapban; ha nincs, a goal érvényes. weeks: hétfő -> annak a hétnek a terve. */
@Serializable
data class Race(val name: String, val date: String, val legsKm: List<Double>, val goal: Goal = Goal(), val test: String? = null, val months: Map<String, Goal> = emptyMap(), val weeks: Map<String, RaceWeek> = emptyMap()) {
    val day: LocalDate get() = LocalDate.parse(date)
    fun weekOf(today: LocalDate) = weeks[today.monday().toString()]
    fun goalIn(month: YearMonth) = months[month.toString()] ?: goal
}

val RACE_TYPES = listOf("Sprint" to listOf(0.75, 20.0, 5.0), "Olimpiai" to listOf(1.5, 40.0, 10.0), "Fél" to listOf(1.9, 90.0, 21.1), "Teljes" to listOf(3.8, 180.0, 42.2))

/** "35" "hét", két héten belül napban; null, ha már elmúlt. */
fun countdown(day: LocalDate, today: LocalDate): Pair<String, String>? {
    val days = ChronoUnit.DAYS.between(today, day)
    return if (days < 0) null else if (days < 14) "$days" to "nap" else "${days / 7}" to "hét"
}

/** Egy sport sávja: mennyi van meg a célból. Úszás és futás km, bringa perc. */
class Lane(val sport: String, val name: String, val done: Double, val goal: Double) {
    val share get() = if (goal > 0) (done / goal).coerceIn(0.0, 1.0) else 0.0
    val text get() = if (goal > 0) "${amount(done)} / ${amount(goal)}${unit()}" else amount(done) + unit()
    val left get() = amount((goal - done).coerceAtLeast(0.0)) + unit()
    fun amount(v: Double) = if (sport == "bike") "${v.toInt() / 60}:%02d".format(v.toInt() % 60) else kmText(v * 1000)
    fun unit() = if (sport == "bike") " óra" else " km"
}

private fun lanes(activities: List<Activity>, goal: Goal, weeks: Double): List<Lane> {
    fun km(sport: String) = activities.filter { it.sport == sport }.sumOf { it.distanceM ?: 0.0 } / 1000
    return listOf(
        Lane("swim", "Úszás", km("swim"), goal.swimKm * weeks),
        // A görgő is bringázás, ezért itt az idő számít: a táv ott csak becslés.
        Lane("bike", "Bringa", activities.filter { isRide(it.sport) }.sumOf { it.durationS } / 60.0, goal.bikeMin * weeks),
        Lane("run", "Futás", km("run"), goal.runKm * weeks),
    )
}

/** A folyó hónap: a heti cél a hónap heteire vetítve. */
fun monthLanes(race: Race, activities: List<Activity>, today: LocalDate): List<Lane> {
    val month = YearMonth.from(today)
    return lanes(activities.filter { !it.hidden && YearMonth.from(dayOfMs(it.startMs)) == month }, race.goalIn(month), month.lengthOfMonth() / 7.0)
}

/** A folyó hét a táblázat heti céljához; null, ha erre a hétre nincs terv. */
fun thisWeekLanes(race: Race, activities: List<Activity>, today: LocalDate): List<Lane>? = race.weekOf(today)
    ?.let { w -> lanes(activities.filter { !it.hidden && dayOfMs(it.startMs) in today.monday()..today }, w.goal, 1.0) }

/** A felkészülés egy hete: mennyi a terv, és mennyi volt meg belőle sportonként, percben. */
class SeasonWeek(val monday: LocalDate, val planMin: Double, val done: Map<String, Double>) { val doneMin = done.values.sum() }

/** Az egész felkészülés hétről hétre a versenyig; üres, ha nincs heti terv. Az első hét előtti edzések nem számítanak bele. */
fun season(race: Race, activities: List<Activity>): List<SeasonWeek> {
    val done = activities.filter { !it.hidden }.groupBy { dayOfMs(it.startMs).monday() }
    return race.weeks.filter { it.value.hours > 0 }.map { (day, w) -> LocalDate.parse(day) to w }.filter { it.first <= race.day }.sortedBy { it.first }.map { (monday, w) ->
        SeasonWeek(monday, w.hours * 60, done[monday].orEmpty().groupBy { if (isRide(it.sport)) "bike" else if (it.sport == "swim" || it.sport == "run") it.sport else "other" }.mapValues { (_, l) -> l.sumOf { it.durationS } / 60.0 })
    }
}

/** Mi hiányzik még a hétből, egy mondatban. */
fun weekHint(lanes: List<Lane>): String {
    val missing = lanes.filter { it.goal > 0 && it.share < 0.95 }
    return if (missing.isEmpty()) "Megvan a heti cél." else "Még hátravan: ${missing.joinToString(", ") { "${it.name.lowercase()} ${it.left}" }}."
}

/** Az utolsó négy hét heti átlaga a mostani heti célhoz. */
fun weekLanes(race: Race, activities: List<Activity>, today: LocalDate): List<Lane> =
    lanes(activities.filter { !it.hidden && dayOfMs(it.startMs) > today.minusDays(28) }, Goal(), 1.0).zip(lanes(emptyList(), race.goalIn(YearMonth.from(today)), 1.0)) { a, g ->
        Lane(a.sport, a.name, a.done / 4, g.goal)
    }

/** Egy mondat: mivel vagy a legjobban lemaradva az időarányos célhoz képest. */
fun raceHint(lanes: List<Lane>, today: LocalDate): String {
    val goals = lanes.filter { it.goal > 0 }
    if (goals.isEmpty()) return "Adj meg heti célokat, és látod, hol tartasz."
    val worst = goals.minBy { it.share }
    return when {
        goals.all { it.share >= 1 } -> "Megvan az egész havi cél."
        today.dayOfMonth <= 5 -> "Most indul a hónap."
        worst.share >= today.dayOfMonth.toDouble() / today.lengthOfMonth() -> "Időarányosan jól állsz."
        else -> "Most ez marad el a legjobban: ${worst.name.lowercase()}, még ${worst.left}."
    }
}

/** A tervezett úszás hossza méterben: a szakaszokból, vagy a célból, ha annak egy teljes része a táv ("1300 m", "1,3 km · technika"). */
fun Workout.swimMeters(): Int? {
    if (sport != "swim") return null
    steps().sumOf { it.distanceM ?: 0 }.takeIf { it > 0 }?.let { return it }
    val amounts = target.orEmpty().split(Regex("\\s*·\\s*|,\\s+")).mapNotNull { Regex("(\\d[\\d ]*(?:,\\d+)?)\\s*(k?m)").matchEntire(it.trim()) }
    val (number, unit) = amounts.singleOrNull()?.destructured ?: return null
    return (number.replace(" ", "").replace(',', '.').toDouble() * if (unit == "km") 1000 else 1).let { Math.round(it).toInt() }.takeIf { it > 0 }
}
