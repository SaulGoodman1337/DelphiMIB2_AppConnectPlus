package de.mib2mods.aafahrzeug.ui

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material.icons.rounded.Key
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.mib2mods.aafahrzeug.BuildConfig
import de.mib2mods.aafahrzeug.core.Prefs
import de.mib2mods.aafahrzeug.flash.FlashService
import de.mib2mods.aafahrzeug.flash.FlashState
import de.mib2mods.aafahrzeug.link.LinkManager
import de.mib2mods.aafahrzeug.tools.RadioTools
import de.mib2mods.aafahrzeug.update.AppUpdater
import de.mib2mods.aafahrzeug.update.ChannelSwitch
import de.mib2mods.aafahrzeug.update.Release
import de.mib2mods.aafahrzeug.update.Releases
import de.mib2mods.aafahrzeug.update.UpdateCheck
import de.mib2mods.aafahrzeug.update.UpdateLogic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private object RelCache {
    var list: List<Release>? = null
    var error: String? = null
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PackagesTab() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val fp by FlashState.progress.collectAsState()
    val st by LinkManager.state.collectAsState()
    var releases by remember { mutableStateOf(RelCache.list) }
    var error by remember { mutableStateOf(RelCache.error) }
    var loading by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    var info by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var sdChan by remember { mutableStateOf(Prefs.sdChannel) }
    var appChan by remember { mutableStateOf(Prefs.appChannel) }
    var showAppLog by remember { mutableStateOf(false) }
    var downProgress by remember { mutableStateOf(-1) }
    var appInfo by remember { mutableStateOf<String?>(null) }
    var autoReboot by remember { mutableStateOf(Prefs.autoReboot) }
    var appProgress by remember { mutableStateOf(-1) }
    var autoApp by remember { mutableStateOf(Prefs.updateCheckApp) }
    var autoSd by remember { mutableStateOf(Prefs.updateCheckSd) }
    var dongleChan by remember { mutableStateOf(Prefs.dongleChannel) }
    var dongleInfo by remember { mutableStateOf<String?>(null) }

    fun load() {
        loading = true
        scope.launch {
            try {
                releases = withContext(Dispatchers.IO) { UpdateCheck.releases(force = true) }
                error = null
            } catch (e: Exception) {
                error = "Releases nicht abrufbar: ${e.message}"
            }
            RelCache.list = releases; RelCache.error = error
            loading = false
        }
    }
    LaunchedEffect(Unit) { if (releases == null) load() }

    fun radio(what: String, f: () -> String) {
        if (busy) return
        busy = true
        scope.launch {
            info = try { withContext(Dispatchers.IO) { f() } } catch (e: Exception) { "$what: ${e.message}" }
            busy = false
        }
    }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u: Uri? ->
        if (u != null) {
            val name = ctx.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            } ?: "ZIP"
            confirm = "„$name“ aufs Radio übertragen?" to { FlashService.fromFile(ctx, u, name) }
        }
    }

    val exportPick = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { u: Uri? ->
        if (u != null) appInfo = try { ChannelSwitch.exportTo(ctx, u); "Einstellungen gespeichert." } catch (e: Exception) { "Export: ${e.message}" }
    }
    val importPick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u: Uri? ->
        if (u != null) appInfo = try { "${ChannelSwitch.importFrom(ctx, u)} Einstellungen übernommen. App einmal schließen und neu öffnen." } catch (e: Exception) { "Import: ${e.message}" }
        sdChan = Prefs.sdChannel; appChan = Prefs.appChannel
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Column(Modifier.padding(start = 4.dp, top = 8.dp)) {
                Text("Pakete", style = MaterialTheme.typography.headlineMedium)
                Hint("SD-Pakete und Dongle-Firmware aus GitHub-Releases (${BuildConfig.RELEASE_REPO}), SD-Pakete auch als ZIP vom Handy. Der Upload läuft im Hintergrund weiter, Fortschritt oben in der Benachrichtigung.")
            }
        }
        item { FlashCard(fp) }
        item {
            Section("Paket auf der Karte", Icons.Rounded.Info, subtitle = if (st.tunnel) st.card.ifEmpty { "verbunden" } else "Radio nicht verbunden") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = { radio("Status") { RadioTools.flashState(ctx) } }, enabled = st.tunnel && !fp.running) {
                        Icon(Icons.Rounded.Info, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Status")
                    }
                    OutlinedButton(onClick = { confirm = "Radio jetzt neu starten?" to { radio("Neustart") { if (RadioTools.reboot(ctx, "app")) "Neustart läuft." else "Radio hat den Neustart nicht angenommen (aareboot aktiv?)." } } },
                        enabled = st.tunnel && !fp.running) {
                        Icon(Icons.Rounded.RestartAlt, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Neustart")
                    }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                info?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Nach dem Upload automatisch neu starten", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Switch(autoReboot, { autoReboot = it; Prefs.autoReboot = it })
                }
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 4.dp)) {
                Text("Verfügbare Pakete", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                ChannelChips(sdChan) { sdChan = it; Prefs.sdChannel = it; UpdateCheck.resetSd() }
                IconButton(onClick = { load() }) {
                    if (loading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Icon(Icons.Rounded.Refresh, "Neu laden")
                }
            }
        }
        error?.let { e -> item { Hint(e, Warn) } }
        item { Hint(if (sdChan == UpdateLogic.DEV) "Kanal Dev: Test-Pakete mit allen Loggern und Testwerkzeugen. Steckt ein stabiles Paket auf der Karte, bietet die App beim Verbinden das neueste Dev-Paket an." else "Kanal Stabil: eigene Stabil-Baue ohne Logger und Testdinge, entstehen erst mit Daniels Freigabe. Steckt ein Dev-Paket auf der Karte, bietet die App beim Verbinden das neueste stabile an.") }
        val sd = releases.orEmpty().filter { it.isSd && UpdateLogic.visibleSd(it.channel, sdChan) }
        if (releases != null && sd.isEmpty()) item { Hint("Noch keine SD-Pakete als Release veröffentlicht (Tag sd-…).") }
        items(sd, key = { it.tag }) { r ->
            ReleaseCard(r, enabled = !fp.running) { confirm = "„${r.name}“ (${mb(r.size)}) laden und aufs Radio übertragen?" to { UpdateCheck.markFlashed(r.tag); FlashService.fromRelease(ctx, r.downloadUrl, r.name) } }
        }
        item {
            OutlinedButton(onClick = { pick.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) }, enabled = !fp.running, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.FolderOpen, null); Spacer(Modifier.width(8.dp)); Text("ZIP vom Handy wählen")
            }
        }
        // Dongle-Firmware (AAWireless CS317, aa-proxy-rs) aus den Releases dongle-*, ab 1.0.49
        val dongles = releases.orEmpty().filter { it.isDongle && UpdateLogic.visibleSd(it.channel, dongleChan) }
        item {
            val flashed = Prefs.dongleFlashed
            val newest = dongles.firstOrNull()
            Section("Dongle-Firmware", Icons.Rounded.SystemUpdate,
                subtitle = if (flashed.isNotEmpty()) "Installiert bzw. zuletzt eingespielt: ${UpdateLogic.dongleLabel(flashed)}" else "Noch nicht über die App eingespielt") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Kanal", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    ChannelChips(dongleChan) { dongleChan = it; Prefs.dongleChannel = it }
                }
                when {
                    releases == null -> {}
                    newest == null -> Hint("Kein Dongle-Release im Kanal ${if (dongleChan == UpdateLogic.DEV) "Dev" else "Stabil"} (Tag dongle-…).")
                    newest.tag == flashed -> Hint("Aktuell: ${newest.name} ist eingespielt.")
                    UpdateLogic.isDongleMl(flashed) -> Text("Auf dem Dongle läuft der Test-Kernel. Zurück auf den normalen Kernel: ${newest.name} einspielen.", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    else -> Text("Neu: ${newest.name}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                }
                OutlinedButton(onClick = {
                    dongleInfo = "frage den Dongle …"
                    scope.launch {
                        dongleInfo = withContext(Dispatchers.IO) {
                            runCatching {
                                val v = de.mib2mods.aafahrzeug.link.DongleApi.version()
                                val img = UpdateLogic.dongleImageTag(v)
                                if (img != null) { Prefs.dongleFlashed = img; "Installiert laut Dongle: ${img} (${v.trim().take(100)})" }
                                else "Dongle meldet: ${v.trim().take(120)} (ohne Paketkennung, Image älter als Dongle-2)"
                            }.getOrElse { "Version: ${it.message}" } + "\n\n" +
                            // A/B-Partitionen (ab Dongle-4, über swupdate :8080, auch wenn aa-proxy-rs hängt)
                            runCatching {
                                de.mib2mods.aafahrzeug.link.DongleApi.abStatus()?.let { de.mib2mods.aafahrzeug.DongleHttp.abSummary(it) }
                                    ?: "A/B-Status: erst ab Dongle-4 verfügbar."
                            }.getOrElse { "A/B-Status: ${it.message}" }
                        }
                    }
                }) { Text("Version und Partitionen abfragen") }
                dongleInfo?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                Hint("Einspielen: Android Auto über den Dongle laufen lassen (dann geht der Upload über die Brücke Port 9997) oder das Handy ohne AA ins Dongle-WLAN bringen (direkt 10.0.0.1:8080). Die App prüft die SHA-256 des Releases, swupdate beschreibt die inaktive Partition und der Dongle startet neu, die Einstellungen bleiben. Ab Dongle-4 prüft der Dongle beim ersten Start, ob aa-proxy-rs läuft; klappt das 3-mal nicht (auch bei Kernel-Absturz oder Hänger), startet er wieder die alte Partition.")
            }
        }
        items(dongles.take(10), key = { "dongle-" + it.tag }) { r ->
            ReleaseCard(r, enabled = !fp.running, button = "Auf den Dongle") {
                confirm = "„${r.name}“ (${mb(r.size)}) laden und auf den Dongle spielen? Der Dongle startet danach neu, Android Auto ist kurz weg." to {
                    FlashService.dongleFromRelease(ctx, r.downloadUrl, r.name, r.tag, r.sha256, r.assetName)
                }
            }
        }
        // Test-Kernel (Mainline-Linux 7.3.8 statt BSP 4.19) aus den Releases dongle-ml-*, ab 1.0.52.
        // Eigene Liste, kanalunabhaengig (immer Test), nie als Update angeboten.
        val mlKernels = releases.orEmpty().filter { it.isDongleMl }
        if (mlKernels.isNotEmpty()) {
            item {
                Section("Test-Kernel (Mainline 7.3.8)", Icons.Rounded.SystemUpdate,
                    subtitle = if (UpdateLogic.isDongleMl(Prefs.dongleFlashed)) "Eingespielt: ${UpdateLogic.dongleLabel(Prefs.dongleFlashed)}" else "Nur zum Testen, nicht für den Alltag") {
                    Hint("TEST: Dongle-Firmware mit Mainline-Linux 7.3.8 statt des Rockchip-Kernels 4.19, sonst gleicher Stand. Einspielen wie jede Dongle-Firmware (SHA-256 wird geprüft). Der erste Start ist ein Probestart: Kommen WLAN-Hotspot, USB zum Radio, Bluetooth und aa-proxy-rs nicht innerhalb von 90 s hoch oder stürzt bzw. hängt der Kernel, startet der Dongle neu und nach 3 Fehlversuchen automatisch wieder die alte Partition. Rot leuchtende LED = Probestart abgebrochen, grün + blau blinkend = Test-Kernel läuft. Zurück: oben eine normale Dongle-Firmware einspielen.")
                }
            }
            items(mlKernels.take(5), key = { "dongle-ml-" + it.tag }) { r ->
                ReleaseCard(r, enabled = !fp.running, button = "Test-Kernel aufspielen") {
                    confirm = "TEST-KERNEL „${r.name}“ (${mb(r.size)}) laden und auf den Dongle spielen? Der Dongle startet neu und probiert den neuen Kernel. Klappt der Start 3-mal nicht, kehrt er von selbst zum bisherigen Stand zurück; Android Auto ist dabei einige Minuten weg." to {
                        FlashService.dongleFromRelease(ctx, r.downloadUrl, r.name, r.tag, r.sha256, r.assetName)
                    }
                }
            }
        }
        val allApps = releases.orEmpty().filter { it.isApp }
        val apps = allApps.filter { UpdateLogic.visible(it.channel, appChan) }
        val app = apps.maxWithOrNull { a, b -> Releases.compare(a.version, b.version) }
        // Installierte Version: Kanal laut Release; fehlt sie unter den Releases (Pruefbau), gilt sie als dev.
        val installedRel = allApps.firstOrNull { it.version == BuildConfig.VERSION_NAME }
        val installedDev = installedRel?.isDev ?: true
        val back = if (releases != null && appChan == UpdateLogic.STABIL)
            UpdateLogic.appBackToStable(apps.map { it.version }, BuildConfig.VERSION_NAME, installedDev)?.let { v -> apps.first { it.version == v } } else null
        item {
            Section("App-Update", Icons.Rounded.SystemUpdate,
                subtitle = "Installiert: ${BuildConfig.VERSION_NAME}" + if (releases != null) (if (installedDev) " (dev)" else " (stabil)") else "") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Update-Kanal", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    ChannelChips(appChan) { appChan = it; Prefs.appChannel = it }
                }
                when {
                    back != null -> {
                        Text("Installiert ist der Dev-Bau ${BuildConfig.VERSION_NAME}, die neueste stabile Version ist ${back.version}.", style = MaterialTheme.typography.bodyMedium)
                        Hint("Android installiert keine ältere Version über eine neuere. Zwei Wege: (1) Warten: sobald eine Version ≥ ${BuildConfig.VERSION_NAME} stabil freigegeben ist, kommt sie als normales Update, nichts geht verloren. (2) Jetzt zurück: die App legt Einstellungen und die stabile APK unter Download/AppConnectPlus ab und öffnet die Deinstallation. Danach die APK aus Downloads installieren und hier „Einstellungen importieren“ wählen.")
                        if (downProgress >= 0) LinearProgressIndicator(progress = { downProgress / 100f }, modifier = Modifier.fillMaxWidth())
                        OutlinedButton(enabled = downProgress < 0, onClick = {
                            confirm = "Jetzt auf die stabile Version ${back.version} zurückwechseln? Einstellungen und APK landen in Download/AppConnectPlus, danach fragt Android nach der Deinstallation." to {
                                downProgress = 0
                                scope.launch {
                                    try {
                                        val (js, apk) = withContext(Dispatchers.IO) { ChannelSwitch.prepareDowngrade(ctx, back) { p -> downProgress = p } }
                                        appInfo = "Gesichert: $js und $apk in Download/AppConnectPlus."
                                        ChannelSwitch.uninstallSelf(ctx)
                                    } catch (e: Exception) { error = "Rückwechsel: ${e.message}" }
                                    downProgress = -1
                                }
                            }
                        }) { Text("Jetzt auf stabile ${back.version} zurück") }
                    }
                    app == null -> Hint("Kein App-Release im Kanal ${if (appChan == UpdateLogic.DEV) "Dev" else "Stabil"} gefunden (Tag app-v…).")
                    Releases.compare(app.version, BuildConfig.VERSION_NAME) <= 0 -> Hint("Aktuell (neueste Version im Kanal: ${app.version}, ${app.channel}).")
                    else -> {
                        Text("Version ${app.version} verfügbar (${app.date}, ${app.channel})", style = MaterialTheme.typography.bodyMedium)
                        val log = UpdateCheck.appChangelog(allApps.filter { UpdateLogic.visible(it.channel, appChan) }, BuildConfig.VERSION_NAME, app.version)
                        if (log.isNotBlank()) Text(log, style = MaterialTheme.typography.bodySmall)
                        if (appProgress >= 0) LinearProgressIndicator(progress = { appProgress / 100f }, modifier = Modifier.fillMaxWidth())
                        Button(onClick = {
                            appProgress = 0
                            scope.launch {
                                try { withContext(Dispatchers.IO) { AppUpdater.install(ctx, app) { p -> appProgress = p } } } catch (e: Exception) { error = "App-Update: ${e.message}" }
                                appProgress = -1
                            }
                        }, enabled = appProgress < 0) { Text("Herunterladen und installieren") }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Beim App-Start auf Updates prüfen", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Switch(autoApp, { autoApp = it; Prefs.updateCheckApp = it })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Bei Verbindung zum Radio SD-Image prüfen", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Switch(autoSd, { autoSd = it; Prefs.updateCheckSd = it })
                }
                Hint("Übersprungene Versionen werden nicht mehr angeboten, neuere schon. Kanal Stabil: nur von Daniel freigegebene Versionen. Kanal Dev: auch neue Baue vor der Freigabe.")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { showAppLog = !showAppLog }) { Text(if (showAppLog) "Changelog ausblenden" else "Changelog aller Versionen") }
                    OutlinedButton(onClick = { exportPick.launch("AppConnectPlus-Einstellungen.json") }) { Text("Einstellungen exportieren") }
                    OutlinedButton(onClick = { importPick.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) }) { Text("Einstellungen importieren") }
                }
                appInfo?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        }
        if (showAppLog) {
            val list = apps.sortedWith { a, b -> Releases.compare(b.version, a.version) }.take(30)
            if (list.isEmpty()) item { Hint("Keine App-Releases im gewählten Kanal.") }
            items(list, key = { "log-" + it.tag }) { r ->
                Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${r.version} · ${r.date}" + if (r.version == BuildConfig.VERSION_NAME) " · installiert" else "", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                            AssistChip(onClick = {}, label = { Text(if (r.isDev) "Dev" else "Stabil") })
                        }
                        Text(r.changelog.ifBlank { "(kein Text im Release)" }, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        // GitHub-Token (bis 1.0.50 unter Tools > Verbindung): gehoert zur Release-Quelle, also hierher.
        item {
            var tok by remember { mutableStateOf(Prefs.githubToken) }
            Section("GitHub-Zugang", Icons.Rounded.Key, subtitle = if (Prefs.githubToken.isBlank()) "ohne Token (Repo öffentlich)" else "Token gesetzt",
                collapsible = true, startOpen = false) {
                Hint("Nur nötig, wenn das Release-Repo privat ist: Fine-grained Token, nur Lesen (Contents). Gilt für App-, SD- und Dongle-Releases.")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(tok, { tok = it }, Modifier.weight(1f), label = { Text("GitHub-Token (optional)") }, singleLine = true,
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
                    TextButton(onClick = { Prefs.githubToken = tok.trim(); load() }) { Text("OK") }
                }
            }
        }
    }

    confirm?.let { (q, action) ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Bitte bestätigen") },
            text = { Text(q + if (q.contains("übertragen")) "\n\nAndroid Auto muss über den Dongle laufen. Die Übertragung dauert je nach Größe einige Minuten, das AA-Bild kann dabei ruckeln. Aktiviert wird beim nächsten Radiostart. Zurück geht es durch Einspielen eines älteren Pakets." else "") },
            confirmButton = { TextButton(onClick = { confirm = null; action() }) { Text("Ja") } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Abbrechen") } },
        )
    }
}

/** Kanalwahl Stabil | Dev (FilterChips, gleiche Optik fuer App und SD). */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun ChannelChips(sel: String, onSel: (String) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(selected = sel == UpdateLogic.STABIL, onClick = { onSel(UpdateLogic.STABIL) }, label = { Text("Stabil") })
        FilterChip(selected = sel == UpdateLogic.DEV, onClick = { onSel(UpdateLogic.DEV) }, label = { Text("Dev") })
    }
}

private fun mb(b: Long) = String.format(Locale.GERMANY, "%.1f MB", b / 1048576.0)

@Composable
private fun FlashCard(fp: de.mib2mods.aafahrzeug.flash.FlashProgress) {
    if (!fp.running && !fp.done && fp.error == null) return
    val ctx = LocalContext.current
    val pr by animateFloatAsState(maxOf(0, fp.percent) / 100f, label = "fp")
    Card(shape = RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh), modifier = Modifier.animateContentSize()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(fp.title, style = MaterialTheme.typography.titleMedium)
                    Text(fp.phase + if (fp.running && fp.percent >= 0) " · ${fp.percent} %" else "", style = MaterialTheme.typography.bodyMedium,
                        color = if (fp.error != null) Warn else MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                }
                if (fp.running) TextButton(onClick = { FlashService.cancel(ctx) }) { Text("Abbrechen") }
                else TextButton(onClick = { FlashState.clear() }) { Text("OK") }
            }
            if (fp.running) {
                if (fp.percent >= 0) LinearProgressIndicator(progress = { pr }, modifier = Modifier.fillMaxWidth())
                else LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            Hint(fp.error ?: fp.detail, if (fp.error != null) Warn else MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ReleaseCard(r: Release, enabled: Boolean, button: String = "Aufs Radio", onFlash: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Card(onClick = { open = !open }, shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer), modifier = Modifier.animateContentSize()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(r.name, style = MaterialTheme.typography.titleSmall)
                    Text("${r.date} · ${mb(r.size)} · ${r.assetName}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                AssistChip(onClick = { open = !open }, label = { Text(if (r.isDev) "Dev" else "Stabil") })
            }
            if (open) Text(r.changelog.ifBlank { "(kein Changelog im Release)" }, style = MaterialTheme.typography.bodySmall)
            else if (r.changelog.isNotBlank()) Text("Tippen für den Changelog", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            Button(onClick = onFlash, enabled = enabled) {
                Icon(Icons.Rounded.CloudDownload, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(button)
            }
        }
    }
}
