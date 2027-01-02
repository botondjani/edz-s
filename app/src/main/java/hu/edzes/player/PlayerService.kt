package hu.edzes.player

import hu.edzes.model.isRide
import hu.edzes.ui.stepClock
import hu.edzes.ui.fmtClock
import hu.edzes.ui.fmtPace
import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import hu.edzes.App
import hu.edzes.MainActivity
import hu.edzes.app
import hu.edzes.dao
import hu.edzes.data.Activity
import hu.edzes.data.DONE
import hu.edzes.data.SetLog
import hu.edzes.model.Step
import hu.edzes.model.Workout
import hu.edzes.model.fmtMeters
import hu.edzes.model.fmtSecs
import hu.edzes.model.Splits
import hu.edzes.model.Coach
import hu.edzes.model.Drift
import hu.edzes.model.drift
import hu.edzes.model.excused
import hu.edzes.model.slopePercent
import hu.edzes.model.targetPace
import hu.edzes.model.hrHistogram
import hu.edzes.model.hasPace
import hu.edzes.model.isCardio
import hu.edzes.model.isSteady
import hu.edzes.model.isIndoor
import hu.edzes.model.targetZone
import hu.edzes.model.zoneOf
import hu.edzes.model.steps
import hu.edzes.prefs
import hu.edzes.data.Session
import hu.edzes.data.Sessions
import hu.edzes.data.Tours
import hu.edzes.data.Tracks
import hu.edzes.model.COOLDOWN
import hu.edzes.model.Tour
import hu.edzes.model.describe
import hu.edzes.model.estimatedWatts
import hu.edzes.model.expectedDifficulty
import hu.edzes.model.flatten
import hu.edzes.model.gearFor
import hu.edzes.model.gearName
import hu.edzes.model.rideSpeed
import androidx.core.content.edit
import hu.edzes.maxHr
import hu.edzes.sync.Sync
import hu.edzes.sync.SyncWorker
import hu.edzes.sync.TrackPoint
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import java.util.Locale

data class PlayerState(
    val workout: Workout,
    val index: Int,
    val stepCount: Int,
    val step: Step?,
    val next: Step?,
    val stepMs: Long,
    val totalMs: Long,
    val stepDistM: Double,
    val paused: Boolean,
    val gps: Boolean,
    val totalDistM: Double = 0.0,
    val paceSPerKm: Int? = null,     // pillanatnyi tempó (az utolsó ~30 mp alapján)
    val heartRate: Int? = null,      // élő pulzus Bluetooth-ról
    val remainingS: Long? = null,    // hátralévő idő, ha minden hátralévő lépés időre megy
    val zone: Int? = null,           // a pillanatnyi pulzuszóna, ha van max pulzus beállítva
    val targetZone: Int? = null,     // az aktuális lépés (vagy az egész edzés) célzónája
    val targetPace: IntRange? = null,   // céltempó, mp/km
    val drift: Drift? = null,        // pillanatnyi eltérés a céltól (a képernyőnek; a hang csak tartósnál szól)
    val hrStatus: String? = null,    // a pulzusmérő kapcsolatának állapota (null = élő pulzus kikapcsolva)
    val splits: List<Int> = emptyList(),   // kilométerenkénti (kerékpárnál 5 km-es) részidők, mp
    val splitM: Int = 1000,
    val splitMs: Long = 0,           // a most futó kilométeren eltöltött idő…
    val splitHrNow: Int? = null,     // …és átlagpulzusa
    val splitHr: List<Int?> = emptyList(),   // a lezárt részidők átlagpulzusa
    val gear: Int? = null,           // görgőn az ajánlott fokozat
    val speedKmh: Double? = null,    // görgőn a becsült sebesség
    val tour: Tour? = null,          // görgőn a virtuális túra…
    val tourM: Double = 0.0,         // …és hol tartunk rajta
    val autoPaused: Boolean = false, // magától állt meg, mert megálltál
    val startsInS: Int? = null,      // indulás előtti visszaszámlálás; null = már megy az edzés
    val reached: Step? = null,       // megvan a terv: az utolsó szakasza; a stepMs és a stepDistM már a terven túli rész
)

/** A futó edzés elérése a felületről. Minden hívás a fő szálon történik. */
object Player {
    val state = MutableStateFlow<PlayerState?>(null)
    internal var pending: Pair<Workout, Long?>? = null
    internal var service: PlayerService? = null
    /** A következő indítás a félbemaradt edzést folytassa. */
    internal var restore = false
    /** A most befejezett edzés azonosítója: erre kérünk visszajelzést. */
    val finished = MutableStateFlow<Long?>(null)

    fun start(ctx: Context, workout: Workout, plannedId: Long?) {
        if (state.value != null) return
        finished.value = null
        pending = workout to plannedId
        ContextCompat.startForegroundService(ctx, Intent(ctx, PlayerService::class.java))
    }

    /** Nem várja ki az indulás előtti visszaszámlálást. */
    fun startNow() = service?.startNow()
    fun next() = service?.apply { handle(engine.next()) }
    fun prev() = service?.apply { handle(engine.prev()) }
    fun togglePause() = service?.togglePause()
    fun append(steps: List<Step>) = service?.apply { handle(engine.append(steps)) }

    /** Ajánlott fokozat könnyebbre (-1) vagy nehezebbre (+1). */
    fun shiftGear(by: Int) = service?.shiftGear(by)
    /** Levezetés most: a hátralévő szakaszok helyett öt könnyű perc. */
    fun coolDown() = service?.apply { handle(engine.finishWith(flatten(listOf(COOLDOWN)))) }
    fun extendRest(seconds: Int) = service?.apply { engine.extend(seconds); publish() }
    fun swapExercise(name: String) = service?.apply { engine.swapExercise(name); publish() }

    /** Súlyzós sorozat kész: naplózás, majd továbblépés. */
    fun completeSet(reps: Int?, weightKg: Double?) = service?.apply {
        engine.current?.let { s -> s.exercise?.let { log += SetLog(activityId = 0, exercise = it, reps = reps ?: 0, weightKg = weightKg, strava = s.strava) } }
        handle(engine.next())
    }

    /** durationS, distanceM: kézzel beírt értékek ott, ahol nincs GPS (úszás, beltéri bicikli). */
    fun finish(save: Boolean, durationS: Int? = null, distanceM: Double? = null) = service?.finish(save, durationS, distanceM)
}

class PlayerService : Service() {
    lateinit var engine: Engine
    val log = mutableListOf<SetLog>()
    private lateinit var workout: Workout
    private var plannedId: Long? = null
    private var startWallMs = 0L
    private var lastTick = 0L
    private var waitMs = 0L          // ennyi van még az indulásig
    private val handler = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var tone: ToneGenerator? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var lastFix: Location? = null
    private var lastRaw: Location? = null   // az előző mérés a sebességhez, akkor is, ha alig mozdultunk
    private var autoPause: AutoPause? = null
    private var autoPaused = false
    private var stoppedAt: Location? = null
    private var gps = false
    private var totalDistM = 0.0
    private val track = mutableListOf<TrackPoint>()
    private var savedPoints = 0      // ennyi pont és pulzusminta van már lemezen
    private var savedHr = 0
    private var savedAtMs = 0L
    private var stepStartMs = 0L     // az aktuális lépés kezdete óra szerint
    private val splitEnds = mutableListOf<Long>()
    private val splitHr = mutableListOf<Int?>()
    private var finishing = false
    private val heights = ArrayDeque<Pair<Double, Double>>()   // (össztáv m, magasság m) az utolsó 100 méteren
    private val recent = ArrayDeque<Pair<Long, Double>>()   // (edzésidő ms, össztáv m) a tempóhoz
    private lateinit var splits: Splits
    private var hrStatus: String? = null
    private var hrEvery = false
    private var nextHrSayMs = HR_SAY_MS
    private var hrMonitor: HeartRateMonitor? = null
    private var heartRate: Int? = null
    private var heartRateAtMs = 0L
    private var hrLostSaid = false
    private var speaking = 0
    private val focus by lazy {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(VOICE).build()
    }
    private var lastHrPointMs = 0L
    private val hrSamples = mutableListOf<Pair<Long, Int>>()
    private val coach = Coach()
    private var tour: Tour? = null
    private var tourFromM = 0.0
    private var speedMs: Double? = null
    private var gearShift = 0        // ennyivel tért el ma az ajánlottól
    private var gearBase = 0         // a korábbi értékelésekből tanult eltolás
    private var saidGear: Int? = null
    private var gearSinceMs = 0L
    private var saidClimbM = -1.0
    private var lastTourPointMs = 0L
    private var nextDrinkMs = DRINK_MS
    private var nextOverMs = OVER_MS
    private val roller get() = workout.sport == "indoor"

    private fun tourM() = tourFromM + totalDistM
    private fun grade() = tour?.grade(tourM()) ?: 0.0
    private fun gear(): Int? = if (roller) gearFor(targetZone(target()), engine.current?.rest == true, grade(), gearBase + gearShift) else null

    fun shiftGear(by: Int) {
        val before = gear() ?: return
        gearShift += by
        if (gear() == before) gearShift -= by   // a szélső fokozatnál nincs hová tolni
        saidGear = gear()
        publish()
    }

    /** Görgőn nincs mérés: a sebességet a pulzusból (anélkül a fokozatból) és a terepből becsüljük, és ezzel haladunk. */
    private fun ride(dtMs: Long) {
        if (engine.paused) return
        val speed = rideSpeed(estimatedWatts(heartRate, maxHr, gear()!!), grade())
        speedMs = speed
        val left = tour?.let { it.lengthM - tourM() }
        val d = (speed * dtMs / 1000).let { if (left != null) it.coerceAtMost(left) else it }
        if (left != null && d > 0 && d == left) say("Megérkeztél, a túra végére értél", flush = false)
        totalDistM += d
        handle(engine.addDistance(d))
        addTourPoint()
    }

    /** A túrán megtett út pontjai 5 mp-enként, mintha valóban ott járnánk. */
    private fun addTourPoint(force: Boolean = false) {
        val t = tour ?: return
        val now = SystemClock.elapsedRealtime()
        if (!force && now - lastTourPointMs < 5000) return
        lastTourPointMs = now
        val p = t.at(tourM())
        track += TrackPoint(System.currentTimeMillis(), p.lat, p.lon, p.ele, heartRate)
    }

    /** Emelkedő előtt kb. egy perccel szól, és akkor is, ha az ajánlott fokozat tartósan megváltozott. */
    private fun guideRoller(now: Long) {
        if (engine.paused) return
        val at = tourM()
        val ahead = (speedMs ?: 0.0) * 75
        tour?.climbs?.firstOrNull { it.fromM > at && it.fromM <= at + ahead && it.fromM > saidClimbM }?.let {
            saidClimbM = it.fromM
            say("Egy perc múlva emelkedő: ${it.describe()}", flush = false)
        }
        val g = gear()
        if (g == saidGear) gearSinceMs = now
        else if (now - gearSinceMs >= 15_000) { saidGear = g; say(gearName(g!!), flush = false) }
    }

    /** Görgőn a tanács is fokozat: a pulzus céltól való eltérésekor az ajánlás is arrébb megy eggyel. */
    private fun advice(d: Drift): String {
        val before = gear() ?: return d.text
        shiftGear(if (d == Drift.HR_HIGH) -1 else 1)
        val high = d == Drift.HR_HIGH
        val start = if (high) "Magas a pulzus, " else "Alacsony a pulzus, "
        return start + if (gear() == before) (if (high) "tekerj lassabban" else "tekerj gyorsabban") else "válts: ${gearName(gear()!!)}"
    }

    /** Az aktuális lépés célja; szakaszok nélküli edzésnél az edzésé. Pihenőnél nincs. */
    private fun target(): String? = engine.current.let { step ->
        when {
            // A terven túl a csak céllal megadott edzés célja marad érvényben.
            step == null -> if (engine.steps.isEmpty()) workout.target else engine.steps.last().info.takeIf { reached() != null && workout.blocks.isEmpty() }
            step.rest -> null
            else -> step.info
        }
    }

    /** Megvan a terv, de az edzés addig megy, amíg be nem fejezed: a terv utolsó szakasza, különben null. */
    private fun reached(): Step? = engine.steps.lastOrNull()?.takeIf { engine.reached && isCardio(workout.sport) }

    private fun driftNow(): Drift? {
        val t = target()
        return drift(zoneNow(), targetZone(t), pace(), targetPace(t).takeIf { workout.sport != "bike" })
            ?.takeUnless { it.excused(slopePercent(heights), zoneNow(), steady = isSteady(engine.current, engine.steps)) }
            // A terven túl lazítani szabad, ott nem hajtunk.
            ?.takeUnless { engine.current == null && reached() != null && (it == Drift.HR_LOW || it == Drift.TOO_SLOW) }
    }

    /** Az indulás előtti másodpercek: az óra még nem megy, de a GPS és a pulzusmérő már kapcsolódik. */
    private fun countdown(dtMs: Long) {
        val before = secondsToStart()
        waitMs -= dtMs
        if (waitMs <= 0) return begin()
        if (secondsToStart() == before) return
        if (secondsToStart()!! <= 3) signal(long = false)
        publish()
    }

    private fun secondsToStart() = if (waitMs > 0) ((waitMs + 999) / 1000).toInt() else null

    fun startNow() { if (waitMs > 0) begin() }

    /** Vége a visszaszámlálásnak: innen számít az edzés. */
    private fun begin() {
        waitMs = 0
        lastTick = SystemClock.elapsedRealtime()
        startWallMs = System.currentTimeMillis()
        stepStartMs = startWallMs
        engine.paused = false
        signal(long = true)
        engine.current?.let(::announce) ?: say("Indul az edzés")
        publish()
    }

    private val ticker = object : Runnable {
        override fun run() {
            val now = SystemClock.elapsedRealtime()
            if (waitMs > 0) {
                countdown(now - lastTick)
                lastTick = now
                handler.postDelayed(this, 200)
                return
            }
            if (heartRate != null && now - heartRateAtMs > 15_000) {
                heartRate = null
                if (!hrLostSaid) { hrLostSaid = true; say("Elveszett a pulzus, a felvétel megy tovább", flush = false) }
            }
            // GPS nélküli edzésnél (pl. konditerem) a pulzust 5 mp-enként külön pontként tesszük el.
            if (!gps && tour == null && heartRate != null && !engine.paused && now - lastHrPointMs >= 5000) {
                lastHrPointMs = now
                track += TrackPoint(System.currentTimeMillis(), hr = heartRate)
            }
            if (roller) { ride(now - lastTick); guideRoller(now) }
            handle(engine.tick(now - lastTick))
            lastTick = now
            val stepMs = if (engine.current == null) engine.totalMs else engine.stepMs
            // Görgőn a fokozatváltás után lassabban áll be a pulzus, az alacsonyra két percig várunk.
            val off = driftNow().takeUnless { it == Drift.HR_LOW && roller && stepMs < 120_000 }
            if (!engine.paused && coach.check(now, stepMs, off) != null) say(advice(off!!), flush = false)
            if (reached() != null && engine.stepMs >= nextOverMs) {
                say("${nextOverMs / 60_000} perccel a terven túl", flush = false)
                nextOverMs += OVER_MS
            }
            if (engine.totalMs >= nextDrinkMs) {
                nextDrinkMs += DRINK_MS
                if (isCardio(workout.sport) && workout.sport != "swim" && prefs.getBoolean("drink", false)) say("Igyál pár kortyot", flush = false)
            }
            if (!finishing && now - savedAtMs >= 10_000) { savedAtMs = now; saveSession() }
            if (hrEvery && engine.totalMs >= nextHrSayMs) {
                nextHrSayMs += HR_SAY_MS
                heartRate?.let { say("Pulzus $it" + (zoneNow()?.let { z -> ", zóna $z" } ?: ""), flush = false) }
            }
            handler.postDelayed(this, 200)
        }
    }

    fun togglePause() {
        engine.paused = !engine.paused
        autoPaused = false
        autoPause?.reset()
        publish()
    }

    /** Pihenő közben állni szabad: olyankor az óra megy tovább. */
    private fun checkAutoPause(fix: Location) {
        val before = lastRaw
        lastRaw = fix
        val timeMs = fix.elapsedRealtimeNanos / 1_000_000
        val dtMs = timeMs - (before ?: return).elapsedRealtimeNanos / 1_000_000
        if (dtMs <= 0 || !autoPaused && engine.current?.rest == true) return
        val speed = if (fix.hasSpeed()) fix.speed.toDouble() else before.distanceTo(fix) * 1000.0 / dtMs
        val pause = autoPause?.check(timeMs, speed, autoPaused, stoppedAt?.takeIf { autoPaused }?.distanceTo(fix)?.toDouble() ?: 0.0) ?: return
        engine.paused = pause
        autoPaused = pause
        if (pause) stoppedAt = fix
        lastFix = null   // ami állás közben gyűlt össze, annak ideje sincs: a táv se nőjön
        say(if (pause) "Szünet" else "Folytatás")
        publish()
    }

    private val locationListener = LocationListener { fix ->
        if (waitMs > 0 || engine.paused && !autoPaused) { lastFix = null; lastRaw = null; return@LocationListener }
        if (fix.accuracy > 20) return@LocationListener
        checkAutoPause(fix)
        if (engine.paused) return@LocationListener
        val prev = lastFix
        val d = prev?.distanceTo(fix) ?: 0f
        if (prev != null && d < 5) return@LocationListener
        lastFix = fix
        track += TrackPoint(fix.time, fix.latitude, fix.longitude, if (fix.hasAltitude()) fix.altitude else null, heartRate)
        if (prev == null) return@LocationListener
        totalDistM += d
        recent += engine.totalMs to totalDistM
        if (fix.hasAltitude()) heights += totalDistM to fix.altitude
        while (heights.isNotEmpty() && totalDistM - heights.first().first > 100) heights.removeFirst()
        while (recent.size > 2 && engine.totalMs - recent.first().first > 30_000) recent.removeFirst()
        splits.update(totalDistM, engine.totalMs)?.let {
            splitHr += avgHr(splitEnds.lastOrNull() ?: startWallMs)
            splitEnds += System.currentTimeMillis()
            if (prefs.getBoolean("say_splits", false)) announceSplit(it)
        }
        handle(engine.addDistance(d.toDouble()))
    }

    private fun avgHr(from: Long, to: Long = Long.MAX_VALUE): Int? = avgHr(hrSamples, from, to)

    private fun zoneNow() = heartRate?.let { zoneOf(it, maxHr) }

    /** Részidő bemondása: futásnál a kilométer ideje és az átlagtempó, kerékpárnál a szakasz ideje és az átlagsebesség. */
    private fun announceSplit(seconds: Int) {
        val km = splits.times.size * splits.splitM / 1000
        val avg = if (workout.sport == "bike") "átlag ${"%.1f".format(totalDistM / 1000 / (engine.totalMs / 3_600_000.0)).replace('.', ',')} kilométer per óra"
        else "átlagtempó ${fmtSecs((engine.totalMs / totalDistM).toInt())}"
        val last = if (workout.sport == "bike") "utolsó ${splits.splitM / 1000} kilométer" else "ez a kilométer"
        val hr = splitHr.lastOrNull()?.let { ", átlagpulzus $it" } ?: ""   // ugyanaz, mint a képernyőn
        say("$km kilométer. $last ${fmtSecs(seconds)}, $avg$hr", flush = false)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        intent?.action?.let { action ->   // a kis ablak gombjai
            if (!::engine.isInitialized) stopSelf() else when (action) {
                EASIER -> shiftGear(-1)
                HARDER -> shiftGear(1)
                PAUSE -> Player.togglePause()
            }
            return START_NOT_STICKY
        }
        val (w, pid) = Player.pending ?: run { if (!::engine.isInitialized) stopSelf(); return START_NOT_STICKY }
        Player.pending = null
        workout = w
        plannedId = pid
        val old = if (Player.restore) Sessions.load(this) else null
        Player.restore = false
        engine = old?.run { Engine(steps, index, stepMs, totalMs, stepDistM, reached) } ?: Engine(w.steps())
        nextOverMs = (engine.stepMs / OVER_MS + 1) * OVER_MS
        startWallMs = old?.startMs ?: System.currentTimeMillis()
        stepStartMs = old?.stepStartMs ?: startWallMs
        lastTick = SystemClock.elapsedRealtime()
        waitMs = if (old == null) START_DELAY_MS else 0
        Player.service = this

        gearBase = prefs.getInt("gear_base", 0)
        gearShift = old?.gearShift ?: 0
        nextDrinkMs = engine.totalMs + DRINK_MS
        w.tour?.let { Tours.load(this, it) }?.let { tour = it; tourFromM = it.doneM }

        splits = Splits(if (!hasPace(w.sport)) Int.MAX_VALUE else if (w.sport == "bike") 5000 else 1000, old?.splits.orEmpty(), old?.splitsMs ?: 0L)
        if (old == null) keepLeftover() else {
            log += old.log
            totalDistM = old.totalDistM
            splitEnds += old.splitEnds
            track += Sessions.points(this)
            hrSamples += Sessions.heartRates(this).mapNotNull { p -> p.hr?.let { p.timeMs to it } }
            savedPoints = track.size
            savedHr = hrSamples.size
            splitEnds.forEachIndexed { i, end -> splitHr += avgHr(splitEnds.getOrNull(i - 1) ?: startWallMs, end) }
        }
        hrEvery = prefs.getBoolean("hr_every", false)
        if (AutoPause.supports(w.sport) && prefs.getBoolean("auto_pause", true)) autoPause = AutoPause(w.sport)
        // Medencében a Bluetooth nem ér el az óráig; az úszás pulzusa a Health Connectből jön.
        val liveHr = prefs.getBoolean("live_hr", true) && w.sport != "swim"
        val wantsGps = !isIndoor(w.sport) && (isCardio(w.sport) || engine.steps.any { it.distanceM != null }) &&
            checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val type = when {
            wantsGps -> ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            Build.VERSION.SDK_INT >= 34 -> ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            else -> 0
        } or if (liveHr && HeartRateMonitor.hasPermission(this)) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(), type)
        if (wantsGps) startGps()
        if (liveHr) hrMonitor = HeartRateMonitor(this, onStatus = { hrStatus = it; publish() }) { bpm ->
            heartRate = bpm
            heartRateAtMs = SystemClock.elapsedRealtime()
            if (!engine.paused && waitMs <= 0) hrSamples += System.currentTimeMillis() to bpm
        }.also { it.start() }

        wakeLock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "edzes:player")
            .apply { acquire(6 * 3600 * 1000L) }
        tone = runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 100) }.getOrNull()
        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.setAudioAttributes(VOICE)
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) {}
                    override fun onDone(id: String?) = spoken()
                    override fun onStop(id: String?, interrupted: Boolean) = spoken()
                    @Deprecated("Deprecated in Java") override fun onError(id: String?) = spoken()
                })
                ttsReady = tts?.setLanguage(Locale.forLanguageTag("hu-HU")) != TextToSpeech.LANG_NOT_SUPPORTED
                if (waitMs <= 0) engine.current?.let(::announce)
            }
        }
        handler.post(ticker)
        publish()
        return START_NOT_STICKY
    }

    /** Új edzés indul, de maradt egy félbeszakadt: azt elmentjük, nem dobjuk el. */
    private fun keepLeftover() {
        val ctx = applicationContext
        Sessions.load(this)?.let { s ->
            val points = Sessions.points(this)
            val hr = Sessions.heartRates(this).mapNotNull { p -> p.hr?.let { p.timeMs to it } }
            ctx.app.scope.launch { store(ctx, s, points, hr) }
        }
        Sessions.clear(this)
    }

    @SuppressLint("MissingPermission")
    private fun startGps() {
        val lm = getSystemService(LocationManager::class.java)
        if (!lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) return
        lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, locationListener, Looper.getMainLooper())
        gps = true
    }

    fun handle(events: List<Engine.Event>) {
        for (e in events) when (e) {
            is Engine.Event.Started -> {
                // Kézzel léptetve az új szakasz akkor is indul, ha épp állsz (pl. a pihenő).
                if (autoPaused) { engine.paused = false; autoPaused = false }
                autoPause?.reset()
                stepStartMs = System.currentTimeMillis(); signal(long = true); announce(e.step)
            }
            is Engine.Event.Done -> when {
                // Kardió részidő: a szakasz tényleges ideje és (GPS-szel) távja.
                // A csak céllal megadott edzés egyetlen szakasza maga az egész edzés: ott a kilométerek a részidők.
                isCardio(workout.sport) -> if (!e.step.rest && e.ms >= 5000 && workout.blocks.isNotEmpty())
                    log += SetLog(activityId = 0, exercise = e.step.title, durationS = (e.ms / 1000).toInt(), distanceM = if (roller) e.distM else if (isIndoor(workout.sport)) e.step.distanceM?.toDouble() else e.distM.takeIf { gps },
                        startMs = stepStartMs, endMs = System.currentTimeMillis())
                // Időre végzett gyakorlat (pl. plank) naplózása, ha végigment.
                e.completed && e.step.exercise != null && e.step.durationS != null ->
                    log += SetLog(activityId = 0, exercise = e.step.exercise, durationS = e.step.durationS, strava = e.step.strava)
            }
            is Engine.Event.Countdown -> signal(long = false)
            Engine.Event.End -> {
                signal(long = true)
                nextOverMs = OVER_MS
                say(if (isCardio(workout.sport)) "${goalText(reached(), engine.steps.size)}, a felvétel megy tovább" else "Minden gyakorlat kész")
            }
        }
        publish()
    }

    fun publish() {
        Player.state.value = PlayerState(
            workout, engine.index, engine.steps.size, engine.current, engine.next,
            engine.stepMs, engine.totalMs, engine.stepDistM, engine.paused, gps,
            totalDistM, pace(), heartRate, engine.remainingMs()?.let { (it + 999) / 1000 },
            zoneNow(), targetZone(target()), targetPace(target()), driftNow(), hrStatus, splits.times.toList(), splits.splitM, engine.totalMs - splits.lastMs, avgHr(splitEnds.lastOrNull() ?: startWallMs), splitHr.toList(),
            gear(), speedMs?.takeIf { roller }?.let { it * 3.6 }, tour, tourM(), autoPaused, secondsToStart(), reached(),
        )
        // A zárolt képernyőn is élő adatok: 5 mp-enként, lépésváltáskor és szünetnél azonnal.
        val now = SystemClock.elapsedRealtime()
        if (shownStep != engine.index || shownPause != engine.paused || now - shownAtMs >= 5000) {
            shownStep = engine.index
            shownPause = engine.paused
            shownAtMs = now
            getSystemService(android.app.NotificationManager::class.java).notify(NOTIFICATION_ID, notification())
        }
    }

    private var shownStep = 0
    private var shownPause = false
    private var shownAtMs = 0L

    /** Pillanatnyi tempó mp/km-ben; null, ha nincs elég friss GPS adat (pl. állunk). */
    private fun pace(): Int? {
        if (recent.size < 2 || engine.totalMs - recent.last().first > 10_000) return null
        val meters = recent.last().second - recent.first().second
        val ms = recent.last().first - recent.first().first
        return if (meters < 10) null else (ms / meters).toInt()
    }

    private fun notification() = NotificationCompat.Builder(this, App.CHANNEL)
        .setSmallIcon(hu.edzes.R.drawable.ic_notification)
        .setContentTitle(Player.state.value?.let(::liveNumbers) ?: workout.title)
        .setContentText(Player.state.value?.let(::liveStatus) ?: "Edzés folyamatban")
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)   // zárolva is olvasható legyen
        // Az órát a rendszer pörgeti, így két frissítés között is pontos.
        .setShowWhen(!engine.paused && waitMs <= 0)
        .setUsesChronometer(!engine.paused && waitMs <= 0)
        .setWhen(System.currentTimeMillis() - engine.totalMs)
        .setContentIntent(
            PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        )
        .build()

    private fun announce(step: Step) {
        val length = step.durationS?.let(::fmtSecs) ?: step.distanceM?.let(::fmtMeters)
        val lastRound = LAST_ROUND.find(step.info)?.let { it.groupValues[1] == it.groupValues[2] && it.groupValues[2] != "1" } == true
        say(listOfNotNull(step.title, length, step.info.takeIf { !step.rest }, "utolsó kör".takeIf { lastRound && !step.rest }, gear()?.let(::gearName),
            // Erősítésnél a következő sorozat ráér, ha a pihenő végén is magas még a pulzus.
            "a pulzusod még $heartRate, pihenhetsz tovább".takeIf { step.manual && engine.index > 0 && engine.steps[engine.index - 1].rest && (zoneNow() ?: 0) >= 4 }).joinToString(", "))
        saidGear = gear()
    }

    private fun say(text: String, flush: Boolean = true) {
        if (!ttsReady || !prefs.getBoolean("voice", true)) return
        val spoken = text.replace(Regex("\\bmp\\b"), "másodperc").replace("ism.", "ismétlés")
        // Amíg beszélünk, a zene vagy podcast halkul; az utolsó mondat után visszahangosodik.
        getSystemService(AudioManager::class.java).requestAudioFocus(focus)
        speaking++
        if (tts?.speak(spoken, if (flush) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, "step") != TextToSpeech.SUCCESS) spoken()
    }

    /** Egy mondat véget ért (vagy félbeszakadt); a TTS háttérszálról hívja. */
    private fun spoken() {
        handler.post { if (--speaking <= 0) { speaking = 0; getSystemService(AudioManager::class.java).abandonAudioFocusRequest(focus) } }
    }

    private fun saveSession(): Session {
        val s = Session(
            workout, plannedId, startWallMs, System.currentTimeMillis(), engine.steps, engine.index, engine.stepMs, engine.totalMs,
            engine.stepDistM, stepStartMs, totalDistM, gps, log.toList(), splits.times.toList(), splits.lastMs, splitEnds.toList(), gearShift, estimated = roller, reached = engine.reached,
        )
        val points = track.drop(savedPoints)
        val hr = hrSamples.drop(savedHr).map { (ms, bpm) -> TrackPoint(ms, hr = bpm) }
        savedPoints = track.size
        savedHr = hrSamples.size
        runCatching { Sessions.save(this, s, points, hr) }
        return s
    }

    private fun signal(long: Boolean) {
        tone?.startTone(if (long) ToneGenerator.TONE_PROP_BEEP2 else ToneGenerator.TONE_PROP_BEEP, if (long) 400 else 150)
        if (long) getSystemService(Vibrator::class.java)?.vibrate(VibrationEffect.createOneShot(400, VibrationEffect.DEFAULT_AMPLITUDE))
    }

    fun finish(save: Boolean, durationS: Int?, distanceM: Double?) {
        if (finishing) return
        finishing = true
        addTourPoint(force = true)
        // Ha a becsült táv helyett mértet írtak be, a szakaszok is ahhoz igazodnak.
        val ratio = if (roller && distanceM != null && totalDistM > 0) distanceM / totalDistM else 1.0
        val s = saveSession().let {
            it.copy(
                totalMs = durationS?.times(1000L) ?: it.totalMs, totalDistM = distanceM ?: it.totalDistM, estimated = it.estimated && distanceM == null,
                log = if (ratio == 1.0) it.log else it.log.map { l -> l.copy(distanceM = l.distanceM?.times(ratio)) },
            )
        }
        val points = track.toList()
        val hr = hrSamples.toList()
        val ctx = applicationContext
        if (save) ctx.app.scope.launch {
            Player.finished.value = store(ctx, s, points, hr)
            Sessions.clear(ctx)   // csak a biztos mentés után töröljük a félkész állapotot
            Sync.run(ctx)
            // Az óra pulzusadata később ér a Health Connectbe: fél óra múlva újra szinkronizálunk (ekkor megy fel a Stravára).
            WorkManager.getInstance(ctx).enqueueUniqueWork(
                "sync-after-workout", ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<SyncWorker>().setInitialDelay(35, TimeUnit.MINUTES).build(),
            )
        } else Sessions.clear(ctx)
        stopSelf()
    }

    override fun onDestroy() {
        handler.removeCallbacks(ticker)
        if (gps) getSystemService(LocationManager::class.java).removeUpdates(locationListener)
        hrMonitor?.stop()
        tts?.shutdown()
        getSystemService(AudioManager::class.java).abandonAudioFocusRequest(focus)
        tone?.release()
        wakeLock?.takeIf { it.isHeld }?.release()
        if (Player.service === this) { Player.service = null; Player.state.value = null }
        super.onDestroy()
    }

    companion object {
        const val NOTIFICATION_ID = 1
        const val SPLIT = "Kilométer"
        private val VOICE = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
        private const val START_DELAY_MS = 5000L
        private const val HR_SAY_MS = 150_000L
        private const val OVER_MS = 5 * 60_000L
        private const val DRINK_MS = 15 * 60_000L
        const val EASIER = "hu.edzes.EASIER"
        const val HARDER = "hu.edzes.HARDER"
        const val PAUSE = "hu.edzes.PAUSE"
        private val LAST_ROUND = Regex("(\\d+)/(\\d+)\\. kör(?!.*kör)")
    }
}

/** Az értesítés felső sora: táv, tempó, pulzus; ami nincs, kimarad. Null, ha egyik sincs. */
fun liveNumbers(s: PlayerState): String? = listOfNotNull(
    s.totalDistM.takeIf { it > 0 }?.let { "%.2f km".format(it / 1000).replace('.', ',') },
    s.paceSPerKm?.takeIf { hasPace(s.workout.sport) }?.let { "${fmtPace(it, s.workout.sport)} ${if (isRide(s.workout.sport)) "km/h" else "/km"}" },
    s.heartRate?.let { "♥ $it" + (s.zone?.takeIf { z -> z > 0 }?.let { z -> " (Z$z)" } ?: "") },
).joinToString(" · ").ifEmpty { null }

/** Az értesítés alsó sora: mi megy most, és mennyi van hátra belőle. */
fun liveStatus(s: PlayerState): String = when {
    s.startsInS != null -> "Mindjárt indul"
    s.paused -> "Szünetel · ${fmtClock(s.totalMs / 1000)}"
    s.reached != null -> "Terven túl ${stepClock(s)}"
    s.step == null -> s.workout.title
    s.step.manual -> "${s.step.title} ${s.step.info}".trim()
    else -> "${s.step.title} · még ${stepClock(s)}"
}

/** "40 perc megvan"; több szakasznál az egész terv. reached null: az utolsó szakaszt átugrották. */
fun goalText(reached: Step?, steps: Int): String {
    val goal = reached?.takeIf { steps == 1 }?.let { it.durationS?.let(::fmtSecs) ?: it.distanceM?.let(::fmtMeters) }
    return if (reached == null) "Minden szakasz kész" else "${goal ?: "A terv"} megvan"
}

/** Átlagpulzus két (óra szerinti) időpont között; hátulról keres, mert többnyire a legfrissebb rész kell. */
fun avgHr(hr: List<Pair<Long, Int>>, from: Long, to: Long): Int? =
    hr.takeLastWhile { it.first >= from }.filter { it.first < to }.takeIf { it.isNotEmpty() }?.map { it.second }?.average()?.roundToInt()

/** Befejezett (vagy félbeszakadt) edzés mentése az adatbázisba; az új edzés azonosítóját adja vissza. */
suspend fun store(ctx: Context, s: Session, points: List<TrackPoint>, hr: List<Pair<Long, Int>>): Long {
    val dao = ctx.dao
    val cardio = isCardio(s.workout.sport)
    val splits = Splits(if (s.workout.sport == "bike") 5000 else 1000, s.splits, s.splitsMs)
    val starts = listOf(s.startMs) + s.splitEnds
    // Kilométerenkénti részidők (és a le nem zárt utolsó szakasz) a naplóba, a részletekhez.
    val splitLogs = if (!cardio || !s.gps || !hasPace(s.workout.sport)) emptyList() else s.splits.mapIndexed { i, sec ->
        SetLog(activityId = 0, exercise = PlayerService.SPLIT, durationS = sec, distanceM = splits.splitM.toDouble(), startMs = starts[i], endMs = s.splitEnds[i], avgHr = avgHr(hr, starts[i], s.splitEnds[i]))
    } + listOfNotNull(splits.rest(s.totalDistM, s.totalMs)?.let { (m, sec) ->
        SetLog(activityId = 0, exercise = PlayerService.SPLIT, durationS = sec, distanceM = m, startMs = starts.last(), endMs = s.savedMs, avgHr = avgHr(hr, starts.last(), Long.MAX_VALUE))
    })
    val tour = s.workout.tour?.let { Tours.load(ctx, it) }
    val id = dao.insert(
        Activity(
            source = "app", sport = s.workout.sport, title = s.workout.title, startMs = s.startMs, durationS = (s.totalMs / 1000).toInt(),
            distanceM = s.totalDistM.takeIf { it > 0 }, avgHr = hr.takeIf { it.isNotEmpty() }?.map { it.second }?.average()?.roundToInt(), hrHist = hrHistogram(hr),
            estimated = s.estimated && s.totalDistM > 0, tour = tour?.name, elevM = tour?.run { gain(doneM, doneM + s.totalDistM) },
        )
    )
    dao.insertSetLogs((s.log + splitLogs).map { it.copy(activityId = id) })
    Tracks.write(ctx, id, points)
    tour?.let { Tours.advance(ctx, it, s.totalDistM) }
    // Ehhez mérjük az értékelést: nehezebb vagy könnyebb volt-e a fokozat, mint kellett volna.
    if (s.workout.sport == "indoor") expectedDifficulty(s.workout)?.let { e -> ctx.prefs.edit { putString("gear_expected", "$id:$e") } }
    s.plannedId?.let { dao.plannedById(it) }?.let { dao.update(it.copy(status = DONE, activityId = id)) }
    return id
}
