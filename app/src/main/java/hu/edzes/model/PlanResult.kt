package hu.edzes.model

import hu.edzes.data.Activity
import kotlin.math.roundToInt

/** Terv és tény egy edzés végén: title egy rövid ítélet, text a számok. */
class PlanResult(val title: String, val text: String)

/**
 * Mennyi volt a terv, és mennyi lett: idő, táv vagy úszott méter, mellé a pulzuszóna vagy a tempó, ha az egész edzésre egy cél szólt.
 * Null, ha a tervben nincs mérhető cél, vagy más sport lett belőle.
 */
fun planResult(w: Workout, a: Activity, maxHr: Int): PlanResult? {
    if (!isCardio(w.sport) || sportGroup(w.sport) != sportGroup(a.sport)) return null
    val steps = w.steps()
    val meters = w.swimMeters() ?: steps.sumOf { it.distanceM ?: 0 }.takeIf { it > 0 && steps.all { s -> s.distanceM != null } }
    val seconds = steps.sumOf { it.durationS ?: 0 }.takeIf { it > 0 && steps.all { s -> s.durationS != null } }
    val done = a.distanceM?.takeIf { it > 0 }
    fun length(m: Int) = if (w.sport == "swim") "$m m" else fmtMeters(m)
    val (amount, share) = when {
        meters != null && done != null -> "${length(meters)} volt a terv, ${length(if (w.sport == "swim") done.roundToInt() else (done / 10).roundToInt() * 10)} lett." to done / meters
        seconds != null -> "${(seconds / 60.0).roundToInt()} perc volt a terv, ${(a.durationS / 60.0).roundToInt()} lett." to a.durationS.toDouble() / seconds
        else -> null to null
    }
    // Résztávnál az egész edzés átlaga félrevezetne: ott csak a mennyiséget nézzük.
    val goal = if (steps.any { it.rest }) null else steps.map { it.info }.ifEmpty { listOf(w.target.orEmpty()) }.distinct().singleOrNull()
    val zone = targetZone(goal)
    val zones = zoneSeconds(a.hrHist, maxHr)?.takeIf { it.sum() > 0 }
    val pace = targetPace(goal)
    val effort = when {
        zone != null && zones != null -> {
            fun part(s: Int) = (100.0 * s / zones.sum()).roundToInt()
            val above = part(zones.drop(zone + 1).sum())
            "A pulzusod ${part(zones[zone])}%-ban Z$zone-${if (zone == 3) "ban" else "ben"} volt" + (if (above >= 5) ", $above%-ban fölötte." else ".")
        }
        pace != null && done != null && !isRide(a.sport) && w.sport != "swim" -> {
            fun clock(s: Int) = "%d:%02d".format(s / 60, s % 60)
            "Átlagtempó ${clock((a.durationS / (done / 1000)).toInt())}, a cél ${listOf(pace.first, pace.last).distinct().joinToString("–") { clock(it) }} volt."
        }
        else -> null
    }
    val text = listOfNotNull(amount, effort).joinToString(" ").ifEmpty { return null }
    return PlanResult(if (share == null) "Terv és tény" else if (share >= 0.95) "Megvan a terv" else "Rövidebb lett a tervnél", text)
}
