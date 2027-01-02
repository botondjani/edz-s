package hu.edzes.ui

import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Job
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.OverscrollFactory
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.layout
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.sign

/** Gumiszerű ellenállás az oldalak tetején és alján: egyre nehezebben húzható, elengedve visszaugrik. Minden Android-verzión ugyanaz. */
object RubberFactory : OverscrollFactory {
    override fun createOverscrollEffect(): OverscrollEffect = Rubber()
    override fun equals(other: Any?) = other === this
    override fun hashCode() = System.identityHashCode(this)
}

private class Rubber : OverscrollEffect {
    /** Mennyit húzott az ujj a szélen túl (képpont); lefelé pozitív. */
    var pull by mutableFloatStateOf(0f)

    override fun applyToScroll(delta: Offset, source: NestedScrollSource, performScroll: (Offset) -> Offset): Offset {
        if (source != NestedScrollSource.UserInput) return performScroll(delta)
        spring?.cancel()   // az ujj újra fogja: a visszaugrás nem húzhat ellene
        // Visszafelé húzva előbb a megfeszített rész enged vissza, csak utána görög az oldal.
        val back = if (pull != 0f && sign(delta.y) == -sign(pull)) sign(delta.y) * minOf(abs(delta.y), abs(pull)) else 0f
        pull += back
        val rest = delta.copy(y = delta.y - back)
        val scrolled = performScroll(rest)
        val left = rest.y - scrolled.y
        if (abs(left) < 0.5f) return scrolled.copy(y = scrolled.y + back)
        pull += left
        return scrolled.copy(y = delta.y)
    }

    override suspend fun applyToFling(velocity: Velocity, performFling: suspend (Velocity) -> Velocity) {
        coroutineScope {
            val stretched = pull != 0f
            if (stretched) spring = launch { back(0f) }
            // Ha lendületből ér a szélére, akkor is rugózik egy kicsit.
            val speed = (velocity - performFling(velocity)).y.coerceIn(-6000f, 6000f)
            if (!stretched && abs(speed) > 200f) spring = launch { back(speed) }
        }
    }

    private var spring: Job? = null
    private suspend fun back(speed: Float) = animate(pull, 0f, speed, spring(stiffness = 250f, visibilityThreshold = 0.5f)) { value, _ -> pull = value }

    override val isInProgress get() = pull != 0f

    override val node: DelegatableNode = object : Modifier.Node(), LayoutModifierNode {
        override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
            val p = measurable.measure(constraints)
            return layout(p.width, p.height) {
                p.placeWithLayer(0, 0) {
                    val max = 120.dp.toPx()
                    translationY = sign(pull) * max * (1 - 1 / (abs(pull) * 0.55f / max + 1))
                }
            }
        }
    }
}

/** Oldal görgetése. A tartalom mindig egy képponttal magasabb a kijelzőnél, így a rövid oldal is húzható, és ugyanúgy ellenáll. */
fun Modifier.pageScroll(state: ScrollState) = verticalScroll(state).layout { measurable, constraints ->
    val p = measurable.measure(constraints.copy(minHeight = constraints.minHeight + 1))
    layout(p.width, p.height) { p.place(0, 0) }
}
