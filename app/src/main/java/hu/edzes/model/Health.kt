package hu.edzes.model

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class SleepStage(val label: String) { AWAKE("Ébren"), REM("REM"), LIGHT("Könnyű"), DEEP("Mély") }

class SleepPart(val stage: SleepStage, val startMs: Long, val endMs: Long)

/** Egy éjszaka alvása. A nap az ébredés napja. */
class Night(val startMs: Long, val endMs: Long, val parts: List<SleepPart>) {
    val day: LocalDate get() = dayOfMs(endMs)
    fun seconds(stage: SleepStage) = (parts.filter { it.stage == stage }.sumOf { it.endMs - it.startMs } / 1000).toInt()
    val asleepS = ((endMs - startMs) / 1000).toInt() - seconds(SleepStage.AWAKE)
    /** Az ágyban töltött idő mekkora része volt alvás (0–1). */
    val efficiency = asleepS * 1000.0 / (endMs - startMs)

    /**
     * Saját alváspontszám, 0–100: alvásidő (50 pont, 8 óránál teljes), mély és REM arány (25, 40%-nál teljes), hatékonyság (25, 92%-nál teljes).
     * A Google pontszámát a Health Connect nem adja át, ez attól eltérhet. Szakaszok nélkül nincs pontszám.
     */
    val score: Int? get() {
        if (parts.none { it.stage == SleepStage.REM || it.stage == SleepStage.DEEP }) return null
        fun points(max: Int, value: Double, zero: Double, full: Double) = max * ((value - zero) / (full - zero)).coerceIn(0.0, 1.0)
        val restoring = (seconds(SleepStage.REM) + seconds(SleepStage.DEEP)).toDouble() / asleepS
        return (points(50, asleepS / 3600.0, 4.0, 8.0) + points(25, restoring, 0.15, 0.40) + points(25, efficiency, 0.70, 0.92)).roundToInt()
    }
}

/** Naponként egy éjszaka: a leghosszabb alvás (a délutáni szunyókálás és a más appból jövő másolat kimarad). */
fun mainNights(all: List<Night>): List<Night> = all.groupBy { it.day }.values.map { d -> d.maxBy { it.asleepS } }.sortedBy { it.endMs }

/** Percek éjféltől; a dél utáni lefekvés negatív (23:40 = -20), így átlagolható és egy tengelyen ábrázolható. */
fun bedMinutes(ms: Long): Int = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).let { it.hour * 60 + it.minute }.let { if (it >= 720) it - 1440 else it }

/** higherIsWorse: melyik irányú eltérés utal fáradtságra. minHalf: a szokásos sáv legkisebb fél szélessége; null = nincs sáv. */
enum class Vital(val label: String, val unit: String, val decimals: Int, val minHalf: Double?, val higherIsWorse: Boolean = true) {
    RESTING_HR("Nyugalmi pulzus", "bpm", 0, 2.0),
    HRV("Pulzusvariabilitás (HRV)", "ms", 0, 5.0, higherIsWorse = false),
    BREATHING("Légzésszám", "/perc", 1, 0.7),
    VO2MAX("VO₂max", "ml/kg/perc", 1, null),
    WEIGHT("Testsúly", "kg", 1, null),
    ENERGY("Napi energia", "kcal", 0, null),
}

class Reading(val day: LocalDate, val value: Double)

/** Napi átlagok, idő szerint. */
fun daily(values: List<Pair<Instant, Double>>): List<Reading> =
    values.groupBy { dayOfMs(it.first.toEpochMilli()) }.map { (day, v) -> Reading(day, v.map { it.second }.average()) }.sortedBy { it.day }

class Health(val nights: List<Night>, val vitals: Map<Vital, List<Reading>>, val missingPermission: Boolean = false)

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
