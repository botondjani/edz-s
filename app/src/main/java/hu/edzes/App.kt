package hu.edzes

import hu.edzes.data.Races
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.SharedPreferences
import androidx.room.Room
import androidx.work.Configuration
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import hu.edzes.data.EdzesDao
import hu.edzes.data.EdzesDb
import hu.edzes.sync.PlanSync
import hu.edzes.sync.Sheet
import hu.edzes.sync.Sync
import hu.edzes.sync.SyncWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import hu.edzes.ui.Look
import hu.edzes.widget.Widgets
import java.time.LocalDate
import java.util.concurrent.TimeUnit

class App : Application(), Configuration.Provider {
    val db by lazy { Room.databaseBuilder(this, EdzesDb::class.java, "edzes.db").addMigrations(*EdzesDb.MIGRATIONS).build() }
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    override val workManagerConfiguration get() = Configuration.Builder().build()

    override fun onCreate() {
        super.onCreate()
        Look.mode = prefs.getString("theme", "")!!
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Edzés közben", NotificationManager.IMPORTANCE_LOW)
        )
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "sync", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<SyncWorker>(6, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build(),
        )
        // Ha bármi változik a tervben vagy az edzésekben, a widgetek is frissülnek.
        scope.launch { combine(db.dao().planned(), db.dao().activities(), Races.changed) { _, _, _ -> }.conflate().collect { Widgets.update(this@App) } }
        // Ha a telefonon változott a terv, a táblázat is pár másodpercen belül megtudja.
        scope.launch {
            db.dao().planned().drop(1).collect { plans ->
                if (PlanSync.waiting(plans, PlanSync.load(this@App), LocalDate.now().minusDays(Sheet.DAYS).toEpochDay())) Sync.tableSoon(this@App)
            }
        }
    }

    companion object { const val CHANNEL = "player" }
}

val Context.app get() = applicationContext as App
val Context.dao: EdzesDao get() = app.db.dao()
/** Max pulzus a zónákhoz. Amíg nincs beírva, 200-zal számolunk. */
val Context.maxHr: Int get() = prefs.getInt("max_hr", 0).takeIf { it > 0 } ?: 200
/** Van-e görgőd; amíg nincs, az app nem ajánl görgőzést. */
val Context.roller: Boolean get() = prefs.getBoolean("roller", false)
val Context.prefs: SharedPreferences get() = getSharedPreferences("edzes", Context.MODE_PRIVATE)
