package hu.edzes.sync

import hu.edzes.model.haversineM
import java.time.Instant

data class TrackPoint(val timeMs: Long, val lat: Double? = null, val lon: Double? = null, val altM: Double? = null, val hr: Int? = null)

/** GPS pontok és pulzusminták összefésülése: minden GPS pont a legutóbbi (max. 30 mp-es) pulzust kapja. */
fun mergePoints(route: List<TrackPoint>, hr: List<TrackPoint>): List<TrackPoint> {
    if (route.isEmpty()) return hr.sortedBy { it.timeMs }
    val sorted = hr.sortedBy { it.timeMs }
    var i = 0
    return route.sortedBy { it.timeMs }.map { p ->
        while (i + 1 < sorted.size && sorted[i + 1].timeMs <= p.timeMs) i++
        val s = sorted.getOrNull(i)?.takeIf { it.timeMs <= p.timeMs && p.timeMs - it.timeMs <= 30_000 }
        p.copy(hr = s?.hr)
    }
}

/**
 * A körök határai az óra szerinti szakaszkezdetekből és -végekből: a szakaszok közti rész (pihenő) is külön kör.
 * Üres (pont nélküli) kör nem lehet, az beleolvad az előzőbe.
 */
fun lapWindows(startMs: Long, points: List<TrackPoint>, segments: List<Pair<Long, Long>>): List<Pair<Long, Long>> {
    if (points.isEmpty()) return emptyList()
    val endMs = points.last().timeMs
    val out = mutableListOf(startMs)
    for (cut in segments.flatMap { listOf(it.first, it.second) }.sorted())
        if (points.any { it.timeMs in out.last() until cut } && points.any { it.timeMs > cut }) out += cut
    return out.zip(out.drop(1) + (endMs + 1))
}

/** TCX fájl a Strava feltöltéshez, szakaszonként egy körrel. GPS nélküli edzésnél az ismert össztávot egyenletesen osztja el a pontokon. */
fun buildTcx(
    sport: String, startMs: Long, durationS: Int, distanceM: Double?, calories: Int?, points: List<TrackPoint>,
    segments: List<Pair<Long, Long>> = emptyList(),
): String {
    val tcxSport = when (sport) { "run" -> "Running"; "bike", "indoor" -> "Biking"; else -> "Other" }
    val spread = distanceM?.takeIf { points.none { p -> p.lat != null } }
    fun spreadAt(ms: Long) = spread!! * ((ms - startMs) / 1000.0 / durationS).coerceIn(0.0, 1.0)
    val laps = lapWindows(startMs, points, segments)
    val sb = StringBuilder()
    sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
    sb.append("<TrainingCenterDatabase xmlns=\"http://www.garmin.com/xmlschemas/TrainingCenterDatabase/v2\">\n")
    sb.append("<Activities><Activity Sport=\"$tcxSport\"><Id>${Instant.ofEpochMilli(startMs)}</Id>\n")
    var before: TrackPoint? = null   // az előző kör utolsó pontja, hogy a határon se vesszen el táv
    laps.forEachIndexed { i, (from, to) ->
        val inLap = points.filter { it.timeMs in from until to }
        val single = laps.size == 1
        val meters = when {
            single -> distanceM ?: 0.0
            spread != null && durationS > 0 -> spreadAt(to) - spreadAt(from)
            else -> (listOfNotNull(before) + inLap).filter { it.lat != null && it.lon != null }
                .zipWithNext { a, b -> haversineM(a.lat!!, a.lon!!, b.lat!!, b.lon!!) }.sum()
        }
        before = inLap.lastOrNull { it.lat != null } ?: before
        sb.append("<Lap StartTime=\"${Instant.ofEpochMilli(from)}\">")
        sb.append("<TotalTimeSeconds>${if (single) durationS else (to - from) / 1000}</TotalTimeSeconds><DistanceMeters>$meters</DistanceMeters>")
        sb.append("<Calories>${if (i == 0) calories ?: 0 else 0}</Calories><Intensity>Active</Intensity><TriggerMethod>Manual</TriggerMethod>\n<Track>\n")
        for (p in inLap) {
            sb.append("<Trackpoint><Time>${Instant.ofEpochMilli(p.timeMs)}</Time>")
            if (p.lat != null && p.lon != null)
                sb.append("<Position><LatitudeDegrees>${p.lat}</LatitudeDegrees><LongitudeDegrees>${p.lon}</LongitudeDegrees></Position>")
            p.altM?.let { sb.append("<AltitudeMeters>$it</AltitudeMeters>") }
            if (spread != null && durationS > 0) sb.append("<DistanceMeters>${spreadAt(p.timeMs)}</DistanceMeters>")
            p.hr?.let { sb.append("<HeartRateBpm><Value>$it</Value></HeartRateBpm>") }
            sb.append("</Trackpoint>\n")
        }
        sb.append("</Track></Lap>\n")
    }
    sb.append("</Activity></Activities></TrainingCenterDatabase>\n")
    return sb.toString()
}
