package hu.edzes.model

import hu.edzes.data.Activity
import hu.edzes.data.SetLog
import hu.edzes.sync.TrackPoint

/** note: ha nem pontosan mért érték. */
class Best(val group: String, val label: String, val value: String, val activityId: Long, val startMs: Long, val note: String? = null)

private val RUN_KM = listOf(1, 5, 10)
private const val FASTEST_MS = 12.5   // ennél gyorsabb ugrás futásnál GPS-hiba

/** A leggyorsabb összefüggő szakasz ideje másodpercben (a megállásokkal együtt); null, ha nincs ekkora táv. */
fun bestTime(points: List<TrackPoint>, meters: Double): Int? {
    val p = points.filter { it.lat != null && it.lon != null }
    if (p.size < 2) return null
    val at = DoubleArray(p.size)
    for (i in 1 until p.size) {
        val d = haversineM(p[i - 1].lat!!, p[i - 1].lon!!, p[i].lat!!, p[i].lon!!)
        val ms = p[i].timeMs - p[i - 1].timeMs
        at[i] = at[i - 1] + if (ms > 0 && d / ms * 1000 <= FASTEST_MS) d else 0.0
    }
    var best: Double? = null
    var from = 0
    for (to in p.indices) {
        while (from + 1 < to && at[to] - at[from + 1] >= meters) from++
        val d = at[to] - at[from]
        if (d >= meters) ((p[to].timeMs - p[from].timeMs) / 1000.0 * meters / d).let { if (best == null || it < best!!) best = it }
    }
    return best?.toInt()
}

/**
 * Saját rekordok: futásnál a leggyorsabb 1, 5 és 10 km, sportonként a leghosszabb táv, gyakorlatonként a legnagyobb súly (azonos súlynál
 * a több ismétlés). A becsült távok kimaradnak. Útvonal nélküli futás csak akkor számít, ha alig hosszabb a távnál: az átlagtempójával.
 */
fun records(activities: List<Activity>, logs: List<SetLog>, track: (Activity) -> List<TrackPoint>): List<Best> {
    val shown = activities.filter { !it.hidden && !it.estimated }.sortedBy { it.startMs }   // holtversenynél a korábbi a rekord
    val out = mutableListOf<Best>()
    val tracks = shown.filter { it.sport == "run" }.associate { it.id to track(it) }
    // Az óra GPS nélkül csak becsli a futás és a bringázás távját.
    fun measured(a: Activity) = (a.distanceM ?: 0.0) > 0 && (a.source != "hc" || a.sport == "swim" || tracks[a.id].orEmpty().any { it.lat != null })
    for (km in RUN_KM) {
        val m = km * 1000.0
        shown.filter { it.sport == "run" }.mapNotNull { a ->
            val exact = bestTime(tracks.getValue(a.id), m)
            val average = a.distanceM?.takeIf { measured(a) && it in m..m * 1.3 }?.let { (a.durationS * m / it).toInt() }
            (exact ?: average)?.let { Triple(a, it, if (exact == null) "átlagból" else null) }
        }.minByOrNull { it.second }?.let { (a, t, note) -> out += Best("Futás", "$km km", recordClock(t), a.id, a.startMs, note) }
    }
    for ((sport, label) in listOf("run" to "Leghosszabb futás", "bike" to "Leghosszabb bringa", "swim" to "Leghosszabb úszás"))
        shown.filter { it.sport == sport && measured(it) }.maxByOrNull { it.distanceM!! }
            ?.let { out += Best("Táv", label, if (sport == "swim") "${it.distanceM!!.toInt()} m" else "${kmText(it.distanceM!!)} km", it.id, it.startMs) }
    val byId = shown.associateBy { it.id }
    logs.filter { (it.reps ?: 0) > 0 && it.activityId in byId }.sortedBy { byId.getValue(it.activityId).startMs }.groupBy { it.exercise }.toSortedMap().forEach { (exercise, sets) ->
        val s = sets.maxWith(compareBy<SetLog> { it.weightKg ?: 0.0 }.thenBy { it.reps!! }.thenByDescending { byId.getValue(it.activityId).startMs })
        out += Best("Erősítés", exercise, (s.weightKg?.takeIf { it > 0 }?.let { "${fmtKg(it)} × ${s.reps}" } ?: "${s.reps} ism."), s.activityId, byId.getValue(s.activityId).startMs)
    }
    return out
}

/** Amit ez az edzés megdöntött, a korábbi értékkel. Amiből eddig nem volt, az még nem rekord. */
fun newRecords(id: Long, activities: List<Activity>, logs: List<SetLog>, track: (Activity) -> List<TrackPoint>): List<Pair<Best, Best>> {
    val before = records(activities.filter { it.id != id }, logs, track).associateBy { it.label }
    return records(activities, logs, track).filter { it.activityId == id }.mapNotNull { now -> before[now.label]?.let { now to it } }
}

private fun recordClock(s: Int) = if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s % 3600 / 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
