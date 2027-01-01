package hu.edzes.ui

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
import androidx.compose.foundation.verticalScroll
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

@Composable
fun SettingsScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = ctx.prefs

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { Title("Beállítások") }
            IconButton(onClick = { UiState.settings = false }) { Icon(Icons.Default.Close, "Bezárás") }
        }
        val syncStatus by Sync.status.collectAsState()
        if (syncStatus.isNotEmpty()) Text("Utolsó szinkron: $syncStatus", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)

        Section("Edzés közben")
        Panel {
            var maxHr by remember { mutableStateOf(ctx.maxHr.toString()) }
            NumberField("Max pulzus (bpm)", maxHr, Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                maxHr = it
                prefs.edit { putInt("max_hr", it.toIntOrNull()?.takeIf { v -> v in 100..230 } ?: 0) }
            }
            val max = maxHr.toIntOrNull()?.takeIf { it in 100..230 } ?: 200
            Text(
                "Zónák: Z1 ${zoneFrom(2, max)} alatt, " + (2..4).joinToString(", ") { "Z$it ${zoneFrom(it, max)}–${zoneFrom(it + 1, max) - 1}" } + ", Z5 ${zoneFrom(5, max)}-tól. " +
                    "Ha az edzésnek célzónája vagy céltempója van, az app szól, ha tartósan eltérsz tőle.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline,
            )
            PrefSwitch("voice", true, "Hangbemondás (magyar szövegfelolvasó)")
            PrefSwitch("live_hr", true, "Élő pulzus Bluetooth-on")
            PrefSwitch("auto_pause", true, "Automatikus szünet, ha megállsz (futás, bringa, séta)")
            PrefSwitch("say_splits", false, "Kilométerenkénti részidő bemondása")
            PrefSwitch("hr_every", false, "Pulzus bemondása 2,5 percenként")
            PrefSwitch("drink", false, "Ivás-emlékeztető 15 percenként")
            Text(
                "Az élő pulzushoz az órának/karkötőnek sugároznia kell a pulzust. Fitbit Air: Google Health app → bal felül Kapcsolatok → " +
                    "az eszközöd → Pulzus megosztása (Share heart rate) → Kezdés (Get started), és ha kéri, „Mindig látható”. " +
                    "Fitbit Edge / Charge 6: az órán lehúzva → Broadcast HR. Mellkaspánttal is működik.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline,
            )
            HeartRateTest()
        }

        Section("Strava")
        Panel {
            val connected = remember(UiState.stravaTick) { Strava(ctx).connected }
            if (connected) {
                Text("✓ Összekapcsolva.", style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = { Strava(ctx).disconnect(); UiState.stravaTick++ }) { Text("Leválasztás") }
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
            PrefSwitch("auto_upload", true, "Edzések automatikus feltöltése Stravára")
            PrefSwitch("upload_walks", false, "Séták automatikus feltöltése is")
            Text(
                "Ha itt be van kapcsolva az automatikus feltöltés, a Google Health → Strava közvetlen szinkront kapcsold ki, különben dupla edzések lehetnek.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline,
            )
        }

        Section("Életem táblázat")
        Panel {
            val config = remember { Sheet.config(ctx) }
            Text(
                if (config != null) "✓ Összekapcsolva. A jóváhagyott edzések onnan jönnek, az eredmény oda megy vissza."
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

        Section("Health Connect (Fitbit / Google Health)")
        Panel {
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
                    hcGranted -> "✓ Összekapcsolva. Az órával mért edzések automatikusan megjelennek."
                    else -> "Az órával mért edzések (futás, kerékpár, úszás, pulzus) innen érkeznek. A Google Health appban is kapcsold be a Health Connect szinkront."
                },
                style = MaterialTheme.typography.bodyMedium,
            )
            if (hcAvailable && !hcGranted) Button(onClick = { hcRequest.launch(Hc.REQUEST) }, Modifier.padding(top = 8.dp)) { Text("Engedélyek megadása") }
            if (hcGranted) {
                val seen by produceState("", hcTick) { value = runCatching { Hc(ctx).diagnose() }.getOrElse { "Olvasási hiba: ${it.message}" } }
                Text(seen, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall)
            }
            if (hcAvailable) TextButton(onClick = {
                runCatching { ctx.startActivity(HealthConnectClient.getHealthConnectManageDataIntent(ctx)) }
            }) { Text("Health Connect megnyitása") }
        }

        Section("Adatok")
        Panel {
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
                        restoring = Json.decodeFromString<Backup>(json)
                    }.onFailure { ctx.toast("Ez nem az app mentési fájlja") }
                }
            }
            Text("A mentés minden programot, tervet és edzést tartalmaz egy JSON fájlban – elemzéshez Claude-nak is feltölthető.", style = MaterialTheme.typography.bodyMedium)
            Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { export.launch("edzes-mentes-${LocalDate.now()}.json") }) { Text("Mentés fájlba") }
                FilledTonalButton(onClick = { import.launch(arrayOf("application/json")) }) { Text("Visszaállítás") }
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

@Composable
private fun PrefSwitch(key: String, default: Boolean, label: String) {
    val prefs = LocalContext.current.prefs
    var on by remember { mutableStateOf(prefs.getBoolean(key, default)) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(on, { on = it; prefs.edit { putBoolean(key, it) } })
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
        TextButton(onClick = {
            ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Pulzusmérő napló", log.joinToString("\n")))
            ctx.toast("Napló a vágólapon")
        }) { Text("Napló másolása") }
        Text(log.takeLast(25).joinToString("\n"), style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
    }
}
