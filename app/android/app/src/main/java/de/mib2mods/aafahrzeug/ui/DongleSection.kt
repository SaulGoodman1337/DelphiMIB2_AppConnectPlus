package de.mib2mods.aafahrzeug.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import de.mib2mods.aafahrzeug.link.DongleApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Tools → Dongle: Status, Live-Latenz (GET /latency-stats), Latenzprofil und einzelne
 * aa-proxy-rs-Schlüssel über die Rückwärtsbrücke 9999. Nur während Android Auto läuft.
 */
@Composable
fun DongleSection(aa: Boolean) {
    val scope = rememberCoroutineScope()
    var msg by remember { mutableStateOf<String?>(null) }
    var version by remember { mutableStateOf("-") }
    var lat by remember { mutableStateOf<JSONObject?>(null) }
    var sys by remember { mutableStateOf<JSONObject?>(null) }
    var dev by remember { mutableStateOf(de.mib2mods.aafahrzeug.core.Prefs.dongleChannel == "dev") }
    val cfg = remember { mutableStateMapOf<String, Any?>() }
    var live by remember { mutableStateOf(false) }
    var liveInfo by remember { mutableStateOf("") }
    var edit by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<Pair<String, Map<String, String>>?>(null) }

    fun job(what: String, f: suspend () -> String?) {
        msg = "$what ..."
        scope.launch { msg = try { withContext(Dispatchers.IO) { f() } } catch (e: Exception) { "$what: ${e.message}" } }
    }

    fun load() = job("Lese Dongle") {
        version = DongleApi.version()
        val c = DongleApi.config()
        cfg.clear()
        for (k in DongleApi.EDITABLE) if (c.has(k)) cfg[k] = c.get(k)
        lat = runCatching { DongleApi.latency() }.getOrNull()
        sys = runCatching { DongleApi.sysinfo() }.getOrNull() ?: sys
        "gelesen"
    }

    // Dev: alles automatisch lesen, sobald Android Auto läuft, und Live einschalten (Daniel 10.12.).
    // Stabil: wie bisher nur auf „Lesen“.
    LaunchedEffect(aa) {
        if (!aa) return@LaunchedEffect
        val v = withContext(Dispatchers.IO) { runCatching { DongleApi.version() }.getOrNull() } ?: return@LaunchedEffect
        version = v
        dev = DongleApi.isDev(v)
        if (dev) {
            load()
            live = true
        }
    }

    LaunchedEffect(live) {
        if (!live) liveInfo = ""
        while (live) {
            val r = withContext(Dispatchers.IO) { runCatching { DongleApi.latency() } }
            withContext(Dispatchers.IO) { runCatching { DongleApi.sysinfo() }.getOrNull() }?.let { sys = it }
            val now = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.GERMANY).format(java.util.Date())
            r.onSuccess { lat = it; liveInfo = "läuft, alle 10 s, zuletzt $now" }
            r.onFailure { liveInfo = "läuft, letzte Abfrage $now fehlgeschlagen: ${it.message}" }
            delay(10_000)
        }
    }

    Section("Dongle (aa-proxy)", Icons.Rounded.Router, subtitle = if (aa) DongleApi.bridgeStatus() else "nur während Android Auto", collapsible = true, startOpen = dev) {
        KeyValue("Brücke 9999", DongleApi.bridgeStatus())
        KeyValue("Version", version)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = { load() }) { Text("Lesen") }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(if (live) "Latenz live: AN" else "Latenz live: aus", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.width(8.dp))
            Switch(live, { live = it })
        }
        if (live && liveInfo.isNotEmpty()) Hint(liveInfo)
        sys?.let { s -> for ((k, v) in DongleApi.sysLines(s)) KeyValue(k, v) }
        val last = lat?.optJSONObject("last")
        if (lat != null && lat?.optBoolean("enabled") == false) Hint("latency_stats ist aus (nur im Dev-Image an).")
        if (last != null) {
            fun p90(k: String) = last.optJSONObject(k)?.optDouble("p90_ms") ?: 0.0
            fun n(k: String) = last.optJSONObject(k)?.optLong("n") ?: 0L
            val rtt = p90("phone_rtt")
            KeyValue("Handy-Ping p90", if (n("phone_rtt") == 0L) "-" else "%.1f ms".format(rtt) + if (rtt > 60) " (Handy döst)" else "")
            KeyValue("Funk: Nachricht p90", if (n("assembly") == 0L) "-" else "%.1f ms (%d)".format(p90("assembly"), n("assembly")))
            KeyValue("USB-Schreiben p90", if (n("usb_write") == 0L) "-" else "%.2f ms".format(p90("usb_write")))
            KeyValue("TCP-RTT p90", if (n("tcp_rtt") == 0L) "-" else "%.1f ms".format(p90("tcp_rtt")))
            KeyValue("USB-Stau max / Retransmits", "${last.optLong("usb_backlog_max")} / ${last.optLong("tcp_retrans")}")
            val sp = last.optJSONArray("spikes")
            if (sp != null && sp.length() > 0) {
                val t = (0 until sp.length()).joinToString { sp.getJSONObject(it).let { o -> "${o.optString("kind")} ${o.optDouble("ms")} ms" } }
                Hint("Spitzen: $t", Color(0xFFE57373))
            }
        }
        Hint("Latenzprofil: gilt nach Dongle-Neustart. „Maximal“ = 80 MHz, 16-KiB-USB, Pipelining, Quickack (Handy wach halten aus: das Handy döst unter AA nicht, gemessen 10.12.). „Kompatibel“ = alles zurück auf Upstream-Verhalten.")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { confirm = "Maximal" to DongleApi.PROFILE_MAX }) { Text("Maximal") }
            OutlinedButton(onClick = { confirm = "Kompatibel" to DongleApi.PROFILE_COMPAT }) { Text("Kompatibel") }
            TextButton(onClick = { job("Neustart") { if (DongleApi.reboot()) "Dongle startet neu" else "Neustart fehlgeschlagen" } }) { Text("Neustart") }
        }
        for ((k, v) in cfg) {
            Row(Modifier.fillMaxWidth()) {
                Text(k, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { edit = k }) { Text(v.toString()) }
            }
        }
        msg?.let { Hint(it) }
    }

    edit?.let { key ->
        var typed by remember(key) { mutableStateOf(cfg[key]?.toString() ?: "") }
        AlertDialog(
            onDismissRequest = { edit = null },
            title = { Text(key) },
            text = { OutlinedTextField(typed, { typed = it }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = {
                    val cur = cfg[key]
                    edit = null
                    job("Setze $key") {
                        if (DongleApi.set(key, DongleApi.literal(cur, typed))) { cfg[key] = typed; "$key gesetzt, gilt nach Dongle-Neustart" } else "Dongle hat $key abgelehnt"
                    }
                }) { Text("Setzen") }
            },
            dismissButton = { TextButton(onClick = { edit = null }) { Text("Abbrechen") } },
        )
    }

    confirm?.let { (name, profile) ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Profil $name setzen?") },
            text = { Text(profile.entries.joinToString("\n") { "${it.key} = ${it.value}" } + "\n\nDanach Dongle neu starten.") },
            confirmButton = { TextButton(onClick = { confirm = null; job("Profil $name") { DongleApi.apply(profile) } }) { Text("Setzen") } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Abbrechen") } },
        )
    }
}
