package hu.edzes.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

@Serializable
@Entity
data class Program(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val json: String,
    val weeks: Int,
    val createdMs: Long,
)

const val PLANNED = "PLANNED"
const val DONE = "DONE"
const val SKIPPED = "SKIPPED"

@Serializable
@Entity
data class Planned(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val programId: Long?,
    val date: Long,               // epochDay
    val title: String,
    val sport: String,
    val workoutJson: String,
    val status: String = PLANNED,
    val activityId: Long? = null,
    val extId: String? = null,    // az Életem táblázat sorának azonosítója, ha onnan jött
)

@Serializable
@Entity
data class Activity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val source: String,           // app | hc | strava
    val sport: String,
    val title: String,
    val startMs: Long,
    val durationS: Int,
    val distanceM: Double? = null,
    val avgHr: Int? = null,
    val calories: Int? = null,
    val hcId: String? = null,
    val stravaId: Long? = null,
    val stravaError: String? = null,
    val needsRoute: Boolean = false,   // a Health Connect útvonalához még kell a felhasználó engedélye
    val hidden: Boolean = false,       // importált edzés "törlése": rejtve marad, hogy a szinkron ne hozza vissza
    val hrHist: String? = null,        // pulzus-hisztogram (lásd hrHistogram), a zónaidőkhöz
    val elevM: Double? = null,         // összes emelkedés
    val estimated: Boolean = false,    // a táv becslés (mechanikus görgő)
    val tour: String? = null,          // a virtuális túra neve, ha görgőn, egy valódi útvonalon ment
)

@Serializable
@Entity
data class SetLog(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val activityId: Long,
    val exercise: String,
    val reps: Int? = null,
    val weightKg: Double? = null,
    val durationS: Int? = null,
    val distanceM: Double? = null,     // kardió részidőknél a szakaszon megtett táv
    val strava: String? = null,        // a terv által megadott Strava gyakorlatazonosító
    val startMs: Long? = null,         // a szakasz kezdete és vége (óra szerinti idő), a Strava-körökhöz
    val endMs: Long? = null,
    val avgHr: Int? = null,            // a kilométer átlagpulzusa, ahogy futás közben látszott
)

/** Edzés utáni visszajelzés. Külön tábla, hogy a közben futó szinkron ne írhassa felül. */
@Serializable
@Entity
data class Feedback(
    @PrimaryKey val activityId: Long,
    val difficulty: Int,               // 1 (nagyon könnyű) – 5 (nagyon nehéz)
    val note: String? = null,
)

@Serializable
data class Backup(
    val programs: List<Program>,
    val planned: List<Planned>,
    val activities: List<Activity>,
    val setLogs: List<SetLog>,
    val templates: List<hu.edzes.model.Workout> = emptyList(),
    val feedback: List<Feedback> = emptyList(),
    val tours: List<hu.edzes.model.Tour> = emptyList(),
)

@Dao
interface EdzesDao {
    @Query("SELECT * FROM Planned ORDER BY date, id") fun planned(): Flow<List<Planned>>
    @Query("SELECT * FROM Planned WHERE date = :date ORDER BY id") suspend fun plannedOn(date: Long): List<Planned>
    @Query("SELECT * FROM Planned WHERE id = :id") suspend fun plannedById(id: Long): Planned?
    @Insert suspend fun insertPlanned(list: List<Planned>)
    @Update suspend fun update(p: Planned)
    @Query("DELETE FROM Planned WHERE id = :id") suspend fun deletePlanned(id: Long)
    @Query("UPDATE Planned SET activityId = NULL WHERE activityId = :activityId") suspend fun unlinkActivity(activityId: Long)

    @Query("SELECT * FROM Activity ORDER BY startMs DESC") fun activities(): Flow<List<Activity>>
    @Query("SELECT * FROM Activity WHERE startMs >= :sinceMs ORDER BY startMs") suspend fun activitiesSince(sinceMs: Long): List<Activity>
    @Query("SELECT * FROM Activity WHERE id = :id") suspend fun activity(id: Long): Activity?
    @Query("SELECT * FROM Activity WHERE stravaId = :stravaId LIMIT 1") suspend fun byStravaId(stravaId: Long): Activity?
    @Insert suspend fun insert(a: Activity): Long
    @Update suspend fun update(a: Activity)
    @Query("DELETE FROM Activity WHERE id = :id") suspend fun deleteActivityRow(id: Long)

    @Transaction
    suspend fun deleteActivity(id: Long) { unlinkActivity(id); deleteSetLogs(id); deleteFeedback(id); deleteActivityRow(id) }

    @Query("SELECT * FROM SetLog WHERE activityId = :activityId ORDER BY id") suspend fun setLogs(activityId: Long): List<SetLog>
    @Query("SELECT SetLog.* FROM SetLog JOIN Activity ON Activity.id = activityId WHERE exercise = :exercise AND reps IS NOT NULL AND Activity.startMs < :beforeMs ORDER BY Activity.startMs DESC, SetLog.id")
    suspend fun setsBefore(exercise: String, beforeMs: Long): List<SetLog>
    @Query("SELECT DISTINCT exercise FROM SetLog WHERE reps IS NOT NULL ORDER BY exercise") suspend fun exercises(): List<String>
    @Insert suspend fun insertSetLogs(list: List<SetLog>)
    @Query("DELETE FROM SetLog WHERE activityId = :activityId") suspend fun deleteSetLogs(activityId: Long)

    @Upsert suspend fun save(f: Feedback)
    @Query("SELECT * FROM Feedback WHERE activityId = :activityId") fun feedback(activityId: Long): Flow<Feedback?>
    @Query("SELECT * FROM Feedback") fun feedbacks(): Flow<List<Feedback>>
    @Query("SELECT * FROM Feedback") suspend fun allFeedback(): List<Feedback>
    @Query("DELETE FROM Feedback WHERE activityId = :activityId") suspend fun deleteFeedback(activityId: Long)

    // Mentés / visszaállítás
    @Query("SELECT * FROM Program") suspend fun allPrograms(): List<Program>
    @Query("SELECT * FROM Planned") suspend fun allPlanned(): List<Planned>
    @Query("SELECT * FROM SetLog") suspend fun allSetLogs(): List<SetLog>
    @Insert suspend fun insertPrograms(list: List<Program>)
    @Insert suspend fun insertActivities(list: List<Activity>)
    @Insert suspend fun insertFeedback(list: List<Feedback>)
    @Query("DELETE FROM Program") suspend fun clearPrograms()
    @Query("DELETE FROM Planned") suspend fun clearPlanned()
    @Query("DELETE FROM Activity") suspend fun clearActivities()
    @Query("DELETE FROM SetLog") suspend fun clearSetLogs()
    @Query("DELETE FROM Feedback") suspend fun clearFeedback()

    suspend fun backup() = Backup(allPrograms(), allPlanned(), activitiesSince(0), allSetLogs(), feedback = allFeedback())

    @Transaction
    suspend fun restore(b: Backup) {
        clearPrograms(); clearPlanned(); clearActivities(); clearSetLogs(); clearFeedback()
        insertPrograms(b.programs); insertPlanned(b.planned); insertActivities(b.activities); insertSetLogs(b.setLogs); insertFeedback(b.feedback)
    }
}

@Database(entities = [Program::class, Planned::class, Activity::class, SetLog::class, Feedback::class], version = 7, exportSchema = false)
abstract class EdzesDb : RoomDatabase() {
    abstract fun dao(): EdzesDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) = db.execSQL("ALTER TABLE SetLog ADD COLUMN distanceM REAL")
        }
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) = db.execSQL("ALTER TABLE Activity ADD COLUMN hrHist TEXT")
        }
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) = db.execSQL("ALTER TABLE SetLog ADD COLUMN strava TEXT")
        }
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE Planned ADD COLUMN extId TEXT")
                db.execSQL("ALTER TABLE SetLog ADD COLUMN startMs INTEGER")
                db.execSQL("ALTER TABLE SetLog ADD COLUMN endMs INTEGER")
                db.execSQL("CREATE TABLE IF NOT EXISTS `Feedback` (`activityId` INTEGER NOT NULL, `difficulty` INTEGER NOT NULL, `note` TEXT, PRIMARY KEY(`activityId`))")
            }
        }
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE Activity ADD COLUMN elevM REAL")
                db.execSQL("ALTER TABLE Activity ADD COLUMN estimated INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE Activity ADD COLUMN tour TEXT")
            }
        }
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) = db.execSQL("ALTER TABLE SetLog ADD COLUMN avgHr INTEGER")
        }
        val MIGRATIONS = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
    }
}
