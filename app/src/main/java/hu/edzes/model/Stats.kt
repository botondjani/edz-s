package hu.edzes.model

import hu.edzes.data.Activity
import hu.edzes.data.Feedback
import hu.edzes.data.Planned
import hu.edzes.data.SetLog
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.min

/**
 * A zónák alsó határa a max pulzus százalékában (Z1..Z5). 200-as max pulzusnál: 100, 130, 156, 170, 184.
 * Valódi futásokhoz igazítva: Z2 teteje az, amit hosszan, könnyen lehet tartani, Z4 közepe a kb. egyórás versenytempó pulzusa.
 */
private val ZONE_FROM = listOf(50, 65, 78, 85, 92)

/** A zóna alsó határa bpm-ben. */
fun zoneFrom(zone: Int, maxHr: Int): Int = (ZONE_FROM[zone - 1] * maxHr + 99) / 100

/** Pulzuszóna a max pulzushoz mérve; 0 = Z1 alatt. */
fun zoneOf(bpm: Int, maxHr: Int): Int = (5 downTo 1).firstOrNull { bpm >= zoneFrom(it, maxHr) } ?: 0

/** Célzóna a szövegből ("Z4, 4:30/km" -> 4). */
fun targetZone(text: String?): Int? =
    text?.let { Regex("\\bZ([1-5])\\b", RegexOption.IGNORE_CASE).find(it) }?.groupValues?.get(1)?.toInt()

/** Céltempó (mp/km) a szövegből: "6:45–7:00/km" -> 405..420, "4:30/km" -> 270..270. */
fun targetPace(text: String?): IntRange? {
    val m = text?.let { Regex("(\\d{1,2}):(\\d\\d)(?:\\s*[–-]\\s*(\\d{1,2}):(\\d\\d))?\\s*(?:/|perc/)\\s*km").find(it) } ?: return null
    fun s(i: Int) = m.groupValues[i].toIntOrNull()?.let { it * 60 + m.groupValues[i + 1].toInt() }
    val a = s(1)!!
    val b = s(3) ?: a
    return minOf(a, b)..maxOf(a, b)
}

/**
 * Pulzus-hisztogram 5-ös bpm sávokban: "140:320,145:95" = 320 mp 140–144 között.
 * Így a zónaidők bármikor újraszámolhatók, ha a max pulzus beállítása változik.
 */
fun hrHistogram(samples: List<Pair<Long, Int>>): String? {
    val sorted = samples.sortedBy { it.first }
    val ms = sortedMapOf<Int, Long>()
    for (i in 0 until sorted.size - 1) {
        val bucket = sorted[i].second / 5 * 5
        ms[bucket] = (ms[bucket] ?: 0) + min(sorted[i + 1].first - sorted[i].first, 30_000)   // kihagyásnál max 30 mp számít
    }
    return ms.filterValues { it >= 1000 }.entries.joinToString(",") { "${it.key}:${it.value / 1000}" }.ifEmpty { null }
}

/** Átlagpulzus a hisztogramból. A Health Connect összesítője üres, ha az edzést és a pulzust más app írta (pl. Strava és Fitbit). */
fun histAvg(hist: String): Int? {
    val parts = hist.split(',').map { part -> part.split(':').map { it.toInt() } }
    val total = parts.sumOf { it[1] }
    return if (total == 0) null else parts.sumOf { (it[0] + 2) * it[1] } / total
}

/** Zónánként töltött másodpercek (index = zóna, 0 = Z1 alatt). */
fun zoneSeconds(hist: String?, maxHr: Int): IntArray? {
    if (hist.isNullOrEmpty()) return null
    val out = IntArray(6)
    for (part in hist.split(',')) {
        val (bpm, sec) = part.split(':').map { it.toInt() }
        out[zoneOf(bpm + 2, maxHr)] += sec
    }
    return out
}

/**
 * Edzésterhelés: zónákban töltött percek zónaszámmal súlyozva (Z1 alatt 0,5).
 * Erősítésnél a pulzus nem mutatja a valódi terhelést, ezért ott a perc × az értékelt nehézség (1–5) számít, ha van.
 * Részletes pulzus nélkül az átlagpulzus zónájával, pulzus nélkül közepes (2-es) intenzitással számol.
 */
fun trainingLoad(a: Activity, maxHr: Int?, difficulty: Int? = null): Double {
    val minutes = a.durationS / 60.0
    if (!isCardio(a.sport) && difficulty != null) return minutes * difficulty
    if (maxHr == null) return minutes * 2
    zoneSeconds(a.hrHist, maxHr)?.let { z -> return z.withIndex().sumOf { (zone, s) -> s / 60.0 * if (zone == 0) 0.5 else zone.toDouble() } }
    return minutes * (a.avgHr?.let { maxOf(zoneOf(it, maxHr), 1) } ?: 2)
}

/** Edzettség (42 napos) és fáradtság (7 napos) a napi terhelések exponenciális átlagából; forma = a kettő különbsége. */
class Form(val fitness: Double, val fatigue: Double) {
    val form get() = fitness - fatigue

    /** A forma egy szóban és egy mondatban, az edzettség százalékában mérve (elterjedt sávok: −30, −10, +5%). */
    val label: Pair<String, String> get() = (form / fitness.coerceAtLeast(1.0) * 100).let {
        when {
            it < -30 -> "Fáradt" to "A mostani terhelésed jóval a megszokott fölött van, ideje könnyebb napot tartani."
            it < -10 -> "Épülsz" to "A megszokottnál kicsit többet edzel, ettől fejlődsz."
            it <= 5 -> "Egyensúlyban" to "Nagyjából annyit edzel, amennyihez hozzászoktál."
            else -> "Pihent" to "Kevesebbet edzel a megszokottnál. Verseny előtt ez az ideális."
        }
    }
}

fun formSeries(dailyLoad: List<Double>): List<Form> {
    var fitness = 0.0
    var fatigue = 0.0
    return dailyLoad.map { load ->
        fitness += (load - fitness) / 42
        fatigue += (load - fatigue) / 7
        Form(fitness, fatigue)
    }
}

/** Kilométerenkénti (kerékpárnál 5 km-enkénti) részidők a megtett táv és az eltelt edzésidő alapján. */
class Splits(val splitM: Int, done: List<Int> = emptyList(), lastMs: Long = 0L) {
    val times = done.toMutableList()   // másodperc szakaszonként
    var lastMs = lastMs; private set

    /** Az új részidő másodpercben, ha most lépte át a következő szakaszhatárt. */
    fun update(totalDistM: Double, totalMs: Long): Int? {
        if (totalDistM < (times.size + 1) * splitM.toDouble()) return null
        val s = ((totalMs - lastMs) / 1000).toInt()
        lastMs = totalMs
        times += s
        return s
    }

    /** A befejezéskor még le nem zárt utolsó szakasz (táv, idő), ha legalább 100 m. */
    fun rest(totalDistM: Double, totalMs: Long): Pair<Double, Int>? =
        (totalDistM - times.size * splitM.toDouble()).takeIf { it >= 100 }?.let { it to ((totalMs - lastMs) / 1000).toInt() }
}

/** Eltérés a céltól: a pulzuscél az erősebb, a tempó akkor vezet, ha nincs pulzuscél vagy épp nincs élő pulzus. */
enum class Drift(val text: String, val afterMs: Long) {
    HR_HIGH("Magas a pulzus, lassíts", 15_000), HR_LOW("Alacsony a pulzus, gyorsíts", 15_000),
    TOO_FAST("Túl gyors, lassíts egy kicsit", 20_000), TOO_SLOW("Lassú, gyorsíts egy kicsit", 20_000),
}

const val PACE_TOLERANCE_S = 10

fun drift(zone: Int?, targetZone: Int?, pace: Int?, targetPace: IntRange?): Drift? = when {
    targetZone != null && zone != null -> when {
        zone > targetZone -> Drift.HR_HIGH
        // Könnyű (Z1–Z2) edzésen az alacsony pulzus nem hiba: ott nem hajszolunk senkit.
        zone < targetZone && targetZone > 2 -> Drift.HR_LOW
        else -> null
    }
    targetPace != null && pace != null -> when {
        pace < targetPace.first - PACE_TOLERANCE_S -> Drift.TOO_FAST
        pace > targetPace.last + PACE_TOLERANCE_S -> Drift.TOO_SLOW
        else -> null
    }
    else -> null
}

/** Ennyi százalék emelkedőtől vagy lejtőtől nem a síkra szóló tempót kérjük számon. */
const val HILL_PERCENT = 2.0

/**
 * Amikor a tempótól való eltérés rendben van: emelkedőn lassabb, lejtőn gyorsabb vagy. Folyamatos futásnál (steady)
 * a pulzus is dönt: Z2-től már dolgozol, ott nem sürgetünk. Résztávnál a tempó a feladat, ott csak a terep számít.
 */
fun Drift.excused(slope: Double?, zone: Int?, steady: Boolean): Boolean = when (this) {
    Drift.TOO_SLOW -> (slope ?: 0.0) >= HILL_PERCENT || steady && (zone ?: 0) >= 2
    Drift.TOO_FAST -> (slope ?: 0.0) <= -HILL_PERCENT
    else -> false
}

/**
 * Folyamatos futás-e ez a szakasz, vagy résztáv, ahol a tempó a feladat. Résztáv az, ami a terv céltempói közül a leggyorsabb,
 * és a terv idejének legfeljebb a fele (a bemelegítés és a hosszú, könnyű rész így folyamatosnak számít).
 */
fun isSteady(step: Step?, steps: List<Step>): Boolean {
    val pace = targetPace(step?.info)?.first ?: return true
    fun seconds(s: Step) = s.durationS ?: ((s.distanceM ?: 0) * (targetPace(s.info)?.first ?: 360) / 1000)
    return pace > steps.mapNotNull { targetPace(it.info)?.first }.min() || seconds(step!!) * 2 > steps.sumOf(::seconds)
}

/** Meredekség százalékban (táv m, magasság m) pontokból; egyenest illeszt, mert a GPS-magasság pontonként ugrál. Null, ha 50 m-nél rövidebb. */
fun slopePercent(points: List<Pair<Double, Double>>): Double? {
    if (points.size < 5 || points.last().first - points.first().first < 50) return null
    val d = points.map { it.first }.average()
    val h = points.map { it.second }.average()
    return 100 * points.sumOf { (it.first - d) * (it.second - h) } / points.sumOf { (it.first - d) * (it.first - d) }
}

/** Csak tartós eltérésnél szól. A lépés első 45 mp-ében türelmes (a pulzus és a GPS-tempó késve követ). */
class Coach {
    private var since: Pair<Drift, Long>? = null
    private var lastAlert = -60_000L

    fun check(nowMs: Long, stepMs: Long, drift: Drift?): String? {
        if (drift == null || stepMs < 45_000) { since = null; return null }
        val from = since?.takeIf { it.first == drift }?.second ?: nowMs.also { since = drift to it }
        if (nowMs - from < drift.afterMs || nowMs - lastAlert < 45_000) return null
        lastAlert = nowMs
        return drift.text
    }
}

/** Két GPS pont távolsága méterben. */
fun haversineM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val dLat = Math.toRadians(lat2 - lat1)
    val dLon = Math.toRadians(lon2 - lon1)
    val a = Math.sin(dLat / 2).let { it * it } + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * Math.sin(dLon / 2).let { it * it }
    return 6_371_000 * 2 * Math.asin(Math.sqrt(a))
}

/** Tempó (mp/km) kb. 30 mp-es ablakokban a GPS pontokból: (idő ms, szélesség, hosszúság). Az álló szakaszok kimaradnak. */
fun paceSeries(points: List<Triple<Long, Double, Double>>): List<Pair<Long, Float>> {
    val out = mutableListOf<Pair<Long, Float>>()
    var start = 0
    var dist = 0.0
    for (i in 1 until points.size) {
        dist += haversineM(points[i - 1].second, points[i - 1].third, points[i].second, points[i].third)
        val ms = points[i].first - points[start].first
        if (ms >= 30_000) {
            if (dist >= 15) out += (points[start].first + ms / 2) to (ms / dist).toFloat()
            start = i; dist = 0.0
        }
    }
    return out
}

fun dayOfMs(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()
fun LocalDate.monday(): LocalDate = with(DayOfWeek.MONDAY)

private fun clock(s: Int) = if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s % 3600 / 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
private fun km(m: Double) = "%.2f km".format(m / 1000).replace('.', ',')

/** A sorozatok / részidők szövegesen, gyakorlatonként egy sor. */
fun describe(logs: List<SetLog>): String = logs.groupBy { it.exercise }.entries.joinToString("\n") { (exercise, sets) ->
    "$exercise: " + sets.joinToString(", ") { s ->
        when {
            s.distanceM != null && s.durationS != null -> "${fmtMeters(s.distanceM.toInt())} ${clock(s.durationS)}"
            s.durationS != null -> fmtSecs(s.durationS)
            s.weightKg != null -> "${s.reps}×${fmtKg(s.weightKg)}"
            else -> "${s.reps} ism."
        }
    }
}

/** Elemzésre kész edzésnapló Markdownban (Claude-nak megosztáshoz): heti összesítő, edzések részletesen, terv. */
fun trainingReport(
    activities: List<Activity>, logs: Map<Long, List<SetLog>>, planned: List<Planned>, maxHr: Int?, today: LocalDate, weeks: Int,
    feedback: Map<Long, Feedback> = emptyMap(),
): String {
    val from = today.monday().minusWeeks(weeks - 1L)
    val acts = activities.filter { !it.hidden && dayOfMs(it.startMs) >= from }.sortedBy { it.startMs }
    val sb = StringBuilder("# Edzésnapló — utolsó $weeks hét ($from – $today)\n\n")
    sb.append("Max pulzus: ${maxHr ?: "nincs megadva"}. Zónák alsó határa: ${maxHr?.let { m -> (1..5).joinToString(", ") { "Z$it ${zoneFrom(it, m)}" } } ?: "–"}.\n")
    sb.append("Terhelés = zónákban töltött percek zónaszámmal súlyozva, erősítésnél perc × nehézség.\n\n## Heti összesítő\n\n")
    sb.append("| Hét kezdete | Edzés | Idő | Futás | Kerékpár | Úszás | Terhelés | Terv teljesítve |\n|---|---|---|---|---|---|---|---|\n")
    for (w in 0 until weeks) {
        val start = from.plusWeeks(w.toLong())
        val week = acts.filter { dayOfMs(it.startMs).monday() == start }
        val plans = planned.filter { LocalDate.ofEpochDay(it.date).monday() == start }
        fun dist(sport: String) = km(week.filter { it.sport == sport }.sumOf { it.distanceM ?: 0.0 })
        sb.append("| $start | ${week.size} | ${clock(week.sumOf { it.durationS })} | ${dist("run")} | ${dist("bike")} | ${dist("swim")} | ")
        sb.append("${week.sumOf { trainingLoad(it, maxHr, feedback[it.id]?.difficulty) }.toInt()} | ${plans.count { it.status == "DONE" }}/${plans.size} |\n")
    }
    sb.append("\n## Edzések\n")
    for (a in acts) {
        sb.append("\n### ${dayOfMs(a.startMs)} — ${sportName(a.sport)}: ${a.title}\n")
        val parts = mutableListOf("idő ${clock(a.durationS)}")
        a.distanceM?.let {
            parts += "táv ${km(it)}" + if (a.estimated) " (becsült)" else ""
            if (it > 0 && hasPace(a.sport) && !isRide(a.sport)) parts += if (a.sport == "swim") "tempó ${clock((a.durationS / (it / 100)).toInt())}/100 m" else "tempó ${clock((a.durationS / (it / 1000)).toInt())}/km"
            if (it > 0 && isRide(a.sport)) parts += "%.1f km/h".format(it / 1000 / (a.durationS / 3600.0))
        }
        a.elevM?.takeIf { it > 0 }?.let { parts += "emelkedés ${it.toInt()} m" }
        a.tour?.let { parts += "virtuális túra: $it" }
        a.avgHr?.let { parts += "átlagpulzus $it" }
        a.calories?.let { parts += "$it kcal" }
        sb.append("- ${parts.joinToString(", ")}\n")
        maxHr?.let { zoneSeconds(a.hrHist, it) }?.let { z ->
            sb.append("- zónaidők: " + (1..5).filter { z[it] >= 30 }.joinToString(", ") { "Z$it ${clock(z[it])}" } + "\n")
        }
        feedback[a.id]?.let { sb.append("- nehézség ${it.difficulty}/5" + (it.note?.let { n -> ": $n" } ?: "") + "\n") }
        logs[a.id]?.takeIf { it.isNotEmpty() }?.let { sb.append(describe(it).lines().joinToString("\n") { l -> "- $l" } + "\n") }
    }
    val upcoming = planned.filter { it.date >= today.toEpochDay() && it.status == "PLANNED" }.sortedBy { it.date }.take(30)
    if (upcoming.isNotEmpty()) {
        sb.append("\n## Következő tervezett edzések\n\n")
        for (p in upcoming) {
            val w = runCatching { kotlinx.serialization.json.Json.decodeFromString<Workout>(p.workoutJson) }.getOrNull()
            sb.append("- ${LocalDate.ofEpochDay(p.date)} — ${sportName(p.sport)}: ${p.title}" + (w?.summary()?.joinToString("; ")?.let { " ($it)" } ?: "") + "\n")
        }
    }
    val missed = planned.filter { LocalDate.ofEpochDay(it.date) >= from && it.date < today.toEpochDay() && it.status != "DONE" }
    if (missed.isNotEmpty()) {
        sb.append("\n## Kihagyott / el nem végzett tervek\n\n")
        missed.forEach { sb.append("- ${LocalDate.ofEpochDay(it.date)} — ${sportName(it.sport)}: ${it.title}\n") }
    }
    return sb.toString()
}

val DAY_LETTERS = listOf("H", "K", "Sze", "Cs", "P", "Szo", "V")

class DayMark(val sport: String?, val done: Boolean)

/** A hét összesítője a főképernyőhöz és a widgethez. */
class WeekSummary(val days: List<DayMark>, val progress: String, val totals: String, val time: String)

fun weekSummary(planned: List<Planned>, activities: List<Activity>, today: LocalDate): WeekSummary {
    val monday = today.monday()
    val plans = planned.filter { it.status != "SKIPPED" && LocalDate.ofEpochDay(it.date).monday() == monday }
    val acts = activities.filter { !it.hidden && dayOfMs(it.startMs).monday() == monday }.sortedBy { it.startMs }
    val days = (0L..6L).map { i ->
        val day = monday.plusDays(i)
        val open = plans.firstOrNull { it.date == day.toEpochDay() && it.status != "DONE" }
        val done = acts.lastOrNull { dayOfMs(it.startMs) == day }?.sport ?: plans.firstOrNull { it.date == day.toEpochDay() && it.status == "DONE" }?.sport
        if (done != null) DayMark(done, true) else DayMark(open?.sport, false)
    }
    val minutes = acts.sumOf { it.durationS } / 60
    val time = if (minutes >= 60) "${minutes / 60} ó ${minutes % 60} p" else "$minutes p"
    return WeekSummary(
        days,
        if (plans.isEmpty()) "${acts.size} edzés" else "${plans.count { it.status == "DONE" }}/${plans.size} a tervből",
        if (acts.isEmpty()) "Ezen a héten még nem edzettél" else (listOf(time) + listOf("swim" to "úszás", "bike" to "bringa", "run" to "futás").mapNotNull { (sport, name) ->
            acts.filter { it.sport == sport }.sumOf { it.distanceM ?: 0.0 }.takeIf { it > 0 }?.let { "$name ${km(it)}" }
        }).joinToString(" · "),
        if (acts.isEmpty()) "ezen a héten" else time,
    )
}
