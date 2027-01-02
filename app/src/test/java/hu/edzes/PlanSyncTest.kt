package hu.edzes

import hu.edzes.data.DONE
import hu.edzes.data.PLANNED
import hu.edzes.data.Planned
import hu.edzes.data.SKIPPED
import hu.edzes.model.Workout
import hu.edzes.model.missed
import hu.edzes.model.resized
import hu.edzes.model.targetPace
import hu.edzes.sync.PlanRow
import hu.edzes.sync.PlanSync
import hu.edzes.sync.PlanSync.State
import hu.edzes.sync.Sheet
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** A terv két irányban: ami a telefonon változik, az kimegy, és azt a táblázat nem írja felül. */
class PlanSyncTest {
    private val monday = LocalDate.of(2027, 1, 4)
    private val from = monday.minusDays(14).toEpochDay()
    private val ride = PlanRow("a1", "2027-01-04", "bike", "Könnyű tekerés", "60 perc · Z2", "", "Görgőn.", "Jóváhagyva")
    private val gym = PlanRow(
        "a2", "2027-01-07", "strength", "Kondi", "50 perc",
        """[ {"type":"segment","name":"Bemelegítés","duration_s":300,"target":"Z1"}, {"type":"sets","exercise":"Guggolás","sets":3,"reps":10,"rest_s":90,"weight_kg":20}, {"type":"timed","exercise":"Plank","duration_s":45,"sets":3,"rest_s":30},
           {"type":"repeat","times":2,"rest_s":60,"blocks":[{"type":"interval","work_m":400,"rest_s":90,"rounds":6,"target":"Z5"},{"type":"sets","exercise":"Húzódzkodás","sets":1,"reps":"max"}]} ]""", "", "Jóváhagyva",
    )
    private val known = State(known = listOf(ride, gym).associateBy { it.azonosito })
    private fun local(r: PlanRow, id: Long) = r.planned().copy(id = id)
    private val plans = listOf(local(ride, 1), local(gym, 2))
    private fun sent(local: List<Planned>, state: State = known) = PlanSync.changes(local, state, from).map { it.toString() }
    private fun merge(now: List<Planned>, rows: List<PlanRow>, state: State = known, before: List<Planned> = now, confirmed: Boolean = true) =
        PlanSync.merge(now, before, rows, state, from, confirmed)

    @Test fun `beolvasas es hibas sorok`() {
        val rows = Sheet.rows("""{"terv":[
            {"azonosito":"a1","datum":"2027-01-03","sport":"run","cim":"Hosszú futás","cel":"8 km · 6:45–7:00/km","megjegyzes":"könnyű","szakaszok":""},
            {"azonosito":"a3","datum":"rossz","sport":"run","cim":"X"},
            {"azonosito":"a4","datum":"2027-01-06","sport":"golf","cim":"X"}]}""", "terv")
        assertEquals(405..420, targetPace(Json.decodeFromString<Workout>(rows[0].planned().workoutJson).target))
        fun error(r: PlanRow) = runCatching { r.planned() }.exceptionOrNull()!!.message!!
        assertEquals("X: rossz dátum", error(rows[1]))
        assertTrue("golf" in error(rows[2]))
        assertEquals("hibás kulcs", runCatching { Sheet.rows("""{"hiba":"hibás kulcs"}""", "terv") }.exceptionOrNull()?.message)
        // A hibás sor mellett a többi megérkezik, de ilyenkor semmi nem törlődik.
        val m = merge(listOf(local(ride, 1)), rows)
        assertEquals(listOf("Hosszú futás") to emptyList<Planned>(), m.update.map { it.title } to m.delete)
    }

    @Test fun `valtozatlan tervbol semmi nem megy`() {
        assertTrue(sent(plans).isEmpty())
        val m = merge(plans, listOf(ride, gym))
        assertTrue(m.insert.isEmpty() && m.update.isEmpty() && m.delete.isEmpty() && m.state.mine.isEmpty())
    }

    @Test fun `attett edzes kimegy es a tied marad`() {
        val moved = listOf(plans[0], plans[1].copy(date = monday.plusDays(4).toEpochDay()))
        val out = sent(moved).single()
        // A szakaszok betűre azok maradnak, amik a táblázatban álltak.
        assertEquals(gym.copy(datum = "2027-01-08"), PlanSync.row(moved[1], gym))
        assertTrue(out, """"volt":{""" in out && """"datum":"2027-01-08"""" in out)
        val after = merge(moved, listOf(ride, gym.copy(datum = "2027-01-08")))
        assertTrue(after.update.isEmpty() && after.delete.isEmpty())
        assertEquals(setOf("a2"), after.state.mine)
        assertTrue(!PlanSync.waiting(moved, after.state, from))
        assertEquals(1, sent(moved, after.state).size)   // ami a tiéd, azt minden szinkron megerősíti
        // Régi scriptnél a táblázat régi sora jön vissza: a telefonon akkor is az áttett marad.
        assertTrue(merge(moved, listOf(ride, gym), confirmed = false).update.isEmpty())
    }

    @Test fun `kihagyas es visszaallitas`() {
        val skipped = listOf(plans[0].copy(status = SKIPPED), plans[1])
        assertTrue(""""allapot":"Kihagyva"""" in sent(skipped).single())
        val state = merge(skipped, listOf(gym)).state
        assertTrue(sent(skipped, state).isEmpty())
        assertTrue(""""allapot":"Jóváhagyva"""" in sent(plans, state).single())
        assertTrue(merge(plans, listOf(ride, gym), state).delete.isEmpty())
        // A megcsinált edzést az eredménye zárja le, a kézzel késznek jelöltet ez a küldés.
        assertTrue(sent(listOf(plans[0].copy(status = DONE, activityId = 5))).isEmpty())
        assertTrue(""""allapot":"Kész"""" in sent(listOf(plans[0].copy(status = DONE))).single())
    }

    @Test fun `elveszett valasz utan a visszavonas is kimegy`() {
        for (change in listOf(plans[0].copy(status = SKIPPED), plans[0].copy(date = monday.plusDays(1).toEpochDay()))) {
            val state = PlanSync.sending(listOf(change, plans[1]), known, from)   // elment, de nem jött rá válasz
            assertTrue(PlanSync.waiting(plans, state, from))
            val out = sent(plans, state).single()
            assertTrue(out, """"kuldve":[{""" in out && """"allapot":"Jóváhagyva"}}""" in out)
            assertEquals(state, PlanSync.sending(listOf(change, plans[1]), state, from))   // ismételt küldéstől nem hízik
            assertTrue(merge(plans, listOf(ride, gym), state).run { delete.isEmpty() && update.isEmpty() && this.state.sent.isEmpty() })
            assertEquals(state.sent, merge(plans, listOf(ride, gym), state, confirmed = false).state.sent)
        }
    }

    @Test fun `jovahagyott javaslat a latott tartalommal megy`() {
        val state = known.copy(mine = setOf("a1"), decided = mapOf("a1" to true))
        assertTrue(""""cel":"60 perc · Z2"""" in sent(plans, state).single())
    }

    @Test fun `tablazatbol jovo valtozas`() {
        val m = merge(plans, listOf(ride.copy(cel = "40 perc · Z2"), PlanRow("a5", "2027-01-09", "run", "Futás")))
        assertEquals(listOf(1L to "40 perc · Z2"), m.update.map { it.id to Json.decodeFromString<Workout>(it.workoutJson).target })
        assertEquals(listOf("a5") to listOf(2L), m.insert.map { it.extId } to m.delete.map { it.id })
        // Amihez a válaszra várva nyúltál, azt a válasz nem írja felül.
        val now = listOf(plans[0].copy(date = monday.plusDays(1).toEpochDay()), plans[1])
        val late = merge(now, listOf(ride.copy(cel = "40 perc · Z2"), gym), before = plans)
        assertTrue(late.update.isEmpty())
        assertEquals(1, sent(now, late.state).size)
    }

    @Test fun `a szakaszok oda-vissza ugyanazok`() {
        for (r in listOf(ride, gym)) {
            val p = r.planned()
            val back = PlanSync.row(p, null)
            assertEquals(p.workoutJson, back.planned().workoutJson)
            assertEquals(r.sport to r.cel, back.sport to back.cel)
        }
        val short = Json.encodeToString(Json.decodeFromString<Workout>(plans[0].workoutJson).resized(45))
        assertEquals("45 perc · Z2", PlanSync.row(plans[0].copy(workoutJson = short), ride).cel)
    }

    @Test fun `regi tarolt allapot atvetele`() {
        val p = plans[1]
        val old = State(known = mapOf("a2" to PlanSync.fromOld("a2|${p.date}|${p.workoutJson}")!!))
        assertTrue(sent(listOf(p), old).isEmpty())
        val out = sent(listOf(p.copy(date = p.date + 1)), old).single()
        assertTrue(out, "volt" !in out)   // nem tudjuk, betűre mi állt a táblázatban
        assertEquals(null, PlanSync.fromOld("rossz"))
    }

    @Test fun `masik valtozat javaslatkent`() {
        assertEquals("2027-01-04-bringa", PlanRow("2027-01-04-bringa~2").replaces)
        assertEquals(null, PlanRow("2027-01-04-bringa").replaces)
    }

    @Test fun `elmaradt edzes uj napja`() {
        val workouts = { p: Planned -> Json.decodeFromString<Workout>(p.workoutJson) }
        val wednesday = monday.plusDays(2)
        assertEquals(1L to wednesday.toEpochDay(), missed(plans, workouts, emptyList(), wednesday, emptySet())!!.let { it.first.id to it.second })
        // Foglalt napra nem ajánl; ha a hét elfogyott, nem kell pótolni.
        assertEquals(monday.plusDays(4).toEpochDay(), missed(plans, workouts, emptyList(), wednesday, setOf(wednesday))!!.second)
        assertEquals(null, missed(plans, workouts, emptyList(), monday.plusDays(7), emptySet())!!.second)
        assertEquals(null, missed(plans.map { it.copy(status = PLANNED) }, workouts, emptyList(), monday, emptySet()))
    }
}
