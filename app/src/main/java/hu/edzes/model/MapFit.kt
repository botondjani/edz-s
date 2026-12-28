package hu.edzes.model

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.tan

/** A térkép kivágása: nagyítási szint, egy csempe mérete és a kivágás bal felső sarka képpontban (a teljes világtérképen). */
class MapFit(val zoom: Int, val tilePx: Double, private val left: Double, private val top: Double) {
    private val world = tilePx * (1 shl zoom)

    fun x(lon: Double) = lonFraction(lon) * world - left
    fun y(lat: Double) = latFraction(lat) * world - top
    fun tileX(x: Int) = x * tilePx - left
    fun tileY(y: Int) = y * tilePx - top

    /** A w × h képpontos kivágást lefedő csempék. */
    fun tiles(w: Double, h: Double): List<Pair<Int, Int>> {
        val last = (1 shl zoom) - 1
        fun range(from: Double, size: Double) = floor(from / tilePx).toInt().coerceIn(0, last)..floor((from + size) / tilePx).toInt().coerceIn(0, last)
        return range(left, w).flatMap { x -> range(top, h).map { x to it } }
    }
}

private fun lonFraction(lon: Double) = (lon + 180) / 360
private fun latFraction(lat: Double) = Math.toRadians(lat).let { (1 - ln(tan(it) + 1 / cos(it)) / PI) / 2 }

/** Középre igazítva úgy nagyít, hogy az egész útvonal pad margóval elférjen. minTile: ennél kisebbre nem kicsinyítünk egy csempét. */
fun fitMap(points: List<Pair<Double, Double>>, w: Double, h: Double, pad: Double, minTile: Double, maxZoom: Int = 18): MapFit {
    val x0 = lonFraction(points.minOf { it.second }); val x1 = lonFraction(points.maxOf { it.second })
    val y0 = latFraction(points.maxOf { it.first }); val y1 = latFraction(points.minOf { it.first })
    val fit = minOf((w - 2 * pad) / (x1 - x0).coerceAtLeast(1e-9), (h - 2 * pad) / (y1 - y0).coerceAtLeast(1e-9))
    val world = fit.coerceIn(minTile, minTile * (1 shl maxZoom))   // egészen rövid útvonalnál sem nagyítunk a háztömb alá
    val zoom = floor(log2(world / minTile)).toInt()
    return MapFit(zoom, world / (1 shl zoom), (x0 + x1) / 2 * world - w / 2, (y0 + y1) / 2 * world - h / 2)
}
