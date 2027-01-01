package hu.edzes

import android.os.Looper
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureScreenRoboImage
import hu.edzes.data.Activity
import hu.edzes.data.DONE
import hu.edzes.data.Planned
import hu.edzes.data.SetLog
import hu.edzes.ui.FeedbackScreen
import hu.edzes.ui.PlayerScreen
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import hu.edzes.model.Block
import hu.edzes.model.Health
import hu.edzes.model.HealthState
import hu.edzes.model.Night
import hu.edzes.model.Reading
import hu.edzes.model.Step
import hu.edzes.model.Vital
import hu.edzes.model.Workout
import hu.edzes.player.PlayerState
import hu.edzes.ui.EdzesTheme
import hu.edzes.ui.HealthData
import hu.edzes.ui.PipContent
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import java.time.ZoneId

/** A javaslatok: gombnyomásig semmi nem változik a tervben, utána vissza is vonható. És a kis ablak valódi méretben. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "hu-w411dp-h891dp-420dpi")
class CardsTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val today = LocalDate.now()
    private val dao get() = rule.activity.app.db.dao()

    private fun await(condition: () -> Boolean) {
        repeat(250) { rule.waitForIdle(); if (condition()) return; Thread.sleep(20) }
        error("A feltétel 5 mp alatt sem teljesült. A képernyőn:\n" + rule.onAllNodes(isRoot()).printToString(Int.MAX_VALUE))
    }
    private fun shown(text: String) = await { rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
    private fun plan(w: Workout, day: LocalDate) = runBlocking {
        dao.insertPlanned(listOf(Planned(0, null, day.toEpochDay(), w.title, w.sport, Json.encodeToString(w))))
        dao.plannedOn(day.toEpochDay()).last().id
    }
    private fun plan(id: Long) = runBlocking { dao.plannedById(id) }!!

    /** Ha egy másik teszt félbeszakadt, a megnyitott képernyője ne maradjon itt. */
    @Before fun home() { UiState.settings = false; UiState.entry = false; UiState.roller = null; UiState.pip = false }

    /** A beolvasott egészségadat közös a tesztek közt: üresen adjuk tovább. */
    @After fun clear() {
        HealthData.read = { _, onChange -> onChange(HealthState(loading = false)) }
        HealthData.state.value = HealthState()
    }

    @Test fun `konnyebb nap es visszavonas`() {
        val health = HealthState(Health(
            listOf(today.atTime(7, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli().let { Night(it - 5 * 3_600_000, it, emptyList()) }),
            mapOf(Vital.RESTING_HR to (10L downTo 0L).map { Reading(today.minusDays(it), if (it == 0L) 70.0 else 55.0 + it % 2) }),
        ), loading = false)
        HealthData.read = { _, onChange -> onChange(health) }
        await { HealthData.refresh(rule.activity); HealthData.state.value === health }
        val id = plan(Workout("Résztávos tekerés", "bike", blocks = listOf(Block("interval", "Gyors", 6, durationS = 240, restS = 120, target = "Z4"))), today)
        shown("Könnyítek")
        captureScreenRoboImage("build/outputs/roborazzi/konnyebb-nap.png")
        assertEquals("Résztávos tekerés", plan(id).title)
        rule.onNodeWithText("Könnyítek").performScrollTo().performClick()
        shown("Vissza az eredetire")
        assertEquals("Résztávos tekerés (könnyebb)", plan(id).title)
        captureScreenRoboImage("build/outputs/roborazzi/konnyebb-nap-utan.png")
        rule.onNodeWithText("Vissza az eredetire").performScrollTo().performClick()
        await { plan(id).title == "Résztávos tekerés" }
        // Görgőre váltva a tervezett edzés nyílik meg.
        shown("Inkább görgőn")
        rule.onNodeWithText("Inkább görgőn").performScrollTo().performClick()
        shown("Görgőzés")
        captureScreenRoboImage("build/outputs/roborazzi/terv-gorgon.png")
    }

    @Test fun `foci kivaltja a konnyu edzest`() {
        val game = runBlocking { dao.insert(Activity(source = "app", sport = "football", title = "Foci", startMs = today.atTime(0, 1).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), durationS = 3600)) }
        val id = plan(Workout("Könnyű futás", "run", target = "Z2"), today)
        shown("Igen, kiváltja")
        captureScreenRoboImage("build/outputs/roborazzi/foci-csere.png")
        assertEquals(null, plan(id).activityId)
        rule.onNodeWithText("Igen, kiváltja").performScrollTo().performClick()
        await { plan(id).status == DONE }
        assertEquals(game, plan(id).activityId)
    }

    /** Egy képernyő magában, kitalált állapottal. */
    private fun show(content: @androidx.compose.runtime.Composable () -> Unit) {
        rule.activity.runOnUiThread { rule.activity.setContent { EdzesTheme(content) } }
        shadowOf(Looper.getMainLooper()).idle()
        rule.waitForIdle()
    }

    @Test fun `nagy szamok pulzussal`() {
        show { PlayerScreen(PlayerState(Workout("Könnyű futás", "run", target = "40 perc · Z2"), 0, 1, Step("Könnyű futás", "Z2", durationS = 2400), null, 1_210_000, 1_210_000, 3450.0, false, true, 3450.0, 351, 142, 1190, 2, 2, splits = listOf(355, 349, 351))) }
        captureScreenRoboImage("build/outputs/roborazzi/futas-teljes-nezet.png")
        repeat(2) { rule.onRoot().performTouchInput { swipeLeft(right * 0.8f, right * 0.2f) }; rule.waitForIdle() }
        rule.onNodeWithText("könnyű").assertExists()
        captureScreenRoboImage("build/outputs/roborazzi/futas-nagy-pulzus.png")
    }

    @Test fun `erosites javaslat es uj rekord`() {
        fun day(ago: Long) = today.minusDays(ago).atTime(0, 1).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        fun log(id: Long, vararg reps: Int) = reps.map { SetLog(activityId = id, exercise = "Evezés", reps = it, weightKg = 15.0) }
        val new = runBlocking {
            val old = dao.insert(Activity(source = "app", sport = "strength", title = "Erő", startMs = day(4), durationS = 1800))
            dao.insertSetLogs(log(old, 8, 8, 8))
            dao.insert(Activity(source = "app", sport = "strength", title = "Erő", startMs = day(0), durationS = 1800)).also { dao.insertSetLogs(log(it, 9, 9, 8)) }
        }
        show { PlayerScreen(PlayerState(Workout("Erő", "strength"), 2, 6, Step("Evezés", "2/3. sorozat · 8 ism. × 15 kg", exercise = "Evezés", reps = "8", weightKg = 15.0), Step("Pihenő", rest = true, durationS = 90), 0, 300_000, 0.0, false, false, 0.0)) }
        shown("Legutóbb: 9, 9, 8 ism. × 15 kg")
        shown("Ma próbáld: 9 ismétlés")
        captureScreenRoboImage("build/outputs/roborazzi/erosites-javaslat.png")
        show { FeedbackScreen(new) {} }
        shown("Új rekord")
        shown("15 kg × 9")
        captureScreenRoboImage("build/outputs/roborazzi/uj-rekord.png")
    }

    @Test fun `kis ablak valodi meretben`() {
        val s = PlayerState(Workout("Görgőzés", "indoor"), 1, 3, Step("Bemelegítés", "Z2", durationS = 2700), null, 10_000, 310_000, 0.0, false, false, 12_400.0, heartRate = 138, zone = 2, gear = 3)
        rule.activity.runOnUiThread { rule.activity.setContent { EdzesTheme { Column {
            Box(Modifier.padding(8.dp).size(180.dp, 135.dp)) { PipContent(s) }
            Box(Modifier.padding(8.dp).size(180.dp, 135.dp)) { PipContent(s.copy(step = Step("Levezetés", durationS = 7200), heartRate = null, zone = null, paused = true)) }
            Box(Modifier.padding(8.dp).size(280.dp, 210.dp)) { PipContent(s) }
        } } } }
        shadowOf(Looper.getMainLooper()).idle()
        rule.waitForIdle()
        captureScreenRoboImage("build/outputs/roborazzi/gorgo-kis-ablak.png")
    }
}
