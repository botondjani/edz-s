package hu.edzes

import hu.edzes.ui.ChangeScreen
import hu.edzes.ui.ChangeRequest
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import hu.edzes.ui.SettingsPage
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.drawable.Icon
import android.os.Build
import android.util.Rational
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon as MaterialIcon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.lifecycleScope
import hu.edzes.player.Player
import hu.edzes.player.PlayerService
import hu.edzes.ui.EntryScreen
import hu.edzes.ui.PipContent
import hu.edzes.ui.RollerRequest
import hu.edzes.ui.RollerScreen
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import hu.edzes.sync.Strava
import hu.edzes.sync.Sync
import hu.edzes.ui.HealthScreen
import hu.edzes.ui.StatsScreen
import hu.edzes.ui.TrainingScreen
import hu.edzes.ui.PlayerScreen
import hu.edzes.ui.SettingsScreen
import hu.edzes.ui.TodayScreen
import hu.edzes.data.PLANNED
import hu.edzes.model.Workout
import hu.edzes.model.sportName
import hu.edzes.ui.EdzesTheme
import hu.edzes.ui.FeedbackScreen
import hu.edzes.ui.rememberStarter
import hu.edzes.ui.workout
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.res.painterResource
import kotlinx.coroutines.launch

/** Képernyők közötti, Activity-szintű állapot. */
object UiState {
    /** Növeljük, ha a Strava kapcsolat állapota változik. */
    var stravaTick by mutableIntStateOf(0)
    var settings by mutableStateOf(false)
    /** A Beállítások megnyitott aloldala; null: a főoldala. */
    var settingsPage by mutableStateOf<SettingsPage?>(null)
    private var direct = false

    /** Egy beállítás közvetlenül egy kártyáról: visszalépéskor is oda jutsz vissza. */
    fun openSetting(page: SettingsPage) { settingsPage = page; settings = true; direct = true }
    fun closePage() { settingsPage = null; if (direct) settings = false; direct = false }
    /** Widgetről kért indítás: "planned:<id>" vagy "sport:<sport>". */
    var startRequest by mutableStateOf<String?>(null)
    /** Nem null: a görgőzés előtti képernyő látszik. */
    var roller by mutableStateOf<RollerRequest?>(null)
    /** Nem null: a terv változtatásának képernyője látszik. */
    var change by mutableStateOf<ChangeRequest?>(null)
    /** Utólagos beírás képernyője. */
    var entry by mutableStateOf(false)
    /** Az app most a videó fölött lebegő kis ablak. */
    var pip by mutableStateOf(false)
}

class MainActivity : ComponentActivity() {
    private var lastAutoSync = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIntent(intent)
        setContent { EdzesApp() }
        // Görgőzés közben, ha kilépsz egy videóhoz, az app magától kis ablakká húzódik össze.
        if (hasPip()) lifecycleScope.launch {
            Player.state.map { s -> s?.takeIf { it.gear != null }?.paused }.distinctUntilChanged().collect { setPictureInPictureParams(pipParams(it)) }
        }
    }

    private fun hasPip() = packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    private fun rolling() = Player.state.value?.gear != null

    /** paused: null, ha nincs görgős edzés. */
    private fun pipParams(paused: Boolean?) = PictureInPictureParams.Builder().setAspectRatio(Rational(4, 3)).apply {
        if (Build.VERSION.SDK_INT >= 31) setAutoEnterEnabled(paused != null)
        fun action(icon: Int, label: String, what: String) = RemoteAction(
            Icon.createWithResource(this@MainActivity, icon), label, label,
            PendingIntent.getService(this@MainActivity, 0, Intent(this@MainActivity, PlayerService::class.java).setAction(what), PendingIntent.FLAG_IMMUTABLE),
        )
        if (paused != null) setActions(listOf(
            action(R.drawable.ic_minus, "Könnyebb fokozat", PlayerService.EASIER),
            if (paused) action(R.drawable.ic_play, "Folytatás", PlayerService.PAUSE) else action(R.drawable.ic_pause, "Szünet", PlayerService.PAUSE),
            action(R.drawable.ic_plus, "Nehezebb fokozat", PlayerService.HARDER),
        ))
    }.build()

    fun shrink() {
        if (!hasPip() || !runCatching { enterPictureInPictureMode(pipParams(Player.state.value?.paused ?: false)) }.getOrDefault(false))
            toast("A telefonod most nem engedi a kis ablakot. Beállítások → Alkalmazások → Edzés → Kép a képben")
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT < 31 && rolling() && hasPip()) runCatching { enterPictureInPictureMode(pipParams(Player.state.value?.paused)) }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        UiState.pip = isInPictureInPictureMode
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        // Előtérbe kerüléskor a táblázat mindig friss legyen; a teljes szinkron legfeljebb 10 percenként fut.
        Sync.tableSoon(applicationContext)
        if (System.currentTimeMillis() - lastAutoSync > 600_000) {
            lastAutoSync = System.currentTimeMillis()
            lifecycleScope.launch { Sync.run(applicationContext) }
        }
    }

    private fun handleIntent(intent: Intent) {
        val data = intent.data
        when {
            data?.scheme == "edzes" -> {
                val code = data.getQueryParameter("code")
                if (code == null) toast("A Strava hozzáférést nem engedélyezted")
                else lifecycleScope.launch {
                    try {
                        Strava(this@MainActivity).exchange(code)
                        UiState.stravaTick++
                        toast("Strava összekapcsolva")
                        Sync.run(applicationContext)
                    } catch (e: Exception) {
                        toast("Strava hiba: ${e.message}")
                    }
                }
            }
            // Újraindításkor és a legutóbbi appok közül ugyanaz az intent jön vissza: egyszer használjuk fel.
            intent.action == START -> if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) { UiState.startRequest = intent.getStringExtra(START); intent.action = null }
        }
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    companion object { const val START = "hu.edzes.START" }
}

@Composable
fun EdzesApp() = EdzesTheme {
    val player by Player.state.collectAsState()
    val finished by Player.finished.collectAsState()
    StartRequests()
    val kept = rememberSaveableStateHolder()   // visszalépéskor ugyanaz a fül, ugyanott
    @Composable fun Full(onBack: () -> Unit, content: @Composable () -> Unit) {
        BackHandler(onBack = onBack)
        Surface(Modifier.fillMaxSize()) { Box(Modifier.safeDrawingPadding()) { content() } }
    }
    when {
        player != null -> if (UiState.pip) PipContent(player!!) else PlayerScreen(player!!)
        finished != null -> FeedbackScreen(finished!!) { Player.finished.value = null }
        UiState.settings -> Full({ UiState.settings = false }) { SettingsScreen() }
        UiState.roller != null -> Full({ UiState.roller = null }) { RollerScreen(UiState.roller ?: return@Full) { UiState.roller = null } }
        UiState.entry -> Full({ UiState.entry = false }) { EntryScreen { UiState.entry = false } }
        UiState.change != null -> Full({ UiState.change = null }) { ChangeScreen(UiState.change ?: return@Full) { UiState.change = null } }
        else -> kept.SaveableStateProvider("fulek") { Tabs() }
    }
}

/** A widgetekről érkező indítások: ugyanazon az úton mennek, mint az appban (engedélyek, majd edzés). */
@Composable
private fun StartRequests() {
    val ctx = LocalContext.current
    val start = rememberStarter()
    val request = UiState.startRequest
    LaunchedEffect(request) {
        val (kind, value) = request?.split(':', limit = 2) ?: return@LaunchedEffect
        UiState.startRequest = null
        if (Player.state.value != null) return@LaunchedEffect
        if (kind == "planned") ctx.dao.plannedById(value.toLong())?.takeIf { it.status == PLANNED }?.let { start(it.workout(), it.id) }
        else start(Workout(sportName(value), value), null)
    }
}

@Composable
private fun Tabs() {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val tabs = listOf("Ma" to R.drawable.ic_today, "Edzések" to R.drawable.ic_run, "Statisztika" to R.drawable.ic_stats, "Egészség" to R.drawable.ic_health)
    BackHandler(tab != 0) { tab = 0 }   // a vissza gomb előbb a főoldalra visz, csak onnan lép ki
    Scaffold(bottomBar = {
        NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
            tabs.forEachIndexed { i, (label, icon) ->
                NavigationBarItem(
                    selected = tab == i, onClick = { tab = i },
                    icon = { MaterialIcon(painterResource(icon), null) }, label = { Text(label, maxLines = 1) },
                )
            }
        }
    }) { padding ->
        Box(Modifier.padding(padding)) {
            when (tab) { 0 -> TodayScreen(onTraining = { tab = 1 }, onHealth = { tab = 3 }); 1 -> TrainingScreen(); 2 -> StatsScreen(); else -> HealthScreen() }
        }
    }
}
