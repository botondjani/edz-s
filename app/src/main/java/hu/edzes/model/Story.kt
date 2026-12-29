package hu.edzes.model

import hu.edzes.data.Activity
import java.time.LocalDate

fun greeting(hour: Int, name: String): String =
    when (hour) { in 4..9 -> "Jó reggelt"; in 10..17 -> "Szia"; in 18..21 -> "Jó estét"; else -> "Késő van már" } + (if (name.isEmpty()) "" else ", $name") + "!"

private val IN_MONTH = listOf("Januárban", "Februárban", "Márciusban", "Áprilisban", "Májusban", "Júniusban", "Júliusban", "Augusztusban", "Szeptemberben", "Októberben", "Novemberben", "Decemberben")

/** A napló nyitó mondatai: a hónapod eddig, az előző hónaphoz képest, a sorozatod és a leghosszabb futásod. */
fun diaryStory(activities: List<Activity>, today: LocalDate): List<String> {
    fun day(a: Activity) = dayOfMs(a.startMs)
    val first = today.withDayOfMonth(1)
    val month = activities.filter { day(it) >= first }
    val minutes = month.sumOf { it.durationS } / 60
    val out = mutableListOf(
        if (month.isEmpty()) "${IN_MONTH[today.monthValue - 1]} még nem edzettél"
        else "${IN_MONTH[today.monthValue - 1]} eddig ${month.size} edzésed volt, összesen " + if (minutes >= 60) "${minutes / 60} óra ${minutes % 60} perc" else "$minutes perc",
    )
    // Csak akkor hasonlítunk, ha az előző hónap biztosan teljes az appban (van nála régebbi edzés is).
    val previous = first.minusMonths(1)
    if (activities.any { day(it) < previous }) {
        val before = activities.count { day(it) >= previous && day(it) <= today.minusMonths(1) }
        val where = IN_MONTH[previous.monthValue - 1].lowercase()
        out += when {
            month.size > before -> "Ez ${month.size - before} edzéssel több, mint $where ugyaneddig a napig."
            month.size == before -> "Ugyanennyi volt $where is eddig a napig."
            else -> "${where.replaceFirstChar { it.uppercase() }} eddig a napig $before volt."
        }
    }
    val weeks = activities.map { day(it).monday() }.toSet()
    // A folyó hét még nem számít kihagyottnak.
    val start = today.monday().let { if (it in weeks) it else it.minusWeeks(1) }
    val streak = generateSequence(start) { it.minusWeeks(1) }.takeWhile { it in weeks }.count()
    if (streak >= 2) out += "$streak hete egyetlen hetet sem hagytál ki."
    // Az óra GPS nélkül csak becsli a távot, ezért az nem számít rekordnak.
    activities.filter { it.sport == "run" && it.source != "hc" && it.distanceM != null }.maxByOrNull { it.distanceM!! }?.let {
        out += "Leghosszabb futásod itt: ${"%.1f".format(it.distanceM!! / 1000).replace('.', ',')} km (${day(it)})."
    }
    return out
}
