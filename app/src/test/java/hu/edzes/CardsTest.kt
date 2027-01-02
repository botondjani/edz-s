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
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import hu.edzes.data.Races
import hu.edzes.model.Goal
import hu.edzes.model.Race
import hu.edzes.model.RaceWeek
import hu.edzes.model.monday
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
import hu.edzes.sync.PlanRow
import hu.edzes.sync.PlanSync
import hu.edzes.sync.PlanSync.State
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
    @Before fun home() { UiState.settings = false; UiState.settingsPage = null; UiState.entry = false; UiState.roller = null; UiState.pip = false; UiState.change = null; hu.edzes.ui.Look.mode = "" }

    /** A beolvasott egészségadat közös a tesztek közt: üresen adjuk tovább. */
    @After fun clear() {
        HealthData.read = { _, onChange -> onChange(HealthState(loading = false)) }
        HealthData.state.value = HealthState()
        Races.save(rule.activity, null)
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
        // Görgőt csak annak ajánl, akinek van.
        rule.onNodeWithText("Inkább görgőn").assertDoesNotExist()
        rule.activity.prefs.edit().putBoolean("roller", true).commit()
        rule.runOnUiThread { UiState.settings = true }; rule.waitForIdle(); rule.runOnUiThread { UiState.settings = false }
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

    /** A táblázat javaslatai: jóváhagyva rögtön a tervben vannak, elutasítva eltűnnek; a saját módosítás csak koppintásra cserélődik. */
    @Test fun `javaslatok es elmaradt edzes`() {
        fun offer(id: String, days: Long, sport: String, title: String, goal: String) = PlanRow(id, today.plusDays(days).toString(), sport, title, goal)
        val ride = Planned(0, null, today.plusDays(1).toEpochDay(), "Könnyű tekerés", "bike", Json.encodeToString(Workout("Könnyű tekerés", "bike", target = "40 perc · Z2")), extId = "b")
        runBlocking { dao.insertPlanned(listOf(ride)) }
        val missed = plan(Workout("Laza futás", "run", target = "5 km"), today.minusDays(1))
        PlanSync.change(rule.activity) { State(offers = listOf(offer("b~1", 2, "bike", "Hosszabb tekerés", "90 perc · Z2"), offer("u", 3, "swim", "Úszás, technika", "1500 m"), offer("f", 5, "run", "Hosszabb futás", "12 km · 6:45–7:00/km"))) }
        try {
            shown("3 javaslat a tervedhez")
            shown("A tiéd helyett: Könnyű tekerés, holnap")
            shown("Elmaradt: Laza futás")
            captureScreenRoboImage("build/outputs/roborazzi/javaslatok.png")
            rule.onNodeWithContentDescription("Nem kell: Úszás, technika").performScrollTo().performClick()
            shown("2 javaslat a tervedhez")
            rule.onNodeWithContentDescription("Jóváhagyom: Hosszabb tekerés").performScrollTo().performClick()
            shown("Javaslat a tervedhez")
            val plans = { runBlocking { dao.allPlanned() } }
            assertEquals(listOf("Hosszabb tekerés"), plans().filter { it.extId == "b" }.map { it.title })
            assertEquals(null, plans().firstOrNull { it.extId == "u" })
            rule.onNodeWithContentDescription("Jóváhagyom: Hosszabb futás").performScrollTo().performClick()
            await { plans().any { it.extId == "f" } && PlanSync.load(rule.activity).offers.isEmpty() }
            assertEquals(mapOf("u" to false, "b~1" to true, "f" to true), PlanSync.load(rule.activity).decided)
            rule.onAllNodesWithText("Más nap")[0].performScrollTo().performClick()
            shown("Mi legyen?")
            assertEquals(hu.edzes.data.PLANNED, plan(missed).status)
        } finally { PlanSync.change(rule.activity) { State() } }
    }

    private fun back() { rule.activity.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle() }

    /** Nincs görgő, inkább futna: két koppintás és egy jóváhagyás, utána visszavonható. */
    @Test fun `tekeres helyett futas`() {
        val ride = plan(Workout("Könnyű tekerés", "bike", target = "40 perc · Z2"), today)
        plan(Workout("Hosszabb futás", "run", target = "8 km · 6:45–7:00/km"), today.plusDays(1))
        shown("Változtatnék")
        captureScreenRoboImage("build/outputs/roborazzi/valtoztat-ma.png")
        rule.onAllNodesWithText("Változtatnék")[0].performScrollTo().performClick()
        shown("Mi legyen?")
        rule.onNodeWithText("Görgő").assertDoesNotExist()
        rule.onNodeWithText("Futás").performClick()
        shown("Két egymás utáni futónap lesz")
        shown("30 perc · 6:45–7:00/km")
        captureScreenRoboImage("build/outputs/roborazzi/valtoztat-futas.png")
        assertEquals("bike", plan(ride).sport)   // jóváhagyásig semmi nem változik
        rule.onNodeWithText("Így legyen").performScrollTo().performClick()
        await { plan(ride).sport == "run" }
        shown("Módosítottad a tervet")
        captureScreenRoboImage("build/outputs/roborazzi/valtoztat-utan.png")
        rule.onNodeWithText("Vissza az eredetire").performScrollTo().performClick()
        await { plan(ride).sport == "bike" && plan(ride).title == "Könnyű tekerés" }
    }

    /** A hétkártya a heti edzéseket nyitja, onnan átrakható a hét; a vissza gomb mindig a főoldal felé visz. */
    @Test fun `heti edzesek es vissza gomb`() {
        plan(Workout("Laza úszás", "swim", target = "1300 m"), today)
        rule.onNodeWithText("Ez a hét").performScrollTo().performClick()
        shown("Heti edzések")
        shown("Laza úszás")
        captureScreenRoboImage("build/outputs/roborazzi/heti-edzesek.png")
        rule.onNodeWithText("Átrakom a hetet").performScrollTo().performClick()
        shown("Melyik nap nem jó?")
        captureScreenRoboImage("build/outputs/roborazzi/het-atrakasa.png")
        back(); shown("Heti edzések")
        back(); shown("Más edzés indítása vagy beírása")
        rule.onNodeWithText("Statisztika").performClick(); shown("Edzésidő hetente")
        back(); shown("Más edzés indítása vagy beírása")
        assertEquals(false, rule.activity.isFinishing)
    }

    @Test fun `sotet mod kapcsolo`() {
        rule.onNodeWithContentDescription("Beállítások").performScrollTo().performClick()
        rule.onNodeWithText("Sötét").performClick()
        rule.waitForIdle()
        assertEquals("dark", rule.activity.prefs.getString("theme", ""))
        captureScreenRoboImage("build/outputs/roborazzi/sotet-kapcsolo.png")
        rule.onNodeWithText("Mint a telefon").performClick()
        assertEquals("", hu.edzes.ui.Look.mode)
    }

    /** Az oldal tetején lehúzva a tartalom ellenállással mozdul, elengedve visszaugrik; a rövid oldalon is. */
    @Test fun `gumi a lap tetejen`() {
        rule.onNodeWithText("Egészség").performClick(); rule.waitForIdle()
        fun title() = rule.onAllNodesWithText("Egészség").fetchSemanticsNodes().minOf { it.boundsInRoot.top }
        val still = title()
        rule.onRoot().performTouchInput { down(androidx.compose.ui.geometry.Offset(centerX, 500f)); repeat(10) { moveBy(androidx.compose.ui.geometry.Offset(0f, 40f)) } }
        val pulled = title() - still
        org.junit.Assert.assertTrue("húzva: $pulled", pulled > 30 && pulled < 300)
        rule.onRoot().performTouchInput { up() }
        rule.waitForIdle()
        assertEquals(still, title(), 1f)
        // Visszaugrás közben újra megfogva az ujjat követi, a rugó nem húz ellene.
        rule.mainClock.autoAdvance = false
        rule.onRoot().performTouchInput { down(androidx.compose.ui.geometry.Offset(centerX, 500f)); repeat(10) { moveBy(androidx.compose.ui.geometry.Offset(0f, 40f)) }; up() }
        rule.mainClock.advanceTimeBy(64)
        rule.onRoot().performTouchInput { down(androidx.compose.ui.geometry.Offset(centerX, 500f)); repeat(5) { moveBy(androidx.compose.ui.geometry.Offset(0f, 40f)) } }
        rule.mainClock.advanceTimeBy(32)
        val held = title()
        org.junit.Assert.assertTrue("$held", held - still > 30)
        rule.mainClock.advanceTimeBy(1000)
        assertEquals(held, title(), 1f)
        rule.onRoot().performTouchInput { up() }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertEquals(still, title(), 1f)
    }

    /** Kitalált személyes fájl: név, teendő és régi rekord, csak a telefonon. */
    @Test fun `szemelyes fajl`() {
        hu.edzes.data.Profiles.import(rule.activity, """{"edzesProfil":1,"maxHr":190,"roller":false,"todos":[{"date":"${today.plusDays(5)}","title":"Nevezés"}],"bests":[{"group":"Futás","label":"5 km","value":"27:00","amount":1620.0,"date":"2020-05-01"}]}""")
        shown("Nevezés")
        assertEquals(190, rule.activity.maxHr)
        rule.onNodeWithText("Nevezés").performScrollTo()
        captureScreenRoboImage("build/outputs/roborazzi/teendo.png")
        rule.onNodeWithText("Megvan").performClick()
        rule.onNodeWithText("Biztos?").performClick()
        await { rule.onAllNodesWithText("Nevezés").fetchSemanticsNodes().isEmpty() }
        assertEquals("27:00", hu.edzes.data.Profiles.bests(rule.activity).single().value)
    }

    /** Egy képernyő magában, kitalált állapottal. */
    private fun show(content: @androidx.compose.runtime.Composable () -> Unit) {
        rule.activity.runOnUiThread { rule.activity.setContent { EdzesTheme(content) } }
        shadowOf(Looper.getMainLooper()).idle()
        rule.waitForIdle()
    }

    @Test fun `nagy szamok pulzussal`() {
        show { PlayerScreen(PlayerState(Workout("Könnyű futás", "run", target = "40 perc · Z2"), 0, 1, Step("Könnyű futás", "Z2", durationS = 2400), null, 1_210_000, 1_210_000, 3450.0, false, true, 3450.0, 351, 142, 1190, 2, 2, splits = listOf(355, 349, 391), splitMs = 155_000, splitHrNow = 144, splitHr = listOf(131, 139, 142))) }
        // Egyetlen szakasznál nincs mit véletlenül átugrani.
        rule.onNodeWithContentDescription("Tovább").assertDoesNotExist()
        // A mostani kilométer az eddigi átlagával: 450 m 2:35 alatt.
        rule.onNodeWithText("4. km").assertExists()
        rule.onNodeWithText("5:44").assertExists()
        captureScreenRoboImage("build/outputs/roborazzi/futas-teljes-nezet.png")
        repeat(2) { rule.onRoot().performTouchInput { swipeLeft(right * 0.8f, right * 0.2f) }; rule.waitForIdle() }
        rule.onNodeWithText("könnyű").assertExists()
        captureScreenRoboImage("build/outputs/roborazzi/futas-nagy-pulzus.png")
        rule.onRoot().performTouchInput { swipeLeft(right * 0.8f, right * 0.2f) }; rule.waitForIdle()
        captureScreenRoboImage("build/outputs/roborazzi/futas-km-savok.png")
    }

    @Test @Config(qualifiers = "hu-w360dp-h740dp-420dpi") fun `reszidok kis kijelzon nagy betuvel`() {
        val s = PlayerState(Workout("Könnyű futás", "run", target = "40 perc · Z2"), 0, 1, Step("Könnyű futás", "Z2", durationS = 2400), null, 1_210_000, 1_210_000, 3450.0, false, true, 3450.0, 351, 142, 1190, 2, 2, splits = listOf(355, 349, 391), splitMs = 155_000, splitHrNow = 144, splitHr = listOf(131, null, 142))
        show {
            val d = androidx.compose.ui.platform.LocalDensity.current
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(d.density, 1.3f)) { PlayerScreen(s) }
        }
        rule.onNodeWithText("4. km").assertExists()
        captureScreenRoboImage("build/outputs/roborazzi/futas-kicsi-nagybetu.png")
        repeat(3) { rule.onRoot().performTouchInput { swipeLeft(right * 0.8f, right * 0.2f) }; rule.waitForIdle() }
        captureScreenRoboImage("build/outputs/roborazzi/futas-kicsi-km-savok.png")
        // A tízszázalékos lassulás jól látszik, de a sáv sosem tűnik el.
        assertEquals(1f, hu.edzes.ui.splitShare(350, 350), 0.001f)
        assertEquals(0.7f, hu.edzes.ui.splitShare(400, 360), 0.001f)
        assertEquals(0.15f, hu.edzes.ui.splitShare(900, 300), 0.001f)
    }

    @Test fun `terven tul megy tovabb es latszik`() {
        val goal = Step("Könnyű futás", "Z2", durationS = 2400)
        val s = PlayerState(Workout("Könnyű futás", "run", target = "40 perc · Z2"), 1, 1, null, null, 135_000, 2_535_000, 350.0, false, true, 7200.0, 351, 142, null, 2, 2, splits = listOf(355, 349, 351), reached = goal)
        show { PlayerScreen(s) }
        rule.onNodeWithText("40 perc megvan").assertExists()
        rule.onNodeWithText("+2:15").assertExists()
        rule.onNodeWithText("42:15").assertExists()
        captureScreenRoboImage("build/outputs/roborazzi/terven-tul-ido.png")
        show { PlayerScreen(s.copy(reached = Step("Könnyű futás", distanceM = 7000))) }
        rule.onNodeWithText("+0,35 km").assertExists()
        captureScreenRoboImage("build/outputs/roborazzi/terven-tul-tav.png")
        show { PlayerScreen(s.copy(workout = Workout("Görgőzés", "indoor"), gear = 3, speedKmh = 27.0, gps = false)) }
        captureScreenRoboImage("build/outputs/roborazzi/terven-tul-gorgo.png")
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
        val easy = runBlocking {
            val id = dao.insert(Activity(source = "app", sport = "run", title = "Könnyű futás", startMs = day(1), durationS = 2520, distanceM = 6100.0, avgHr = 141, hrHist = "110:50,135:850,150:100"))
            val p = plan(Workout("Könnyű futás", "run", target = "40 perc · Z2"), today.minusDays(1))
            dao.update(plan(p).copy(status = hu.edzes.data.DONE, activityId = id))
            id
        }
        show { FeedbackScreen(easy) {} }
        shown("40 perc volt a terv, 42 lett.")
        captureScreenRoboImage("build/outputs/roborazzi/terv-es-teny.png")
        show { FeedbackScreen(new) {} }
        shown("Új rekord")
        shown("15 kg × 9")
        captureScreenRoboImage("build/outputs/roborazzi/uj-rekord.png")
    }

    private val race = Race("Teszt triatlon", today.plusDays(100).toString(), listOf(1.5, 40.0, 10.0), Goal(1.4, 70.0, 14.0), today.plusDays(50).toString(),
        weeks = (-3L..14L).associate { w -> today.monday().plusWeeks(w).toString() to RaceWeek(Goal(1.5, 60.0, 22.0), 4, listOf(4.0, 4.5, 5.0, 3.0)[(w + 3).toInt() % 4] + (w + 3) / 6.0 * if (w > 11) 0 else 1, "Építő", "Hosszabb futás a hétvégén") })
    private val health = HealthState(Health(
        (6L downTo 0L).map { d -> today.minusDays(d).atTime(6, 50).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli().let { Night(it - 11 * 3_600_000, it, emptyList()) } },
        mapOf(Vital.RESTING_HR to (10L downTo 0L).map { Reading(today.minusDays(it), 52.0 + it % 2) }, Vital.HRV to (10L downTo 0L).map { Reading(today.minusDays(it), 61.0 + it % 3) }),
    ), loading = false)

    /** Sok adattal és hosszú szövegekkel: kis kijelzőn, nagyított betűvel és sötétben se csússzon el semmi. */
    private fun tour(suffix: String, scale: Float = 1f) {
        fun day(ago: Long) = today.minusDays(ago).atTime(0, 1).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        runBlocking {
            listOf(
                Activity(source = "app", sport = "run", title = "Hosszú futás az erdőben", startMs = day(0) + 1, durationS = 7384, distanceM = 18_420.0, avgHr = 148, calories = 1240),
                Activity(source = "app", sport = "bike", title = "Tekerés", startMs = day(1), durationS = 11_820, distanceM = 84_300.0, avgHr = 131),
                Activity(source = "app", sport = "swim", title = "Úszás", startMs = day(2), durationS = 2700, distanceM = 1500.0),
                Activity(source = "app", sport = "strength", title = "Otthoni erő", startMs = day(9), durationS = 2400),
                Activity(source = "app", sport = "bike", title = "Tekerés", startMs = day(16), durationS = 5400, distanceM = 30_000.0),
            ).forEach { dao.insert(it) }
        }
        Races.save(rule.activity, race)
        HealthData.read = { _, onChange -> onChange(health) }
        await { HealthData.refresh(rule.activity); HealthData.state.value === health }
        plan(Workout("Résztávos úszás", "swim", target = "1300 m", notes = "Nyugodtan, a technikára figyelve"), today)
        plan(Workout("Könnyű futás", "run", target = "8 km · Z2"), today.plusDays(1))
        show { CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) { EdzesApp() } }
        fun shot(name: String) { rule.waitForIdle(); captureScreenRoboImage("build/outputs/roborazzi/$name-$suffix.png") }
        shown("Már megcsináltam")
        shot("uj-ma")
        rule.onNodeWithText("Már megcsináltam").performScrollTo().performClick()
        shown("1300")   // a terv szerinti táv előre be van írva
        rule.onNodeWithText("Mégse").performScrollTo().performClick()
        rule.onNodeWithText("Teszt triatlon").performScrollTo()
        rule.onNodeWithText("Ez a hét").performScrollTo()
        shot("uj-ma-verseny")
        rule.onNodeWithText("Következő edzés").performScrollTo()
        shot("uj-ma-lent")
        rule.onNodeWithText("Teszt triatlon").performScrollTo().performClick()
        shown("A verseny távjai")
        shot("uj-verseny")
        rule.onNodeWithText("Verseny és célok módosítása").performScrollTo().performClick()
        shown("Heti cél")
        shot("uj-verseny-beallitas")
        rule.onNodeWithContentDescription("Vissza").performScrollTo().performClick()
        shown("A verseny távjai")   // a kártyáról nyitott beállítás oda is lép vissza
        back()
        shown("Már megcsináltam")
        rule.onNodeWithText("Edzések").performClick(); shown("Edzés indítása most"); shot("uj-edzesek")
        rule.onNodeWithText("Statisztika").performClick(); shown("Edzésidő hetente"); shot("uj-statisztika")
        rule.onNodeWithText("Egészség").performClick(); shown("Életjelek"); shot("uj-egeszseg")
        rule.activity.runOnUiThread { UiState.settings = true }
        shown("Kapcsolatok"); shot("uj-beallitasok")
        for ((i, title) in listOf("Pulzus és mérés", "Hang edzés közben", "Strava", "Widgetek", "Mentés és visszaállítás").withIndex()) {
            rule.onNodeWithText(title).performScrollTo().performClick()
            rule.onNodeWithContentDescription("Vissza").assertExists()
            shot("uj-beallitas-$i")
            rule.onNodeWithContentDescription("Vissza").performScrollTo().performClick()
            shown("Kapcsolatok")
        }
        rule.activity.runOnUiThread { UiState.settings = false }
    }

    @Test fun `atnezes vilagos`() = tour("vilagos")
    @Test @Config(qualifiers = "hu-w411dp-h891dp-night-420dpi") fun `atnezes sotet`() = tour("sotet")
    @Test @Config(qualifiers = "hu-w360dp-h740dp-420dpi") fun `atnezes kicsi nagy betuvel`() = tour("nagybetu", 1.3f)

    @Test fun `uszas terv szerint`() {
        show { PlayerScreen(PlayerState(Workout("Úszás", "swim", target = "1300 m"), 0, 0, null, null, 0, 1_800_000, 0.0, false, false, 0.0)) }
        shown("Terv: 1300 m")
        captureScreenRoboImage("build/outputs/roborazzi/uszas-terv.png")
        rule.onNodeWithText("Befejezés").performClick()
        shown("A terv szerinti táv van beírva")
        rule.onNodeWithText("1300").assertExists()
        captureScreenRoboImage("build/outputs/roborazzi/uszas-befejezes.png")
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
