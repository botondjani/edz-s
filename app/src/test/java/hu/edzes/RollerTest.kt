package hu.edzes

import hu.edzes.data.Activity
import hu.edzes.data.PLANNED
import hu.edzes.data.Planned
import hu.edzes.data.SetLog
import hu.edzes.model.Block
import hu.edzes.model.COOLDOWN
import hu.edzes.model.Health
import hu.edzes.model.Night
import hu.edzes.model.RideKind
import hu.edzes.model.Step
import hu.edzes.model.Workout
import hu.edzes.model.buildTour
import hu.edzes.model.describe
import hu.edzes.model.easier
import hu.edzes.model.easyShare
import hu.edzes.model.elevationGain
import hu.edzes.model.estimatedWatts
import hu.edzes.model.expectedDifficulty
import hu.edzes.model.flatten
import hu.edzes.model.gearCorrection
import hu.edzes.model.gearFor
import hu.edzes.model.gearName
import hu.edzes.model.isEasy
import hu.edzes.model.parseGpx
import hu.edzes.model.pulseDrift
import hu.edzes.model.Form
import hu.edzes.model.RecoveryRow
import hu.edzes.model.recovery
import hu.edzes.model.rideSpeed
import hu.edzes.model.rollerWorkout
import hu.edzes.model.sportTotals
import hu.edzes.model.steps
import hu.edzes.model.strengthSummary
import hu.edzes.model.stravaType
import hu.edzes.model.swapKey
import hu.edzes.model.swapOffer
import hu.edzes.model.trainingLoad
import hu.edzes.player.Engine
import hu.edzes.player.Engine.Event
import hu.edzes.sync.TrackPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt

class RollerTest {
    private val today = LocalDate.of(2026, 10, 14)   // szerda
    private fun ms(day: LocalDate, hour: Int = 18) = day.atTime(hour, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    /** Kitalált útvonal észak felé, 111 m-enként egy pont: 2 km sík, 1 km emelkedő (kb. 6%), majd sík. */
    private val hilly = buildTour("t", "Próba", (0..45).map { i ->
        val m = i * 111.19
        TrackPoint(0, 47.0 + i * 0.001, 19.0, 100 + ((m - 2000) * 0.06).coerceIn(0.0, 60.0))
    })!!

    @Test fun `fokozat a celzonahoz es a terephez`() {
        assertEquals(listOf(1, 3, 4, 5, 6), (1..5).map { gearFor(it, false, 0.0, 0) })
        assertEquals(5, gearFor(2, false, 4.0, 0))
        assertEquals(2, gearFor(2, false, -3.0, 0))
        assertEquals(6, gearFor(5, false, 12.0, 2))       // a legnagyobbnál nincs nagyobb
        assertEquals(1, gearFor(1, false, 8.0, 0))        // levezetésben a terep nem számít
        assertEquals(2, gearFor(null, true, 8.0, 1))
        assertEquals(1, gearFor(2, false, 0.0, -2))
        assertEquals(listOf("1-es fokozat", "3-as fokozat", "5-ös fokozat", "6-os fokozat"), listOf(1, 3, 5, 6).map(::gearName))
    }

    @Test fun `becsult sebesseg eszszeru es emelkedon lassabb`() {
        val flat = rideSpeed(estimatedWatts(140, 200, 3), 0.0) * 3.6
        assertTrue("$flat", flat in 24.0..30.0)
        val climb = rideSpeed(estimatedWatts(140, 200, 3), 6.0) * 3.6
        assertTrue("$climb", climb in 7.0..11.0)
        assertEquals(6.1, rideSpeed(70.0, 12.0) * 3.6, 0.1)
        assertTrue(rideSpeed(40.0, -12.0) * 3.6 in 40.0..58.0)
        assertTrue(rideSpeed(estimatedWatts(null, 200, 5), 0.0) > rideSpeed(estimatedWatts(null, 200, 2), 0.0))
    }

    @Test fun `az ertekeles tanitja a fokozatot`() {
        assertEquals(2, expectedDifficulty(rollerWorkout(RideKind.EASY, 45, false, true, null)))
        assertEquals(4, expectedDifficulty(rollerWorkout(RideKind.INTERVAL, 0, false, true, null)))
        assertNull(expectedDifficulty(rollerWorkout(RideKind.FREE, 0, false, true, null)))
        assertEquals(listOf(1, 0, 0, -1, -1), (1..5).map { gearCorrection(2, it) })
        assertEquals(listOf(1, 1, 0, 0, 0), (1..5).map { gearCorrection(4, it) })
    }

    @Test fun `gorgos edzesek`() {
        assertEquals(listOf(300, 2700, 300), rollerWorkout(RideKind.EASY, 45, false, true, null).steps().map { it.durationS })
        assertEquals(20_000, rollerWorkout(RideKind.EASY, 20, true, false, null).steps().single().distanceM)
        val w = rollerWorkout(RideKind.INTERVAL, 0, false, true, hilly)
        assertEquals(4, w.steps().count { it.durationS == 240 })
        assertEquals("Próba" to "t", w.title to w.tour)
    }

    @Test fun `tura - tav, emelkedo, helyzet`() {
        assertEquals(5003.0, hilly.lengthM, 10.0)
        assertEquals(60.0, hilly.gain(), 3.0)
        assertEquals(0.0, hilly.gain(0.0, 1500.0), 0.1)
        assertEquals(0.0, hilly.grade(500.0), 0.1)
        assertEquals(6.0, hilly.grade(2400.0), 0.3)
        val climb = hilly.climbs.single()
        assertTrue("${climb.fromM}–${climb.toM}", climb.fromM in 1850.0..2050.0 && climb.toM in 2800.0..3050.0)
        assertTrue(climb.describe(), Regex("[56] százalék, (1,0 kilométer|9\\d0 méter|1,1 kilométer)").matches(climb.describe()))
        assertEquals(47.0 + 0.001 * 1000 / 111.19, hilly.at(1000.0).lat, 1e-5)
        assertEquals(hilly.points.last().lat, hilly.at(99_999.0).lat, 1e-9)
        assertNull(buildTour("x", "rövid", listOf(TrackPoint(0, 47.0, 19.0), TrackPoint(0, 47.001, 19.0))))
        assertEquals(5.0, elevationGain(listOf(100.0, 101.0, 100.0, 103.0, 102.0, 105.0, 101.0)), 0.01)
    }

    @Test fun `GPX beolvasasa`() {
        val (name, points) = parseGpx("""<?xml version="1.0"?><gpx xmlns="http://www.topografix.com/GPX/1/1"><metadata><name>Tókör &amp; domb</name></metadata>
            <trk><name>más</name><trkseg><trkpt lat="47.1" lon="18.2"><ele>120.5</ele><time>2026-01-01T00:00:00Z</time></trkpt>
            <trkpt lat="47.2" lon="18.3"></trkpt></trkseg></trk></gpx>""".byteInputStream())
        assertEquals("Tókör & domb", name)
        assertEquals(listOf(TrackPoint(0, 47.1, 18.2, 120.5), TrackPoint(0, 47.2, 18.3)), points)
        assertEquals(1, parseGpx("""<gpx><rte><rtept lat="1" lon="2"/></rte></gpx>""".byteInputStream()).second.size)
    }

    @Test fun `lejatszo - levezetes, piheno, csere`() {
        val e = Engine(listOf(Step("Tekerés", "Z2", durationS = 600), Step("Gyors", "Z4", durationS = 60)))
        e.tick(100_000); e.addDistance(700.0)
        val events = e.finishWith(flatten(listOf(COOLDOWN)))
        assertEquals(700.0, (events[0] as Event.Done).distM, 0.0)
        assertEquals("Levezetés", (events[1] as Event.Started).step.title)
        assertEquals(listOf("Tekerés", "Levezetés"), e.steps.map { it.title })
        assertEquals(100_000, e.totalMs)
        assertEquals(Event.End, e.tick(300_000).last())
        // Cél nélküli edzés után is indítható.
        assertEquals("Levezetés", Engine(emptyList()).run { finishWith(flatten(listOf(COOLDOWN))); current!!.title })

        val s = Engine(flatten(listOf(Block("sets", "Fekvenyomás", 2, "8", 60.0, 90), Block("sets", "Guggolás", 1, "5"))))
        s.next()
        s.tick(30_000); s.extend(15); assertEquals(105, s.current!!.durationS)
        s.extend(-500); assertEquals(31, s.current!!.durationS)   // nem ugrik át magától
        s.swapExercise("Fekvőtámasz")
        assertEquals(listOf("Fekvenyomás", "Fekvőtámasz", "Guggolás"), s.steps.mapNotNull { it.exercise })
        s.next()
        assertEquals("2/2. sorozat · 8 ism." to null, s.current!!.info to s.current!!.weightKg)
    }

    @Test fun `foci kivalt egy konnyu edzest, de csak kerdesre`() {
        val easy = Workout("Könnyű tekerés", "bike", target = "Z2")
        val hard = Workout("Intervall", "run", blocks = listOf(Block("interval", "Gyors", 6, durationS = 60, restS = 60, target = "Z5")))
        assertTrue(isEasy(easy)); assertFalse(isEasy(hard)); assertFalse(isEasy(Workout("Futás", "run")))
        val workouts = mapOf(1L to easy, 2L to hard, 3L to easy)
        fun plan(id: Long, day: LocalDate, status: String = PLANNED) = Planned(id, null, day.toEpochDay(), workouts[id]!!.title, workouts[id]!!.sport, "", status)
        val game = Activity(9, "hc", "football", "Foci", ms(today.minusDays(1)), 3600)
        val plans = listOf(plan(2, today), plan(1, today.plusDays(2)))
        fun offer(p: List<Planned>, a: List<Activity> = listOf(game), no: Set<String> = emptySet()) = swapOffer(p, { workouts[it.id]!! }, a, today, no)?.let { swapKey(it.first, it.second) }
        assertEquals("9:1", offer(plans))
        assertNull(offer(plans, no = setOf("9:1")))
        assertNull(offer(listOf(plan(1, today.plusDays(5)))))                          // jövő heti
        assertNull(offer(plans, listOf(game.copy(durationS = 600))))
        assertNull(offer(plans + plan(3, today.minusDays(1)).copy(activityId = 9)))    // tervezett meccs volt
    }

    @Test fun `konnyebb valtozat`() {
        val run = Workout("Tempó", "run", blocks = listOf(Block("segment", "Be", durationS = 600, target = "Z2"), Block("segment", "Tempó", durationS = 1800, target = "Z4"))).easier()
        assertEquals(28 * 60, run.steps().single().durationS)
        assertTrue(isEasy(run) && run.title == "Tempó (könnyebb)")
        assertEquals(listOf(2, 1), Workout("Erő", "strength", blocks = listOf(Block("sets", "A", 3, "8"), Block("segment", "Be", durationS = 60))).easier().blocks.map { it.sets })
        assertEquals("Z2", Workout("Futás", "run", target = "45 perc, Z3").easier().target)
    }

    @Test fun `erosites a legutobbihoz kepest`() {
        fun set(e: String, reps: Int, kg: Double?) = SetLog(activityId = 1, exercise = e, reps = reps, weightKg = kg)
        val now = listOf(set("Evezés", 10, 7.5), set("Evezés", 10, 7.5), set("Húzódzkodás", 5, null), set("Plank", 1, null).copy(reps = null, durationS = 30))
        assertEquals(
            listOf("Evezés: 10×7,5 kg, 10×7,5 kg\nLegutóbbihoz képest: +2,5 kg, −2 ism.", "Húzódzkodás: 5 ism. (először)"),
            strengthSummary(now, mapOf("Evezés" to listOf(set("Evezés", 11, 5.0), set("Evezés", 11, 5.0)))),
        )
    }

    @Test fun `statisztika`() {
        fun a(sport: String, min: Int, km: Double? = null, hist: String? = null, tour: String? = null, elev: Double? = null) =
            Activity(source = "app", sport = sport, title = "", startMs = ms(today), durationS = min * 60, distanceM = km?.times(1000), hrHist = hist, tour = tour, elevM = elev)
        val list = listOf(a("indoor", 60, 20.0, "130:2400", "Kör", 150.0), a("indoor", 30, 10.0), a("run", 40, 6.0, "170:600", elev = 20.0), a("strength", 30, hist = "170:900"))
        val t = sportTotals(list)
        assertEquals(listOf("indoor", "run", "strength"), t.map { it.sport })
        assertEquals(listOf(30_000.0, 150.0, 20_000.0), t[0].run { listOf(distanceM, elevM, virtualM) })
        assertEquals(80, easyShare(list, 200))           // az erősítés pulzusa nem számít bele
        assertNull(easyShare(list.takeLast(2), 200))
        assertEquals(120.0, trainingLoad(list[3], 200, 4), 0.01)
        assertEquals(trainingLoad(list[2], 200), trainingLoad(list[2], 200, 5), 0.01)
        assertEquals("VirtualRide" to "Ride", stravaType("indoor", true) to stravaType("indoor"))
    }

    @Test fun `pulzuskuszas hosszu futason`() {
        // 60 perc állandó tempó; az utolsó 25 percben 5%-kal magasabb pulzus
        fun run(minutes: Int, late: Int) = (0..minutes * 12).map { TrackPoint(it * 5000L, 47.0 + it * 0.00012, 19.0, hr = if (it * 5 < 35 * 60) 140 else late) }
        assertEquals(5.0, pulseDrift(run(60, 147))!!, 0.3)
        assertEquals(0.0, pulseDrift(run(60, 140))!!, 0.1)
        assertNull(pulseDrift(run(30, 147)))
    }

    @Test fun `terheles es regeneracio`() {
        fun nights(last: Int) = (0L..20L).map { ago -> ms(today.minusDays(ago), 7).let { Night(it - (if (ago < 7) last else 480) * 60_000L, it, emptyList()) } }
        fun load(now: Double) = List(7) { now } + List(28) { 40.0 }
        val bad = recovery(load(60.0), Health(nights(400), emptyMap()), today)
        assertEquals(listOf(RecoveryRow("Terhelés", "420", "280"), RecoveryRow("Alvás", "6 ó 40 p", "8 ó 0 p")), bad.rows)
        assertTrue(bad.verdict, "könnyebb napokat" in bad.verdict!!)
        assertTrue("egyensúlyban" in recovery(load(40.0), Health(nights(480), emptyMap()), today).verdict!!)
        val few = recovery(List(7) { 60.0 }, null, today)   // kevés adatból nem ítélünk
        assertEquals(listOf(RecoveryRow("Terhelés", "420")) to null, few.rows to few.verdict)
    }

    @Test fun `forma egy szoban`() {
        fun label(fitness: Double, fatigue: Double) = Form(fitness, fatigue).label.first
        assertEquals(listOf("Fáradt", "Épülsz", "Egyensúlyban", "Pihent"), listOf(label(50.0, 70.0), label(50.0, 60.0), label(50.0, 50.0), label(50.0, 40.0)))
    }

    @Test fun `beepitett utvonalak`() {
        val tours = File("src/main/assets/tours").listFiles()!!.sorted().map { f -> f.inputStream().use { parseGpx(it) }.let { (name, points) -> buildTour(f.name, name!!, points)!! } }
        assertEquals(listOf("Alpe d'Huez, hegyi befutó", "Budapest, János-hegy", "Tihany, félsziget kör", "Velencei-tó kör"), tours.map { it.name })
        assertEquals(listOf(15, 8, 17, 29), tours.map { (it.lengthM / 1000).roundToInt() })
        assertTrue("${tours[0].gain()}", tours[0].gain() in 1000.0..1200.0)
        assertTrue(tours[0].climbs.isNotEmpty())
    }
}
