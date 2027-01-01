package hu.edzes.model

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class SleepStage(val label: String) { AWAKE("Ébren"), REM("REM"), LIGHT("Könnyű"), DEEP("Mély") }

class SleepPart(val stage: SleepStage, val startMs: Long, val endMs: Long)

class ScorePart(val label: String, val points: Int, val max: Int)

/** Egy éjszaka alvása. A nap az ébredés napja. */
class Night(val startMs: Long, val endMs: Long, val parts: List<SleepPart>) {
    val day: LocalDate get() = dayOfMs(endMs)
    fun seconds(stage: SleepStage) = (parts.filter { it.stage == stage }.sumOf { it.endMs - it.startMs } / 1000).toInt()
    val asleepS = ((endMs - startMs) / 1000).toInt() - seconds(SleepStage.AWAKE)
    /** Az ágyban töltött idő mekkora része volt alvás (0–1). */
    val efficiency = asleepS * 1000.0 / (endMs - startMs)

    /**
     * Saját alváspontszám, 0–100. Minden rész csak kivételes éjszakán teljes, hogy a jó és az átlagos éjszaka elváljon; a skála a Google
     * közölt sávjaihoz igazodik (a legtöbben 72–83 közt vannak). A Google pontszámát a Health Connect nem adja át, ez attól eltérhet.
     * Szakaszok nélkül nincs pontszám.
     */
    val score: Int? get() = scoreParts?.sumOf { it.points }

    val scoreParts: List<ScorePart>? get() {
        if (parts.none { it.stage == SleepStage.REM || it.stage == SleepStage.DEEP }) return null
        fun part(label: String, max: Int, value: Double, zero: Double, full: Double) = ScorePart(label, (max * ((value - zero) / (full - zero)).coerceIn(0.0, 1.0)).roundToInt(), max)
        val restoring = (seconds(SleepStage.REM) + seconds(SleepStage.DEEP)).toDouble() / asleepS
        return listOf(
            part("Alvásidő", 45, asleepS / 3600.0, 3.0, 8.5), part("Mély és REM aránya", 25, restoring, 0.20, 0.60),
            part("Hatékonyság", 15, efficiency, 0.80, 1.0), part("Ébredések", 15, -awakenings.toDouble(), -4.0, 0.0),
        )
    }

    /** Hányszor volt ébren legalább 5 percig. */
    val awakenings get() = parts.count { it.stage == SleepStage.AWAKE && it.endMs - it.startMs >= 5 * 60_000 }
}

/** A Google alváspont-sávjai. */
fun scoreLabel(score: Int) = when { score >= 90 -> "kiváló"; score >= 80 -> "jó"; score >= 60 -> "közepes"; else -> "gyenge" }

/** Naponként egy éjszaka: a leghosszabb alvás (a délutáni szunyókálás és a más appból jövő másolat kimarad). */
fun mainNights(all: List<Night>): List<Night> = all.groupBy { it.day }.values.map { d -> d.maxBy { it.asleepS } }.sortedBy { it.endMs }

/** Percek éjféltől; a dél utáni lefekvés negatív (23:40 = -20), így átlagolható és egy tengelyen ábrázolható. */
fun bedMinutes(ms: Long): Int = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).let { it.hour * 60 + it.minute }.let { if (it >= 720) it - 1440 else it }

/** higherIsWorse: melyik irányú eltérés utal fáradtságra. minHalf: a szokásos sáv legkisebb fél szélessége; null = nincs sáv. */
enum class Vital(val label: String, val unit: String, val decimals: Int, val minHalf: Double?, val higherIsWorse: Boolean = true, val about: String) {
    RESTING_HR("Nyugalmi pulzus", "bpm", 0, 2.0,
        about = "A szíved percenkénti ütésszáma teljes nyugalomban. Ahogy edzettebb leszel, lassan csökken. Kemény edzés, rossz alvás, alkohol vagy betegség után pár napra megemelkedhet."),
    HRV("Pulzusvariabilitás (HRV)", "ms", 0, 5.0, higherIsWorse = false,
        about = "A szívverések közti idő ingadozása. Kipihenten általában magasabb, terhelés, stressz vagy kevés alvás után alacsonyabb. Mindenkinél más, ezért csak a saját korábbi értékeidhez érdemes mérni."),
    BREATHING("Légzésszám", "/perc", 1, 0.7,
        about = "Ennyiszer veszel levegőt percenként, alvás közben. Napról napra alig változik, ezért a több napig tartó emelkedés a feltűnő: kimerültség vagy kezdődő betegség is állhat mögötte."),
    VO2MAX("VO₂max", "ml/kg/perc", 1, null,
        about = "Az állóképességed becsült mérőszáma: mennyi oxigént tud felhasználni a szervezeted. Hetek és hónapok alatt változik, egy-egy nap eltérése nem számít."),
    WEIGHT("Testsúly", "kg", 1, null,
        about = "Akkor hasonlítható össze jól, ha mindig ugyanakkor méred, például reggel. A napi ingadozás nagy része víz, a hetek iránya számít."),
    ENERGY("Napi energia", "kcal", 0, null,
        about = "Az egész napi energiafelhasználásod, az alapanyagcserével és az edzésekkel együtt. Az óra becslése, ezért inkább a napok összevetésére jó. A mai nap még nem teljes, ezért nincs benne."),
}

class Reading(val day: LocalDate, val value: Double)

/** Napi átlagok, idő szerint. */
fun daily(values: List<Pair<Instant, Double>>): List<Reading> =
    values.groupBy { dayOfMs(it.first.toEpochMilli()) }.map { (day, v) -> Reading(day, v.map { it.second }.average()) }.sortedBy { it.day }

class Health(val nights: List<Night>, val vitals: Map<Vital, List<Reading>>, val missingPermission: Boolean = false)

/** Az utolsó 7 nap átlaga és az azt megelőző napoké; null, ha valamelyikhez háromnál kevesebb mérés van. */
fun weekVsBefore(readings: List<Reading>, today: LocalDate): Pair<Double, Double>? {
    val (week, before) = readings.partition { it.day > today.minusDays(7) }
    return if (week.size < 3 || before.size < 3) null else week.map { it.value }.average() to before.map { it.value }.average()
}

/** A beolvasás állása. health = null: nincs engedély vagy nincs Health Connect. problems: ami nem jött be, okkal. */
class HealthState(val health: Health? = null, val loading: Boolean = true, val problems: List<String> = emptyList())

/** A saját szokásos sáv az utolsó mérés előtti napokból: átlag ± 1,5 szórás. Egy hétnél kevesebb adatból nincs. */
fun normalRange(vital: Vital, readings: List<Reading>): ClosedFloatingPointRange<Double>? {
    val v = readings.dropLast(1).map { it.value }
    if (vital.minHalf == null || v.size < 7) return null
    val mean = v.average()
    val half = maxOf(1.5 * sqrt(v.sumOf { (it - mean) * (it - mean) } / v.size), vital.minHalf)
    return mean - half..mean + half
}

/** Az érték a szokásos sávhoz mérve, öt fokozatban; null, ha még nincs sáv. A sáv középső harmada az átlagos. */
fun verdict(vital: Vital, readings: List<Reading>, value: Double): String? {
    val range = normalRange(vital, readings) ?: return null
    val off = (value - (range.start + range.endInclusive) / 2) / ((range.endInclusive - range.start) / 2)
    return when {
        off > 1 -> "↑ szokatlanul magas"
        off > 1.0 / 3 -> "kicsit magas"
        off < -1 -> "↓ szokatlanul alacsony"
        off < -1.0 / 3 -> "kicsit alacsony"
        else -> "átlagos"
    }
}

/**
 * Könnyebb napot csak akkor javaslunk, ha indokolt: legalább két mai jel szól mellette
 * (6 óránál rövidebb alvás, vagy a szokásos sávból rossz irányba kilógó érték).
 */
fun easyDayHint(h: Health, today: LocalDate): String? {
    val signs = listOfNotNull(h.nights.lastOrNull()?.takeIf { it.day == today && it.asleepS < 6 * 3600 }?.let { "rövid alvás" }) +
        h.vitals.mapNotNull { (vital, readings) ->
            val last = readings.lastOrNull()?.takeIf { it.day == today } ?: return@mapNotNull null
            val range = normalRange(vital, readings) ?: return@mapNotNull null
            when {
                vital.higherIsWorse && last.value > range.endInclusive -> "magas ${vital.short()}"
                !vital.higherIsWorse && last.value < range.start -> "alacsony ${vital.short()}"
                else -> null
            }
        }
    return if (signs.size < 2) null else "Ma érdemes könnyebbre venni: ${signs.joinToString(", ")}. A terved nem változik, te döntesz."
}

private fun Vital.short() = if (this == Vital.HRV) "HRV" else label.lowercase()
