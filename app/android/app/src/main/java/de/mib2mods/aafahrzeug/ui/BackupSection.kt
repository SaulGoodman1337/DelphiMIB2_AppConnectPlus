package de.mib2mods.aafahrzeug.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import de.mib2mods.aafahrzeug.BackupState
import de.mib2mods.aafahrzeug.flash.FlashService
import de.mib2mods.aafahrzeug.flash.FlashState
import de.mib2mods.aafahrzeug.tools.BackupTool
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Tools > "Radio-Backup (fs0)": Zeigt, ob auf der Karte ein geprüfter fs0-Dump liegt,
 * startet ihn auf dem Radio (backup.sh, nur lesend auf dem Radio) und holt die Dateien aufs
 * Handy (FlashService.backupDownload). Aktualisiert alle 5 s, solange ein Backup läuft.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BackupSection(online: Boolean) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val fp by FlashState.progress.collectAsState()
    var st by remember { mutableStateOf<BackupState?>(null) }
    var err by remember { mutableStateOf<String?>(null) }
    var msg by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var ask by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }

    fun refresh() {
        if (!online || loading) return
        loading = true
        scope.launch {
            val (s, e) = withContext(Dispatchers.IO) { BackupTool.stateOrNull(ctx) }
            st = s; err = e; loading = false
        }
    }
    fun req(what: String, text: String) {
        scope.launch {
            msg = try { withContext(Dispatchers.IO) { BackupTool.request(ctx, what) }; text } catch (e: Exception) { "Auftrag nicht übertragen: ${e.message}" }
            delay(6000); refresh()
        }
    }
    LaunchedEffect(online) { if (online) refresh() }
    LaunchedEffect(st?.running) {
        while (online && st?.running == true) { delay(5000); refresh() }
    }

    val busyDl = fp.running && fp.title == "fs0-Backup"
    val subtitle = when {
        !online -> "Radio nicht verbunden"
        st != null -> st!!.summary()
        err != null -> "kein Zustand vom Radio"
        else -> "wird gelesen …"
    }
    Section("Radio-Backup (fs0)", Icons.Rounded.Save, subtitle = subtitle, collapsible = true, startOpen = false) {
        MoreInfo("Sichert nur den Flash fs0 (QSPI-NOR, alle Partitionen) und /ffs als tar auf die SD-Karte nach backup/<datum>-fs0/. Auf dem Radio wird nur gelesen. Danach lassen sich die Dateien hier aufs Handy laden (Download/AppConnectPlus/<ordner>/), mit SHA-256-Prüfung gegen SHA256SUMS.txt des Dumps.")
        err?.let { Hint(it, Warn) }
        st?.let { s ->
            Text(s.summary(), style = MaterialTheme.typography.bodyMedium)
            if (s.status.isNotEmpty() && !s.running) Hint("Letzter Stand: ${s.status}")
            if (s.dump != null) for (f in s.files) Hint("· ${f.substringAfterLast('/')}  ${(s.sizes[f] ?: -1L).let { if (it >= 0) "%.1f MB".format(it / 1048576.0) else "?" }}")
        }
        if (loading || st?.running == true) LinearProgressIndicator(Modifier.fillMaxWidth())
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val s = st
            Button(enabled = online && s != null && !s.running, onClick = {
                if (s?.dump == null) req("start", "Backup angefordert. Das Radio startet es innerhalb von 5 s, Dauer ca. 1–2 min.")
                else ask = "Auf der Karte liegt schon ein geprüfter Dump (backup/${s.dump}). Trotzdem einen neuen anlegen?" to {
                    req("start neu", "Neuer Dump angefordert. Das Radio startet ihn innerhalb von 5 s.")
                }
            }) { Text(if (s?.dump == null) "Backup auf dem Radio starten" else "Neuen Dump anlegen") }
            FilledTonalButton(enabled = online && s?.dump != null && !s.running && !FlashState.busy, onClick = {
                ask = "Dump backup/${s!!.dump} (${s.files.size} Dateien, ${s.totalBytes() / 1048576} MiB) aufs Handy laden? Android Auto muss dabei über den Dongle laufen, das dauert je nach Tunnel einige Minuten." to {
                    FlashService.backupDownload(ctx)
                }
            }) { Text("Aufs Handy laden") }
            OutlinedButton(enabled = online && s?.dump != null && !s.running, onClick = { req("verify", "Prüfung angefordert: das Radio liest alle Teile von der Karte zurück.") }) { Text("Auf der Karte prüfen") }
            TextButton(enabled = online && !loading, onClick = { refresh() }) { Text("Aktualisieren") }
        }
        if (busyDl || (fp.title == "fs0-Backup" && (fp.done || fp.error != null))) {
            Text("${fp.phase}" + if (fp.running && fp.percent >= 0) " · ${fp.percent} %" else "", style = MaterialTheme.typography.bodyMedium)
            if (fp.running) {
                if (fp.percent >= 0) LinearProgressIndicator(progress = { fp.percent / 100f }, modifier = Modifier.fillMaxWidth())
                else LinearProgressIndicator(Modifier.fillMaxWidth())
                TextButton(onClick = { FlashService.cancel(ctx) }) { Text("Download abbrechen") }
            }
            Hint(fp.error ?: fp.detail, if (fp.error != null) Warn else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        msg?.let { Hint(it) }
    }

    ask?.let { (q, action) ->
        AlertDialog(
            onDismissRequest = { ask = null },
            title = { Text("Bitte bestätigen") },
            text = { Text(q) },
            confirmButton = { TextButton(onClick = { ask = null; action() }) { Text("Ja") } },
            dismissButton = { TextButton(onClick = { ask = null }) { Text("Abbrechen") } },
        )
    }
}
