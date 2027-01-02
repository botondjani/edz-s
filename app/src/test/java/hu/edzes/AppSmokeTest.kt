package hu.edzes

import android.Manifest
import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import android.graphics.Bitmap
import android.graphics.Paint
import hu.edzes.data.Activity
import hu.edzes.data.Sessions
import hu.edzes.model.hrHistogram
import hu.edzes.sync.TrackPoint
import hu.edzes.model.Health
import hu.edzes.model.HealthState
import hu.edzes.model.Night
import hu.edzes.model.Reading
import hu.edzes.model.SleepPart
import hu.edzes.model.SleepStage
import hu.edzes.model.Vital
import hu.edzes.ui.HealthData
import hu.edzes.ui.Tiles
import kotlin.math.cos
import kotlin.math.sin
import hu.edzes.player.Player
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import android.location.Location
import android.location.LocationManager
import hu.edzes.data.Templates
import hu.edzes.data.Tours
import hu.edzes.data.Tracks
import hu.edzes.model.buildTour
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.performTextReplacement
import hu.edzes.model.intervalWorkout
import org.junit.Assert.assertTrue
import com.github.takahirom.roborazzi.captureScreenRoboImage
import hu.edzes.data.DONE
import hu.edzes.sync.Sheet
import hu.edzes.player.PlayerService
import hu.edzes.model.describe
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

/** Végigmegy a fő folyamaton: terv → edzés lejátszása → mentés → előzmények. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "hu-w411dp-h891dp-420dpi")
class AppSmokeTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private fun plan(id: String, date: LocalDate, sport: String, title: String, blocks: String) =
        """{"azonosito":"$id","datum":"$date","sport":"$sport","cim":"$title","szakaszok":${kotlinx.serialization.json.JsonPrimitive(blocks)}}"""
    private val answer = """{"terv":[${plan("1", LocalDate.now(), "strength", "Felsőtest A", """[
            {"type":"sets","exercise":"Fekvenyomás","sets":2,"reps":8,"weight_kg":60,"rest_s":90},
            {"type":"timed","exercise":"Plank","duration_s":30}]""")},
        ${plan("2", LocalDate.now().plusWeeks(1), "run", "Intervall futás", """[
            {"type":"repeat","times":3,"blocks":[{"type":"segment","name":"Gyors","distance_m":400,"target":"Z4"},
                                                 {"type":"segment","name":"Kocogás","duration_s":90}]}]""")}]}"""

    private fun shot(name: String) {
        rule.waitForIdle()
        captureScreenRoboImage("build/outputs/roborazzi/$name.png")
    }
    private fun tab(name: String) = rule.onNode(hasText(name) and isSelectable()).performClick()
    /** Az Edzések fül, a teteje látszik, a legördülő csukva. */
    private fun openTraining() { tab("Ma"); tab("Edzések") }
    /** Az Edzések fül, lenyitott „Más edzés” listával. */
    private fun openStart() { openTraining(); rule.onNodeWithText("Más edzés").performClick() }
    private fun openPast(title: String) {
        openTraining()
        await { runCatching { rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(title)) }.isSuccess }
    }
    /** Elindul a lejátszó, és letelik az indulás előtti öt másodperc. */
    private fun startPlayer(wait: Boolean = true) = Robolectric.buildService(PlayerService::class.java).create().startCommand(0, 0).also {
        rule.waitForIdle()
        rule.onNodeWithText("Indítás most").assertIsDisplayed()
        if (wait) idle(5)
    }
    /** Megvárja a háttérszálakon futó adatbázis-műveleteket, közben a fő szál üzeneteit is feldolgozza. */
    private fun await(condition: () -> Boolean) {
        repeat(250) {
            rule.waitForIdle()
            if (condition()) return
            Thread.sleep(20)
        }
        error("A feltétel 5 mp alatt sem teljesült. A képernyőn:\n" + rule.onAllNodes(isRoot()).printToString(Int.MAX_VALUE))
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
        fun move(seconds: Int, step: Int = 1) = repeat(seconds) {   // másodpercenként ~11 m észak felé
            shadowOf(lm).simulateLocation(Location(LocationManager.GPS_PROVIDER).apply {
                latitude = 47.5 + 0.0001 * north; north += step; longitude = 19.0; accuracy = 5f; time = System.currentTimeMillis()
                elapsedRealtimeNanos = android.os.SystemClock.elapsedRealtimeNanos()
            })
            idle(1)
        }

        // Mentett sablonból indítunk (a szerkesztő ablakot a Robolectric nem tudja nyugalmi állapotba hozni).
        Templates.save(app, listOf(intervalWorkout("run", "", 10, 400, true, 90, 6, 5)))
        openTraining()
        shot("edzesek-inditas")
        rule.onNodeWithText("Más edzés").performClick()
        rule.onNodeWithText("6 × 400 m / 90 mp").performScrollTo().performClick()
        val service = startPlayer()
        rule.waitForIdle()
        rule.onNodeWithText("Bemelegítés").assertIsDisplayed()
        rule.onNodeWithContentDescription("Tovább").performClick()
        rule.onNodeWithText("Gyors").assertIsDisplayed()
        rule.onNodeWithText("1/6. kör").assertIsDisplayed()
        move(20)
        shot("futas-intervall")
        // Zárolt képernyőn is élő számok az értesítésben.
        val note = shadowOf(app.getSystemService(android.app.NotificationManager::class.java)).getNotification(PlayerService.NOTIFICATION_ID)
        assertTrue("${note.extras.getCharSequence("android.title")}", Regex("0,\\d\\d km · 1:3\\d /km").matches(note.extras.getCharSequence("android.title")!!))
        assertTrue("${note.extras.getCharSequence("android.text")}", note.extras.getCharSequence("android.text")!!.startsWith("Gyors · még 0,"))
        assertEquals(android.app.Notification.VISIBILITY_PUBLIC, note.visibility)
        move(20)   // 400 m megvan
        rule.onNodeWithText("Pihenő").assertIsDisplayed()
        shot("futas-piheno")
        move(91)
        rule.onNodeWithText("2/6. kör").assertIsDisplayed()
        rule.onNodeWithText("1. km").assertIsDisplayed()   // kilométeres részidő a képernyőn
        shot("futas-reszidok")
        move(20)
        // 10 mp-enként lemezre kerül az állapot: összeomlás után innen folytatható.
        val saved = Sessions.load(app)!!
        assertTrue("${saved.totalDistM} m, ${Sessions.points(app).size} pont", saved.totalDistM > 1400 && Sessions.points(app).size > 130)
        assertEquals(3, saved.index)
        // Álláskor magától megáll az óra, induláskor magától folytatódik.
        move(8, step = 0)
        assertTrue(Player.state.value!!.run { paused && autoPaused })
        val stopped = Player.state.value!!.totalMs
        rule.onNodeWithText("Megálltál, az óra is áll").assertIsDisplayed()
        shot("futas-automatikus-szunet")
        move(3, step = 0)
        assertEquals(stopped, Player.state.value!!.totalMs)
        move(3)
        assertTrue(Player.state.value!!.run { !paused && !autoPaused })
        // Oldalra húzva nagy számok.
        rule.onRoot().performTouchInput { swipeLeft(right * 0.8f, right * 0.2f) }
        rule.onNodeWithText("perc/km").assertIsDisplayed()
        shot("futas-nagy-tempo")
        repeat(2) { rule.onRoot().performTouchInput { swipeLeft(right * 0.8f, right * 0.2f) }; rule.waitForIdle() }
        rule.onNodeWithText("1. km").assertIsDisplayed()
        shot("futas-nagy-reszidok")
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
        assertTrue("táv: ${run.distanceM}", run.distanceM!! in 1600.0..1790.0)   // ~154 mp × 11,1 m
        val laps = runBlocking { describe(dao.setLogs(run.id)) }
        assertTrue(laps, Regex("Gyors: 4\\d\\d m 0:3\\d\nKilométer: 1 km 1:\\d\\d, [67]\\d\\d m 1:\\d\\d").matches(laps))
        assertTrue(Tracks.read(app, run.id).size > 140)
        // Minden szakasznak van kezdete és vége a Strava-körökhöz.
        assertTrue(runBlocking { dao.setLogs(run.id) }.all { it.startMs!! < it.endMs!! })
    }

    /** Virtuális túra görgőn: kitalált dombos körút, kis ablak, levezetés, mentés; a túra onnan folytatható, ahol abbamaradt. */
    private fun rollerTour() {
        val app = rule.activity.app
        val points = (0..360).map {
            val r = Math.toRadians(it.toDouble())
            TrackPoint(0, 47.51 + 0.03 * sin(r), 19.05 + 0.05 * cos(r) + 0.008 * sin(3 * r), 180 + 70 * sin(4 * r))
        }
        val tour = buildTour("kor", "Dombos kör", points)!!
        Tours.save(app, tour.copy(doneM = 6000.0))
        openStart()
        rule.onNodeWithText("Görgő").performScrollTo().performClick()
        await { rule.onAllNodesWithText("Dombos kör").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Alpe d'Huez, hegyi befutó").assertExists()   // a beépített útvonalak is ott vannak
        shot("gorgo-valaszto")
        rule.onNodeWithText("Dombos kör").performScrollTo().performClick()
        repeat(10) { rule.waitForIdle(); Thread.sleep(50) }
        rule.onNodeWithText("A görgő nem mér semmit", substring = true).performScrollTo()
        shot("gorgo-tura-valasztva")
        rule.onNodeWithText("Indítás").performClick()
        val service = startPlayer()
        idle(310)   // a bemelegítés letelt
        repeat(10) { rule.waitForIdle(); Thread.sleep(50) }
        rule.onNodeWithText("Tekerés · utána Levezetés").assertIsDisplayed()
        shot("gorgo-tura")
        val gear = Player.state.value!!.gear!!
        rule.onNodeWithContentDescription("Könnyebb fokozat").performClick()
        assertEquals(gear - 1, Player.state.value!!.gear)
        service.get().onStartCommand(android.content.Intent(PlayerService.HARDER), 0, 0)   // a kis ablak gombja
        assertEquals(gear, Player.state.value!!.gear)
        rule.runOnUiThread { UiState.pip = true }
        rule.onNodeWithText("$gear. fokozat").assertIsDisplayed()
        rule.runOnUiThread { UiState.pip = false }
        rule.waitForIdle()
        val before = Player.state.value!!.totalDistM
        rule.onNodeWithText("Levezetés").performClick()
        idle(60)
        assertTrue(Player.state.value!!.totalDistM > before)
        assertEquals(1, Player.state.value!!.gear)
        rule.onNodeWithText("Befejezés").performClick()
        rule.onNodeWithText("Mentés").performClick()
        service.destroy()
        await { Player.finished.value != null }
        val a = runBlocking { app.db.dao().activities().first() }.first { it.tour != null }
        assertEquals("Dombos kör" to true, a.tour to a.estimated)
        assertTrue("${a.distanceM}", a.distanceM!! in 600.0..5000.0)
        val track = Tracks.read(app, a.id)
        assertTrue("${track.size}", track.size > 60 && track.all { it.lat != null && it.altM != null })
        assertEquals(6000 + a.distanceM!!, Tours.load(app, "kor")!!.doneM, 0.5)
        rule.onNodeWithText("Nagyon nehéz").performClick()
        rule.onNodeWithText("Kész").performScrollTo().performClick()
        assertEquals(-1, app.prefs.getInt("gear_base", 0))
    }

    /** Tegnapi edzés beírása utólag; ugyanarra az időre másodszor nem megy be. */
    private fun lateEntry() {
        val dao = rule.activity.app.db.dao()
        val before = runBlocking { dao.activities().first() }.size
        fun enter() {
            openStart()
            rule.onNodeWithText("Edzés beírása utólag").performScrollTo().performClick()
            rule.onNodeWithText("Súlyzós edzés").performClick()
            rule.onNodeWithText("Tegnap").performClick()
            rule.onNodeWithText("Kezdés (pl. 18:30)").performTextInput("3:10")
            rule.onNodeWithText("Idő (perc)").performTextInput("45")
            rule.onNodeWithText("Mentés").performClick()
        }
        enter()
        await { Player.finished.value != null }
        rule.onNodeWithText("Most nem").performScrollTo().performClick()
        assertEquals(before + 1, runBlocking { dao.activities().first() }.size)
        rule.runOnUiThread { Player.finished.value = null }
        enter()
        repeat(10) { rule.waitForIdle(); Thread.sleep(20) }
        shot("utolagos-beiras")
        assertEquals(before + 1, runBlocking { dao.activities().first() }.size)
        rule.onNodeWithText("Mégse").performClick()
    }

    /** Rajzolt térképcsempék, hogy a teszt ne menjen hálózatra. */
    private fun fakeTiles() {
        Tiles.load = { _, _, x, y ->
            val b = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
            android.graphics.Canvas(b).apply {
                drawColor(if ((x + y) % 2 == 0) 0xFFF2EFE9.toInt() else 0xFFE3EDDA.toInt())
                drawLine(0f, 128f, 256f, 128f, Paint().apply { color = 0xFFF7C97C.toInt(); strokeWidth = 14f })
            }
            java.io.ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        }
    }

    /** Más app által rögzített futás: térkép, pulzusgörbe és zónák (kitalált körút). */
    private fun importedRun() {
        val app = rule.activity.app
        val start = System.currentTimeMillis() - 3 * 86_400_000L
        val points = (0..360).map {
            val r = Math.toRadians(it.toDouble())
            TrackPoint(start + it * 10_000L, 47.51 + 0.011 * sin(r), 19.05 + 0.02 * cos(r) + 0.004 * sin(3 * r), hr = (150 + 25 * sin(r / 2) + 4 * sin(9 * r)).toInt())
        }
        val id = runBlocking {
            app.db.dao().insert(Activity(source = "hc", sport = "run", title = "Körút", startMs = start, durationS = 3600, distanceM = 9800.0, avgHr = 163, hrHist = hrHistogram(points.map { it.timeMs to it.hr!! })))
        }
        Tracks.write(app, id, points)
        openPast("Körút")
        rule.onNodeWithText("Körút").performClick()
        await { runCatching { rule.onNodeWithText("Idő a zónákban").performScrollTo().assertIsDisplayed() }.isSuccess }
        rule.onNodeWithText("Nagyon könnyű").performScrollTo().assertIsDisplayed()
        shot("futas-zonak")
        rule.onNodeWithText("Útvonal").performScrollTo()
        repeat(10) { rule.waitForIdle(); Thread.sleep(50) }   // a csempék háttérszálon dekódolódnak
        shot("futas-terkep")
        rule.onNodeWithText("Bezárás").performScrollTo().performClick()
        await { rule.onAllNodesWithText("Bezárás").fetchSemanticsNodes().isEmpty() }
    }

    /** GPS nélküli edzés gyorsindítása: idő mérése, a táv beírása a végén. */
    private fun withoutGps(tile: String, sport: String, distance: String, label: String): Activity {
        val app = rule.activity.app
        openStart()
        rule.onNodeWithText(tile).performScrollTo().performClick()
        if (sport == "indoor") {
            rule.onNodeWithText("Csak indítás").performClick()
            rule.onNodeWithText("Útvonal nélkül").performScrollTo().performClick()
            rule.onNodeWithText("Indítás").performClick()
        }
        val service = startPlayer()
        idle(600)
        rule.onNodeWithText("Nincs GPS", substring = true).assertDoesNotExist()
        shot("lejatszo-$sport")
        rule.onNodeWithText("Befejezés").performClick()
        rule.onNodeWithText(label).performTextReplacement(distance)
        shot("befejezes-$sport")
        rule.onNodeWithText("Mentés").performClick()
        service.destroy()
        await { Player.finished.value != null }
        val saved = runBlocking { app.db.dao().activity(Player.finished.value!!) }!!
        shot("visszajelzes-$sport")
        rule.onNodeWithText("Most nem").performScrollTo().performClick()
        assertEquals(sport to 600, saved.sport to saved.durationS)
        return saved
    }

    /** Foci: GPS-szel indul, a részleteknél hőtérkép van útvonal és tempó helyett (kitalált meccs). */
    private fun football() {
        val app = rule.activity.app
        // A visszaszámlálás alatt meggondolható, és át is ugorható.
        val before = runBlocking { app.db.dao().activities().first() }.size
        openStart()
        rule.onNodeWithText("Foci").performScrollTo().performClick()
        startPlayer(wait = false).also { rule.onNodeWithText("Mégse").performClick(); it.destroy() }
        rule.waitForIdle()
        assertEquals(null, Player.state.value)
        assertEquals(before, runBlocking { app.db.dao().activities().first() }.size)
        openStart()
        rule.onNodeWithText("Foci").performScrollTo().performClick()
        val service = startPlayer(wait = false)
        idle(2)
        assertEquals(0L to 3, Player.state.value!!.run { totalMs to startsInS })
        shot("lejatszo-visszaszamlalas")
        rule.onNodeWithText("Indítás most").performClick()
        idle(5)
        assertTrue(Player.state.value!!.run { startsInS == null && totalMs in 4500..5000 })   // a koppintás két óraütés közé is eshet
        rule.onNodeWithText("Nincs GPS", substring = true).assertDoesNotExist()
        rule.onNodeWithText("perc/km").assertDoesNotExist()
        shot("lejatszo-football")
        rule.onNodeWithText("Befejezés").performClick()
        rule.onNodeWithText("Elvetés").performClick()
        service.destroy()
        rule.waitForIdle()

        val start = System.currentTimeMillis() - 2 * 86_400_000L
        val random = java.util.Random(1)
        val points = (0..1200).map {
            TrackPoint(start + it * 3000L, 47.51 + (15 * sin(it / 23.0) + 10 * random.nextGaussian()) / 111_320, 19.05 + (30 * cos(it / 41.0) + 12 * random.nextGaussian()) / 75_200)
        }
        val id = runBlocking { app.db.dao().insert(Activity(source = "app", sport = "football", title = "Szerdai meccs", startMs = start, durationS = 3600, distanceM = 5200.0, avgHr = 150)) }
        Tracks.write(app, id, points)
        openPast("Szerdai meccs")
        rule.onNodeWithText("Szerdai meccs").performClick()
        await { runCatching { rule.onNodeWithText("Hőtérkép").performScrollTo().assertIsDisplayed() }.isSuccess }
        repeat(10) { rule.waitForIdle(); Thread.sleep(50) }
        shot("foci-hoterkep")
        rule.onNodeWithText("Tempó", substring = true).assertDoesNotExist()
        rule.onNodeWithText("Bezárás").performScrollTo().performClick()
        await { rule.onAllNodesWithText("Bezárás").fetchSemanticsNodes().isEmpty() }
    }

    /** Egészség fül kitalált adatokkal: rövid mai alvás és magas nyugalmi pulzus, ezért könnyebb napot javasol. */
    private fun healthTab() {
        val today = LocalDate.now()
        val zone = java.time.ZoneId.systemDefault()
        val nights = (29L downTo 0L).map { ago ->
            val bed = today.minusDays(ago).atStartOfDay(zone).toInstant().toEpochMilli() + (if (ago == 0L) 70 else -30 + (ago * 17 % 50).toInt()) * 60_000L
            val cycle = listOf(SleepStage.LIGHT to 25, SleepStage.DEEP to 25, SleepStage.LIGHT to 20, SleepStage.REM to 18, SleepStage.AWAKE to 3)
            var t = bed
            Night(bed, bed + (if (ago == 0L) 4 else 5) * 91 * 60_000L, List(if (ago == 0L) 4 else 5) { cycle }.flatten().map { (s, m) -> SleepPart(s, t, t + m * 60_000L).also { t += m * 60_000L } })
        }
        fun series(base: Double, wave: Double, last: Double) = (29L downTo 0L).map { Reading(today.minusDays(it), if (it == 0L) last else base + wave * sin(it * 1.7)) }
        HealthData.read = { _, onChange -> onChange(HealthState(Health(nights, linkedMapOf(Vital.RESTING_HR to series(55.0, 1.5, 62.0), Vital.HRV to series(60.0, 6.0, 57.0), Vital.VO2MAX to series(48.0, 0.4, 48.3))), loading = false)) }
        tab("Egészség")
        await { rule.onAllNodesWithText("Ma érdemes könnyebbre venni: rövid alvás, magas nyugalmi pulzus", substring = true).fetchSemanticsNodes().isNotEmpty() }
        shot("egeszseg-alvas")
        rule.onNodeWithText("VO₂max").performScrollTo().assertIsDisplayed()
        shot("egeszseg-eletjelek")

        rule.onNodeWithText("Nyugalmi pulzus").performScrollTo().performClick()
        rule.onNodeWithText("Merre tart?").assertIsDisplayed()
        shot("egeszseg-pulzus-reszletek")
        rule.onNodeWithContentDescription("Vissza").performClick()
        rule.onNodeWithText("Alvás").performScrollTo().performClick()
        rule.onNodeWithText("Ma éjjel").assertIsDisplayed()
        shot("egeszseg-alvas-reszletek")
        rule.onNodeWithContentDescription("Előző éjszaka").performClick()
        rule.onNodeWithText("Ma éjjel").assertDoesNotExist()
        rule.onNodeWithText("Alvásidő, utolsó 30 nap").performScrollTo().assertIsDisplayed()
        shot("egeszseg-alvas-reszletek-lent")
        rule.onNode(hasText(hu.edzes.ui.fmtDay(today.minusDays(1))) and hasClickAction()).performScrollTo().performClick()
        rule.onNodeWithText("Ma éjjel").assertDoesNotExist()
        rule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        rule.onNodeWithText("Életjelek").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Éjszakák").assertDoesNotExist()
    }

    @Test fun `terv, edzes, mentes`() {
        val app = rule.activity.app
        shadowOf(app).grantPermissions(
            Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT,
        )
        fakeTiles()
        app.prefs.edit().putBoolean("roller", true).commit()
        rule.onNodeWithText("Más edzés indítása vagy beírása").assertIsDisplayed()

        // A táblázatból érkező terv: egy mai és egy jövő heti edzés
        runBlocking { app.db.dao().insertPlanned(Sheet.rows(answer, "terv").map { it.planned() }) }
        await { rule.onAllNodesWithText("Indítás").fetchSemanticsNodes().size == 1 }
        shot("ma")
        openStart()
        rule.onNodeWithText("Edzés indítása most").assertIsDisplayed()
        shot("edzesek-lenyitva")
        rule.onNodeWithText("Otthoni erő B").performScrollTo()
        shot("ma-otthoni-ero")
        openTraining()
        rule.onNodeWithContentDescription("Következő hét").performScrollTo().performClick()
        rule.onNodeWithText("Jövő hét").assertIsDisplayed()
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Intervall futás"))
        shot("jovo-het")
        rule.onNodeWithContentDescription("Előző hét").performScrollTo().performClick()
        rule.onNodeWithText("Ez a hét").assertIsDisplayed()

        // Edzés: 2 sorozat pihenővel, majd időzített plank
        tab("Ma")
        rule.onAllNodesWithText("Indítás")[0].performScrollTo().performClick()
        val service = startPlayer()
        rule.waitForIdle()
        rule.onNodeWithText("1/2. sorozat · 8 ism. × 60 kg").assertIsDisplayed()
        shot("lejatszo-sorozat")
        rule.onNodeWithText("Sorozat kész").performClick()
        idle(10)
        rule.onNodeWithText("Pihenő").assertIsDisplayed()
        rule.onNodeWithText("1:20").assertIsDisplayed()
        rule.onNodeWithText("+15 mp").performClick()
        rule.onNodeWithText("1:35").assertIsDisplayed()
        rule.onNodeWithText("−15 mp").performClick()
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
        await { rule.onAllNodesWithText("Fekvenyomás: 8×60 kg, 8×60 kg (először)").fetchSemanticsNodes().isNotEmpty() }
        shot("visszajelzes-erosites")
        rule.onNodeWithText("Most nem").performScrollTo().performClick()

        val dao = app.db.dao()
        await { runBlocking { dao.plannedOn(LocalDate.now().toEpochDay()) }.single().status == DONE }
        val saved = runBlocking { dao.activities().first() }.single()
        assertEquals("Felsőtest A", saved.title)
        assertEquals(10 + 81 + 91 + 31, saved.durationS)
        assertEquals("Fekvenyomás: 8×60 kg, 8×60 kg\nPlank: 30 mp", runBlocking { describe(dao.setLogs(saved.id)) })
        assertEquals(saved.id, runBlocking { dao.plannedOn(LocalDate.now().toEpochDay()) }.single().activityId)

        intervalRun()

        openPast("Felsőtest A")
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
        importedRun()
        assertEquals(400.0, withoutGps("Úszás", "swim", "400", "Táv (méter)").distanceM!!, 0.1)
        assertEquals(5500.0, withoutGps("Görgő", "indoor", "5,5", "Táv (km, becsült)").also { assertEquals(false, it.estimated) }.distanceM!!, 0.1)
        rollerTour()
        lateEntry()
        football()
        healthTab()
        tab("Statisztika")
        shot("statisztika-fent")
        rule.onNodeWithText("Terhelés és regeneráció").performScrollTo().assertIsDisplayed()
        shot("statisztika-terheles")
        rule.onNodeWithText("Sportonként").performScrollTo()
        shot("statisztika-sportok")
        rule.onNodeWithText("Saját rekordok").performScrollTo().performClick()
        rule.onNodeWithText("Leghosszabb úszás").assertExists()
        shot("statisztika-rekordok")
        rule.onNodeWithContentDescription("Vissza").performClick()
        rule.onNodeWithText("Megosztás Claude-dal").performScrollTo()
        shot("statisztika-lent")
        rule.onNodeWithText("Könnyű és intenzív idő").performScrollTo().performClick()
        rule.onNodeWithText("Pulzuszónák").assertIsDisplayed()
        shot("statisztika-zonak")
        rule.onNodeWithContentDescription("Vissza").performClick()
        rule.onNodeWithText("Forma").performScrollTo().performClick()
        rule.onNodeWithText("Edzettség és fáradtság").assertIsDisplayed()
        shot("statisztika-forma")
        rule.onNodeWithContentDescription("Vissza").performClick()
        val report = runBlocking { hu.edzes.ui.buildReport(app, 4) }
        assertTrue(report, "Futás: 6 × 400 m / 90 mp" in report && "- Gyors: 4" in report && "Súlyzós edzés: Felsőtest A" in report)
        tab("Ma")
        shot("ma-kesz")
        rule.onNodeWithContentDescription("Beállítások").performScrollTo().performClick()
        shot("beallitasok")
    }
}
