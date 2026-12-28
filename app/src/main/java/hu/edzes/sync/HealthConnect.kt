package hu.edzes.sync

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseRouteResult
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.RespiratoryRateRecord
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.Vo2MaxRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.request.AggregateGroupByPeriodRequest
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import hu.edzes.model.Health
import hu.edzes.model.Night
import hu.edzes.model.Reading
import hu.edzes.model.SleepPart
import hu.edzes.model.SleepStage
import hu.edzes.model.Vital
import hu.edzes.model.daily
import hu.edzes.model.mainNights
import java.time.Instant
import java.time.LocalDate
import java.time.Period
import kotlin.reflect.KClass

class Hc(ctx: Context) {
    private val client = HealthConnectClient.getOrCreate(ctx)

    suspend fun granted() = client.permissionController.getGrantedPermissions().containsAll(PERMS)

    suspend fun sessions(from: Instant): List<ExerciseSessionRecord> {
        val out = mutableListOf<ExerciseSessionRecord>()
        var token: String? = null
        do {
            val r = client.readRecords(ReadRecordsRequest(ExerciseSessionRecord::class, TimeRangeFilter.after(from), pageToken = token))
            out += r.records
            token = r.pageToken
        } while (token != null)
        return out
    }

    class Summary(val avgHr: Int?, val distanceM: Double?, val calories: Int?)

    /** A szakasz összesítői, csak az edzést rögzítő app adataiból (hogy a telefon lépésszámlálója ne duplázzon). */
    suspend fun summary(s: ExerciseSessionRecord): Summary {
        val r = client.aggregate(
            AggregateRequest(
                setOf(HeartRateRecord.BPM_AVG, DistanceRecord.DISTANCE_TOTAL, TotalCaloriesBurnedRecord.ENERGY_TOTAL),
                TimeRangeFilter.between(s.startTime, s.endTime), setOf(s.metadata.dataOrigin),
            )
        )
        return Summary(
            r[HeartRateRecord.BPM_AVG]?.toInt(),
            r[DistanceRecord.DISTANCE_TOTAL]?.inMeters?.takeIf { it > 0 },
            r[TotalCaloriesBurnedRecord.ENERGY_TOTAL]?.inKilocalories?.toInt(),
        )
    }

    suspend fun heartRates(startMs: Long, endMs: Long): List<TrackPoint> {
        val out = mutableListOf<TrackPoint>()
        var token: String? = null
        do {
            val r = client.readRecords(
                ReadRecordsRequest(
                    HeartRateRecord::class,
                    TimeRangeFilter.between(Instant.ofEpochMilli(startMs), Instant.ofEpochMilli(endMs)), pageToken = token,
                )
            )
            r.records.forEach { rec -> rec.samples.forEach { out += TrackPoint(it.time.toEpochMilli(), hr = it.beatsPerMinute.toInt()) } }
            token = r.pageToken
        } while (token != null)
        return out.filter { it.timeMs in startMs..endMs }
    }

    suspend fun route(hcId: String): ExerciseRouteResult =
        client.readRecord(ExerciseSessionRecord::class, hcId).record.exerciseRouteResult

    /** Hány edzés látszik az elmúlt 30 napból, és mely appok írták (hibakereséshez a Beállításokban). */
    suspend fun diagnose(): String {
        val list = sessions(Instant.now().minusSeconds(30 * 86400L))
        if (list.isEmpty()) return "Az elmúlt 30 napból egy edzés sem látszik a Health Connectben. A Google Health appban " +
            "kapcsold be a Health Connect megosztást (edzések, pulzus, távolság), majd szinkronizálj."
        return "${list.size} edzés látszik az elmúlt 30 napból. Forrás: " + list.map { it.metadata.dataOrigin.packageName }.distinct().joinToString()
    }

    /** Alvás és életjelek az utolsó 30 napból; csak azt olvassuk, amihez engedély van. null = semmihez nincs. */
    suspend fun health(): Health? {
        val granted = client.permissionController.getGrantedPermissions()
        if (HEALTH.none { it in granted }) return null
        val from = Instant.now().minusSeconds(30 * 86400L)
        suspend fun <T : Record> read(type: KClass<T>): List<T> {
            if (HealthPermission.getReadPermission(type) !in granted) return emptyList()
            val out = mutableListOf<T>()
            var token: String? = null
            do {
                val r = client.readRecords(ReadRecordsRequest(type, TimeRangeFilter.after(from), pageToken = token))
                out += r.records
                token = r.pageToken
            } while (token != null)
            return out
        }
        val nights = read(SleepSessionRecord::class).map { s ->
            Night(s.startTime.toEpochMilli(), s.endTime.toEpochMilli(), s.stages.mapNotNull { p -> stageOf(p.stage)?.let { SleepPart(it, p.startTime.toEpochMilli(), p.endTime.toEpochMilli()) } })
        }
        val midnight = LocalDate.now().atStartOfDay()   // a mai energia még nem teljes nap
        val energy = if (HealthPermission.getReadPermission(TotalCaloriesBurnedRecord::class) !in granted) emptyList() else client.aggregateGroupByPeriod(
            AggregateGroupByPeriodRequest(setOf(TotalCaloriesBurnedRecord.ENERGY_TOTAL), TimeRangeFilter.between(midnight.minusDays(30), midnight), Period.ofDays(1)),
        ).mapNotNull { d -> d.result[TotalCaloriesBurnedRecord.ENERGY_TOTAL]?.let { Reading(d.startTime.toLocalDate(), it.inKilocalories) } }
        return Health(
            mainNights(nights),
            linkedMapOf(
                Vital.RESTING_HR to daily(read(RestingHeartRateRecord::class).map { it.time to it.beatsPerMinute.toDouble() }),
                Vital.HRV to daily(read(HeartRateVariabilityRmssdRecord::class).map { it.time to it.heartRateVariabilityMillis }),
                Vital.BREATHING to daily(read(RespiratoryRateRecord::class).map { it.time to it.rate }),
                Vital.VO2MAX to daily(read(Vo2MaxRecord::class).map { it.time to it.vo2MillilitersPerMinuteKilogram }),
                Vital.WEIGHT to daily(read(WeightRecord::class).map { it.time to it.weight.inKilograms }),
                Vital.ENERGY to energy,
            ),
            missingPermission = !granted.containsAll(HEALTH),
        )
    }

    companion object {
        val PERMS = setOf(
            HealthPermission.getReadPermission(ExerciseSessionRecord::class),
            HealthPermission.getReadPermission(HeartRateRecord::class),
            HealthPermission.getReadPermission(DistanceRecord::class),
            HealthPermission.getReadPermission(TotalCaloriesBurnedRecord::class),
        )
        /** Az Egészség fülhöz; kérjük, de az edzésekhez nem feltétel. */
        val HEALTH = setOf(
            HealthPermission.getReadPermission(SleepSessionRecord::class),
            HealthPermission.getReadPermission(RestingHeartRateRecord::class),
            HealthPermission.getReadPermission(HeartRateVariabilityRmssdRecord::class),
            HealthPermission.getReadPermission(RespiratoryRateRecord::class),
            HealthPermission.getReadPermission(Vo2MaxRecord::class),
            HealthPermission.getReadPermission(WeightRecord::class),
        )
        /** A háttérszinkronhoz kell; kérjük, de nem feltétel. */
        val REQUEST = PERMS + HEALTH + HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND

        fun available(ctx: Context) = HealthConnectClient.getSdkStatus(ctx) == HealthConnectClient.SDK_AVAILABLE

        private fun stageOf(type: Int) = when (type) {
            SleepSessionRecord.STAGE_TYPE_AWAKE, SleepSessionRecord.STAGE_TYPE_AWAKE_IN_BED, SleepSessionRecord.STAGE_TYPE_OUT_OF_BED -> SleepStage.AWAKE
            SleepSessionRecord.STAGE_TYPE_REM -> SleepStage.REM
            SleepSessionRecord.STAGE_TYPE_LIGHT -> SleepStage.LIGHT
            SleepSessionRecord.STAGE_TYPE_DEEP -> SleepStage.DEEP
            else -> null
        }

        fun sportOf(type: Int) = when (type) {
            ExerciseSessionRecord.EXERCISE_TYPE_RUNNING, ExerciseSessionRecord.EXERCISE_TYPE_RUNNING_TREADMILL -> "run"
            ExerciseSessionRecord.EXERCISE_TYPE_BIKING -> "bike"
            ExerciseSessionRecord.EXERCISE_TYPE_BIKING_STATIONARY -> "indoor"
            ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_POOL, ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_OPEN_WATER -> "swim"
            ExerciseSessionRecord.EXERCISE_TYPE_WALKING, ExerciseSessionRecord.EXERCISE_TYPE_HIKING -> "walk"
            ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING, ExerciseSessionRecord.EXERCISE_TYPE_WEIGHTLIFTING -> "strength"
            ExerciseSessionRecord.EXERCISE_TYPE_HIGH_INTENSITY_INTERVAL_TRAINING -> "hiit"
            ExerciseSessionRecord.EXERCISE_TYPE_SOCCER -> "football"
            else -> "other"
        }
    }
}
