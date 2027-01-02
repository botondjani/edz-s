package hu.edzes

import hu.edzes.data.Activity
import hu.edzes.data.DONE
import hu.edzes.data.PLANNED
import hu.edzes.data.Planned
import hu.edzes.data.SKIPPED
import hu.edzes.model.Best
import hu.edzes.model.Block
import hu.edzes.model.Workout
import hu.edzes.model.easier
import hu.edzes.model.easyPace
import hu.edzes.model.freeDays
import hu.edzes.model.minutes
import hu.edzes.model.replanWeek
import hu.edzes.model.resized
import hu.edzes.model.runNextTo
import hu.edzes.model.steps
import hu.edzes.model.swapTo
import hu.edzes.model.withKnown
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** A terv változtatása: a javaslatok számai, kitalált edzésekkel. */
class ChangeTest {
    private val monday = LocalDate.of(2026, 3, 2)
    private val works = mapOf(
        1L to Workout("Tekerés", "bike", target = "40 perc · Z2"), 2L to Workout("Hosszú futás", "run", target = "8 km · 6:45–7:00/km"),
        3L to Workout("Rövid futás", "run", target = "4 km · 6:00/km"), 4L to Workout("Úszás", "swim", target = "1300 m · technika"),
    )
    private fun plan(id: Long, day: Int, status: String = PLANNED) = Planned(id, null, monday.plusDays(day.toLong()).toEpochDay(), works[id]!!.title, works[id]!!.sport, "", status)
    private fun activity(sport: String, day: LocalDate, minutes: Int = 60) = Activity(source = "app", sport = sport, title = sport, startMs = day.atTime(18, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), durationS = minutes * 60)

    @Test fun `hossz es atmeretezes`() {
        assertEquals(listOf(40, 52, 26, 33), (1L..4L).map { works[it]!!.minutes() })
        assertNull(Workout("Erő", "strength").minutes())
        assertEquals("30 perc · Z2", works[1]!!.resized(30).target)
        assertEquals("4,5 km · 6:45–7:00/km", works[2]!!.resized(30).target)
        assertEquals("800 m · technika", works[4]!!.resized(20).target)
        assertEquals("900 m · technika", works[4]!!.easier().target)   // az úszás könnyebben is méterben marad
        val interval = Workout("Résztáv", "run", blocks = listOf(Block("interval", "Gyors", 6, durationS = 240, restS = 120, target = "Z4")))
        assertEquals(1200, interval.resized(20).steps().single().durationS)
        assertEquals(works[2], works[2]!!.resized(52))
    }

    @Test fun `csere masik sportra`() {
        val pace = easyPace((1L..4L).map { plan(it, 0) }) { works[it.id]!! }
        assertEquals("6:45–7:00/km", pace)
        assertNull(easyPace(listOf(plan(3, 0))) { works[3L]!! })   // a gyorsabb futás tempója nem könnyű tempó
        works[1]!!.swapTo("run", 40, pace).let { assertEquals(listOf("run", "40 perc · 6:45–7:00/km", "Eredetileg: Tekerés"), listOf(it.sport, it.target, it.notes)) }
        assertEquals("1600 m", works[1]!!.swapTo("swim", 40, pace).target)
        assertEquals("40 perc · Z2", works[1]!!.swapTo("run", 40, null).target)
        assertEquals(40, works[1]!!.swapTo("run", 40, pace).minutes())
    }

    @Test fun `egymas utani futonapok`() {
        val saturday = monday.plusDays(5)
        assertEquals(saturday.plusDays(1) to "Hosszú futás", runNextTo(saturday, listOf(plan(1, 5), plan(2, 6)), emptyList(), 1))
        assertEquals(saturday.minusDays(1) to "run", runNextTo(saturday, emptyList(), listOf(activity("run", saturday.minusDays(1))), 1))
        assertNull(runNextTo(saturday, listOf(plan(2, 6, SKIPPED)), emptyList(), 1))
    }

    private fun replan(planned: List<Planned>, today: Int, activities: List<Activity> = emptyList(), blocked: Set<LocalDate> = emptySet()) =
        replanWeek(planned, { works[it.id]!! }, activities, monday.plusDays(today.toLong()), blocked).associate { m -> m.after.id to if (m.after.status == SKIPPED) -1 else (m.after.date - monday.toEpochDay()).toInt() }

    @Test fun `het atrakasa`() {
        assertEquals(emptyMap<Long, Int>(), replan(listOf(plan(1, 3), plan(2, 5)), 2))   // ami jó, ahhoz nem nyúl
        assertEquals(mapOf(1L to 2), replan(listOf(plan(1, 0), plan(2, 5)), 2))   // az elmaradt edzés a mai napra jön
        assertEquals(mapOf(2L to 6), replan(listOf(plan(2, 5)), 2, blocked = setOf(monday.plusDays(5), monday.plusDays(4))))
        // Két futás nem kerül egymás mellé.
        val two = replan(listOf(plan(2, 5), plan(3, 2)), 3)
        assertEquals(mapOf(3L to 3), two)
        // Egy napra tervezett két edzés együtt marad, és a jó napon lévőt nem szorítja ki az elmaradt.
        assertEquals(emptyMap<Long, Int>(), replan(listOf(plan(1, 6), plan(2, 6)), 5))
        assertEquals(mapOf(1L to -1), replan(listOf(plan(1, 0), plan(3, 5), plan(4, 6)), 5))
        // Ha nincs elég nap, a legrövidebb marad ki.
        assertEquals(-1, replan(listOf(plan(1, 5), plan(2, 6), plan(3, 4)), 5)[3L])
        assertEquals(emptyMap<Long, Int>(), replan(listOf(plan(1, 0, DONE)), 5))
        // Ahol ma már volt edzés, oda nem tesz újat.
        assertEquals(listOf(monday.plusDays(6)), freeDays(listOf(activity("run", monday.plusDays(5))), monday.plusDays(5)))
    }

    @Test fun `megszokott focinapra nem tesz mast`() {
        val football = (1L..4L).map { activity("football", monday.minusWeeks(it).plusDays(3)) }
        assertEquals(mapOf(1L to 2), replan(listOf(plan(1, 3), plan(2, 6)), 2, football, setOf(monday.plusDays(3))).filterKeys { it == 1L })
        assertEquals(mapOf(1L to 4), replan(listOf(plan(1, 2)), 2, football, setOf(monday.plusDays(2))).filterKeys { it == 1L })
    }

    @Test fun `regi rekordok`() {
        fun best(label: String, value: String, amount: Double, id: Long = 1) = Best("Futás", label, value, id, 0, null, amount)
        val merged = withKnown(listOf(best("5 km", "28:00", 1680.0), best("10 km", "55:00", 3300.0)), listOf(best("5 km", "27:00", 1620.0, -1), best("10 km", "56:00", 3360.0, -1)))
        assertEquals(listOf("27:00", "55:00"), merged.map { it.value })
    }
}
