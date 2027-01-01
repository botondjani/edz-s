package hu.edzes.model

import hu.edzes.data.Activity
import hu.edzes.data.SetLog
import hu.edzes.sync.TrackPoint

/** note: ha nem pontosan mért érték. amount: az idő másodpercben vagy a táv méterben, az összevetéshez. */
class Best(val group: String, val label: String, val value: String, val activityId: Long, val startMs: Long, val note: String? = null, val amount: Double = 0.0)

private val RUN_KM = listOf(1, 5, 10)
private const val JUMP_MS = 12.5      // ennél gyorsabb ugrás két mérés közt futásnál GPS-hiba
private const val FASTEST_KM_S = 150  // ennél gyorsabb kilométer nem futás, hanem jármű

/** A leggyorsabb összefüggő szakasz ideje másodpercben (a megállásokkal együtt); null, ha nincs ekkora táv. Amit szünet alatt tettél meg, az nem számít. */
fun bestTime(points: List<TrackPoint>, meters: Double): Int? {
    val p = points.filter { it.lat != null && it.lon != null }
    if (p.size < 2) return null
    val at = DoubleArray(p.size)
    val starts = IntArray(p.size)   // hol kezdődik az a megszakítás nélküli rész, amiben a pont van
    for (i in 1 until p.size) {
        val d = haversineM(p[i - 1].lat!!, p[i - 1].lon!!, p[i].lat!!, p[i].lon!!)
        val ms = p[i].timeMs - p[i - 1].timeMs
        at[i] = at[i - 1] + if (ms > 0 && d / ms * 1000 <= JUMP_MS) d else 0.0
        starts[i] = if (ms > 60_000 && d > 200) i else starts[i - 1]
    }
    // Az app és a mi távszámításunk kicsit eltér: a pont 5 km-esnek mért futás ne essen ki.
    val goal = if (at.last() in meters * 0.99..meters) at.last() else meters
    var best: Double? = null
    var from = 0
    for (to in p.indices) {
        from = maxOf(from, starts[to])
        while (from + 1 < to && at[to] - at[from + 1] >= goal) from++
        val d = at[to] - at[from]
        if (d < goal) continue
        val s = (p[to].timeMs - p[from].timeMs) / 1000.0 * goal / d
        if (s >= FASTEST_KM_S * meters / 1000 && s < (best ?: Double.MAX_VALUE)) best = s
    }
    return best?.toInt()
}

private fun List<TrackPoint>.hasRoute() = any { it.lat != null }

/**
 * Saját rekordok: futásnál a leggyorsabb 1, 5 és 10 km, sportonként a leghosszabb táv, gyakorlatonként a legnagyobb súly (azonos súlynál
 * a több ismétlés). A becsült távok kimaradnak. Útvonal nélküli futás csak akkor számít, ha alig hosszabb a távnál: az átlagtempójával.
 */
fun records(activities: List<Activity>, logs: List<SetLog>, track: (Activity) -> List<TrackPoint>): List<Best> {
    val shown = activities.filter { !it.hidden && !it.estimated }.sortedBy { it.startMs }   // holtversenynél a korábbi a rekord
    val out = mutableListOf<Best>()
    val tracks = shown.filter { it.sport == "run" }.associate { it.id to track(it) }
    // Az óra GPS nélkül csak becsli a futás és a bringázás távját.
    fun measured(a: Activity) = (a.distanceM ?: 0.0) > 0 && (a.source != "hc" || a.sport == "swim" || tracks[a.id].orEmpty().hasRoute())
    for (km in RUN_KM) {
        val m = km * 1000.0
        shown.filter { it.sport == "run" }.mapNotNull { a ->
            val exact = bestTime(tracks.getValue(a.id), m)
            val average = a.distanceM?.takeIf { !tracks.getValue(a.id).hasRoute() && measured(a) && it in m..m * 1.3 }?.let { (a.durationS * m / it).toInt() }
            (exact ?: average)?.let { Triple(a, it, if (exact == null) "átlagból" else null) }
        }.minByOrNull { it.second }?.let { (a, t, note) -> out += Best("Futás", "$km km", recordClock(t), a.id, a.startMs, note, t.toDouble()) }
    }
    for ((sport, label) in listOf("run" to "Leghosszabb futás", "bike" to "Leghosszabb bringa", "swim" to "Leghosszabb úszás"))
        shown.filter { it.sport == sport && measured(it) }.maxByOrNull { it.distanceM!! }
            ?.let { out += Best("Táv", label, if (sport == "swim") "${it.distanceM!!.toInt()} m" else "${kmText(it.distanceM!!)} km", it.id, it.startMs, amount = it.distanceM!!) }
    val byId = shown.associateBy { it.id }
    logs.filter { (it.reps ?: 0) > 0 && it.activityId in byId }.sortedBy { byId.getValue(it.activityId).startMs }.groupBy { it.exercise }.toSortedMap().forEach { (exercise, sets) ->
        val s = sets.maxWith(compareBy<SetLog> { it.weightKg ?: 0.0 }.thenBy { it.reps!! }.thenByDescending { byId.getValue(it.activityId).startMs })
        out += Best("Erősítés", exercise, (s.weightKg?.takeIf { it > 0 }?.let { "${fmtKg(it)} × ${s.reps}" } ?: "${s.reps} ism."), s.activityId, byId.getValue(s.activityId).startMs)
    }
    return out
}

/**
 * Amit ez az edzés megdöntött, a korábbi értékkel. Amiből eddig nem volt, az még nem rekord. Ha egy útvonal nélküli korábbi edzés jobb lehetett,
 * inkább nem állítjuk: futásnál ha az átlagtempója legfeljebb 10%-kal lassabb, távnál ha az óra becslése hosszabb.
 */
fun newRecords(id: Long, activities: List<Activity>, logs: List<SetLog>, known: List<Best> = emptyList(), track: (Activity) -> List<TrackPoint>): List<Pair<Best, Best>> {
    val cache = mutableMapOf<Long, List<TrackPoint>>()
    val cached = { a: Activity -> cache.getOrPut(a.id) { track(a) } }
    val before = withKnown(records(activities.filter { it.id != id }, logs, cached), known).associateBy { it.label }
    val sport = activities.firstOrNull { it.id == id }?.sport
    val unknown = activities.filter { it.id != id && !it.hidden && !it.estimated && it.sport == sport && (it.distanceM ?: 0.0) > 0 && !cached(it).hasRoute() }
    fun doubtful(b: Best) = when (b.group) {
        "Futás" -> (b.label.substringBefore(' ').toInt() * 1000.0).let { m -> unknown.any { it.distanceM!! >= m * 0.99 && it.durationS * m / it.distanceM * 0.9 < b.amount } }
        "Táv" -> unknown.any { it.distanceM!! >= b.amount }
        else -> false
    }
    return records(activities, logs, cached).filter { it.activityId == id && !doubtful(it) }.mapNotNull { now -> before[now.label]?.takeIf { it !in known || beats(now, it) }?.let { now to it } }
}

private fun recordClock(s: Int) = if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s % 3600 / 60, s % 60) else "%d:%02d".format(s / 60, s % 60)

private fun beats(a: Best, b: Best) = if (a.group == "Futás") a.amount < b.amount else a.amount > b.amount

/** A telefonon lévő edzések rekordjai a régről ismert eredményekkel együtt: mindenből a jobbik. */
fun withKnown(best: List<Best>, known: List<Best>): List<Best> {
    val better = known.filter { k -> best.firstOrNull { it.label == k.label }?.let { beats(k, it) } ?: true }
    val labels = better.map { it.label }.toSet()
    return (best.filter { it.label !in labels } + better).sortedWith(compareBy({ listOf("Futás", "Táv", "Erősítés").indexOf(it.group) }, { if (it.group == "Futás") it.amount else 0.0 }))
}
