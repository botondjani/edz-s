package hu.edzes

import hu.edzes.data.Activity
import hu.edzes.data.SetLog
import hu.edzes.model.WorkoutParser
import hu.edzes.model.StravaExercises
import hu.edzes.sync.buildStrengthJson
import hu.edzes.sync.strengthDescription
import hu.edzes.sync.remoteDuplicates
import hu.edzes.model.Block
import hu.edzes.model.Splits
import hu.edzes.model.Workout
import hu.edzes.model.asCircuit
import hu.edzes.model.canCircuit
import hu.edzes.data.Planned
import hu.edzes.model.Coach
import hu.edzes.model.Drift
import hu.edzes.model.drift
import hu.edzes.model.excused
import hu.edzes.model.slopePercent
import hu.edzes.model.targetPace
import hu.edzes.model.weekSummary
import hu.edzes.data.Feedback
import hu.edzes.sync.Sheet
import hu.edzes.sync.lapWindows
import hu.edzes.sync.segments
import hu.edzes.model.formSeries
import hu.edzes.model.haversineM
import hu.edzes.model.fitMap
import hu.edzes.model.histAvg
import hu.edzes.model.hrHistogram
import hu.edzes.model.paceSeries
import hu.edzes.model.targetZone
import hu.edzes.model.trainingLoad
import hu.edzes.model.trainingReport
import hu.edzes.model.zoneOf
import hu.edzes.model.zoneSeconds
import hu.edzes.model.intervalWorkout
import hu.edzes.model.isSteady
import hu.edzes.model.steps
import hu.edzes.model.summary
import hu.edzes.player.Engine
import hu.edzes.player.Engine.Event
import hu.edzes.player.HeartRateMonitor
import hu.edzes.sync.Strava
import hu.edzes.sync.StravaActivity
import hu.edzes.sync.TrackPoint
import hu.edzes.sync.buildTcx
import hu.edzes.model.describe
import hu.edzes.sync.mergePoints
import hu.edzes.sync.overlaps
import hu.edzes.sync.planStrava
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import java.time.LocalDate

class LogicTest {
    private fun parse(json: String) = WorkoutParser.parse(Json.parseToJsonElement(json).jsonObject)

    private val strengthDay = parse("""{"title": "Felsőtest A", "sport": "strength", "blocks": [
        {"type": "sets", "exercise": "Fekvenyomás", "sets": 4, "reps": 8, "weight_kg": 60, "rest_s": 120},
        {"type": "timed", "exercise": "Plank", "duration_s": 60, "sets": 3, "rest_s": 30},
        {"type": "interval", "name": "Tabata burpee", "work_s": 20, "rest_s": 10, "rounds": 8},
        {"type": "repeat", "times": 3, "rest_s": 90, "blocks": [
            {"type": "sets", "exercise": "Húzódzkodás", "sets": 1, "reps": "max", "rest_s": 20},
            {"type": "sets", "exercise": "Fekvőtámasz", "sets": 1, "reps": 15, "rest_s": 20},
            {"type": "timed", "exercise": "Plank", "duration_s": 45}]}]}""").workout!!

    private val runDay = parse("""{"title": "Intervall futás", "sport": "run", "blocks": [
        {"type": "segment", "name": "Bemelegítés", "duration_s": 600, "target": "Z2"},
        {"type": "interval", "name": "Gyors", "work_m": 400, "rest_s": 90, "rounds": 6, "target": "Z5"},
        {"type": "repeat", "times": 5, "blocks": [
            {"type": "segment", "name": "Gyors", "distance_m": 1000, "target": "Z4, 4:30/km"},
            {"type": "segment", "name": "Kocogás", "duration_s": 120, "target": "Z1"}]},
        {"type": "segment", "name": "Levezetés", "duration_s": 300}]}""").workout!!

    @Test fun `edzes beolvasasa es osszefoglaloja`() {
        assertEquals("Fekvenyomás — 4 × 8 @ 60 kg, pihenő 2 perc", strengthDay.summary()[0])
        assertEquals("40 perc · Z2", parse("""{"title":"T","sport":"run","target":{"duration_min":40,"hr_zone":2}}""").workout!!.target)
    }

    @Test fun `a hibak helye es oka kiderul`() {
        val errors = parse(
            """{"title":"T","sport":"golf","blocks":[
                 {"type":"sets","exercise":"Guggolás","sets":"3"},
                 {"type":"segment","name":"S","duration_s":60,"distance_m":100},
                 {"type":"repeat","times":2,"blocks":[{"type":"jump"}]}]}"""
        ).errors.joinToString("\n")
        for (expected in listOf(
            "edzés.sport", "edzés.blocks[0].sets", "edzés.blocks[0]: hiányzik a \"reps\"",
            "edzés.blocks[1]: a \"duration_s\" és a \"distance_m\"", "edzés.blocks[2].blocks[0].type",
        )) assertTrue("hiányzik: $expected\n$errors", expected in errors)
    }

    @Test fun `a blokkok lepesekre bomlanak`() {
        val strength = strengthDay.steps()
        // 4 sorozat + 4 pihenő, 3 plank + 3 pihenő, 8 tabata kör + 8 pihenő, 3 húzódzkodás + 2 pihenő (a záró pihenő elmarad)
        // 4 sorozat + 4 pihenő, 3 plank + 3 pihenő, 8 tabata kör + 8 pihenő, 3 kör × (3 gyakorlat + 2 pihenő) + 2 körpihenő
        assertEquals(8 + 6 + 16 + 3 * 5 + 2, strength.size)
        assertEquals("1/4. sorozat · 8 ism. × 60 kg", strength[0].info)
        assertTrue(strength[0].manual && strength[1].rest && strength[1].durationS == 120)
        assertFalse(strength.last().rest)
        val circuit = strength.drop(30)
        assertEquals(
            listOf("Húzódzkodás", "Pihenő", "Fekvőtámasz", "Pihenő", "Plank", "Pihenő", "Húzódzkodás"),
            circuit.take(7).map { it.title },
        )
        assertEquals("1/3. kör · max ism.", circuit[0].info)
        assertEquals(20, circuit[1].durationS)
        assertEquals("1. kör vége", circuit[5].info)
        assertEquals(90, circuit[5].durationS)
        assertEquals("3/3. kör", strength.last().info)
        assertEquals("Plank", strength.last().title)

        val run = runDay.steps()
        assertEquals(1 + 6 * 2 + 5 * 2 + 1, run.size)
        assertEquals(400, run[1].distanceM)
        assertEquals("1/6. kör · Z5", run[1].info)
        assertTrue(run[2].rest && run[2].durationS == 90)
        assertEquals("1/5. kör · Z4, 4:30/km", run[13].info)
        assertEquals("Gyors — 6 × 400 m / pihenő 1 perc 30 mp · Z5", runDay.summary()[1])
    }

    @Test fun `a lejatszo ido, tav es kezi leptetes alapjan halad`() {
        val steps = runDay.steps().take(3)   // 600 mp, 400 m, 90 mp pihenő
        val e = Engine(steps)
        assertNull(Engine(steps).remainingMs())   // van táv alapú lépés: nem tudható előre
        assertEquals(emptyList<Event>(), e.tick(596_000))
        assertEquals(listOf(Event.Countdown(3)), e.tick(1_000))
        assertEquals(listOf(Event.Countdown(2)), e.tick(1_000))
        e.paused = true
        assertEquals(emptyList<Event>(), e.tick(60_000))
        assertEquals(emptyList<Event>(), e.addDistance(50.0))
        e.paused = false
        assertEquals(listOf(Event.Countdown(1)), e.tick(1_000))
        // Az idő alapú szakaszon megtett táv is mérődik (részidőkhöz).
        assertEquals(emptyList<Event>(), e.addDistance(1500.0))
        assertEquals(listOf(Event.Done(steps[0], true, 600_000, 1500.0), Event.Started(steps[1])), e.tick(1_000))
        // Táv alapú szakaszon az idő nem léptet, a megtett táv igen.
        assertEquals(emptyList<Event>(), e.tick(95_000))
        assertEquals(emptyList<Event>(), e.addDistance(399.0))
        assertEquals(listOf(Event.Done(steps[1], true, 95_000, 400.5), Event.Started(steps[2])), e.addDistance(1.5))
        assertEquals(0.0, e.stepDistM, 0.0)
        assertEquals(90_000L, e.remainingMs())
        e.tick(10_000)
        assertEquals(80_000L, e.remainingMs())
        assertEquals(listOf(Event.Started(steps[1])), e.prev())
        // Kézzel átugrott időzített/táv lépés nem számít teljesítettnek.
        assertEquals(listOf(Event.Done(steps[1], false), Event.Started(steps[2])), e.next())
        assertEquals(listOf(Event.Done(steps[2], false), Event.End), e.next())
        assertNull(e.current)
        assertFalse(e.reached)
        assertEquals(emptyList<Event>(), e.next())
        assertEquals(listOf(Event.Started(steps[0])), e.append(listOf(steps[0])))
        assertEquals((596 + 4 + 95 + 10) * 1000L, e.totalMs)
    }

    @Test fun `kezi sorozat a Tovabb gombbal teljesul`() {
        val steps = strengthDay.steps()
        val e = Engine(steps)
        assertEquals(emptyList<Event>(), e.tick(30_000))
        assertEquals(listOf(Event.Done(steps[0], true, 30_000), Event.Started(steps[1])), e.next())
    }

    @Test fun `a terv vegen nem all meg, a terven tuli reszt is meri`() {
        val goal = Workout("Könnyű futás", "run", target = "40 perc · Z2").steps()
        val e = Engine(goal)
        assertEquals(listOf(Event.Done(goal[0], true, 2_400_000), Event.End), e.tick(2_400_000))
        e.tick(135_000); e.addDistance(350.0)
        assertTrue(e.reached)
        assertEquals(listOf(135_000L, 2_535_000L), listOf(e.stepMs, e.totalMs))
        assertEquals(350.0, e.stepDistM, 0.0)
        assertEquals("40 perc megvan", hu.edzes.player.goalText(goal[0], 1))
        assertEquals("A terv megvan", hu.edzes.player.goalText(goal[0], 3))
        // Levezetés a ráadás után: új szakasz, nulláról.
        e.finishWith(goal)
        assertFalse(e.reached)
        assertEquals(0L, e.stepMs)
    }

    @Test fun `terv es teny a vegen`() {
        fun run(min: Int, km: Double?, hist: String? = null, sport: String = "run") =
            Activity(source = "app", sport = sport, title = "", startMs = 0, durationS = min * 60, distanceM = km?.times(1000), hrHist = hist)
        fun result(w: Workout, a: Activity) = hu.edzes.model.planResult(w, a, 200)?.let { it.title to it.text }
        val easy = Workout("Könnyű futás", "run", target = "40 perc · Z2")
        assertEquals("Megvan a terv" to "40 perc volt a terv, 42 lett. A pulzusod 85%-ban Z2-ben volt, 10%-ban fölötte.", result(easy, run(42, 6.0, "110:50,135:850,160:100")))
        assertEquals("Rövidebb lett a tervnél" to "40 perc volt a terv, 25 lett.", result(easy, run(25, null)))
        assertEquals("Megvan a terv" to "8 km volt a terv, 8,35 km lett. Átlagtempó 6:52, a cél 6:45–7:00 volt.",
            result(Workout("Hosszabb futás", "run", target = "8 km · 6:45–7:00/km"), run(0, 8.35).copy(durationS = (8.35 * 412 + 1).toInt())))
        assertEquals("Megvan a terv" to "1300 m volt a terv, 1500 m lett.", result(Workout("Úszás", "swim", target = "1300 m"), run(40, 1.5, sport = "swim")))
        // Más sport lett belőle, vagy nincs mérhető cél: nincs mit összevetni.
        assertNull(result(easy, run(40, null, sport = "football")))
        assertNull(result(Workout("Futás", "run"), run(40, 6.0)))
        // Résztávnál a pihenők miatt az egészre vett zóna félrevezetne.
        val hard = Workout("Résztáv", "run", blocks = listOf(Block("interval", "Gyors", 2, durationS = 300, restS = 120, target = "Z4")))
        assertEquals("Megvan a terv" to "12 perc volt a terv, 12 lett.", result(hard, run(12, 2.0, "135:600")))
    }

    private fun activity(id: Long, startMin: Int, durMin: Int, stravaId: Long? = null) =
        Activity(id = id, source = "app", sport = "run", title = "", startMs = startMin * 60_000L, durationS = durMin * 60, stravaId = stravaId)

    private fun remote(id: Long, startMin: Int, durMin: Int) =
        StravaActivity(id, "", "run", startMin * 60_000L, durMin * 60, null, null)

    @Test fun `Strava terv - atfedot osszekot, ujat feltolt, ismeretlent letolt`() {
        assertTrue(overlaps(0, 600, 300_000, 600))
        assertTrue(overlaps(0, 6000, 1_000_000, 60))
        assertFalse(overlaps(0, 600, 590_000, 600))   // egymás után érő két edzés: a tíz másodperc átfedés nem teszi eggyé
        val local = listOf(activity(1, 0, 30), activity(2, 100, 30), activity(3, 200, 30, stravaId = 77))
        val plan = planStrava(local, listOf(remote(55, 2, 29), remote(77, 200, 30), remote(88, 500, 10)))
        assertEquals(listOf(1L to 55L), plan.links.map { it.first.id to it.second })
        assertEquals(listOf(2L), plan.uploads.map { it.id })
        assertEquals(listOf(88L), plan.imports.map { it.id })
    }

    @Test fun `ugyanaz az edzes masodszor nem megy fel`() {
        // 1: appból feltöltve (77); 2: ugyanaz a Health Connectből még egyszer
        val a = planStrava(listOf(activity(1, 0, 40, stravaId = 77), activity(2, 1, 38)), listOf(remote(77, 0, 40)))
        assertEquals(listOf(2L), a.duplicates.map { it.id })
        assertTrue(a.uploads.isEmpty() && a.links.isEmpty() && a.imports.isEmpty())
        // Egyik sincs még fent: csak az appban mért megy fel, akkor is, ha a másik van előbb.
        val b = planStrava(listOf(activity(3, 0, 40).copy(source = "hc"), activity(4, 1, 38)), emptyList())
        assertEquals(listOf(4L) to listOf(3L), b.uploads.map { it.id } to b.duplicates.map { it.id })
        // Egy távoli edzéshez csak egy helyi kapcsolódik.
        val c = planStrava(listOf(activity(5, 0, 40), activity(6, 1, 38).copy(source = "hc")), listOf(remote(99, 0, 40)))
        assertEquals(listOf(5L) to listOf(6L), c.links.map { it.first.id } to c.duplicates.map { it.id })
    }

    @Test fun `TCX korok - szakaszok es a koztuk levo pihenok, tavveszteseg nelkul`() {
        val points = (0..100).map { TrackPoint(it * 1000L, 47.0 + it * 0.0001, 19.0) }
        assertEquals(listOf(0L to 20_000L, 20_000L to 40_000L, 40_000L to 60_000L, 60_000L to 100_001L), lapWindows(0, points, listOf(20_000L to 40_000L, 60_000L to 100_000L)))
        assertEquals(listOf(0L to 100_001L), lapWindows(0, points, listOf(0L to 100_500L)))   // üres kör nem lesz
        val tcx = buildTcx("run", 0, 100, 1112.0, null, points, listOf(20_000L to 40_000L, 60_000L to 100_000L))
        val doc = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(tcx.byteInputStream())
        val laps = doc.getElementsByTagName("Lap")
        assertEquals(4, laps.length)
        assertEquals(101, doc.getElementsByTagName("Trackpoint").length)
        val meters = Regex("<DistanceMeters>([\\d.]+)").findAll(tcx).sumOf { it.groupValues[1].toDouble() }
        assertEquals(1112.0, meters, 1.0)
    }

    @Test fun `Strava-korok - szerkezetes edzesnel a szakaszok, kulonben a kilometerek`() {
        val km = SetLog(activityId = 1, exercise = "Kilométer", durationS = 300, distanceM = 1000.0, startMs = 0, endMs = 300)
        val fast = SetLog(activityId = 1, exercise = "Gyors", durationS = 90, distanceM = 400.0, startMs = 10, endMs = 20)
        assertEquals(listOf(10L to 20L), segments(listOf(fast, km)))
        assertEquals(listOf(0L to 300L), segments(listOf(km)))
        assertTrue(segments(listOf(km.copy(startMs = null))).isEmpty())   // régi napló: egy kör, mint eddig
        assertEquals("https://www.strava.com/api/v3/", Strava.api(LocalDate.of(2027, 1, 3)))
        assertEquals("https://api-v3.strava.com/", Strava.api(LocalDate.of(2027, 6, 1)))
    }

    @Test fun `Eletem tabla - terv beolvasasa es valtozasok`() {
        val (rows, errors) = Sheet.parsePlan(
            """{"terv":[
              {"azonosito":"a1","datum":"2027-01-03","sport":"run","cim":"Hosszú futás","cel":"8 km · 6:45–7:00/km","megjegyzes":"könnyű","szakaszok":""},
              {"azonosito":"a2","datum":"2027-01-05","sport":"run","cim":"Résztáv","cel":"","megjegyzes":"","szakaszok":"[{\"type\":\"segment\",\"name\":\"Gyors\",\"distance_m\":1000,\"target\":\"Z4\"}]"},
              {"azonosito":"a3","datum":"rossz","sport":"run","cim":"X"},
              {"azonosito":"a4","datum":"2027-01-06","sport":"golf","cim":"X"}]}"""
        )
        assertEquals(listOf("a1", "a2"), rows.map { it.extId })
        assertEquals(2, errors.size)   // a hibás sor nem tűnik el szó nélkül
        assertTrue(errors.toString(), "X: rossz dátum" == errors[0] && "golf" in errors[1])
        assertEquals(405..420, targetPace(kotlinx.serialization.json.Json.decodeFromString<Workout>(rows[0].workoutJson).target))
        assertEquals("hibás kulcs", runCatching { Sheet.parsePlan("""{"hiba":"hibás kulcs"}""") }.exceptionOrNull()?.message)

        val day = LocalDate.of(2027, 1, 1).toEpochDay()
        val own = Planned(id = 1, programId = null, date = day, title = "Saját", sport = "run", workoutJson = "{}")
        val old = rows[0].copy(id = 2, title = "Régi cím")
        val done = rows[1].copy(id = 3, title = "Megvolt", status = "DONE")
        val gone = rows[0].copy(id = 4, extId = "a9")
        val (up, del) = Sheet.planChanges(listOf(own, old, done, gone), rows, day)
        assertEquals(listOf(2L to "Hosszú futás"), up.map { it.id to it.title })   // a kész edzéshez nem nyúlunk
        assertEquals(listOf(4L), del.map { it.id })                                 // a sajáthoz sem
        val seen = rows.map { "${it.extId}|${it.date}|${it.workoutJson}" }.toSet()
        assertTrue(Sheet.planChanges(listOf(rows[0].copy(id = 2, date = day + 9)), rows, day, seen).first.isEmpty())   // telefonon áthelyezve: marad
    }

    @Test fun `Eletem tabla - eredmeny`() {
        val a = Activity(id = 1, source = "app", sport = "run", title = "Futás", startMs = 5, durationS = 3270, distanceM = 8046.0, avgHr = 141, hrHist = "140:1800,170:600")
        val o = Sheet.result(a, Feedback(1, 2, "jó volt"), "a1", 200).toString()
        for (part in listOf(""""azonosito":"5"""", """"terv":"a1"""", """"perc":54.5""", """"km":8.05""", """"pulzus":141""", """"zonak":"Z1:0 Z2:30 Z3:0 Z4:10 Z5:0"""", """"nehezseg":2""", """"megjegyzes":"jó volt""""))
            assertTrue("$part\n$o", part in o)
    }

    @Test fun `heti osszesito`() {
        val today = LocalDate.of(2026, 12, 30)   // szerda
        fun ms(d: LocalDate) = d.atTime(18, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        fun plan(d: LocalDate, sport: String, status: String) = Planned(programId = null, date = d.toEpochDay(), title = "", sport = sport, workoutJson = "{}", status = status)
        val w = weekSummary(
            listOf(plan(today, "swim", "DONE"), plan(today.plusDays(4), "run", "PLANNED"), plan(today.plusDays(9), "run", "PLANNED")),
            listOf(Activity(source = "app", sport = "run", title = "", startMs = ms(today.minusDays(1)), durationS = 5700, distanceM = 8000.0)), today,
        )
        assertEquals("1/2 kész", w.progress)
        assertEquals("1 ó 35 p · futás 8,00 km", w.totals)
        assertEquals(listOf(null, "run", "swim", null, null, null, "run"), w.days.map { it.sport })
        assertEquals(listOf(1, 2), w.days.withIndex().filter { it.value.done }.map { it.index })
    }

    @Test fun `sorozatok leirasa`() {
        val logs = listOf(
            SetLog(activityId = 1, exercise = "Fekvenyomás", reps = 8, weightKg = 60.0),
            SetLog(activityId = 1, exercise = "Plank", durationS = 60),
            SetLog(activityId = 1, exercise = "Fekvenyomás", reps = 7, weightKg = 62.5),
            SetLog(activityId = 1, exercise = "Húzódzkodás", reps = 10),
            SetLog(activityId = 1, exercise = "Gyors", durationS = 92, distanceM = 400.4),
            SetLog(activityId = 1, exercise = "Gyors", durationS = 95, distanceM = 401.0),
        )
        assertEquals("Fekvenyomás: 8×60 kg, 7×62,5 kg\nPlank: 1 perc\nHúzódzkodás: 10 ism.\nGyors: 400 m 1:32, 401 m 1:35", describe(logs))
    }

    @Test fun `TCX - GPS pontok pulzussal, GPS nelkul elosztott tavval`() {
        val route = listOf(TrackPoint(10_000, 47.5, 19.0, 120.0), TrackPoint(100_000, 47.6, 19.1))
        val hr = listOf(TrackPoint(9_000, hr = 140), TrackPoint(50_000, hr = 150))
        val merged = mergePoints(route, hr)
        assertEquals(listOf(140, null), merged.map { it.hr })   // a második ponthoz a pulzus már 30 mp-nél régebbi
        val tcx = buildTcx("run", 0, 100, 1500.0, 90, merged)
        assertTrue("Sport=\"Running\"" in tcx && "<Id>1970-01-01T00:00:00Z</Id>" in tcx)
        assertTrue("<Trackpoint><Time>1970-01-01T00:00:10Z</Time><Position><LatitudeDegrees>47.5</LatitudeDegrees><LongitudeDegrees>19.0</LongitudeDegrees></Position><AltitudeMeters>120.0</AltitudeMeters><HeartRateBpm><Value>140</Value></HeartRateBpm></Trackpoint>" in tcx)
        javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(tcx.byteInputStream())

        val swim = buildTcx("swim", 0, 100, 1000.0, null, mergePoints(emptyList(), hr))
        assertTrue("Sport=\"Other\"" in swim && "<DistanceMeters>500.0</DistanceMeters><HeartRateBpm><Value>150" in swim)
    }

    @Test fun `belteri bicikli es uszas`() {
        assertEquals(listOf("indoor", "indoor", "bike"), listOf(hu.edzes.model.sportOfStrava("VirtualRide"), hu.edzes.model.sportOfStrava("Ride", trainer = true), hu.edzes.model.sportOfStrava("Ride")))
        // A betervezett bringát a beltéri is teljesíti.
        assertEquals(hu.edzes.model.sportGroup("bike"), hu.edzes.model.sportGroup("indoor"))
        assertEquals("30,0", hu.edzes.ui.fmtPace(120, "indoor"))
        assertEquals("2:15", hu.edzes.ui.fmtPace(1350, "swim"))   // 1000 m 22:30 alatt = 2:15 / 100 m
        val (rows, errors) = Sheet.parsePlan("""{"terv":[{"azonosito":"1","datum":"2027-01-05","sport":"indoor","cim":"Tekerés","cel":"40 perc · Z2"}]}""")
        assertEquals(listOf("indoor") to emptyList<String>(), rows.map { it.sport } to errors)
    }

    @Test fun `Bluetooth pulzus ertelmezese`() {
        assertEquals(142, HeartRateMonitor.parseHeartRate(byteArrayOf(0x00, 142.toByte())))
        assertEquals(300, HeartRateMonitor.parseHeartRate(byteArrayOf(0x01, 0x2C, 0x01)))
        assertNull(HeartRateMonitor.parseHeartRate(byteArrayOf(0x00)))
        assertEquals("180d", HeartRateMonitor.short(java.util.UUID.fromString("0000180d-0000-1000-8000-00805f9b34fb")))
        assertEquals("abcdef01-0000-1000-8000-00805f9b34fc", HeartRateMonitor.short(java.util.UUID.fromString("abcdef01-0000-1000-8000-00805f9b34fc")))
        assertTrue(HeartRateMonitor.looksLikeWearable("Google Fitbit Air") && HeartRateMonitor.looksLikeWearable("Polar H10"))
        assertFalse(HeartRateMonitor.looksLikeWearable("JBL Tune 510BT") || HeartRateMonitor.looksLikeWearable(null))
    }

    @Test fun `intervall blokk tavval is megadhato, de csak egyfelekeppen`() {
        fun interval(work: String) = parse("""{"title":"T","sport":"run","blocks":[{"type":"interval",$work"rest_s":60,"rounds":4}]}""")
        assertEquals(400, interval("\"work_m\":400,").workout!!.blocks[0].distanceM)
        assertTrue("\"work_s\" és a \"work_m\"" in interval("").errors.single())
        assertTrue("\"work_s\" és a \"work_m\"" in interval("\"work_m\":400,\"work_s\":60,").errors.single())
    }

    @Test fun `intervall-szerkeszto edzese`() {
        val run = intervalWorkout("run", "", 10, 400, true, 90, 6, 5)
        assertEquals("6 × 400 m / 90 mp", run.title)
        assertEquals(listOf("Bemelegítés — 10 perc", "Gyors — 6 × 400 m / pihenő 1 perc 30 mp", "Levezetés — 5 perc"), run.summary())
        assertEquals(1 + 12 + 1, run.steps().size)
        val gym = intervalWorkout("hiit", " Tabata ", 10, 20, false, 10, 8, 5)
        assertEquals("Tabata", gym.title)
        assertEquals(listOf("Munka — 8 × 20 mp / pihenő 10 mp"), gym.summary())
        assertEquals((8 * 20 + 7 * 10) * 1000L, Engine(gym.steps()).remainingMs())   // a záró pihenő elmarad
    }

    @Test fun `pulzuszonak, hisztogram, terheles`() {
        assertEquals(listOf(0, 1, 1, 2, 2, 3, 3, 4, 4, 5), listOf(90, 100, 129, 130, 155, 156, 169, 170, 183, 184).map { zoneOf(it, 200) })
        assertEquals(4, targetZone("1/5. kör · Z4, 4:30/km"))
        assertEquals(2, targetZone("40 perc · z2"))
        assertNull(targetZone("könnyű"))
        // 60 mp 141-en, 30 mp 163-on (10 mp-enkénti mintákkal), majd egy 100 mp-es kihagyás, amiből csak 30 mp számít
        val samples = (0 until 6).map { it * 10_000L to 141 } + (6 until 9).map { it * 10_000L to 163 } + listOf(90_000L to 182, 190_000L to 150)
        val hist = hrHistogram(samples)!!
        assertEquals("140:60,160:30,180:30", hist)
        assertEquals(listOf(0, 0, 60, 30, 30, 0), zoneSeconds(hist, 200)!!.toList())
        val a = Activity(source = "app", sport = "run", title = "", startMs = 0, durationS = 600, avgHr = 150, hrHist = hist)
        assertEquals(1.0 * 2 + 0.5 * 3 + 0.5 * 4, trainingLoad(a, 200), 1e-9)
        assertEquals(10.0 * 2, trainingLoad(a.copy(hrHist = null), 200), 1e-9)   // átlagpulzus 150 = Z2
        assertEquals(10.0 * 2, trainingLoad(a, null), 1e-9)
        val form = formSeries(List(60) { 42.0 })
        assertTrue(form.last().fatigue > form.last().fitness && form.last().fatigue < 42.0)
        assertEquals(1.0, form[0].fitness, 1e-9)
    }

    @Test fun `edzo csak tartos elteresnel szol, konnyu edzesen nem hajszol`() {
        val c = Coach()
        fun hr(ms: Long, zone: Int, target: Int) = c.check(ms, ms, drift(zone, target, null, null))
        assertNull(hr(10_000, 5, 2))            // a lépés eleje: türelem
        assertNull(hr(50_000, 3, 2))            // most lépett ki
        assertNull(hr(60_000, 3, 2))
        assertEquals("Magas a pulzus, lassíts", hr(66_000, 3, 2))
        assertNull(hr(90_000, 3, 2))            // 45 mp-en belül nem ismétel
        assertNull(hr(100_000, 2, 2))           // visszatért
        assertNull(hr(120_000, 1, 2))
        assertNull(hr(200_000, 1, 2))           // Z2 alatt sem sürget
        assertNull(hr(210_000, 2, 4))
        assertEquals("Alacsony a pulzus, gyorsíts", hr(226_000, 2, 4))
    }

    @Test fun `tempocel vezet, de a pulzuscel erosebb`() {
        assertEquals(405..420, targetPace("8 km · 6:45–7:00/km"))
        assertEquals(405..420, targetPace("6:45-7:00 perc/km"))
        assertEquals(270..270, targetPace("1/5. kör · Z4, 4:30/km"))
        assertNull(targetPace("40 perc · Z2"))
        val goal = 405..420
        assertEquals(Drift.TOO_FAST, drift(null, null, 394, goal))
        assertNull(drift(null, null, 395, goal))
        assertNull(drift(null, null, 430, goal))
        assertEquals(Drift.TOO_SLOW, drift(null, null, 431, goal))
        assertNull(drift(2, 2, 300, goal))                          // a pulzus rendben: a tempó csak kiírva
        assertEquals(Drift.TOO_FAST, drift(null, 2, 300, goal))     // nincs élő pulzus: a tempó vezet
        assertNull(drift(null, null, null, goal))                   // nincs GPS
        val c = Coach()
        assertNull(c.check(50_000, 50_000, Drift.TOO_FAST))
        assertNull(c.check(69_000, 69_000, Drift.TOO_FAST))
        assertEquals("Túl gyors, lassíts egy kicsit", c.check(70_000, 70_000, Drift.TOO_FAST))
    }

    @Test fun `emelkedon es Z2-ben nem surget`() {
        // 8 méterenként egy pont, a GPS-magasság ±1 métert ugrál.
        fun hill(percent: Double, m: Int = 100) = slopePercent((0..m step 8).map { it.toDouble() to 120 + it * percent / 100 + (if (it % 16 == 0) 1 else -1) })
        assertEquals(5.0, hill(5.0)!!, 0.7)
        assertEquals(-5.0, hill(-5.0)!!, 0.7)
        assertEquals(0.0, hill(0.0)!!, 0.7)
        assertNull(hill(5.0, 40))
        // Tempócél az egész futásra, 7:30-as tempó.
        val slow = drift(2, null, 450, 405..420)!!
        assertTrue(slow.excused(5.0, null, steady = true))          // emelkedő, pulzusmérő nélkül is
        assertTrue(slow.excused(0.0, 2, steady = true))             // síkon, de Z2-ben
        assertFalse(slow.excused(0.0, 1, steady = true))
        assertFalse(slow.excused(null, null, steady = true))
        assertFalse(slow.excused(0.0, 3, steady = false))           // résztávnál a tempó a feladat…
        assertTrue(slow.excused(5.0, 3, steady = false))            // …de emelkedőn ott sem sürget
        assertTrue(Drift.TOO_FAST.excused(-4.0, 2, steady = true))
        assertFalse(Drift.TOO_FAST.excused(4.0, 2, steady = true))
        assertFalse(Drift.HR_HIGH.excused(5.0, 3, steady = true))   // a magas pulzusra emelkedőn is szól
    }

    @Test fun `folyamatos szakasz es resztav`() {
        fun seg(target: String, min: Int? = null, m: Int? = null) = Block("segment", "", durationS = min?.times(60), distanceM = m, target = target)
        fun steady(vararg b: Block) = Workout("", "run", blocks = b.toList()).steps().let { all -> all.filter { !it.rest }.map { isSteady(it, all) } }
        assertEquals(listOf(true, true, true), steady(seg("Z1", 10), seg("6:45/km", m = 8000), seg("Z1", 5)))       // hosszú, könnyű fő rész
        assertEquals(listOf(true, false, true), steady(seg("7:00/km", 10), seg("4:55/km", 20), seg("7:00/km", 10)))  // tempófutás
        assertEquals(listOf(true, false, false), steady(seg("Z2", 10), Block("interval", "Gyors", 2, distanceM = 1000, restS = 90, target = "4:30/km")))
        assertEquals(listOf(false, false), steady(Block("interval", "Gyors", 2, durationS = 1200, restS = 60, target = "5:00/km")))
        val goal = Workout("", "run", target = "8 km · 6:45–7:00/km").steps()
        assertTrue(isSteady(goal.single(), goal))
        assertTrue(isSteady(null, goal))
    }

    @Test fun `atlagpulzus a hisztogrambol`() {
        assertEquals(162, histAvg("150:600,170:600"))   // 5-ös sávok közepe
        assertNull(histAvg("150:0"))
    }

    @Test fun `terkep-kivagas`() {
        val route = listOf(47.50 to 19.00, 47.52 to 19.03)
        val fit = fitMap(route, 1000.0, 800.0, 70.0, 400.0)
        assertTrue("${fit.tilePx}", fit.tilePx in 400.0..800.0)
        for ((lat, lon) in route) assertTrue(fit.x(lon) in 69.9..930.1 && fit.y(lat) in 69.9..730.1)
        assertTrue(fit.y(47.52) < fit.y(47.50) && fit.x(19.00) < fit.x(19.03))   // észak felül, kelet jobbra
        val tiles = fit.tiles(1000.0, 800.0)
        assertTrue(tiles.size in 4..16)
        assertTrue(tiles.minOf { fit.tileX(it.first) } <= 0 && tiles.maxOf { fit.tileX(it.first + 1) } >= 1000)
        // Budapest belvárosa 14-es szinten a 9058/5729-es csempén van.
        assertEquals(9058 to 5729, fitMap(listOf(47.4979 to 19.0402, 47.4979 to 19.0402), 10.0, 10.0, 0.0, 256.0).let { f ->
            val shift = f.zoom - 14
            f.tiles(1.0, 1.0).first().let { (it.first shr shift) to (it.second shr shift) }
        })
    }

    @Test fun `Strava utvonal`() {
        val o = Json.parseToJsonElement("""{"latlng":{"data":[[47.5,19.0],[47.6,19.1]]},"time":{"data":[0,5]},"altitude":{"data":[100.5,101]}}""").jsonObject
        assertEquals(listOf(TrackPoint(1000, 47.5, 19.0, 100.5), TrackPoint(6000, 47.6, 19.1, 101.0)), Strava.parseRoute(o, 1000))
        assertTrue(Strava.parseRoute(Json.parseToJsonElement("""{"time":{"data":[0]}}""").jsonObject, 0).isEmpty())
    }

    @Test fun `tempo a GPS pontokbol`() {
        // másodpercenként 0,0001 fok észak felé = ~11,1 m/s -> ~90 mp/km
        val pts = (0..100).map { Triple(it * 1000L, 47.0 + it * 0.0001, 19.0) }
        val pace = paceSeries(pts)
        assertEquals(3, pace.size)
        assertEquals(90f, pace[0].second, 1f)
        assertEquals(15_000L, pace[0].first)
        assertEquals(11.1, haversineM(47.0, 19.0, 47.0001, 19.0), 0.1)
    }

    @Test fun `edzesnaplo Claude-nak`() {
        val day = LocalDate.of(2026, 11, 11)
        fun ms(d: LocalDate) = d.atTime(18, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val acts = listOf(
            Activity(id = 1, source = "app", sport = "run", title = "Intervall", startMs = ms(day), durationS = 3000, distanceM = 10000.0, avgHr = 150, hrHist = "140:1800,170:1200"),
            Activity(id = 2, source = "hc", sport = "strength", title = "Felsőtest", startMs = ms(day.minusDays(8)), durationS = 3600),
            Activity(id = 3, source = "hc", sport = "walk", title = "Rejtett", startMs = ms(day), durationS = 600, hidden = true),
            Activity(id = 4, source = "hc", sport = "run", title = "Régi", startMs = ms(day.minusDays(60)), durationS = 600),
        )
        val logs = mapOf(1L to listOf(SetLog(activityId = 1, exercise = "Gyors", durationS = 92, distanceM = 400.0)), 2L to listOf(SetLog(activityId = 2, exercise = "Fekvenyomás", reps = 8, weightKg = 60.0)))
        val planned = listOf(
            Planned(programId = 1, date = day.plusDays(2).toEpochDay(), title = "Hosszú futás", sport = "run", workoutJson = "{\"title\":\"Hosszú futás\",\"sport\":\"run\",\"target\":\"90 perc · Z2\"}"),
            Planned(programId = 1, date = day.minusDays(1).toEpochDay(), title = "Úszás", sport = "swim", workoutJson = "{}", status = "SKIPPED"),
            Planned(programId = 1, date = day.toEpochDay(), title = "Intervall", sport = "run", workoutJson = "{}", status = "DONE"),
        )
        val r = trainingReport(acts, logs, planned, 200, day, 4, mapOf(1L to Feedback(1, 4, "meleg volt")))
        for (expected in listOf(
            "# Edzésnapló — utolsó 4 hét (2026-10-19 – 2026-11-11)",
            "| 2026-11-09 | 1 | 50:00 | 10,00 km | 0,00 km | 0,00 km | 140 | 1/3 |",
            "| 2026-11-02 | 1 | 1:00:00 | 0,00 km | 0,00 km | 0,00 km | 120 | 0/0 |",
            "### 2026-11-11 — Futás: Intervall\n- idő 50:00, táv 10,00 km, tempó 5:00/km, átlagpulzus 150\n- zónaidők: Z2 30:00, Z4 20:00\n- nehézség 4/5: meleg volt\n- Gyors: 400 m 1:32",
            "- Fekvenyomás: 8×60 kg",
            "- 2026-11-13 — Futás: Hosszú futás (90 perc · Z2)",
            "## Kihagyott / el nem végzett tervek\n\n- 2026-11-10 — Úszás: Úszás",
        )) assertTrue("hiányzik: $expected\n$r", expected in r)
        assertFalse("Rejtett" in r || "Régi" in r)
    }

    @Test fun `kozredzes - gyakorlatonkenti sorozatokbol korok`() {
        fun sets(name: String, n: Int, rest: Int = 30) = Block("sets", name, n, "10", restS = rest)
        val w = Workout("Kör", "strength", blocks = listOf(
            Block("segment", "Bemelegítés", durationS = 300),
            sets("Guggolás", 3), sets("Fekvőtámasz", 3), Block("timed", "Plank", 3, durationS = 40, restS = 60),
            sets("Húzódzkodás", 4),
        ))
        assertTrue(w.canCircuit())
        val c = w.asCircuit()
        assertEquals(listOf("segment", "repeat", "sets"), c.blocks.map { it.type })
        assertEquals(3, c.blocks[1].sets)
        assertEquals(listOf("Guggolás", "Fekvőtámasz", "Plank"), c.blocks[1].blocks.map { it.name })
        assertTrue(c.blocks[1].blocks.all { it.sets == 1 })
        assertEquals(
            listOf("Bemelegítés", "Guggolás", "Pihenő", "Fekvőtámasz", "Pihenő", "Plank", "Pihenő", "Guggolás"),
            c.steps().take(8).map { it.title },
        )
        assertEquals("2/3. kör · 10 ism.", c.steps()[7].info)
        // Egyetlen gyakorlat vagy eltérő sorozatszám: nincs mit körbe szervezni.
        assertFalse(Workout("A", "strength", blocks = listOf(sets("Guggolás", 3), sets("Evezés", 4))).canCircuit())
        assertEquals(listOf("3 kör: [Guggolás — 1 × 10, pihenő 30 mp + Fekvőtámasz — 1 × 10, pihenő 30 mp + Plank — 1 × 40 mp, pihenő 1 perc]"), c.summary().drop(1).take(1))
    }

    @Test fun `kilometeres reszidok`() {
        val s = Splits(1000)
        assertNull(s.update(999.0, 300_000))
        assertEquals(305, s.update(1004.0, 305_000))
        assertNull(s.update(1500.0, 450_000))
        assertEquals(290, s.update(2001.0, 595_000))
        assertEquals(listOf(305, 290), s.times)
        assertEquals(450.0 to 120, s.rest(2450.0, 715_000))
        assertNull(s.rest(2050.0, 715_000))   // 100 m alatt nem számít
    }

    @Test fun `gyakorlatnevek Strava-azonositora`() {
        val cases = mapOf(
            "Fekvenyomás" to "BARBELL_BENCH_PRESS", "Ferde kézi fekvenyomás" to "INCLINE_DUMBBELL_BENCH_PRESS",
            "Guggolás" to "BARBELL_BACK_SQUAT", "Serleg guggolás" to "GOBLET_SQUAT", "Bolgár guggolás" to "DUMBBELL_BULGARIAN_SPLIT_SQUATS",
            "Román felhúzás" to "ROMANIAN_DEADLIFTS", "Felhúzás" to "BARBELL_DEADLIFT", "Húzódzkodás" to "PULL_UP_GENERIC",
            "Lehúzás csigán" to "LAT_PULLDOWN", "Döntött törzsű evezés" to "BENT_OVER_BARBELL_ROW", "Kézi evezés" to "DUMBBELL_ROW",
            "Fekvőtámasz" to "PUSH_UP_GENERIC", "Vállnyomás" to "OVERHEAD_BARBELL_PRESS", "Oldalemelés" to "LATERAL_RAISE_GENERIC",
            "Bicepsz" to "STANDING_DUMBBELL_BICEPS_CURL", "Lábhajlítás gépen" to "LEG_CURL_GENERIC", "Tricepsz letolás" to "TRICEPS_PRESSDOWN",
            "Plank" to "PLANK_GENERIC", "Oldalsó plank" to "SIDE_PLANK", "Burpee" to "BURPEE", "Kitörés" to "LUNGE_GENERIC",
            "Csípőemelés" to "HIP_THRUST", "Hasprés" to "CRUNCH", "Bench press" to "BARBELL_BENCH_PRESS", "Ismeretlen mozdulat" to "TOTAL_BODY_GENERIC",
            "barbell_back_squat" to "BARBELL_BACK_SQUAT",
        )
        for ((name, id) in cases) assertEquals(name, id, StravaExercises.of(name))
        assertTrue(cases.values.all { it in StravaExercises.ALL })
        assertEquals("ARNOLD_PRESS", StravaExercises.of("Vállnyomás", "arnold_press"))
        assertEquals("OVERHEAD_BARBELL_PRESS", StravaExercises.of("Vállnyomás", "NINCS_ILYEN"))
        // a tervben megadott azonosítót ellenőrzi a beolvasás
        fun squat(id: String) = parse("""{"title":"T","sport":"strength","blocks":[{"type":"sets","exercise":"Guggolás","sets":3,"reps":5,"strava_exercise":"$id"}]}""")
        assertEquals("BARBELL_FRONT_SQUAT", squat("barbell_front_squat").workout!!.blocks[0].strava)
        assertTrue("ismeretlen Strava gyakorlat" in squat("BACK_SQUATZ").errors.single())
    }

    @Test fun `Strava erőedzés JSON`() {
        val start = java.time.Instant.parse("2026-11-19T07:00:00Z").toEpochMilli()
        // tört másodperces kezdés: a JSON-ban egész másodpercre kerekítve
        assertTrue("\"start_time\":\"2026-11-19T07:00:00Z\"" in buildStrengthJson(start + 639, 60, null, listOf(SetLog(activityId = 1, exercise = "Plank", durationS = 30)), emptyList()).toString())
        val logs = listOf(
            SetLog(activityId = 1, exercise = "Fekvenyomás", reps = 8, weightKg = 60.0),
            SetLog(activityId = 1, exercise = "Húzódzkodás", reps = 10),
            SetLog(activityId = 1, exercise = "Plank", durationS = 45, strava = "SIDE_PLANK"),
            SetLog(activityId = 1, exercise = "Guggolás", reps = 0),                        // kihagyott sorozat
            SetLog(activityId = 1, exercise = "Kilométer", durationS = 300, distanceM = 1000.0), // részidő, nem sorozat
        )
        val hr = listOf(TrackPoint(start - 5000, hr = 90), TrackPoint(start + 5000, hr = 120), TrackPoint(start + 5500, hr = 121), TrackPoint(start + 10_000, hr = 130))
        val json = buildStrengthJson(start, 3600, 300, logs, hr, java.time.ZoneId.of("Europe/Budapest")).toString()
        assertEquals(
            """{"version":"1.0","start_time":"2026-11-19T07:00:00Z","utc_offset":3600,"elapsed_time":3600,"total_calories":300,""" +
                """"creator":{"name":"Edzés app"},"streams":{"time":[5,10],"heartrate":[120,130]},"sets":[""" +
                """{"exercise_type":"BARBELL_BENCH_PRESS","repetitions":8,"weight":60.0},{"exercise_type":"PULL_UP_GENERIC","repetitions":10},""" +
                """{"exercise_type":"SIDE_PLANK","duration":45}]}""",
            json,
        )
        assertEquals("HighIntensityIntervalTraining", hu.edzes.model.stravaType("hiit"))
        assertEquals("Erősítő edzés – felsőtest, törzs", strengthDescription(logs))
        assertEquals(
            listOf("felsőtest", "felsőtest", "láb", "láb", "törzs", "törzs", "felsőtest", "egész test"),
            listOf("PULL_UP_GENERIC", "DUMBBELL_ROW", "DUMBBELL_BULGARIAN_SPLIT_SQUATS", "SINGLE_LEG_ROMANIAN_DEADLIFTS",
                "HANGING_LEG_RAISE", "SIDE_PLANK", "DUMBBELL_REAR_DELT_FLY", "BURPEE").map(StravaExercises::area),
        )
    }

    @Test fun `dupla edzes felismerese a Stravaban`() {
        val dupes = remoteDuplicates(listOf(remote(1, 0, 60), remote(2, 100, 30), remote(3, 5, 50), remote(4, 200, 10)))
        assertEquals(listOf(3L), dupes.map { it.id })
    }

    @Test fun `Strava duplikatum felismerese`() {
        assertEquals(123L, Strava.duplicateId("edzes.tcx duplicate of <a href='/activities/123'>Reggeli futás</a>"))
        assertNull(Strava.duplicateId("The file is empty"))
    }

    private val day = LocalDate.of(2026, 12, 28)
    private fun readings(vararg v: Double) = v.mapIndexed { i, x -> hu.edzes.model.Reading(day.minusDays(v.size - 1L - i), x) }
    private fun night(bedMin: Int, vararg parts: Pair<hu.edzes.model.SleepStage, Int>): hu.edzes.model.Night {
        val bed = day.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli() + bedMin * 60_000L
        var t = bed
        val list = parts.map { (s, m) -> hu.edzes.model.SleepPart(s, t, t + m * 60_000L).also { t += m * 60_000L } }
        return hu.edzes.model.Night(bed, t, list)
    }

    @Test fun `alvas osszesitese es pontszama`() {
        val s = hu.edzes.model.SleepStage.entries
        val good = night(-20, s[2] to 240, s[3] to 120, s[1] to 120, s[0] to 20)   // 8 óra alvás, 500 perc az ágyban
        assertEquals(8 * 3600, good.asleepS)
        assertEquals(0.96, good.efficiency, 0.001)
        assertEquals(83, good.score)   // 8 óra: 41, 50% mély és REM: 19, 96% hatékonyság: 12, egy ébredés: 11 (kerekítve)
        assertEquals(day, good.day)
        assertEquals(-20, hu.edzes.model.bedMinutes(good.startMs))
        val short = night(60, s[2] to 200, s[3] to 40, s[0] to 60)
        assertEquals(19, short.score)   // 4 óra: 8, 17% mély: 0, 80% hatékonyság: 0, egy ébredés: 11
        assertEquals(listOf("kiváló", "jó", "közepes", "gyenge"), listOf(90, 89, 79, 59).map { hu.edzes.model.scoreLabel(it) })
        assertNull(night(0, s[2] to 60).score)
        // naponként a leghosszabb alvás marad, a délutáni szunyókálás kimarad
        assertEquals(listOf(good), hu.edzes.model.mainNights(listOf(night(840, s[2] to 40), good)))
    }

    @Test fun `konnyebb nap csak ket jelnel`() {
        val s = hu.edzes.model.SleepStage.entries
        val calm = doubleArrayOf(55.0, 54.0, 56.0, 55.0, 54.0, 56.0, 55.0, 55.0)
        val hr = hu.edzes.model.Vital.RESTING_HR
        val hrv = hu.edzes.model.Vital.HRV
        val shortNight = listOf(night(0, s[2] to 300))
        fun hint(nights: List<hu.edzes.model.Night>, lastHr: Double, lastHrv: Double, today: LocalDate = day) =
            hu.edzes.model.easyDayHint(hu.edzes.model.Health(nights, mapOf(hr to readings(*calm, lastHr), hrv to readings(*calm, lastHrv))), today)
        assertNull(hint(shortNight, 55.0, 55.0))
        assertNull(hint(emptyList(), 62.0, 70.0))   // a magas HRV nem rossz jel
        assertTrue("rövid alvás, magas nyugalmi pulzus" in hint(shortNight, 62.0, 55.0)!!)
        assertTrue("alacsony HRV" in hint(emptyList(), 62.0, 40.0)!!)
        assertNull(hint(shortNight, 62.0, 40.0, day.plusDays(1)))   // tegnapi adatból nincs mai javaslat
        assertNull(hu.edzes.model.normalRange(hr, readings(55.0, 54.0, 56.0)))
    }

    @Test fun `hoterkep ott a legerosebb, ahol a legtobb ido telt`() {
        val here = (0..60).map { Triple(it * 5000L, 47.5, 19.0) }
        val there = (1..10).map { Triple(300_000L + it * 5000L, 47.5005, 19.001) }
        val heat = hu.edzes.model.heatmap(here + there)!!
        fun at(lat: Double, lon: Double) = heat.values[((heat.north - lat) / (heat.north - heat.south) * heat.rows).toInt() * heat.cols + ((lon - heat.west) / (heat.east - heat.west) * heat.cols).toInt()]
        assertEquals(1f, at(47.5, 19.0), 0.01f)
        assertTrue(at(47.5005, 19.001) in 0.05f..0.5f)
        assertEquals(0f, at(47.50025, 19.0005), 0.01f)
        assertNull(hu.edzes.model.heatmap(here.take(1)))
    }

    @Test fun `otthoni erosites`() {
        for (w in hu.edzes.model.HOME_STRENGTH) {
            assertTrue(w.blocks.last().blocks.all { it.strava in StravaExercises.ALL })
            assertEquals(3, w.steps().count { it.exercise == w.blocks.last().blocks.first().name })
        }
    }

    @Test fun `naplo nyito mondatai`() {
        fun act(date: String, source: String = "app", km: Double? = null) = Activity(source = source, sport = "run", title = "F",
            startMs = LocalDate.parse(date).atTime(10, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli(), durationS = 3000, distanceM = km?.times(1000))
        val today = LocalDate.parse("2026-12-29")   // kedd
        val list = listOf(act("2026-10-20"), act("2026-11-20"), act("2026-11-30"), act("2026-12-14"), act("2026-12-22", km = 8.04), act("2026-12-23", "hc", 12.0))
        assertEquals(
            listOf("Decemberben eddig 3 edzésed volt, összesen 2 óra 30 perc", "Ez 2 edzéssel több, mint novemberben ugyaneddig a napig.",
                "2 hete egyetlen hetet sem hagytál ki."),
            hu.edzes.model.diaryStory(list, today),
        )
        assertEquals(listOf("Decemberben még nem edzettél"), hu.edzes.model.diaryStory(emptyList(), today))
        assertEquals("Jó reggelt, Anna!", hu.edzes.model.greeting(7, "Anna"))
        assertEquals("Szia!", hu.edzes.model.greeting(13, ""))
    }

    @Test fun `az utolso het az elozo napokhoz merve`() {
        val today = LocalDate.parse("2026-12-29")
        val list = (13L downTo 0L).map { hu.edzes.model.Reading(today.minusDays(it), if (it < 7) 52.0 else 56.0) }
        assertEquals(52.0 to 56.0, hu.edzes.model.weekVsBefore(list, today))
        assertEquals(null, hu.edzes.model.weekVsBefore(list.takeLast(9), today))
    }

    @Test fun `diagramok kerek beosztasa`() {
        assertEquals(listOf(52.0, 54.0, 56.0, 58.0, 60.0, 62.0), hu.edzes.model.axis(53.0, 61.0).ticks)
        val pace = hu.edzes.model.axis(285.0, 372.0, hu.edzes.model.PACE_STEPS)
        assertEquals(listOf(270.0, 300.0, 330.0, 360.0, 390.0), pace.ticks)
        assertEquals(listOf(0.0, 3600.0, 7200.0, 10800.0, 14400.0), hu.edzes.model.axis(0.0, 13000.0, hu.edzes.model.HOUR_STEPS).ticks)
        assertEquals(listOf(55.0, 56.0), hu.edzes.model.axis(55.0, 55.0, listOf(1.0, 2.0)).ticks)   // egyetlen érték
        assertEquals(listOf(0, 15, 30, 45), hu.edzes.model.minuteTicks(52.0))
        assertEquals(listOf(0, 1, 2), hu.edzes.model.minuteTicks(2.5))
    }
}
