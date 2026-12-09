package de.mib2mods.aafahrzeug.ui

import android.content.Intent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.ToggleOn
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.mib2mods.aafahrzeug.core.AppLog
import de.mib2mods.aafahrzeug.core.Prefs
import de.mib2mods.aafahrzeug.link.LinkManager
import de.mib2mods.aafahrzeug.link.RadioPaths
import de.mib2mods.aafahrzeug.obd.ObdCommand
import de.mib2mods.aafahrzeug.obd.ObdSource
import de.mib2mods.aafahrzeug.obd.Formula
import de.mib2mods.aafahrzeug.tools.CfgFile
import de.mib2mods.aafahrzeug.tools.RadioTools
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Hilfsobjekt: ein Radio-Vorgang mit Fortschritts- und Ergebnistext. */
private class RadioJob(val scope: CoroutineScope) {
    var busy by mutableStateOf(false)
    var msg by mutableStateOf<String?>(null)

    fun run(what: String, f: suspend () -> String?) {
        if (busy) return
        busy = true
        msg = "$what ..."
        scope.launch {
            msg = try { withContext(Dispatchers.IO) { f() } } catch (e: Exception) { "$what: ${e.message}" }
            busy = false
        }
    }
}

@Composable
fun ToolsTab() {
    val st by LinkManager.state.collectAsState()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Column(Modifier.padding(start = 4.dp, top = 8.dp)) {
                Text("Werkzeuge", style = MaterialTheme.typography.headlineMedium)
                Hint(if (st.tunnel) "Radio verbunden über Dongle ${st.dongle}." else "Radio-Funktionen gehen nur, solange Android Auto über den Dongle läuft.")
            }
        }
        item { GroupLabel("Radio", "Verbindung zum Radio, Einstellungen, Schalter und Logs auf der SD-Karte") }
        item { LinkSection() }
        item { CfgSection(st.tunnel) }
        item { SwitchSection(st.tunnel) }
        item { LogSection(st.tunnel) }
        item { BackupSection(st.tunnel) }
        item { DongleSection(st.aa) }
        item { NotifSection() }
        item { GroupLabel("Fahrzeug & Tempolimit", "OBD-Adapter und Tempolimitschild im Tacho") }
        item { ObdSection() }
        item { VzeSection() }
        item { VzeModulSection() }
        item { GroupLabel("App", "Aussehen und Fehlersuche") }
        item { UpdateSection() }
        item { LookSection() }
        item { AaFlagsSection() }
        item { DiagSection() }
    }
}

/** Manuelle Update-Prüfung (zusätzlich zur automatischen beim Start): zeigt das Ergebnis direkt an. */
@Composable
private fun UpdateSection() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(-1) }
    var msg by remember { mutableStateOf<String?>(null) }
    var found by remember { mutableStateOf<de.mib2mods.aafahrzeug.update.Release?>(null) }
    val cur = de.mib2mods.aafahrzeug.BuildConfig.VERSION_NAME
    Section("App-Update", Icons.Rounded.SystemUpdate, subtitle = "Installiert: $cur", collapsible = true, startOpen = false) {
        Button(enabled = !busy && progress < 0, onClick = {
            busy = true; found = null; msg = "Prüfe …"
            scope.launch {
                try {
                    val apps = withContext(Dispatchers.IO) { de.mib2mods.aafahrzeug.update.UpdateCheck.releases(true) }.filter { it.isApp }
                    val newest = apps.maxWithOrNull { a, b -> de.mib2mods.aafahrzeug.update.Releases.compare(a.version, b.version) }
                    if (newest == null) msg = "Kein App-Release gefunden (Tag app-v…)."
                    else if (de.mib2mods.aafahrzeug.update.Releases.compare(newest.version, cur) <= 0) msg = "Aktuell: $cur ist die neueste Version."
                    else { found = newest; msg = "Neu: ${newest.version} (${newest.date}), installiert ist $cur." }
                } catch (e: Exception) {
                    msg = "Prüfung fehlgeschlagen: ${e.message}"
                }
                busy = false
            }
        }) { Text("Auf Update prüfen") }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        msg?.let { Hint(it) }
        found?.let { r ->
            if (progress >= 0) LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth())
            FilledTonalButton(enabled = progress < 0, onClick = {
                progress = 0
                scope.launch {
                    try { withContext(Dispatchers.IO) { de.mib2mods.aafahrzeug.update.AppUpdater.install(ctx, r) { p -> progress = p } } }
                    catch (e: Exception) { msg = "App-Update: ${e.message}" }
                    progress = -1
                }
            }) { Text("Jetzt aktualisieren") }
        }
        Hint("Die automatische Prüfung beim App-Start (und die für das SD-Image) schaltest du im Reiter Pakete ein oder aus.")
    }
}

/** Überschrift einer Gruppe von Bereichen im Werkzeuge-Tab. */
@Composable
private fun GroupLabel(title: String, sub: String) {
    Column(Modifier.padding(start = 4.dp, top = 10.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun CfgSection(online: Boolean) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val job = remember { RadioJob(scope) }
    var path by remember { mutableStateOf(RadioPaths.configs.first()) }
    var cfg by remember { mutableStateOf<CfgFile?>(null) }
    val changes = remember { mutableStateMapOf<String, String>() }
    var raw by remember { mutableStateOf(false) }
    var rawText by remember { mutableStateOf("") }
    Section("Einstellungen", Icons.Rounded.Tune, subtitle = "cfg-Dateien auf der Karte (${if (RadioPaths.layoutV2) "mods/config" else "altes Layout"})", collapsible = true, startOpen = false) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (p in RadioPaths.configs) FilterChip(selected = p == path, onClick = { path = p; cfg = null; changes.clear() }, label = { Text(p.substringAfterLast('/')) })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = {
                job.run("Laden") {
                    val t = RadioTools.readText(ctx, path)
                    cfg = CfgFile(t); rawText = t; changes.clear()
                    "${cfg!!.entries.size} Werte geladen"
                }
            }, enabled = online && !job.busy) { Text("Laden") }
            Button(onClick = {
                val c = cfg ?: return@Button
                val text = if (raw) rawText else c.with(changes)
                job.run("Speichern") {
                    RadioTools.writeCfg(ctx, path, text)
                    cfg = CfgFile(text); rawText = text; changes.clear()
                    "Gespeichert ($path, alte Fassung als .bak). Wirkt je nach Datei sofort, nach 10 s oder beim nächsten Radiostart."
                }
            }, enabled = online && !job.busy && cfg != null && (raw || changes.isNotEmpty())) { Text("Speichern") }
            Spacer(Modifier.weight(1f))
            Text("Text", style = MaterialTheme.typography.labelMedium, modifier = Modifier.align(Alignment.CenterVertically))
            Switch(raw, { raw = it; if (it) cfg?.let { c -> rawText = c.with(changes) } })
        }
        if (job.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        job.msg?.let { Hint(it) }
        val c = cfg
        if (c != null && raw) {
            OutlinedTextField(rawText, { rawText = it }, Modifier.fillMaxWidth().heightIn(min = 200.dp),
                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
        } else if (c != null) {
            for (e in c.entries) CfgRow(e, changes[e.key] ?: e.value) { changes[e.key] = it }
        }
    }
}

@Composable
private fun CfgRow(e: CfgFile.Entry, value: String, onChange: (String) -> Unit) {
    var help by remember { mutableStateOf(false) }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(e.key, style = MaterialTheme.typography.titleSmall)
                if (e.help.isNotEmpty()) Text(if (help) e.help else e.help.lineSequence().first(), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = if (help) 40 else 1,
                    modifier = Modifier.padding(end = 8.dp).let { m -> m })
            }
            if (e.bool) Switch(value == "1", { onChange(if (it) "1" else "0") })
            else OutlinedTextField(value, onChange, singleLine = true, modifier = Modifier.width(140.dp), textStyle = MaterialTheme.typography.bodyMedium)
        }
        if (e.help.contains('\n')) TextButton(onClick = { help = !help }) { Text(if (help) "weniger" else "Erklärung", fontSize = 12.sp) }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SwitchSection(online: Boolean) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val job = remember { RadioJob(scope) }
    val list = remember { mutableStateListOf<String>() }
    var add by remember { mutableStateOf("") }
    Section("Schalter", Icons.Rounded.ToggleOn, subtitle = "Leere Dateien in ${RadioPaths.switchDir}, wirken beim nächsten Radiostart", collapsible = true, startOpen = false) {
        FilledTonalButton(onClick = { job.run("Lesen") { val l = RadioTools.switches(ctx); list.clear(); list.addAll(l); "${l.size} Schalter gesetzt" } }, enabled = online && !job.busy) { Text("Lesen") }
        if (job.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        job.msg?.let { Hint(it) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (n in list) FilterChip(selected = true, onClick = {
                job.run("Aus") { RadioTools.setSwitch(ctx, n, false); list.remove(n); "$n aus" }
            }, label = { Text(n) }, trailingIcon = { Icon(Icons.Rounded.Delete, "aus", Modifier.size(16.dp)) })
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(add, { add = it.uppercase() }, Modifier.weight(1f), label = { Text("Schalter setzen, z. B. DIAG") }, singleLine = true)
            IconButton(onClick = { val n = add.trim(); job.run("An") { RadioTools.setSwitch(ctx, n, true); if (n !in list) list.add(n); add = ""; "$n an" } }, enabled = online && add.isNotBlank()) {
                Icon(Icons.Rounded.Add, "setzen")
            }
        }
    }
}

@Composable
private fun LogSection(online: Boolean) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val job = remember { RadioJob(scope) }
    var cores by remember { mutableStateOf(false) }
    Section("Logs", Icons.Rounded.Description, subtitle = "mods/log vom Radio + Handy-Logs als ZIP", collapsible = true, startOpen = false) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(cores, { cores = it }); Text("Core-Dumps mitnehmen (groß)", style = MaterialTheme.typography.bodyMedium)
        }
        Button(onClick = {
            job.run("Export") {
                val (uri, text) = RadioTools.exportLogs(ctx, cores, radio = online) { p -> job.msg = p }
                if (uri != null) withContext(Dispatchers.Main) {
                    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("application/zip").putExtra(Intent.EXTRA_STREAM, uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Logs teilen").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
                text
            }
        }, enabled = !job.busy) { Icon(Icons.Rounded.Share, null); Spacer(Modifier.width(8.dp)); Text(if (online) "Exportieren und teilen" else "Nur Handy-Logs exportieren (Radio nicht verbunden)") }
        if (job.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        job.msg?.let { Hint(it) }
    }
}

@Composable
private fun ObdSection() {
    val status by ObdSource.status.collectAsState()
    var on by remember { mutableStateOf(Prefs.obdOn) }
    var dev by remember { mutableStateOf(Prefs.obdDevice) }
    var menu by remember { mutableStateOf(false) }
    var cmds by remember { mutableStateOf(ObdSource.commands) }
    var edit by remember { mutableStateOf<Pair<Int, ObdCommand>?>(null) }
    val bonded = remember(menu) { ObdSource.bonded() }
    Section("OBD-Adapter (OBDLink MX+)", Icons.Rounded.Bluetooth, subtitle = status, collapsible = true, startOpen = false) {
        Hint("Zweite Datenquelle direkt am Handy, unabhängig vom Radio: ISO 15765-4 CAN 11 Bit 500 kbit/s (ATSP6), nur Lesedienste. Läuft nur, solange Dashboard oder Startseite sichtbar sind.")
        BluetoothPermissionGate()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("OBD an", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Switch(on, { on = it; Prefs.obdOn = it; ObdSource.evaluate() })
        }
        Box {
            OutlinedButton(onClick = { menu = true }) { Text(bonded.firstOrNull { it.second == dev }?.first ?: if (dev.isEmpty()) "Adapter wählen (gekoppelt)" else dev) }
            DropdownMenu(menu, { menu = false }) {
                if (bonded.isEmpty()) DropdownMenuItem(text = { Text("Keine gekoppelten Geräte (Bluetooth-Berechtigung?)") }, onClick = { menu = false })
                for ((n, a) in bonded) DropdownMenuItem(text = { Text("$n  $a") }, onClick = { dev = a; Prefs.obdDevice = a; menu = false; ObdSource.evaluate() })
            }
        }
        Text("Befehle", style = MaterialTheme.typography.titleSmall)
        for ((i, c) in cmds.withIndex()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("${c.label} (${c.unit})", style = MaterialTheme.typography.bodyMedium)
                    Text("${c.header.ifEmpty { "7DF" }} ${c.request} → ${c.formula} · alle ${c.everyMs} ms", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, fontFamily = FontFamily.Monospace)
                }
                IconButton(onClick = { edit = i to c }) { Icon(Icons.Rounded.Tune, "Bearbeiten") }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { edit = -1 to ObdCommand("eigen${cmds.size + 1}", "Eigener Wert", "7E0", "22F40C", "u16(A,B)", "", 0.0, 100.0) }) {
                Icon(Icons.Rounded.Add, null); Spacer(Modifier.width(6.dp)); Text("Eigener Befehl")
            }
            TextButton(onClick = { ObdSource.save(ObdCommand.DEFAULTS); cmds = ObdSource.commands }) { Text("Standard") }
        }
    }
    edit?.let { (idx, c) ->
        ObdEditDialog(c, onDismiss = { edit = null }, onDelete = if (idx >= 0) ({
            ObdSource.save(cmds.toMutableList().also { it.removeAt(idx) }); cmds = ObdSource.commands; edit = null
        }) else null) { n ->
            ObdSource.save(cmds.toMutableList().also { if (idx >= 0) it[idx] = n else it.add(n) }); cmds = ObdSource.commands; edit = null
        }
    }
}

@Composable
private fun ObdEditDialog(c: ObdCommand, onDismiss: () -> Unit, onDelete: (() -> Unit)?, onSave: (ObdCommand) -> Unit) {
    var label by remember { mutableStateOf(c.label) }
    var key by remember { mutableStateOf(c.key) }
    var header by remember { mutableStateOf(c.header) }
    var req by remember { mutableStateOf(c.request) }
    var formula by remember { mutableStateOf(c.formula) }
    var unit by remember { mutableStateOf(c.unit) }
    var min by remember { mutableStateOf(c.min.toString()) }
    var max by remember { mutableStateOf(c.max.toString()) }
    var every by remember { mutableStateOf(c.everyMs.toString()) }
    val err = Formula.check(formula)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("OBD-Befehl") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.heightIn(max = 480.dp).let { it }) {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    item { OutlinedTextField(label, { label = it }, label = { Text("Name") }, singleLine = true) }
                    item { OutlinedTextField(key, { key = it }, label = { Text("Schlüssel (obd.<schlüssel>)") }, singleLine = true) }
                    item { OutlinedTextField(header, { header = it.uppercase() }, label = { Text("CAN-ID der Anfrage (leer = 7DF)") }, singleLine = true) }
                    item { OutlinedTextField(req, { req = it.uppercase() }, label = { Text("Anfrage hex, z. B. 010C, 22F40C, ATRV") }, singleLine = true) }
                    item {
                        OutlinedTextField(formula, { formula = it }, label = { Text("Formel, z. B. u16(A,B)/4") }, singleLine = true, isError = err != null,
                            supportingText = { Text(err ?: "A..Z = Datenbytes, V = Zahl aus Textantwort") })
                    }
                    item { OutlinedTextField(unit, { unit = it }, label = { Text("Einheit") }, singleLine = true) }
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(min, { min = it }, Modifier.weight(1f), label = { Text("Min") }, singleLine = true)
                            OutlinedTextField(max, { max = it }, Modifier.weight(1f), label = { Text("Max") }, singleLine = true)
                        }
                    }
                    item { OutlinedTextField(every, { every = it }, label = { Text("Abstand ms") }, singleLine = true) }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val line = listOf(key, label, header, req, formula, unit, min.replace(',', '.'), max.replace(',', '.'), every).joinToString("|")
                ObdCommand.parse(line)?.let(onSave)
            }, enabled = err == null && req.isNotBlank() && key.isNotBlank()) { Text("Speichern") }
        },
        dismissButton = {
            Row {
                if (onDelete != null) TextButton(onClick = onDelete) { Text("Löschen", color = Warn) }
                TextButton(onClick = onDismiss) { Text("Abbrechen") }
            }
        },
    )
}

@Composable
private fun LinkSection() {
    val st by LinkManager.state.collectAsState()
    var manual by remember { mutableStateOf(Prefs.dongle) }
    var force by remember { mutableStateOf(LinkManager.force) }
    var direct by remember { mutableStateOf(Prefs.wlanDirect) }
    Section("Verbindung", Icons.Rounded.Link, subtitle = if (st.tunnel) st.way else st.status, collapsible = true, startOpen = false) {
        KeyValue("Android Auto", if (st.aa) "verbunden" else "getrennt")
        KeyValue("Weg zum Radio", if (st.tunnel) st.way else "-")
        KeyValue("WLAN direkt", st.direct.ifEmpty { "-" })
        val dl = de.mib2mods.aafahrzeug.link.DongleLink.get(androidx.compose.ui.platform.LocalContext.current)
        KeyValue("Radio-Suche", dl.finderStatus() + (if (dl.finderInfo.isNotEmpty()) "; " + dl.finderInfo else ""))
        KeyValue("WLAN automatisch", de.mib2mods.aafahrzeug.link.WlanAuto.status)
        KeyValue("Dongle", st.dongle)
        KeyValue("Hook", st.hook.ifEmpty { "-" })
        KeyValue("Radio", st.radio.ifEmpty { "-" })
        KeyValue("Karte", st.card.ifEmpty { "-" })
        Hint("Der Dongle wird automatisch gesucht (Gateway, DHCP-Server, .1 im WLAN). Eine feste Adresse nur eintragen, wenn die Suche scheitert.")
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(manual, { manual = it }, Modifier.weight(1f), label = { Text("Feste Dongle-Adresse (leer = automatisch)") }, singleLine = true)
            TextButton(onClick = { Prefs.dongle = manual; LinkManager.refresh() }) { Text("OK") }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Auch ohne erkannte AA-Verbindung versuchen", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Switch(force, { force = it; LinkManager.force = it })
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("WLAN direkt zum Radio (Handy-Hotspot oder Dongle-WLAN, ohne MITM; sonst Tunnel)", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Switch(direct, { direct = it; Prefs.wlanDirect = it; LinkManager.retryDirect() })
        }
        var auto by remember { mutableStateOf(Prefs.wlanAuto) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("WLAN automatisch aushandeln (App-Hotspot, Zugangsdaten über den Tunnel ans Radio)", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Switch(auto, { auto = it; Prefs.wlanAuto = it; LinkManager.retryDirect() })
        }
        Hint("Ab 1.0.42: Bei AA-Verbindung startet die App einen eigenen Hotspot (zufälliger Name und Passwort) und schickt die Zugangsdaten einmal über den Tunnel (MITM-Hook oder plain_link). Das Radio verbindet sich damit (Karte: Schalter WLAN_AUTO, Log mods/log/wlanap.log), danach läuft alles über WLAN direkt.")
        Hint("Die App findet das Radio ohne Tunnel: Beacon des Radios (UDP 7314), zuletzt bekannte Adresse, sonst Suche nach Port 7315 im Hotspot-Netz (höchstens 1× pro Minute). Mit MITM kommt zusätzlich die Adresse aus wlan.txt über den Tunnel. Karte: Schalter WLAN_DIREKT (aaappd 3). Fällt das WLAN aus, nimmt die App den Tunnel, falls vorhanden, und versucht es alle 5 s erneut.")
        Hint("Radio-WLAN kann nur 2,4 GHz. Empfohlen: Radio mit dem Handy-Hotspot verbinden (fester Name/Passwort, „Kompatibilität erweitern“ an, automatisches Abschalten aus). Apps dürfen den Hotspot nicht selbst einschalten, der Knopf öffnet die Einstellung.")
        val ctx = androidx.compose.ui.platform.LocalContext.current
        OutlinedButton(onClick = { openHotspotSettings(ctx) }) { Text("Hotspot-Einstellungen öffnen") }
        FilledTonalButton(onClick = { LinkManager.refresh() }) { Text("Jetzt prüfen") }
        var tok by remember { mutableStateOf(Prefs.githubToken) }
        Hint("GitHub-Token nur nötig, wenn das Release-Repo privat ist (Fine-grained Token, nur Lesen: Contents).")
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(tok, { tok = it }, Modifier.weight(1f), label = { Text("GitHub-Token (optional)") }, singleLine = true,
                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
            TextButton(onClick = { Prefs.githubToken = tok }) { Text("OK") }
        }
    }
}

@Composable
private fun LookSection() {
    var dyn by remember { mutableStateOf(Prefs.sp.getBoolean("dynamic_color", false)) }
    Section("Darstellung", Icons.Rounded.Palette, collapsible = true, startOpen = false) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Systemfarben (Material You) statt Cyan/Violett, ab nächstem Öffnen", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Switch(dyn, { dyn = it; Prefs.sp.edit().putBoolean("dynamic_color", it).apply() })
        }
    }
}

@Composable
private fun DiagSection() {
    val lines by AppLog.flow.collectAsState()
    Section("Diagnose", Icons.Rounded.BugReport, subtitle = "App-Protokoll (geht beim Log-Export mit)", collapsible = true, startOpen = false) {
        Text(lines.takeLast(80).joinToString("\n").ifEmpty { "leer" }, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 11.sp))
    }
}


/** Hotspot-Seite der Einstellungen (nicht oeffentlich, darum mit Rueckfaellen). */
fun openHotspotSettings(c: android.content.Context) {
    val tries = listOf(
        Intent().setClassName("com.android.settings", "com.android.settings.TetherSettings"),
        Intent("android.settings.TETHER_SETTINGS"),
        Intent(android.provider.Settings.ACTION_WIRELESS_SETTINGS),
    )
    for (i in tries) {
        try {
            c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return
        } catch (_: Exception) {
        }
    }
}
