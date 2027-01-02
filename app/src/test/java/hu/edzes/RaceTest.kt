package hu.edzes

import hu.edzes.data.Activity
import hu.edzes.model.Block
import hu.edzes.model.Goal
import hu.edzes.model.Race
import hu.edzes.model.Workout
import hu.edzes.model.countdown
import hu.edzes.model.monthLanes
import hu.edzes.model.raceHint
import hu.edzes.model.season
import hu.edzes.model.swimMeters
import hu.edzes.model.thisWeekLanes
import hu.edzes.model.weekHint
import hu.edzes.model.weekLanes
import hu.edzes.sync.Sheet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** A verseny kártyájának számai és az úszás tervezett távja. */
class RaceTest {
    private val race = Race("Teszt", "2030-06-15", listOf(1.5, 40.0, 10.0), Goal(1.4, 70.0, 14.0), months = mapOf("2030-04" to Goal(2.8, 140.0, 28.0)))
    private fun a(sport: String, day: String, km: Double?, min: Int, hidden: Boolean = false) =
        Activity(source = "app", sport = sport, title = sport, startMs = LocalDate.parse(day).atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), durationS = min * 60, distanceM = km?.times(1000), hidden = hidden)

    @Test fun `visszaszamlalas`() {
        fun left(day: String) = countdown(race.day, LocalDate.parse(day))
        assertEquals("15" to "hét", left("2030-03-01"))
        assertEquals("2" to "hét", left("2030-06-01"))
        assertEquals("13" to "nap", left("2030-06-02"))
        assertEquals("0" to "nap", left("2030-06-15"))
        assertNull(left("2030-06-16"))
    }

    @Test fun `havi savok`() {
        val today = LocalDate.parse("2030-02-20")   // 28 napos hónap: pontosan négy hét
        val done = listOf(a("swim", "2030-02-03", 1.0, 30), a("bike", "2030-02-04", 20.0, 60), a("indoor", "2030-02-10", null, 45), a("football", "2030-02-11", 5.0, 60),
            a("run", "2030-02-12", 50.0, 300), a("run", "2030-01-31", 9.0, 60), a("swim", "2030-02-05", 3.0, 60, hidden = true))
        val lanes = monthLanes(race, done, today)
        assertEquals(listOf("1,0 / 5,6 km", "1:45 / 4:40 óra", "50,0 / 56,0 km"), lanes.map { it.text })
        assertEquals("Most ez marad el a legjobban: úszás, még 4,6 km.", raceHint(lanes, today))
        assertEquals("Most indul a hónap.", raceHint(lanes, today.withDayOfMonth(3)))
        assertEquals("Időarányosan jól állsz.", raceHint(monthLanes(race, done + a("swim", "2030-02-19", 4.0, 90) + a("indoor", "2030-02-18", null, 150), today), today))
        assertEquals("Megvan az egész havi cél.", raceHint(monthLanes(race.copy(goal = Goal(runKm = 10.0)), done, today), today))
        assertEquals("Adj meg heti célokat, és látod, hol tartasz.", raceHint(monthLanes(race.copy(goal = Goal()), done, today), today))
        // Az adott hónapnak lehet saját célja.
        assertEquals("0,0 / 12,0 km", monthLanes(race, emptyList(), LocalDate.parse("2030-04-20"))[0].text)
        // Az utolsó négy hétben a januári futás is benne van.
        assertEquals("14,8 / 14,0 km", weekLanes(race, done, today)[2].text)
    }

    @Test fun `uszas tervezett tavja`() {
        fun m(target: String?) = Workout("Úszás", "swim", target = target).swimMeters()
        assertEquals(listOf(1300, 1300, 1300, 1500), listOf("1300 m", "1,3 km", "1 300 m · technika", "1500 m, nyugodtan").map(::m))
        for (t in listOf(null, "40 perc", "6 × 100 m", "legalább 1000 m", "500 m · 800 m")) assertNull("$t", m(t))
        assertEquals(1000, Workout("Úszás", "swim", target = "40 perc", blocks = listOf(Block("interval", "Gyors", 8, distanceM = 50, restS = 20), Block("segment", "Laza", distanceM = 600))).swimMeters())
        assertNull(Workout("Futás", "run", target = "5 km").swimMeters())
    }

    @Test fun `verseny a tablazatbol`() {
        val r = Sheet.parseRace("""{"terv":[],"verseny":{"name":"Teszt","date":"2030-06-15","legsKm":[1.9,74,21.1],"goal":{"swimKm":1.5,"bikeMin":40,"runKm":8},"months":{"2030-02":{"swimKm":2}},"ismeretlen":1}}""")!!
        assertEquals(listOf(1.9, 74.0, 21.1) to Goal(2.0), r.legsKm to r.months["2030-02"])
        assertNull(Sheet.parseRace("""{"terv":[]}"""))
        assertNull(Sheet.parseRace("""{"terv":[],"verseny":null}"""))
        assertTrue(runCatching { Sheet.parseRace("""{"terv":[],"verseny":{"name":"Teszt","date":"jövőre","legsKm":[1,2,3]}}""") }.isFailure)
    }

    @Test fun `heti cel a tablazatbol`() {
        val r = Sheet.parseRace("""{"verseny":{"name":"Teszt","date":"2030-06-15","legsKm":[1.9,74,21.1],"weeks":{"2030-02-18":{"goal":{"swimKm":1.5,"bikeMin":60,"runKm":12},"count":4,"hours":4,"type":"Építő"}}}}""")!!
        val today = LocalDate.parse("2030-02-20")   // szerda
        val lanes = thisWeekLanes(r, listOf(a("swim", "2030-02-18", 1.5, 40), a("run", "2030-02-19", 8.0, 50), a("run", "2030-02-17", 9.0, 50)), today)!!
        assertEquals(listOf("1,5 / 1,5 km", "0:00 / 1:00 óra", "8,0 / 12,0 km"), lanes.map { it.text })
        assertEquals("Még hátravan: bringa 1:00 óra, futás 4,0 km.", weekHint(lanes))
        assertEquals("Megvan a heti cél.", weekHint(lanes.take(1)))
        assertNull(thisWeekLanes(r, emptyList(), today.plusDays(7)))
        val week = season(r, listOf(a("swim", "2030-02-18", 1.5, 40), a("indoor", "2030-02-19", 0.0, 50), a("strength", "2030-02-19", 0.0, 30), a("run", "2030-02-17", 9.0, 50))).single()
        assertEquals(240.0 to mapOf("swim" to 40.0, "bike" to 50.0, "other" to 30.0), week.planMin to week.done)
    }
}
