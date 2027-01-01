package hu.edzes

import hu.edzes.data.Activity
import hu.edzes.data.SetLog
import hu.edzes.model.Health
import hu.edzes.model.Night
import hu.edzes.model.Reading
import hu.edzes.model.SleepPart
import hu.edzes.model.SleepStage
import hu.edzes.model.Vital
import hu.edzes.model.Workout
import hu.edzes.model.bestTime
import hu.edzes.model.buildTour
import hu.edzes.model.easier
import hu.edzes.model.newRecords
import hu.edzes.model.nextSet
import hu.edzes.model.records
import hu.edzes.model.ride
import hu.edzes.model.setIndex
import hu.edzes.model.steps
import hu.edzes.model.targetPace
import hu.edzes.model.targetZone
import hu.edzes.model.tourFor
import hu.edzes.player.AutoPause
import hu.edzes.sync.Sheet
import hu.edzes.sync.TrackPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** Cél-only tervek, erősítés-javaslat, rekordok, automatikus szünet, görgős idő, alvás a táblázatba. Minden adat kitalált. */
class FeaturesTest {
    private fun goal(target: String?, sport: String = "run") = Workout("Edzés", sport, target = target).steps()

    @Test fun `csak cellal megadott edzes egy szakasz`() {
        val time = goal("40 perc · Z2").single()
        assertEquals(listOf(2400, null, "Z2"), listOf(time.durationS, time.distanceM, time.info))
        val distance = goal("8 km · 6:45–7:00/km").single()
        assertEquals(listOf(null, 8000), listOf(distance.durationS, distance.distanceM))
        assertEquals(405..420, targetPace(distance.info))
        assertEquals(4800, goal("1 óra 20 perc, Z2").single().durationS)
        assertEquals(21_100, goal("21,1 km").single().distanceM)
        assertEquals(2, targetZone(goal("45 perc Z2").single().info))      // a célzóna akkor sem vész el, ha nincs elválasztva
        // Ami nem egyértelmű, az marad szabad edzés.
        for (t in listOf(null, "Z2", "6:30/km", "10 perc + 5 km", "4×8 perc Z4", "4x8 perc", "10 km 55 perc alatt", "6:30 perc/km", "25 km/h", "4 x 8 perc Z4", "4*8 perc", "3 kör 8 perc", "5 x 1 km", "1:30 óra", "Z2, első 10 percben lassan", "10 perc bemelegítés, 5 km", "")) assertTrue("$t", goal(t).isEmpty())
        assertTrue(goal("1300 m", "swim").isEmpty() && goal("45 perc", "swim").isEmpty() && goal("45 perc", "strength").isEmpty())
        assertEquals(1680, Workout("Futás", "run", target = "40 perc · Z3").easier().steps().single().durationS)   // 70%
    }

    private fun sets(vararg reps: Int, kg: Double? = null) = reps.map { SetLog(activityId = 1, exercise = "x", reps = it, weightKg = kg) }

    @Test fun `erosites - mennyi legyen ma`() {
        assertNull(nextSet(emptyList(), 0 to 3, "8", null, false))
        assertEquals("Ma próbáld: 9 ismétlés", nextSet(sets(8, 8, 8), 0 to 3, "8", null, false))
        assertEquals("Ma próbáld: 10 ismétlés", nextSet(sets(10, 9, 8, kg = 15.0), 1 to 3, "8-12", 15.0, false))
        assertEquals("Ma próbáld: 10 ismétlés", nextSet(sets(10, 9, 8), 0 to 3, "8-12", null, false))   // előbb a többi érje utol
        assertEquals("Ma próbáld: 9 ismétlés", nextSet(sets(10, 9, 8), 5 to 6, "max", null, false))
        assertTrue("nehezebb változat" in nextSet(sets(12, 12, 12), 0 to 3, "8-12", null, false)!!)
        assertTrue("nagyobb súly" in nextSet(sets(11, 11, kg = 15.0), 0 to 2, "8", 15.0, false)!!)
        assertEquals("Ma elég ugyanennyi: 8 ismétlés", nextSet(sets(8, 8), 0 to 3, "8", null, true))
        assertNull(nextSet(sets(8, 8, kg = 7.5), 0 to 3, "8", 15.0, false))   // más súly
        assertEquals("Ma próbáld: 12 ismétlés", nextSet(sets(12), 0 to 3, "8-12", null, false))   // félbehagyott edzés után nem nehezít
        assertEquals("Ma próbáld: 9 ismétlés", nextSet(sets(12, kg = 5.0) + sets(8, 8, kg = 7.5), 0 to 3, "10-15", 7.5, false))   // csak az azonos súly számít
        assertEquals(listOf(0 to 3, 2 to 4, 1 to 3, 0 to 1), listOf("1/3. sorozat · 8 ism.", "2/3. kör · 3/4. sorozat", "2/3. kör · max ism.", "8 ism.").map(::setIndex))
    }

    /** Egyenes futás észak felé, 10 mp-enként egy ponttal; a tempó mp/km. */
    private fun run(start: Long, vararg parts: Pair<Int, Int>): List<TrackPoint> {
        var m = 0.0
        var t = start
        val out = mutableListOf(TrackPoint(t, 47.0, 19.0))
        for ((meters, pace) in parts) { val end = m + meters; while (m < end - 1) { m += 10_000.0 / pace; t += 10_000; out += TrackPoint(t, 47.0 + m / 111_195, 19.0) } }
        return out
    }

    @Test fun `leggyorsabb szakasz`() {
        val p = run(0, 2000 to 400, 1000 to 300, 2100 to 400)
        assertEquals(300.0, bestTime(p, 1000.0)!!.toDouble(), 4.0)
        assertEquals(1900.0, bestTime(p, 5000.0)!!.toDouble(), 12.0)
        assertNull(bestTime(p, 10_000.0))
        // Egy GPS-ugrás nem rekord.
        val jump = run(0, 900 to 360) + run(330_000, 900 to 360).map { it.copy(lat = it.lat!! + 0.05) }
        assertTrue("${bestTime(jump, 1000.0)}", bestTime(jump, 1000.0)!! >= 350)
        // Szünet alatt busszal megtett 3 km, és a jármű tempója sem rekord.
        val bus = run(0, 900 to 360) + run(324_000 + 430_000, 1200 to 360).map { it.copy(lat = it.lat!! + 0.035) }
        assertEquals(360.0, bestTime(bus, 1000.0)!!.toDouble(), 5.0)
        assertNull(bestTime(run(0, 5000 to 100), 1000.0))
        // A mi távszámításunk szerint pár méterrel rövidebb 5 km is 5 km.
        assertEquals(1495.0, bestTime(run(0, 4980 to 300), 5000.0)!!.toDouble(), 10.0)
    }

    @Test fun `sajat rekordok`() {
        fun a(id: Long, sport: String, km: Double?, s: Int = 1800, source: String = "app", estimated: Boolean = false, hidden: Boolean = false) =
            Activity(id = id, source = source, sport = sport, title = "", startMs = id * 86_400_000L, durationS = s, distanceM = km?.times(1000), estimated = estimated, hidden = hidden)
        val list = listOf(
            a(1, "run", 5.1, 1900), a(2, "run", 5.1, 1800), a(3, "run", 12.0, source = "hc"), a(4, "bike", 30.0, estimated = true), a(5, "bike", 20.0),
            a(6, "swim", 1.2, source = "hc"), a(7, "run", 42.0, hidden = true), a(8, "strength", null), a(9, "strength", null),
        )
        val logs = listOf(SetLog(activityId = 8, exercise = "Evezés", reps = 10, weightKg = 15.0), SetLog(activityId = 9, exercise = "Evezés", reps = 12, weightKg = 15.0),
            SetLog(activityId = 8, exercise = "Húzódzkodás", reps = 7), SetLog(activityId = 9, exercise = "Húzódzkodás", reps = 7), SetLog(activityId = 9, exercise = "Plank", durationS = 60))
        val tracks = mapOf(1L to run(0, 5100 to 340))
        val best = records(list, logs) { tracks[it.id].orEmpty() }.associateBy { it.label }
        assertEquals(setOf("1 km", "5 km", "Leghosszabb futás", "Leghosszabb bringa", "Leghosszabb úszás", "Evezés", "Húzódzkodás"), best.keys)
        assertEquals(1L to null, best["5 km"]!!.run { activityId to note })       // 28:20 a mért útvonalból
        assertEquals("5,1 km", best["Leghosszabb futás"]!!.value)                  // a GPS nélküli óra becslése nem számít
        assertEquals(listOf("20,0 km", "1200 m", "15 kg × 12"), listOf("Leghosszabb bringa", "Leghosszabb úszás", "Evezés").map { best[it]!!.value })
        assertEquals(8L, best["Húzódzkodás"]!!.activityId)                         // az ismétlés még nem új rekord
        assertEquals(listOf("Evezés" to "15 kg × 10"), newRecords(9, list, logs) { tracks[it.id].orEmpty() }.map { (now, old) -> now.label to old.value })
        assertTrue(newRecords(5, list, logs) { tracks[it.id].orEmpty() }.isEmpty())   // az első bringázás még nem rekord
        // Útvonal nélküli, talán gyorsabb korábbi futás mellett nem állítjuk, hogy rekord.
        val fast = a(20, "run", 5.1, 1500)
        val track = tracks + (20L to run(0, 5100 to 295))
        fun labels(other: Activity) = newRecords(20, listOf(a(1, "run", 5.1, 1900), fast, other), emptyList()) { track[it.id].orEmpty() }.map { it.first.label }
        assertEquals(listOf("1 km", "5 km"), labels(a(3, "run", 10.0, 3600, source = "hc")))
        assertEquals(emptyList<String>(), labels(a(3, "run", 10.0, 2800, source = "strava")))
    }

    @Test fun `automatikus szunet`() {
        val a = AutoPause("run")
        var t = 0L
        var paused = false
        fun feed(seconds: Int, speed: Double) = repeat(seconds) { t += 1000; a.check(t, speed, paused)?.let { paused = it } }
        feed(20, 0.1); assertFalse(paused)      // az indulás előtti ácsorgás nem szünet
        feed(10, 2.8); feed(4, 0.1); feed(1, 2.0); assertFalse(paused)   // rövid megtorpanás
        feed(3, 2.8); feed(6, 0.1); assertTrue(paused)
        feed(1, 2.8); assertTrue(paused)        // egyetlen GPS-ugrás nem indítja el
        feed(1, 0.0); feed(2, 2.8); assertFalse(paused)
        feed(6, 0.1); assertTrue(paused)
        t += 1000; assertEquals(false, a.check(t, 0.8, paused, 30.0))   // lassú sétával is elindul, ha már messzebb vagy
        paused = false; a.reset()               // állva, kézzel folytatva nem áll meg újra
        feed(30, 0.1); assertFalse(paused)
        assertEquals(listOf(true, true, true, false, false, false), listOf("run", "bike", "walk", "football", "indoor", "swim").map(AutoPause::supports))
    }

    @Test fun `gorgos utvonal idore`() {
        fun tour(id: String, km: Int) = buildTour(id, id, (0..km * 10).map { TrackPoint(0, 47.0 + it * 0.0009, 19.0, 100.0) })!!
        val tours = listOf(tour("rövid", 5), tour("közepes", 18), tour("hosszú", 60))
        val (m, s) = tours[1].ride(200)
        assertEquals(tours[1].lengthM, m, 1.0)
        assertTrue("$s", s in 35 * 60..50 * 60)                                      // 18 km síkon, könnyen
        assertEquals("közepes", tourFor(tours, 42 * 60, 200)!!.id)
        assertEquals("közepes", tourFor(tours, 25 * 60, 200)!!.id)                    // nincs ekkora: a legrövidebb, ami kitölti
        assertEquals("rövid", tourFor(tours, 12 * 60, 200)!!.id)
        assertNull(tourFor(tours, 6 * 3600, 200))
        assertEquals("hosszú", tourFor(listOf(tours[0], tours[2].copy(doneM = 42_000.0)), 42 * 60, 200)!!.id)   // a hátralévő rész számít
        assertEquals(m / 2, tours[1].ride(200, s / 2).first, 300.0)
    }

    @Test fun `alvas es nulla tav a tablazatba`() {
        val day = LocalDate.of(2026, 11, 11)
        fun ms(d: LocalDate, h: Int, m: Int) = d.atTime(h, m).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val bed = ms(day.minusDays(1), 23, 10)
        val wake = ms(day, 6, 40)
        val night = Night(bed, wake, listOf(SleepPart(SleepStage.DEEP, bed, bed + 90 * 60_000L), SleepPart(SleepStage.REM, bed + 90 * 60_000L, bed + 180 * 60_000L)))
        val h = Health(listOf(Night(bed - 30 * 86_400_000L, wake - 30 * 86_400_000L, emptyList()), night), mapOf(Vital.RESTING_HR to listOf(Reading(day, 54.6)), Vital.HRV to listOf(Reading(day.minusDays(1), 60.0))))
        assertEquals(
            """{"datum":"2026-11-11","elalvas":"23:10","ebredes":"06:40","ora":7.5,"pont":${night.score},"mely":90,"rem":90,"nyugalmi":55}""",
            Sheet.nights(h, day.minusDays(14)).single().toString(),
        )
        assertFalse("km" in Sheet.result(Activity(source = "hc", sport = "bike", title = "", startMs = 0, durationS = 600, distanceM = 0.0), null, null, 200))
    }
}
