package hu.edzes.model

import hu.edzes.sync.TrackPoint
import kotlinx.serialization.Serializable
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import java.io.InputStream
import java.io.StringReader
import javax.xml.parsers.SAXParserFactory
import kotlin.math.ceil
import kotlin.math.roundToInt

/** m: a túra elejétől mért út méterben. */
@Serializable
data class TourPoint(val lat: Double, val lon: Double, val ele: Double, val m: Double)

class Climb(val fromM: Double, val toM: Double, val grade: Double)

/** Valódi útvonal, amin a görgőn végig lehet menni, akár több részletben. */
@Serializable
data class Tour(val id: String, val name: String, val points: List<TourPoint>, val doneM: Double = 0.0, val finished: Int = 0) {
    val lengthM get() = points.last().m

    fun at(m: Double): TourPoint {
        val i = points.binarySearchBy(m) { it.m }.let { if (it >= 0) it else -it - 1 }.coerceIn(1, points.lastIndex)
        val a = points[i - 1]
        val b = points[i]
        val t = ((m - a.m) / (b.m - a.m)).coerceIn(0.0, 1.0)
        return TourPoint(a.lat + t * (b.lat - a.lat), a.lon + t * (b.lon - a.lon), a.ele + t * (b.ele - a.ele), a.m + t * (b.m - a.m))
    }

    /** Az előttünk lévő 200 méter átlagos emelkedője százalékban. */
    fun grade(m: Double): Double {
        val to = (m + 200).coerceAtMost(lengthM)
        val from = (to - 200).coerceAtLeast(0.0)
        return if (to - from < 1) 0.0 else ((at(to).ele - at(from).ele) / (to - from) * 100).coerceIn(-15.0, 15.0)
    }

    /** Legalább 300 m hosszú, 3%-nál meredekebb szakaszok. */
    val climbs: List<Climb> by lazy {
        val out = mutableListOf<Climb>()
        var start: TourPoint? = null
        for (p in points) {
            val steep = p.m < lengthM - 1 && grade(p.m) >= 3
            if (steep && start == null) start = p
            val from = start
            if (!steep && from != null) {
                if (p.m - from.m >= 300) out += Climb(from.m, p.m, (p.ele - from.ele) / (p.m - from.m) * 100)
                start = null
            }
        }
        out
    }

    fun gain(from: Double = 0.0, to: Double = lengthM): Double =
        elevationGain(listOf(at(from).ele) + points.filter { it.m > from && it.m < to }.map { it.ele } + at(to).ele)
}

/** Összes emelkedés; a 2 méternél kisebb hullámzás (fel és le is) mérési zajnak számít. */
fun elevationGain(alts: List<Double>): Double {
    var gain = 0.0
    var base = alts.firstOrNull() ?: return 0.0
    for (a in alts) if (a - base >= 2) { gain += a - base; base = a } else if (base - a >= 2) base = a
    return gain
}

/** Túra a nyers pontokból: 50 méterenként egy pont, kisimított magassággal. null, ha nincs legalább 1 km útvonal. */
fun buildTour(id: String, name: String, raw: List<TrackPoint>): Tour? {
    val p = raw.filter { it.lat != null && it.lon != null }
    if (p.size < 2) return null
    var lastAlt = p.firstNotNullOfOrNull { it.altM } ?: 0.0
    var m = 0.0
    val line = mutableListOf(TourPoint(p[0].lat!!, p[0].lon!!, lastAlt, 0.0))
    for (i in 1 until p.size) {
        val d = haversineM(p[i - 1].lat!!, p[i - 1].lon!!, p[i].lat!!, p[i].lon!!)
        p[i].altM?.let { lastAlt = it }
        m += d
        if (d > 0) line += TourPoint(p[i].lat!!, p[i].lon!!, lastAlt, m)
    }
    if (m < 1000) return null
    val dense = Tour(id, name, line)
    val count = ceil(m / 50).toInt()
    val even = (0..count).map { dense.at(m * it / count) }
    return dense.copy(points = even.mapIndexed { i, t -> t.copy(ele = even.subList(maxOf(0, i - 3), minOf(even.size, i + 4)).map { it.ele }.average()) })
}

/** GPX: a nyomvonal (vagy útvonalterv) pontjai és a neve. */
fun parseGpx(input: InputStream): Pair<String?, List<TrackPoint>> {
    val track = mutableListOf<TrackPoint>()
    val route = mutableListOf<TrackPoint>()
    var name: String? = null
    val text = StringBuilder()
    var open: TrackPoint? = null
    SAXParserFactory.newInstance().newSAXParser().parse(input, object : DefaultHandler() {
        // Külső hivatkozást (DTD, entitás) nem töltünk le egy idegen fájl kedvéért.
        override fun resolveEntity(publicId: String?, systemId: String?) = InputSource(StringReader(""))
        override fun startElement(uri: String?, localName: String?, q: String, a: Attributes) {
            text.setLength(0)
            if (tag(q) == "trkpt" || tag(q) == "rtept") open = TrackPoint(0, a.getValue("lat").toDouble(), a.getValue("lon").toDouble())
        }
        override fun characters(ch: CharArray, start: Int, length: Int) { text.append(ch, start, length) }
        override fun endElement(uri: String?, localName: String?, q: String) {
            when (tag(q)) {
                "ele" -> open = open?.copy(altM = text.toString().trim().toDoubleOrNull())
                "name" -> if (open == null && name == null) name = text.toString().trim().ifEmpty { null }
                "trkpt" -> { open?.let { track += it }; open = null }
                "rtept" -> { open?.let { route += it }; open = null }
            }
        }
        private fun tag(q: String) = q.substringAfter(':')
    })
    return name to track.ifEmpty { route }
}

fun Tour.progress() = "${kmText(doneM)} / ${kmText(lengthM)} km" + if (finished > 0) " · $finished× teljesítve" else ""
fun kmText(m: Double) = "%.1f".format(m / 1000).replace('.', ',')
fun Climb.describe() = "${grade.roundToInt()} százalék, " + ((toM - fromM) / 50).roundToInt().let { if (it >= 20) "${kmText(it * 50.0)} kilométer" else "${it * 50} méter" }
