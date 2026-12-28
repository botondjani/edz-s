package hu.edzes.model

import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp

/** Hőtérkép: a rács bal felső sarkától soronként az ott töltött idő, 0 és 1 közé arányítva. */
class Heat(val north: Double, val west: Double, val south: Double, val east: Double, val cols: Int, val rows: Int, val values: FloatArray)

/** Hol mennyi időt töltöttél, a GPS-pontokból (idő ms, szélesség, hosszúság), 6 méteres elmosással (kb. a GPS pontossága). */
fun heatmap(points: List<Triple<Long, Double, Double>>): Heat? {
    if (points.size < 2) return null
    val mLat = 111_320.0
    val mLon = mLat * cos(Math.toRadians(points[0].second))
    val pad = 20.0
    val north = points.maxOf { it.second } + pad / mLat
    val south = points.minOf { it.second } - pad / mLat
    val west = points.minOf { it.third } - pad / mLon
    val east = points.maxOf { it.third } + pad / mLon
    val cell = maxOf(3.0, (north - south) * mLat / 400, (east - west) * mLon / 400)   // hosszú útvonalnál durvább rács
    val cols = ceil((east - west) * mLon / cell).toInt()
    val rows = ceil((north - south) * mLat / cell).toInt()
    val sigma = maxOf(6.0 / cell, 1.0)
    val grid = DoubleArray(cols * rows)
    points.zipWithNext { p, next ->
        val ms = (next.first - p.first).coerceIn(0, 30_000)   // szünetnél, kihagyásnál legfeljebb 30 mp számít
        val cx = ((p.third - west) * mLon / cell).toInt()
        val cy = ((north - p.second) * mLat / cell).toInt()
        for (dy in -6..6) for (dx in -6..6) {
            val x = cx + dx; val y = cy + dy
            if (x in 0 until cols && y in 0 until rows) grid[y * cols + x] += ms * exp(-(dx * dx + dy * dy) / (2 * sigma * sigma))
        }
    }
    // A legforróbb 1% egyformán telített, különben egyetlen álló perc (pl. a padnál) elnyomná a többit.
    val used = grid.filter { it > 0 }.sorted().ifEmpty { return null }
    val top = used[(used.size * 0.99).toInt().coerceAtMost(used.size - 1)]
    return Heat(north, west, south, east, cols, rows, FloatArray(grid.size) { (grid[it] / top).coerceAtMost(1.0).toFloat() })
}
