package de.mib2mods.aafahrzeug.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.mib2mods.aafahrzeug.core.AppLog
import de.mib2mods.aafahrzeug.core.Prefs
import de.mib2mods.aafahrzeug.vze.VzeModul
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * VZE-Modul (WeAct CAN485) im eingebauten Zustand: Status, Log, Firmware-Update aus den Releases,
 * Rollback und Testmodus fuer die Schildtypen. Verbindung ueber das WLAN des Moduls (siehe VzeModul).
 */
@Composable
fun VzeModulSection() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var ssid by remember { mutableStateOf(Prefs.vzeModSsid) }
    var pass by remember { mutableStateOf(Prefs.vzeModPass) }
    var busy by remember { mutableStateOf(false) }
    var out by remember { mutableStateOf("") }

    fun run(what: String, block: (android.net.Network) -> String) {
        if (busy) return
        if (ssid.isBlank()) { out = "WLAN-Name des Moduls eintragen (steht im Modul-Log bzw. VZE-Kamera-XXXX)"; return }
        Prefs.vzeModSsid = ssid.trim(); Prefs.vzeModPass = pass
        busy = true; out = "$what ..."
        scope.launch {
            out = try {
                VzeModul.withModule(ctx, ssid.trim(), pass, block)
            } catch (e: Exception) {
                "Fehler: ${e.message}"
            }
            AppLog.log("VZE-Modul $what: ${out.take(200)}")
            busy = false
        }
    }

    Section("VZE-Modul (WeAct)", Icons.Rounded.Memory, subtitle = "Kamera-Responder am Kombi: Status, Update, Log über WLAN",
        collapsible = true, startOpen = false) {
        Hint("Das Modul beantwortet die Kombi-Anfragen und meldet \"kein Schild\", solange die App nichts sendet. " +
            "Update im eingebauten Zustand: Zündung an, dann hier verbinden. Neue Firmware wird nach 30 s Lauf bestätigt, sonst springt das Modul selbst auf die alte zurück.")
        OutlinedTextField(ssid, { ssid = it }, label = { Text("WLAN-Name (VZE-Kamera-XXXX)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(pass, { pass = it }, label = { Text("WLAN-Passwort") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = { run("Status") { VzeModul.status(it) } }, enabled = !busy) { Text("Status") }
            OutlinedButton(onClick = { run("Log") { VzeModul.log(it) } }, enabled = !busy) { Text("Log") }
            OutlinedButton(onClick = { run("Rollback") { VzeModul.cmd(it, "rollback") } }, enabled = !busy) { Text("Zurück") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = {
                if (busy) return@FilledTonalButton
                busy = true; out = "Suche neueste Modul-Firmware ..."
                scope.launch {
                    val fw = try { withContext(Dispatchers.IO) { VzeModul.latestFirmware() } } catch (e: Exception) { out = "Fehler: ${e.message}"; null }
                    if (fw == null) { if (!out.startsWith("Fehler")) out = "Kein Release fw-vze-weact-* gefunden"; busy = false; return@launch }
                    out = "Lade ${fw.tag} (${fw.size / 1024} KiB) ..."
                    val img = try { withContext(Dispatchers.IO) { VzeModul.download(fw) } } catch (e: Exception) { out = "Fehler: ${e.message}"; null }
                    busy = false
                    if (img != null) run("Update ${fw.tag}") { n ->
                        val cur = VzeModul.status(n)
                        "vorher: ${Regex("\"version\":\"([^\"]*)\"").find(cur)?.groupValues?.get(1)}\n" + VzeModul.ota(n, img, true)
                    }
                }
            }, enabled = !busy) { Text("Firmware aktualisieren") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { run("Testmodus an") { VzeModul.setConfig(it, mapOf("test" to "1")) } }, enabled = !busy) { Text("Test Typ 01–08 an") }
            OutlinedButton(onClick = { run("Testmodus aus") { VzeModul.setConfig(it, mapOf("test" to "0")) } }, enabled = !busy) { Text("Test aus") }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (out.isNotEmpty()) Box(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
            Text(out, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
        }
    }
}
