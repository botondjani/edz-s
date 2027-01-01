package hu.edzes.player

import hu.edzes.model.isRide

/**
 * Megállásnál szünet, induláskor folytatás, a GPS sebességéből (m/s). Csak akkor állít meg, ha előtte tényleg mozogtál:
 * így induláskor, vagy ha álló helyzetben kézzel folytattad, nem szól közbe. awayM: szünetben mennyire vagy a megállás helyétől (lassú sétánál is induljon).
 */
class AutoPause(sport: String) {
    private val stopBelow = if (isRide(sport)) 1.0 else 0.5
    private val goAbove = if (isRide(sport)) 1.5 else 1.0
    private var moved = false
    private var fast = 0
    private var slowSince: Long? = null

    /** true: most álljon meg, false: most induljon tovább, null: nincs változás. */
    fun check(timeMs: Long, speed: Double, paused: Boolean, awayM: Double = 0.0): Boolean? {
        fast = if (speed >= goAbove) fast + 1 else 0
        if (fast >= 2 || paused && awayM >= AWAY_M) {
            moved = true
            slowSince = null
            return if (paused) false else null
        }
        if (paused || !moved || speed >= stopBelow) { slowSince = null; return null }
        val since = slowSince ?: timeMs.also { slowSince = it }
        if (timeMs - since < STOP_MS) return null
        reset()
        return true
    }

    fun reset() { moved = false; fast = 0; slowSince = null }

    companion object {
        private const val STOP_MS = 5000L
        private const val AWAY_M = 25.0
        fun supports(sport: String) = sport in setOf("run", "bike", "walk")
    }
}
