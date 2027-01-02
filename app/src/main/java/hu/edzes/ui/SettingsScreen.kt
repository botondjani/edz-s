package hu.edzes.ui

import hu.edzes.data.Profiles
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.layout.offset
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.health.connect.client.PermissionController
import hu.edzes.UiState
import hu.edzes.dao
import hu.edzes.data.Backup
import hu.edzes.data.Templates
import hu.edzes.data.Tours
import androidx.health.connect.client.HealthConnectClient
import hu.edzes.player.HeartRateMonitor
import hu.edzes.prefs
import hu.edzes.sync.Hc
import hu.edzes.sync.Strava
import hu.edzes.sync.Sync
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.time.LocalDate
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.collectAsState
import hu.edzes.maxHr
import hu.edzes.model.zoneFrom
import hu.edzes.sync.Sheet
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Surface
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import hu.edzes.R
import hu.edzes.widget.CountdownWidget
import hu.edzes.widget.HealthWidget
import hu.edzes.widget.QuickWidget
import hu.edzes.widget.RaceWidget
import hu.edzes.widget.TodayWidget
import hu.edzes.widget.WeekWidget

/** A Beállítások egy-egy aloldala. */
enum class SettingsPage(val title: String) {
    RACE("Verseny"), PULSE("Pulzus és mérés"), VOICE("Hang edzés közben"), WIDGETS("Widgetek"),
    STRAVA("Strava"), HEALTH("Health Connect"), SHEET("Életem táblázat"), DATA("Mentés és visszaállítás"),
}

/** Elöl csak az, hogy mi hogyan áll; ami ritkán kell (leírás, kulcs, engedély), az a sor mögötti oldalon van. */
@Composable
fun SettingsScreen() {
    UiState.settingsPage?.let { page -> return DetailPage(page.title, rememberScrollState(), { UiState.closePage() }) { Page(page) } }
    val ctx = LocalContext.current
    val prefs = ctx.prefs
    val race = rememberRace()?.race
    val health by produceState<Boolean?>(null) { value = Hc.available(ctx) && runCatching { Hc(ctx).granted() }.getOrDefault(false) }
    val syncStatus by Sync.status.collectAsState()
    fun on(key: String, default: Boolean) = prefs.getBoolean(key, default)

    Column(Modifier.fillMaxSize().pageScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { Title("Beállítások") }
            IconButton({ UiState.settings = false }, Modifier.offset(x = 12.dp)) { Icon(Icons.Default.Close, "Bezárás") }
        }
        Section("Megjelenés")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("" to "Mint a telefon", "light" to "Világos", "dark" to "Sötét").forEach { (mode, label) -> FilterChip(Look.mode == mode, onClick = { Look.choose(ctx, mode) }, label = { Text(label) }) }
        }
        Section("Edzés")
        Group {
            Entry(SettingsPage.RACE, R.drawable.ic_flag, MaterialTheme.colorScheme.primary, race?.let { "${it.name}, ${fmtDay(it.day)}" } ?: "Nincs megadva")
            Entry(SettingsPage.PULSE, R.drawable.ic_health, MaterialTheme.colorScheme.primary, "Max ${ctx.maxHr}" + (if (on("live_hr", true)) ", élő pulzus" else "") + if (on("auto_pause", true)) ", automatikus szünet" else "")
            Entry(SettingsPage.VOICE, R.drawable.ic_voice, MaterialTheme.colorScheme.primary, if (!on("voice", true)) "Kikapcsolva" else
                listOfNotNull("Váltás", "részidő".takeIf { on("say_splits", false) }, "pulzus".takeIf { on("hr_every", false) }, "ivás".takeIf { on("drink", false) }).joinToString(", "))
        }
        Section("Kapcsolatok")
        Group {
            Connection(SettingsPage.STRAVA, remember(UiState.stravaTick) { Strava(ctx).connected })
            Connection(SettingsPage.HEALTH, health)
            Connection(SettingsPage.SHEET, remember { Sheet.config(ctx) != null })
        }
        Section("Telefon")
        Group {
            Entry(SettingsPage.WIDGETS, R.drawable.ic_today, MaterialTheme.colorScheme.primary, "Hat widget a kezdőképernyőre")
            Entry(SettingsPage.DATA, R.drawable.ic_history, MaterialTheme.colorScheme.primary, "Mentés, betöltés, személyes fájl")
        }
        val version = remember { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }
        Text("Verzió: $version" + if (syncStatus.isNotEmpty()) "\nUtolsó szinkron: $syncStatus" else "", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
    }
}

@Composable
private fun Group(content: @Composable ColumnScope.() -> Unit) =
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) { Column(Modifier.padding(vertical = 4.dp), content = content) }

/** Egy beállítás egy sorban: mi ez, és most hogyan áll. */
@Composable
private fun Entry(page: SettingsPage, icon: Int, color: Color, state: String, stateColor: Color = MaterialTheme.colorScheme.outline) =
    Row(Modifier.fillMaxWidth().clickable { UiState.settingsPage = page }.heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(color), contentAlignment = Alignment.Center) { Glyph(icon, null, Modifier.size(22.dp), onSport) }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(page.title, style = MaterialTheme.typography.titleMedium)
            Text(state, style = MaterialTheme.typography.bodyMedium, color = stateColor)
        }
        Chevron()
    }

/** connected: null, amíg nem tudjuk. */
@Composable
private fun Connection(page: SettingsPage, connected: Boolean?) = Entry(
    page, R.drawable.ic_sync, if (connected == false) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
    when (connected) { true -> "Összekapcsolva"; false -> "Nincs összekapcsolva"; null -> "Ellenőrzöm…" },
    if (connected == false) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.outline,
)

@Composable
private fun ColumnScope.Page(page: SettingsPage) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = ctx.prefs
    when (page) {
        SettingsPage.RACE -> RaceEditor { UiState.closePage() }
        SettingsPage.PULSE -> {
            Panel {
                var maxHr by remember { mutableStateOf(ctx.maxHr.toString()) }
                NumberField("Max pulzus", maxHr, Modifier.fillMaxWidth()) {
                    maxHr = it
                    prefs.edit { putInt("max_hr", it.toIntOrNull()?.takeIf { v -> v in 100..230 } ?: 0) }
                }
                val max = maxHr.toIntOrNull()?.takeIf { it in 100..230 } ?: 200
                Text("Ebből számolom a zónákat:", Modifier.padding(top = 12.dp, bottom = 4.dp), style = MaterialTheme.typography.bodyMedium)
                (5 downTo 1).forEach { z ->
                    Row(Modifier.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(14.dp).clip(CircleShape).background(ZONE_COLORS[z]))
                        Text("Z$z ${ZONE_NAMES[z - 1].lowercase()}", Modifier.weight(1f).padding(start = 12.dp), style = MaterialTheme.typography.bodyLarge)
                        Text(when (z) { 5 -> "${zoneFrom(5, max)} fölött"; 1 -> "${zoneFrom(2, max)} alatt"; else -> "${zoneFrom(z, max)}–${zoneFrom(z + 1, max) - 1}" }, style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
            Panel {
                PrefSwitch("roller", false, "Van görgőm", "Amíg nincs, az app nem ajánlja.")
                PrefSwitch("auto_pause", true, "Automatikus szünet", "Ha megállsz, az óra is megáll.")
                PrefSwitch("live_hr", true, "Élő pulzus", "Bluetooth-on az óráról vagy mellkaspántról.")
            }
            Panel {
                CardTitle("Nem jön az élő pulzus?", info = "Az órának sugároznia kell a pulzust. Fitbit Air: Google Health app → bal felül Kapcsolatok → az eszközöd → Pulzus megosztása (Share heart rate) → " +
                        "Kezdés (Get started), és ha kéri, „Mindig látható”. Fitbit Edge / Charge 6: az órán lehúzva → Broadcast HR.")
                HeartRateTest()
            }
        }
        SettingsPage.VOICE -> Panel {
            PrefSwitch("voice", true, "Hangbemondás", "Váltáskor, és ha tartósan eltérsz a céltól.")
            PrefSwitch("say_splits", false, "Részidő", "Kilométerenként, bringán 5 km-enként.")
            PrefSwitch("hr_every", false, "Pulzus", "2,5 percenként.")
            PrefSwitch("drink", false, "Ivás", "15 percenként emlékeztet.")
        }
        SettingsPage.WIDGETS -> WidgetPage()
        SettingsPage.STRAVA -> {
            Panel {
                val connected = remember(UiState.stravaTick) { Strava(ctx).connected }
                if (connected) {
                    Text("Összekapcsolva.", style = MaterialTheme.typography.bodyMedium)
                    LinkButton("Leválasztás") { Strava(ctx).disconnect(); UiState.stravaTick++ }
                } else {
                    Text(
                        "1. Nyisd meg: strava.com/settings/api, és hozz létre egy saját API alkalmazást.\n" +
                            "2. Az „Authorization Callback Domain” mezőbe ezt írd: localhost\n" +
                            "3. Másold ide a Client ID-t és a Client Secretet, majd koppints az Összekapcsolásra.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    var id by remember { mutableStateOf(prefs.getString("strava_client_id", "")!!) }
                    var secret by remember { mutableStateOf(prefs.getString("strava_client_secret", "")!!) }
                    NumberField("Client ID", id, Modifier.fillMaxWidth().padding(top = 8.dp)) { id = it.trim() }
                    OutlinedTextField(secret, { secret = it.trim() }, Modifier.fillMaxWidth().padding(top = 8.dp), label = { Text("Client Secret") }, singleLine = true)
                    Button(enabled = id.isNotEmpty() && secret.isNotEmpty(), modifier = Modifier.padding(top = 8.dp), onClick = {
                        prefs.edit { putString("strava_client_id", id); putString("strava_client_secret", secret) }
                        ctx.startActivity(Intent(Intent.ACTION_VIEW, Strava(ctx).authUri()))
                    }) { Text("Összekapcsolás") }
                }
            }
            Panel {
                PrefSwitch("auto_upload", true, "Automatikus feltöltés", "Minden edzés magától felkerül.")
                PrefSwitch("upload_walks", false, "Séták is", "Alapból a séta nem megy fel.")
                Text("A Google Health → Strava szinkront kapcsold ki, különben dupla edzés lehet.", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium)
            }
        }
        SettingsPage.SHEET -> Panel {
            val config = remember { Sheet.config(ctx) }
            Text(
                if (config != null) "Összekapcsolva. A jóváhagyott edzések onnan jönnek, az eredmény oda megy vissza."
                else "Innen jönnének a jóváhagyott edzések. Add meg a táblázathoz telepített script címét és kulcsát.",
                style = MaterialTheme.typography.bodyMedium,
            )
            if (config == null) {
                var url by remember { mutableStateOf("") }
                var key by remember { mutableStateOf("") }
                OutlinedTextField(url, { url = it.trim(); prefs.edit { putString("sheet_url", url) } }, Modifier.fillMaxWidth().padding(top = 8.dp), label = { Text("Cím (https://script.google.com/…)") }, singleLine = true)
                OutlinedTextField(key, { key = it.trim(); prefs.edit { putString("sheet_key", key) } }, Modifier.fillMaxWidth().padding(top = 8.dp), label = { Text("Kulcs") }, singleLine = true)
            }
        }
        SettingsPage.HEALTH -> Panel {
            var hcTick by remember { mutableIntStateOf(0) }
            val hcAvailable = remember { Hc.available(ctx) }
            val hcGranted by produceState(false, hcTick) { value = hcAvailable && runCatching { Hc(ctx).granted() }.getOrDefault(false) }
            val hcRequest = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) {
                hcTick++
                scope.launch { Sync.run(ctx.applicationContext) }
            }
            Text(
                when {
                    !hcAvailable -> "A Health Connect nem érhető el ezen a telefonon (telepítsd vagy frissítsd a Play Áruházból), ezért az órával mért edzések nem tudnak megjelenni."
                    hcGranted -> "Összekapcsolva. Az órával mért edzések automatikusan megjelennek."
                    else -> "Az órával mért edzések (futás, kerékpár, úszás, pulzus) innen érkeznek. A Google Health appban is kapcsold be a Health Connect szinkront."
                },
                style = MaterialTheme.typography.bodyMedium,
            )
            if (hcAvailable && !hcGranted) Button(onClick = { hcRequest.launch(Hc.REQUEST) }, Modifier.padding(top = 8.dp)) { Text("Engedélyek megadása") }
            if (hcGranted) {
                val seen by produceState("", hcTick) { value = runCatching { Hc(ctx).diagnose() }.getOrElse { "Olvasási hiba: ${it.message}" } }
                Text(seen, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall)
            }
            if (hcAvailable) LinkButton("Health Connect megnyitása") { runCatching { ctx.startActivity(HealthConnectClient.getHealthConnectManageDataIntent(ctx)) } }
        }
        SettingsPage.DATA -> Panel {
            var restoring by remember { mutableStateOf<Backup?>(null) }
            val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
                if (uri != null) scope.launch {
                    val json = Json.encodeToString(ctx.dao.backup().copy(templates = Templates.load(ctx), tours = Tours.all(ctx)))
                    withContext(Dispatchers.IO) { ctx.contentResolver.openOutputStream(uri)!!.use { it.write(json.toByteArray()) } }
                    ctx.toast("Mentés kész")
                }
            }
            val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                if (uri != null) scope.launch {
                    runCatching {
                        val json = withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(uri)!!.use { it.reader().readText() } }
                        if ("\"edzesProfil\"" in json) { Profiles.import(ctx, json); return@runCatching ctx.toast("A személyes beállítások betöltve") }
                        restoring = Json.decodeFromString<Backup>(json)
                    }.onFailure { ctx.toast("Ezt a fájlt az app nem ismeri") }
                }
            }
            Text("Minden terv és edzés egy fájlban.", style = MaterialTheme.typography.bodyMedium)
            FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { export.launch("edzes-mentes-${LocalDate.now()}.json") }) { Text("Mentés fájlba") }
                FilledTonalButton(onClick = { import.launch(arrayOf("application/json")) }) { Text("Betöltés fájlból") }
            }
            restoring?.let { b ->
                AlertDialog(
                    onDismissRequest = { restoring = null },
                    title = { Text("Visszaállítás") },
                    text = { Text("A fájl ${b.programs.size} programot és ${b.activities.size} edzést tartalmaz. A mostani adatok helyére kerül – biztos?") },
                    confirmButton = { TextButton(onClick = { restoring = null; scope.launch { ctx.dao.restore(b); Templates.save(ctx, b.templates); b.tours.forEach { Tours.save(ctx, it) }; ctx.toast("Visszaállítva") } }) { Text("Visszaállítás") } },
                    dismissButton = { TextButton(onClick = { restoring = null }) { Text("Mégse") } },
                )
            }
        }
    }
}

/** A widgetek kitétele innen is megy, nem kell a kezdőképernyőn keresgélni. */
@Composable
private fun WidgetPage() {
    val ctx = LocalContext.current
    val manager = AppWidgetManager.getInstance(ctx)
    val canPin = remember { manager.isRequestPinAppWidgetSupported }
    Panel {
        listOf(
            Triple(RaceWidget::class.java, "Verseny", "Hány hét van hátra, és a havi cél"),
            Triple(CountdownWidget::class.java, "Visszaszámláló", "Kicsi, csak a hátralévő idő"),
            Triple(HealthWidget::class.java, "Hogy vagy ma?", "Alvás, nyugalmi pulzus, HRV"),
            Triple(TodayWidget::class.java, "Mai edzés", "Egy koppintással indul"),
            Triple(WeekWidget::class.java, "Heti haladás", "A hét napjai, mi van kész"),
            Triple(QuickWidget::class.java, "Gyorsindítás", "Öt sport gombja"),
        ).forEach { (type, title, info) ->
            Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    Text(info, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.outline)
                }
                if (canPin) FilledTonalButton(onClick = { manager.requestPinAppWidget(ComponentName(ctx, type), null, null) }) { Text("Kitétel") }
            }
        }
    }
    if (!canPin) Text("A kezdőképernyőd innen nem engedi: tartsd nyomva az ujjad a kezdőképernyőn, majd Widgetek → Edzés.", style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun PrefSwitch(key: String, default: Boolean, label: String, info: String) {
    val prefs = LocalContext.current.prefs
    var on by remember { mutableStateOf(prefs.getBoolean(key, default)) }
    val set = { v: Boolean -> on = v; prefs.edit { putBoolean(key, v) } }
    Row(Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = set).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(label, style = MaterialTheme.typography.titleMedium)
            Text(info, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.outline)
        }
        Switch(on, null)
    }
}

/** Pulzusmérő próba edzés nélkül: látszik, megtalálja-e az app az eszközt, és részletes napló készül a hibakereséshez. */
@Composable
private fun HeartRateTest() {
    val ctx = LocalContext.current
    var testing by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var bpm by remember { mutableStateOf<Int?>(null) }
    val log = remember { mutableStateListOf<String>() }
    val started = remember { mutableLongStateOf(0L) }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (HeartRateMonitor.hasPermission(ctx)) testing = true else ctx.toast("Bluetooth-engedély nélkül nem megy")
    }
    if (testing) DisposableEffect(Unit) {
        log.clear()
        started.longValue = System.currentTimeMillis()
        fun add(line: String) {
            log += "%5.1f s  %s".format((System.currentTimeMillis() - started.longValue) / 1000.0, line)
            if (log.size > 200) log.removeAt(0)
        }
        add("Android ${android.os.Build.VERSION.RELEASE}, ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}")
        val monitor = HeartRateMonitor(ctx, onStatus = { status = it; add("állapot: $it") }, onLog = ::add) { b ->
            if (bpm == null) add("első pulzusérték: $b")
            bpm = b
        }
        monitor.start()
        onDispose { monitor.stop() }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        FilledTonalButton(onClick = {
            if (testing) { testing = false; bpm = null; status = "" }
            else if (HeartRateMonitor.hasPermission(ctx)) testing = true
            else permissions.launch(HeartRateMonitor.PERMISSIONS.toTypedArray())
        }) { Text(if (testing) "Próba leállítása" else "Pulzusmérő próba") }
        if (testing) Text("  " + (bpm?.let { "♥ $it  " } ?: "") + status, style = MaterialTheme.typography.bodyMedium)
    }
    if (log.isNotEmpty()) {
        Text(
            "Ha nem talál pulzust, hagyd futni kb. 1 percig (közben a Google Health appban indítsd el a pulzusmegosztást), " +
                "majd másold ki a naplót, és küldd el.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline,
        )
        LinkButton("Napló másolása") {
            ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Pulzusmérő napló", log.joinToString("\n")))
            ctx.toast("Napló a vágólapon")
        }
        Text(log.takeLast(25).joinToString("\n"), style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
    }
}
