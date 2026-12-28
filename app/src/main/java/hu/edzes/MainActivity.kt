package hu.edzes

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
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
import hu.edzes.sync.Strava
import hu.edzes.sync.Sync
import hu.edzes.ui.CalendarScreen
import hu.edzes.ui.HistoryScreen
import hu.edzes.ui.ImportScreen
import hu.edzes.ui.PlayerScreen
import hu.edzes.ui.ProgramsScreen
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
    /** Nem null: az import képernyő látszik ezzel a kezdő szöveggel. */
    var importText by mutableStateOf<String?>(null)
    /** Növeljük, ha a Strava kapcsolat állapota változik. */
    var stravaTick by mutableIntStateOf(0)
    var settings by mutableStateOf(false)
    /** Widgetről kért indítás: "planned:<id>" vagy "sport:<sport>". */
    var startRequest by mutableStateOf<String?>(null)
}

class MainActivity : ComponentActivity() {
    private var lastAutoSync = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIntent(intent)
        setContent { EdzesApp() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        // Előtérbe kerüléskor szinkron, de legfeljebb 10 percenként.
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
            intent.action == Intent.ACTION_SEND -> UiState.importText = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
            intent.action == Intent.ACTION_VIEW && data != null -> UiState.importText =
                runCatching { contentResolver.openInputStream(data)!!.use { it.reader().readText() } }.getOrDefault("")
        }
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    companion object { const val START = "hu.edzes.START" }
}

@Composable
fun EdzesApp() = EdzesTheme {
    val player by Player.state.collectAsState()
    val finished by Player.finished.collectAsState()
    val importText = UiState.importText
    StartRequests()
    when {
        player != null -> PlayerScreen(player!!)
        finished != null -> FeedbackScreen(finished!!) { Player.finished.value = null }
        importText != null -> ImportScreen(importText)
        UiState.settings -> {
            BackHandler { UiState.settings = false }
            Surface(Modifier.fillMaxSize()) { Box(Modifier.safeDrawingPadding()) { SettingsScreen() } }
        }
        else -> Tabs()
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
    val tabs = listOf("Ma" to R.drawable.ic_today, "Naptár" to R.drawable.ic_calendar, "Előzmények" to R.drawable.ic_history, "Programok" to R.drawable.ic_programs)
    Scaffold(bottomBar = {
        NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
            tabs.forEachIndexed { i, (label, icon) ->
                NavigationBarItem(
                    selected = tab == i, onClick = { tab = i },
                    icon = { Icon(painterResource(icon), null) }, label = { Text(label, maxLines = 1) },
                )
            }
        }
    }) { padding ->
        Box(Modifier.padding(padding)) {
            when (tab) {
                0 -> TodayScreen()
                1 -> CalendarScreen()
                2 -> HistoryScreen()
                else -> ProgramsScreen()
            }
        }
    }
}
