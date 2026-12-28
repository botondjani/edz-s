package hu.edzes

import android.Manifest
import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import hu.edzes.data.Sessions
import hu.edzes.player.Player
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import android.location.Location
import android.location.LocationManager
import hu.edzes.data.Templates
import hu.edzes.data.Tracks
import hu.edzes.model.intervalWorkout
import org.junit.Assert.assertTrue
import com.github.takahirom.roborazzi.captureScreenRoboImage
import hu.edzes.data.DONE
import hu.edzes.model.ProgramParser
import hu.edzes.player.PlayerService
import hu.edzes.model.describe
import hu.edzes.ui.schedule
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration
import java.time.LocalDate

/** Végigmegy a fő folyamaton: import → ütemezés → edzés lejátszása → mentés → előzmények. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "hu-w411dp-h891dp-420dpi")
class AppSmokeTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private val weekday = LocalDate.now().dayOfWeek.name.take(3)
    private val json = """
        {"format":"edzes-program/v1","name":"Teszt program","weeks":2,"days":[
          {"week":1,"weekday":"$weekday","workout":{"title":"Felsőtest A","sport":"strength","blocks":[
            {"type":"sets","exercise":"Fekvenyomás","sets":2,"reps":8,"weight_kg":60,"rest_s":90},
            {"type":"timed","exercise":"Plank","duration_s":30}]}},
          {"week":2,"weekday":"$weekday","workout":{"title":"Intervall futás","sport":"run","blocks":[
            {"type":"repeat","times":3,"blocks":[{"type":"segment","name":"Gyors","distance_m":400,"target":"Z4"},
                                                 {"type":"segment","name":"Kocogás","duration_s":90}]}]}}]}"""

    private fun shot(name: String) {
        rule.waitForIdle()
        captureScreenRoboImage("build/outputs/roborazzi/$name.png")
    }
    private fun tab(name: String) = rule.onNodeWithText(name).performClick()
    /** Megvárja a háttérszálakon futó adatbázis-műveleteket, közben a fő szál üzeneteit is feldolgozza. */
    private fun await(condition: () -> Boolean) {
        repeat(250) {
            rule.waitForIdle()
            if (condition()) return
            Thread.sleep(20)
        }
        error("A feltétel 5 mp alatt sem teljesült")
    }

    private fun idle(seconds: Long) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(seconds))
        rule.waitForIdle()
    }

    /** Intervall futás szimulált GPS-szel: részidő, táv és útvonal mentése. */
    private fun intervalRun() {
        val app = rule.activity.app
        val lm = app.getSystemService(LocationManager::class.java)
        shadowOf(lm).setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        var north = 0
        fun move(seconds: Int) = repeat(seconds) {   // másodpercenként ~11 m észak felé
            shadowOf(lm).simulateLocation(Location(LocationManager.GPS_PROVIDER).apply {
                latitude = 47.5 + 0.0001 * north++; longitude = 19.0; accuracy = 5f; time = System.currentTimeMillis()
                elapsedRealtimeNanos = android.os.SystemClock.elapsedRealtimeNanos()
            })
            idle(1)
        }

        tab("Ma")
        // Mentett sablonból indítunk (a szerkesztő ablakot a Robolectric nem tudja nyugalmi állapotba hozni).
        Templates.save(app, listOf(intervalWorkout("run", "", 10, 400, true, 90, 6, 5)))
        tab("Naptár")
        tab("Ma")
        shot("ma-inditas")
        rule.onNodeWithText("6 × 400 m / 90 mp").performScrollTo().performClick()
        val service = Robolectric.buildService(PlayerService::class.java).create().startCommand(0, 0)
        rule.waitForIdle()
        rule.onNodeWithText("Bemelegítés").assertIsDisplayed()
        rule.onNodeWithContentDescription("Tovább").performClick()
        rule.onNodeWithText("Gyors").assertIsDisplayed()
        rule.onNodeWithText("1/6. kör").assertIsDisplayed()
        move(20)
        shot("futas-intervall")
        move(20)   // 400 m megvan
        rule.onNodeWithText("Pihenő").assertIsDisplayed()
        shot("futas-piheno")
        move(91)
        rule.onNodeWithText("2/6. kör").assertIsDisplayed()
        rule.onNodeWithText("1. km  1:", substring = true).assertIsDisplayed()   // kilométeres részidő a képernyőn
        shot("futas-reszidok")
        move(20)
        // 10 mp-enként lemezre kerül az állapot: összeomlás után innen folytatható.
        val saved = Sessions.load(app)!!
        assertTrue("${saved.totalDistM} m, ${Sessions.points(app).size} pont", saved.totalDistM > 1400 && Sessions.points(app).size > 130)
        assertEquals(3, saved.index)
        rule.onNodeWithText("Befejezés").performClick()
        rule.onNodeWithText("Mentés").performClick()
        service.destroy()
        await { Player.finished.value != null }
        assertEquals(null, Sessions.load(app))
        rule.onNodeWithText("Milyen nehéz volt?").assertIsDisplayed()
        rule.onNodeWithText("Nehéz").performClick()
        await { rule.onAllNodesWithText("6 × 400 m / 90 mp").fetchSemanticsNodes().isNotEmpty() }
        shot("visszajelzes")
        rule.onNodeWithText("Kész").performScrollTo().performClick()
        await { runBlocking { app.db.dao().allFeedback() }.map { it.difficulty } == listOf(4) }

        val dao = app.db.dao()
        await { runBlocking { dao.activities().first() }.size == 2 && Tracks.read(app, runBlocking { dao.activities().first() }.first().id).isNotEmpty() }
        val run = runBlocking { dao.activities().first() }.first()
        assertEquals("run", run.sport)
        assertEquals("6 × 400 m / 90 mp", run.title)
        assertTrue("táv: ${run.distanceM}", run.distanceM!! in 1600.0..1750.0)   // ~151 mp × 11,1 m
        val laps = runBlocking { describe(dao.setLogs(run.id)) }
        assertTrue(laps, Regex("Gyors: 4\\d\\d m 0:3\\d\nKilométer: 1 km 1:\\d\\d, 6\\d\\d m 1:\\d\\d").matches(laps))
        assertTrue(Tracks.read(app, run.id).size > 140)
        // Minden szakasznak van kezdete és vége a Strava-körökhöz.
        assertTrue(runBlocking { dao.setLogs(run.id) }.all { it.startMs!! < it.endMs!! })
    }

    @Test fun `import, edzes, mentes`() {
        val app = rule.activity.app
        shadowOf(app).grantPermissions(
            Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT,
        )
        rule.onNodeWithText("Edzés indítása most").assertIsDisplayed()

        // Hibás, majd jó JSON az import képernyőn (ugyanide érkezik a megosztás a Claude appból)
        tab("Programok")
        UiState.importText = "{\"name\":\"X\",\"days\":[{\"week\":1}]}"
        rule.onNodeWithText("• program: hiányzik a \"format\" mező").assertIsDisplayed()
        shot("import-hiba")
        UiState.importText = null
        rule.waitForIdle()
        UiState.importText = json
        rule.onNodeWithText("2 hét · 2 edzés").assertIsDisplayed()
        shot("import")
        rule.onNodeWithText("Mentés és ütemezés").performScrollTo().performClick()
        await { runBlocking { app.db.dao().programs().first() }.isNotEmpty() }
        rule.waitForIdle()
        shot("utemezes")
        // A dátumválasztó helyett közvetlenül ütemezünk a mai hétre, hogy legyen mai edzés.
        UiState.importText = null
        val program = runBlocking { app.db.dao().programs().first() }.single()
        runBlocking { schedule(app, program.id, ProgramParser.parse(program.json).program!!, LocalDate.now()) }
        rule.waitForIdle()
        shot("programok")

        tab("Ma")
        await { rule.onAllNodesWithText("Indítás").fetchSemanticsNodes().size == 1 }
        shot("ma")
        tab("Naptár")
        shot("naptar")
        tab("Ma")

        // Edzés: 2 sorozat pihenővel, majd időzített plank
        rule.onAllNodesWithText("Indítás")[0].performClick()
        val service = Robolectric.buildService(PlayerService::class.java).create().startCommand(0, 0)
        rule.waitForIdle()
        rule.onNodeWithText("1/2. sorozat · 8 ism. × 60 kg").assertIsDisplayed()
        shot("lejatszo-sorozat")
        rule.onNodeWithText("Sorozat kész").performClick()
        idle(10)
        rule.onNodeWithText("Pihenő").assertIsDisplayed()
        rule.onNodeWithText("1:20").assertIsDisplayed()
        shot("lejatszo-piheno")
        idle(81)
        rule.onNodeWithText("2/2. sorozat · 8 ism. × 60 kg").assertIsDisplayed()
        rule.onNodeWithText("Sorozat kész").performClick()
        idle(91)
        rule.onNodeWithText("Plank").assertIsDisplayed()
        idle(31)
        rule.onNodeWithText("Minden lépés kész").assertIsDisplayed()
        rule.onNodeWithText("Befejezés").performClick()
        rule.waitForIdle()
        shot("lejatszo-befejezes")
        rule.onNodeWithText("Mentés").performClick()
        service.destroy()   // a Robolectric nem állítja le magától a stopSelf() után
        await { Player.finished.value != null }
        rule.onNodeWithText("Most nem").performScrollTo().performClick()

        val dao = app.db.dao()
        await { runBlocking { dao.plannedOn(LocalDate.now().toEpochDay()) }.single().status == DONE }
        val saved = runBlocking { dao.activities().first() }.single()
        assertEquals("Felsőtest A", saved.title)
        assertEquals(10 + 81 + 91 + 31, saved.durationS)
        assertEquals("Fekvenyomás: 8×60 kg, 8×60 kg\nPlank: 30 mp", runBlocking { describe(dao.setLogs(saved.id)) })
        assertEquals(saved.id, runBlocking { dao.plannedOn(LocalDate.now().toEpochDay()) }.single().activityId)

        intervalRun()

        tab("Előzmények")
        await { runCatching { rule.onNodeWithText("Felsőtest A").assertIsDisplayed() }.isSuccess }
        shot("elozmenyek")
        rule.onNodeWithText("Felsőtest A").performClick()
        await { runCatching { rule.onNodeWithText("Fekvenyomás: 8×60 kg, 8×60 kg\nPlank: 30 mp").assertIsDisplayed() }.isSuccess }
        rule.onNodeWithText("Bezárás").performScrollTo().performClick()
        await { rule.onAllNodesWithText("Bezárás").fetchSemanticsNodes().isEmpty() }   // az előző ablak bezárult
        rule.onNodeWithText("6 × 400 m / 90 mp").performClick()
        // A részletek (napló, útvonal) háttérszálon töltődnek be: megvárjuk őket.
        await { runCatching { rule.onNodeWithText("Részidők").performScrollTo().assertIsDisplayed() }.isSuccess }
        await { runCatching { rule.onNodeWithText("Útvonal").performScrollTo().assertIsDisplayed() }.isSuccess }
        shot("edzes-reszletek")
        rule.onNodeWithText("Bezárás").performScrollTo().performClick()
        rule.onNodeWithText("Statisztika").performClick()
        rule.onNodeWithText("Edzettség és fáradtság").performScrollTo().assertIsDisplayed()
        shot("statisztika")
        val report = runBlocking { hu.edzes.ui.buildReport(app, 4) }
        assertTrue(report, "Futás: 6 × 400 m / 90 mp" in report && "- Gyors: 4" in report && "Súlyzós edzés: Felsőtest A" in report)
        rule.onNodeWithText("Ma").performClick()
        shot("ma-kesz")
        rule.onNodeWithContentDescription("Beállítások").performScrollTo().performClick()
        shot("beallitasok")
    }
}
