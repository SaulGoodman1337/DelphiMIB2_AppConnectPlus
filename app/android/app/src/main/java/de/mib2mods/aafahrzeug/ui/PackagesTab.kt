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
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import de.mib2mods.aafahrzeug.update.Release
import de.mib2mods.aafahrzeug.update.Releases
import de.mib2mods.aafahrzeug.update.UpdateCheck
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
    var showTest by remember { mutableStateOf(Prefs.showTest) }
    var autoReboot by remember { mutableStateOf(Prefs.autoReboot) }
    var appProgress by remember { mutableStateOf(-1) }
    var autoApp by remember { mutableStateOf(Prefs.updateCheckApp) }
    var autoSd by remember { mutableStateOf(Prefs.updateCheckSd) }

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

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Column(Modifier.padding(start = 4.dp, top = 8.dp)) {
                Text("Pakete", style = MaterialTheme.typography.headlineMedium)
                Hint("SD-Pakete aus GitHub-Releases (${BuildConfig.RELEASE_REPO}) oder als ZIP vom Handy. Der Upload läuft im Hintergrund weiter, Fortschritt oben in der Benachrichtigung.")
            }
        }
        item { FlashCard(fp) }
        item {
            Section("Paket auf der Karte", Icons.Rounded.Info, subtitle = if (st.tunnel) st.card.ifEmpty { "verbunden" } else "Radio nicht verbunden") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = { radio("Status") { RadioTools.flashState(ctx) } }, enabled = st.tunnel && !fp.running) {
                        Icon(Icons.Rounded.Info, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Status")
                    }
                    FilledTonalButton(onClick = { radio("Bestätigen") { RadioTools.confirm(ctx); "Probelauf bestätigt: neue Version bleibt." } }, enabled = st.tunnel && !fp.running) {
                        Icon(Icons.Rounded.CheckCircle, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Bestätigen")
                    }
                    OutlinedButton(onClick = { confirm = "Beim nächsten Start auf die vorherige Version zurückfallen?" to { radio("Rückfall") { RadioTools.rollback(ctx); "Rückfall angefordert, wirkt beim nächsten Radiostart." } } },
                        enabled = st.tunnel && !fp.running) {
                        Icon(Icons.Rounded.History, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Rückfall")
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
                Text("Test", style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.width(6.dp))
                Switch(showTest, { showTest = it; Prefs.showTest = it })
                IconButton(onClick = { load() }) {
                    if (loading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Icon(Icons.Rounded.Refresh, "Neu laden")
                }
            }
        }
        error?.let { e -> item { Hint(e, Warn) } }
        val sd = releases.orEmpty().filter { it.isSd && (showTest || it.channel != "test") }
        if (releases != null && sd.isEmpty()) item { Hint("Noch keine SD-Pakete als Release veröffentlicht (Tag sd-…).") }
        items(sd, key = { it.tag }) { r ->
            ReleaseCard(r, enabled = !fp.running) { confirm = "„${r.name}“ (${mb(r.size)}) laden und aufs Radio übertragen?" to { UpdateCheck.markFlashed(r.tag); FlashService.fromRelease(ctx, r.downloadUrl, r.name) } }
        }
        item {
            OutlinedButton(onClick = { pick.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) }, enabled = !fp.running, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.FolderOpen, null); Spacer(Modifier.width(8.dp)); Text("ZIP vom Handy wählen")
            }
        }
        val app = releases.orEmpty().filter { it.isApp }.maxWithOrNull { a, b -> Releases.compare(a.version, b.version) }
        item {
            Section("App-Update", Icons.Rounded.SystemUpdate, subtitle = "Installiert: ${BuildConfig.VERSION_NAME}") {
                when {
                    app == null -> Hint("Kein App-Release gefunden (Tag app-v…).")
                    Releases.compare(app.version, BuildConfig.VERSION_NAME) <= 0 -> Hint("Aktuell (neueste Version ${app.version}).")
                    else -> {
                        Text("Version ${app.version} verfügbar (${app.date})", style = MaterialTheme.typography.bodyMedium)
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
                Hint("Übersprungene Versionen werden nicht mehr angeboten, neuere schon.")
            }
        }
    }

    confirm?.let { (q, action) ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Bitte bestätigen") },
            text = { Text(q + if (q.contains("übertragen")) "\n\nAndroid Auto muss über den Dongle laufen. Die Übertragung dauert je nach Größe einige Minuten, das AA-Bild kann dabei ruckeln. Aktiviert wird erst beim nächsten Radiostart, mit automatischem Rückfall." else "") },
            confirmButton = { TextButton(onClick = { confirm = null; action() }) { Text("Ja") } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Abbrechen") } },
        )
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
private fun ReleaseCard(r: Release, enabled: Boolean, onFlash: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Card(onClick = { open = !open }, shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer), modifier = Modifier.animateContentSize()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(r.name, style = MaterialTheme.typography.titleSmall)
                    Text("${r.date} · ${mb(r.size)} · ${r.assetName}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                AssistChip(onClick = { open = !open }, label = { Text(if (r.channel == "test") "Test" else "Stabil") })
            }
            if (open && r.body.isNotBlank()) Text(r.body.take(1500), style = MaterialTheme.typography.bodySmall)
            Button(onClick = onFlash, enabled = enabled) {
                Icon(Icons.Rounded.CloudDownload, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Aufs Radio")
            }
        }
    }
}
