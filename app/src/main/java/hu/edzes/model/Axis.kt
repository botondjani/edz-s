package hu.edzes.model

import kotlin.math.ceil
import kotlin.math.floor

/** Egy diagram tengelye: kerek beosztás, ami az összes értéket lefedi. */
data class Axis(val lo: Double, val hi: Double, val ticks: List<Double>)

/** A lehetséges lépésközök: 0,1; 0,2; 0,5; 1; 2; 5; 10 … */
val DECIMAL_STEPS = listOf(0.1, 1.0, 10.0, 100.0, 1000.0, 10_000.0).flatMap { listOf(it, it * 2, it * 5) }
/** Tempóhoz, másodpercben. */
val PACE_STEPS = listOf(5.0, 10.0, 15.0, 30.0, 60.0, 120.0, 300.0, 600.0)
/** Edzésidőhöz, másodpercben: negyedórától 10 óráig. */
val HOUR_STEPS = listOf(900.0, 1800.0, 3600.0, 7200.0, 18_000.0, 36_000.0)

/** A legkisebb lépésköz, amivel legfeljebb négy köz kell az értékek közé. */
private fun step(span: Double, steps: List<Double>) = steps.firstOrNull { span / it <= 4 } ?: steps.last()

fun axis(lo: Double, hi: Double, steps: List<Double> = DECIMAL_STEPS): Axis {
    val s = step(hi - lo, steps)
    val from = floor(lo / s + 1e-9).toInt()
    val to = ceil(hi / s - 1e-9).toInt().coerceAtLeast(from + 1)
    return Axis(from * s, to * s, (from..to).map { it * s })
}

/** Kerek percek az edzés időtengelyén, 0-tól. */
fun minuteTicks(minutes: Double): List<Int> {
    val s = step(minutes, listOf(1.0, 2.0, 5.0, 10.0, 15.0, 30.0, 60.0, 120.0)).toInt()
    return (0..minutes.toInt() step s).toList()
}
