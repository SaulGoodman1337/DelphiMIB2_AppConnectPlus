package de.mib2mods.aafahrzeug.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Traffic
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import de.mib2mods.aafahrzeug.core.AppLog
import de.mib2mods.aafahrzeug.core.Prefs
import de.mib2mods.aafahrzeug.vze.BapSign
import de.mib2mods.aafahrzeug.vze.GatewayRouting
import de.mib2mods.aafahrzeug.vze.VzeMx

/**
 * Zeigt, solange die Bluetooth-Berechtigung (BLUETOOTH_CONNECT, ab Android 12)
 * fehlt, einen Knopf zum Erteilen; danach verschwindet er. Ohne diese
 * Berechtigung findet die App keinen gekoppelten MX+ ("permission fehlt").
 * Gibt true zurück, wenn die Berechtigung vorliegt.
 */
@Composable
fun BluetoothPermissionGate(): Boolean {
    val ctx = LocalContext.current
    fun granted() = Build.VERSION.SDK_INT < 31 ||
        ctx.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
    var ok by remember { mutableStateOf(granted()) }
    var asked by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        ok = granted(); asked = true
    }
    if (ok) return true
    Hint("Bluetooth-Berechtigung fehlt – ohne sie findet die App den gekoppelten MX+ nicht.", color = Warn)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { launcher.launch(Manifest.permission.BLUETOOTH_CONNECT) }) { Text("Bluetooth erlauben") }
        if (asked) OutlinedButton(onClick = {
            ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }) { Text("App-Einstellungen") }
    }
    return false
}

/**
 * Werkzeuge > "VZE über MX+": Gateway-Routing (Backup/Einrichten/Zurück) und
 * Testschild senden. Alles nur nach "Scharf schalten" und mit Bestätigung.
 */
@Composable
@Composable
fun VzeSection() {
    val status by VzeMx.status.collectAsState()
    val busy by VzeMx.busy.collectAsState()
    val lines by AppLog.flow.collectAsState()
    var armed by remember { mutableStateOf(Prefs.vzeArmed) }
    var rules by remember { mutableStateOf(Prefs.vzeRules.ifBlank { GatewayRouting.DEFAULT_RULES }) }
    // alte Vorbelegung bis 1.0.14 (kein gültiges BAP) automatisch ersetzen
    var tpl by remember { mutableStateOf(Prefs.vzeTemplate.takeUnless { it.isBlank() || it.contains("7F 0F 01") || !it.contains("GETALL") } ?: BapSign.DEFAULT_TEMPLATE) }
    var speed by remember { mutableStateOf(Prefs.vzeSpeed.toString()) }
    var iv by remember { mutableStateOf(Prefs.vzeIntervalMs.toString()) }
    var confirm by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    var signing by remember { mutableStateOf(VzeMx.signing) }
    var camera by remember { mutableStateOf(VzeMx.cameraRunning) }

    val rulesErr = try { GatewayRouting.parseRules(rules); null } catch (e: Exception) { e.message }
    val tplErr = BapSign.check(tpl)
    val spd = speed.toIntOrNull()?.takeIf { it in 5..250 }

    var hk by remember { mutableStateOf(Prefs.hereKey) }
    var auto by remember { mutableStateOf(Prefs.vzeAuto) }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
    Section("Tempolimit-Schild automatisch", Icons.Rounded.Traffic, subtitle = if (auto) "an – ${de.mib2mods.aafahrzeug.LimitService.describe()}" else "aus", collapsible = true, startOpen = false) {
        Hint("Startet von selbst, sobald sich das Handy per Bluetooth mit dem Auto verbindet oder Android Auto startet: verbindet den MX+ im Hintergrund, spielt die Kamera und zeigt das Tempolimit (HERE, sonst OpenStreetMap, per GPS) als Schild. Einstellungen dazu: „Tempolimit-Quellen“ und „Kartencache“. Bei Zündung aus wartet es und endet nach 10 min ohne MX+.")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Scharf schalten (Gateway/Schild senden erlauben)", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Switch(armed, { armed = it; Prefs.vzeArmed = it })
        }
        val actx = androidx.compose.ui.platform.LocalContext.current
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Switch(auto, {
                auto = it; Prefs.vzeAuto = it
                if (it) de.mib2mods.aafahrzeug.vze.VzeAutoService.start(actx, "eingeschaltet")
                else de.mib2mods.aafahrzeug.vze.VzeAutoService.stop(actx, "ausgeschaltet")
            }, enabled = armed)
            Text(if (auto) "VZE automatisch an" else "VZE automatisch aus")
        }
        var carGate by remember { mutableStateOf(Prefs.vzeCarGate) }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Switch(carGate, { carGate = it; Prefs.vzeCarGate = it })
            Text("Nur bei wachem Auto (Radio per Bluetooth oder Android Auto)", style = MaterialTheme.typography.bodySmall)
        }
        Hint("Spart Akku: Ohne wachem Auto (Zündung/Zubehör aus) startet die App den MX+-Dienst nicht, sucht den MX+ nicht und hält kein GPS an. Beim Öffnen der App oder Umlegen des Schalters im Wohnzimmer passiert dann nichts; 2 min nach dem Aussteigen endet der Dienst von selbst. Aus = wie bisher.")
        val pm = actx.getSystemService(android.os.PowerManager::class.java)
        val battOk = pm?.isIgnoringBatteryOptimizations(actx.packageName) == true
        val bgLoc = android.os.Build.VERSION.SDK_INT < 29 || actx.checkSelfPermission(android.Manifest.permission.ACCESS_BACKGROUND_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                @android.annotation.SuppressLint("BatteryLife")
                val i = android.content.Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, android.net.Uri.parse("package:" + actx.packageName))
                try { actx.startActivity(i) } catch (_: Exception) { }
            }, enabled = !battOk) { Text(if (battOk) "Akku: frei ✓" else "Akku-Optimierung aus") }
            OutlinedButton(onClick = {
                val i = android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:" + actx.packageName))
                try { actx.startActivity(i) } catch (_: Exception) { }
            }, enabled = !bgLoc) { Text(if (bgLoc) "Standort immer ✓" else "Standort: immer erlauben") }
        }
        Hint("Einmalig nötig: Akku-Optimierung aus (sonst verbietet Android den Start im Hintergrund) und Standort \"Immer erlauben\" (Berechtigungen > Standort). Aktuell: Limit ${de.mib2mods.aafahrzeug.LimitService.describe()}")
    }
    Section("Tempolimit-Quellen (HERE / OSM)", Icons.Rounded.Traffic, subtitle = if (hk.isBlank()) "nur OpenStreetMap" else "HERE + OSM-Rückfall", collapsible = true, startOpen = false) {
        var hereTick by remember { mutableStateOf(0) }
        androidx.compose.runtime.LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(2000); hereTick++ } }
        OutlinedTextField(hk, { hk = it.trim(); Prefs.hereKey = it; de.mib2mods.aafahrzeug.HereGate.reset() }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("HERE-API-Schlüssel (optional, bessere Tempolimits)") },
            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
        Hint(if (hk.isBlank()) "Ohne Schlüssel: Tempolimit nur aus OpenStreetMap. Schlüssel kostenlos auf platform.here.com (REST, API-Key). Bleibt nur auf diesem Handy."
             else remember(hereTick) { "HERE ist Hauptquelle (Einzelabfragen, Ergebnisse 30 Tage im Handy gespeichert), OpenStreetMap Rückfall. Status: ${de.mib2mods.aafahrzeug.HereLimit.status} ${de.mib2mods.aafahrzeug.HereLimit.tileStatus}" })
        if (hk.isNotBlank()) {
            val tctx = LocalContext.current
            OutlinedButton(onClick = { de.mib2mods.aafahrzeug.HereLimit.selfTest(tctx); hereTick++ }) { Text("HERE testen (ohne Fahrt)") }
        }
        if (hk.isNotBlank()) {
            // Monatsgrenze: Verbrauch aus dem HERE-Konto (Usage API, OAuth-Zugang aus credentials.properties)
            var kid by remember { mutableStateOf(Prefs.hereKeyId) }
            var ksec by remember { mutableStateOf(Prefs.hereKeySecret) }
            var org by remember { mutableStateOf(Prefs.hereOrg) }
            var lim by remember { mutableStateOf(Prefs.hereLimit.toString()) }
            OutlinedTextField(kid, { kid = it.trim(); Prefs.hereKeyId = it }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("HERE Access Key ID (here.access.key.id)") })
            OutlinedTextField(ksec, { ksec = it.trim(); Prefs.hereKeySecret = it }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("HERE Access Key Secret (here.access.key.secret)") },
                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(org, { org = it.trim(); Prefs.hereOrg = it }, Modifier.width(170.dp), singleLine = true,
                    label = { Text("Org-ID (org…)") })
                OutlinedTextField(lim, { lim = it.filter(Char::isDigit).take(6); it.toIntOrNull()?.let { v -> Prefs.hereLimit = v; de.mib2mods.aafahrzeug.HereUsage.apply() } },
                    Modifier.width(140.dp), singleLine = true, label = { Text("Grenze/Monat") })
            }
            OutlinedButton(onClick = { de.mib2mods.aafahrzeug.HereUsage.maybeRefresh(java.util.concurrent.Executors.newSingleThreadExecutor(), true) }) { Text("Verbrauch abrufen") }
            var uTick by remember { mutableStateOf(0) }
            androidx.compose.runtime.LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(3000); uTick++ } }
            Hint(remember(uTick) { de.mib2mods.aafahrzeug.HereUsage.describe() } +
                ". Gratis sind 30 000 Transaktionen/Monat. Ab der Grenze nutzt die App bis Monatsende nur OSM. Die Werte kommen aus deinem HERE-Konto (alle 30 min, HERE aktualisiert stündlich).")
        }
        if (hk.isNotBlank()) CellSizeSetting()
    }
    Section("Kartencache", Icons.Rounded.Traffic, subtitle = "OSM-Kacheln + HERE-Ergebnisse", collapsible = true, startOpen = false) {
        // Kartencache: Stand, Ablauf (30 Tage), Umgebung vorladen im WLAN
        val cctx = LocalContext.current
        var cacheTick by remember { mutableStateOf(0) }
        androidx.compose.runtime.LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(2000); cacheTick++ } }
        val cacheInfo = remember(cacheTick) { de.mib2mods.aafahrzeug.CachePreload.summary(cctx) }
        val preloading = remember(cacheTick) { de.mib2mods.aafahrzeug.CachePreload.running() }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                if (preloading) de.mib2mods.aafahrzeug.CachePreload.stop()
                else de.mib2mods.aafahrzeug.CachePreload.start(cctx, true)
                cacheTick++
            }) { Text(if (preloading) "Vorladen stoppen" else "OSM-Umgebung vorladen (${de.mib2mods.aafahrzeug.CachePreload.RADIUS_KM} km, WLAN)") }
        }
        Hint("Kartencache: $cacheInfo. Kacheln gelten 30 Tage, danach werden sie beim Vorbeifahren automatisch neu geladen (bis dahin bleibt die alte nutzbar). Fehlende Kacheln lädt die App selbst: aktuelle Position, Nachbarn bis 800 m und 0,6/1,5/3 km voraus (ab 80 km/h auch 5 km)." +
            de.mib2mods.aafahrzeug.CachePreload.status.let { if (it.isEmpty()) "" else " Vorladen: $it" })
        // Cache-Dauer und Cache leeren
        val dayOpts = listOf(7, 30, 90, 180, 0)
        fun dayTxt(d: Int) = if (d == 0) "unbegrenzt" else "$d Tage"
        var osmDays by remember { mutableStateOf(Prefs.osmCacheDays) }
        var hereDays by remember { mutableStateOf(Prefs.hereCacheDays) }
        Text("OSM-Kacheln speichern: ${dayTxt(osmDays)}", style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (d in dayOpts) TextButton(onClick = { osmDays = d; Prefs.osmCacheDays = d; de.mib2mods.aafahrzeug.CachePreload.applySettings() }) {
                Text(if (d == 0) "∞" else "$d", fontWeight = if (d == osmDays) androidx.compose.ui.text.font.FontWeight.Bold else androidx.compose.ui.text.font.FontWeight.Normal)
            }
        }
        if (hk.isNotBlank()) {
            Text("HERE-Ergebnisse speichern: ${dayTxt(hereDays)}", style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (d in dayOpts) TextButton(onClick = { hereDays = d; Prefs.hereCacheDays = d; de.mib2mods.aafahrzeug.CachePreload.applySettings() }) {
                    Text(if (d == 0) "∞" else "$d", fontWeight = if (d == hereDays) androidx.compose.ui.text.font.FontWeight.Bold else androidx.compose.ui.text.font.FontWeight.Normal)
                }
            }
        }
        var confirmClear by remember { mutableStateOf(false) }
        val clrCtx = LocalContext.current
        OutlinedButton(onClick = { confirmClear = true }) { Text("Cache leeren") }
        if (confirmClear) AlertDialog(onDismissRequest = { confirmClear = false },
            title = { Text("Cache leeren?") },
            text = { Text("Löscht alle gespeicherten OSM-Kacheln und HERE-Ergebnisse auf diesem Handy. Danach wird beim Fahren neu geladen (HERE kostet dann wieder Abfragen).") },
            confirmButton = { TextButton(onClick = { de.mib2mods.aafahrzeug.CachePreload.clearAll(clrCtx); confirmClear = false }) { Text("Leeren") } },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Abbrechen") } })
        Hint("Abgelaufene OSM-Kacheln bleiben nutzbar und werden beim Vorbeifahren erneuert. Abgelaufene HERE-Ergebnisse werden neu abgefragt. Unbegrenzt spart am meisten, bekommt aber geänderte Tempolimits erst nach \"Cache leeren\" mit.")
    }
    Section("VZE Experten (MX+, Gateway, Testschild)", Icons.Rounded.Traffic, subtitle = status, collapsible = true, startOpen = false) {
        val btOk = BluetoothPermissionGate()
        Hint("Schickt das Tempolimit als VZE-Schild an den Tacho: Gateway-Routing (Diagnose-CAN → Kombi-Bus) einrichten und BAP-Frames über den MX+ senden. Nutzt den OBD-Adapter aus dem Bereich darüber; OBD-Pollen pausiert dabei.")
        Hint("Schreibt ins Gateway! Vorher „Backup lesen“. Rückweg: „Routing zurücknehmen“ + Zündung aus/an.", color = Warn)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Scharf schalten", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Switch(armed, { armed = it; Prefs.vzeArmed = it })
        }
        var autoChk by remember { mutableStateOf(Prefs.vzeAutoCheck) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Prüfbyte bei Fehler automatisch suchen", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Switch(autoChk, { autoChk = it; Prefs.vzeAutoCheck = it })
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())

        Text("1. Gateway-Routing", style = MaterialTheme.typography.titleSmall)
        OutlinedTextField(rules, { rules = it; Prefs.vzeRules = it }, Modifier.fillMaxWidth(), label = { Text("Regeln: slot quelle ziel rx tx") },
            isError = rulesErr != null, supportingText = { Text(rulesErr ?: "Busse: diag airbag kombi info eps ext") },
            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = { VzeMx.backup() }, enabled = armed && btOk && !busy) { Text("Backup lesen") }
            Button(onClick = {
                val r = GatewayRouting.parseRules(rules)
                confirm = "${r.size} Regel(n) ins Gateway schreiben?\n" + r.joinToString("\n") {
                    "Regel ${it.slot}: ${GatewayRouting.BUS_NAME[it.src]} %08X → ${GatewayRouting.BUS_NAME[it.dst]} %08X".format(it.rx, it.tx)
                } to { VzeMx.setupRouting(r) }
            }, enabled = armed && btOk && !busy && rulesErr == null) { Text("Einrichten") }
        }
        OutlinedButton(onClick = {
            val slots = GatewayRouting.parseRules(rules).map { it.slot }
            confirm = "Regeln ${slots.joinToString()} abschalten (enable=0)?" to { VzeMx.clearRouting(slots) }
        }, enabled = armed && btOk && !busy && rulesErr == null) { Text("Routing zurücknehmen") }

        Text("2. Kombi mithören", style = MaterialTheme.typography.titleSmall)
        Hint("Liest 0x17332100–0x1733210F (Regel 1, Kombi → MX+). Nach der VCDS-Codierung: Zündung aus/an, dann sofort mithören. Sendet nichts.")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = { VzeMx.listenKombi(15) }, enabled = armed && btOk && !busy) { Text("15 s mithören") }
            FilledTonalButton(onClick = { VzeMx.listenKombi(60) }, enabled = armed && btOk && !busy) { Text("60 s") }
            OutlinedButton(onClick = { VzeMx.disconnect() }, enabled = !busy) { Text("MX+ trennen") }
        }
        Hint("Kamera spielen: antwortet auf die Anfragen des Kombis (BAP_Config-Kandidaten, FunctionList, Heartbeat) und protokolliert, welche Antwort er annimmt.")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { VzeMx.toggleCamera(tpl, spd ?: 50); camera = !camera },
                enabled = armed && btOk && tplErr == null && (camera || !busy)) { Text(if (camera) "Kamera stoppen" else "Kamera dauerhaft") }
            FilledTonalButton(onClick = { VzeMx.respondAsCamera(240, tpl, spd ?: 50) }, enabled = armed && btOk && !busy && !camera && tplErr == null) { Text("Test 4 min (50/60)") }
        }
        Hint("Kamera dauerhaft: zeigt das Tempo aus dem Feld unten als Schild, bis Stopp; verbindet nach Bluetooth-Abriss selbst neu. Tempo ändern = stoppen, Tempo eintragen, neu starten.")

        Text("3. Testschild", style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(speed, { speed = it.filter(Char::isDigit).take(3); it.toIntOrNull()?.let { v -> Prefs.vzeSpeed = v } },
                Modifier.width(110.dp), label = { Text("km/h") }, singleLine = true, isError = spd == null)
            OutlinedTextField(iv, { iv = it.filter(Char::isDigit).take(5); it.toIntOrNull()?.let { v -> Prefs.vzeIntervalMs = v.coerceIn(50, 10000) } },
                Modifier.width(120.dp), label = { Text("alle ms") }, singleLine = true)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (v in listOf(30, 50, 70, 100, 120)) TextButton(onClick = { speed = v.toString(); Prefs.vzeSpeed = v }) { Text("$v") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = { VzeMx.sendOnce(tpl, spd!!) }, enabled = armed && btOk && !busy && spd != null && tplErr == null) { Text("Einmal senden") }
            Button(onClick = {
                VzeMx.toggleContinuous(tpl, spd!!, (iv.toLongOrNull() ?: 500L).coerceIn(50, 10000)); signing = !signing
            }, enabled = armed && btOk && spd != null && tplErr == null && (signing || !busy)) { Text(if (signing) "Dauersenden stoppen" else "Dauersenden") }
        }
        OutlinedTextField(tpl, { tpl = it; Prefs.vzeTemplate = it }, Modifier.fillMaxWidth().heightIn(min = 120.dp),
            label = { Text("Vorlage: BAP <Op> <Fkt> <Daten> oder <CAN-ID> <Daten>; {SPD} {SPD5} {SPD10}") }, isError = tplErr != null,
            supportingText = { Text(tplErr ?: "Belegung ist eine Annahme – mit Mitschnitt eines VZE-Autos abgleichen") },
            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
        spd?.let { s -> if (tplErr == null) Hint(BapSign.build(tpl, s).joinToString("\n") { it.stpx() }) }
        TextButton(onClick = { tpl = BapSign.DEFAULT_TEMPLATE; Prefs.vzeTemplate = ""; rules = GatewayRouting.DEFAULT_RULES; Prefs.vzeRules = "" }) { Text("Vorbelegung") }

        Text("Debug-Protokoll", style = MaterialTheme.typography.titleSmall)
        Text(lines.filter { it.contains("VZE") }.takeLast(60).joinToString("\n").ifEmpty { "noch nichts" },
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 10.sp))
        Hint("Komplett in debug.log (Werkzeuge > Logs > Exportieren).")
    }
    }

    confirm?.let { (text, action) ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Bestätigen") },
            text = { Column { Text(text, fontFamily = FontFamily.Monospace, fontSize = 12.sp) } },
            confirmButton = { TextButton(onClick = { confirm = null; action() }) { Text("Ausführen") } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Abbrechen") } },
        )
    }
}

/** Feldgröße für gespeicherte HERE-Ergebnisse: Auswahlliste mit Voreinstellungen und eigenem Wert. */
@Composable
private fun CellSizeSetting() {
    val presets = listOf(20, 30, 40, 55, 80, 110, 165, 220, 330)
    var cellM by remember { mutableStateOf(Prefs.hereCellM) }
    var cellAuto by remember { mutableStateOf(Prefs.hereCellAuto) }
    var menu by remember { mutableStateOf(false) }
    var custom by remember { mutableStateOf(cellM !in presets) }
    var text by remember { mutableStateOf(cellM.toString()) }
    fun set(m: Int) { cellM = m.coerceIn(10, 2000); Prefs.hereCellM = cellM }
    fun label(m: Int) = when {
        m <= 20 -> "$m m (sehr fein, viele Abfragen)"
        m < 55 -> "$m m (feiner als Standard)"
        m == 55 -> "55 m (Standard)"
        m == 220 -> "220 m (Autobahn)"
        else -> "$m m"
    }
    Text("HERE-Feldgröße", style = MaterialTheme.typography.titleSmall)
    Box {
        OutlinedButton(onClick = { menu = true }) { Text(if (custom) "Eigener Wert: $cellM m" else label(cellM)) }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            for (m in presets) DropdownMenuItem(text = { Text(label(m)) }, onClick = { custom = false; set(m); text = m.toString(); menu = false })
            DropdownMenuItem(text = { Text("Eigener Wert …") }, onClick = { custom = true; menu = false })
        }
    }
    if (custom) OutlinedTextField(text, { t -> text = t.filter(Char::isDigit).take(4); text.toIntOrNull()?.let { set(it) } },
        Modifier.width(170.dp), singleLine = true, label = { Text("Meter (10–2000)") },
        isError = text.toIntOrNull()?.let { it !in 10..2000 } ?: true)
    Hint("Die App speichert jedes HERE-Ergebnis pro Feld dieser Kantenlänge (und Fahrtrichtung). Kleiner = genauerer Schilderwechsel, aber mehr HERE-Abfragen. Größer = weniger Abfragen, Wechsel aber bis zu einer Feldlänge später. Bereits gespeicherte Felder anderer Größe bleiben nutzbar.")
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Switch(cellAuto, { cellAuto = it; Prefs.hereCellAuto = it })
        Text("Autobahn automatisch größer (ab 90 km/h mindestens 220 m)", style = MaterialTheme.typography.bodySmall)
    }
}
