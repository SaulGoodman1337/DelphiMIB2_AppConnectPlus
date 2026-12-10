package de.mib2mods.aafahrzeug.ui

import android.widget.Toast
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.mib2mods.aafahrzeug.core.Prefs
import de.mib2mods.aafahrzeug.data.DataHub
import de.mib2mods.aafahrzeug.data.SetupCtl
import de.mib2mods.aafahrzeug.data.SetupModel
import de.mib2mods.aafahrzeug.data.SetupModel.Item
import de.mib2mods.aafahrzeug.data.SetupModel.Kind
import de.mib2mods.aafahrzeug.link.LinkManager
import kotlin.math.roundToInt

/**
 * Handy-Tab "Fahrzeug" (Daniel 09.12. 23:46 "Bau mal die VW Settings in die App ein"): dieselben
 * Einstellungen wie die AA-App "Fahrzeug-Einstellungen" (VW CAR-Menue + Radio-SETUP, Uhrzeit/Datum,
 * Einheiten, Resets), gleicher Weg SetupCtl -> aaapp ("car ...") -> HMI-Komponente aasetup.
 * Aufbau wie der Sound-Tab (Daniel 10.12. 00:03): die Seite ist auch ohne Verbindung sichtbar; unbekannte Werte
 * bleiben leer ("--"), Bedienelemente sind dann gesperrt.
 * Ab 1.0.52 (Daniel 10.12. 08:54, ersetzt "nicht vorhandene Punkte sichtbar, gesperrt"): Punkte, die das Radio als
 * im Auto nicht vorhanden meldet (kein cs.<key>.a), sind ausgeblendet; Schalter unten blendet sie wieder ein.
 * Werte kommen aus dem Cache (DataHub, letzter Stand), LinkManager gleicht sie im Hintergrund ab.
 */
@Composable
fun SetupTab() {
    val ctx = LocalContext.current
    val st by LinkManager.state.collectAsState()
    @Suppress("UNUSED_VARIABLE") val values by DataHub.values.collectAsState()
    @Suppress("UNUSED_VARIABLE") val rev by SetupCtl.rev.collectAsState()
    val result by SetupCtl.result.collectAsState()
    DisposableEffect(Unit) {
        LinkManager.acquire(); SetupCtl.opened()
        onDispose { SetupCtl.closed(); LinkManager.release() }
    }
    val err: (String) -> Unit = { Toast.makeText(ctx, it, Toast.LENGTH_LONG).show() }
    val ok: (Boolean) -> Unit = { if (!it) Toast.makeText(ctx, "Ändern im Radio gesperrt (GEM: AA Fahrzeug-Einstellungen)", Toast.LENGTH_LONG).show() }
    // ab 1.0.52: bedienbar, sobald der Tunnel steht und ein Stand bekannt ist (Cache der letzten Verbindung,
    // im Hintergrund abgeglichen); "frisch" nur fuer die Statuszeile
    val known = SetupCtl.known()
    val ready = st.tunnel && known
    var showAll by remember { mutableStateOf(Prefs.showUnavailable) }
    var confirm by remember { mutableStateOf<Item?>(null) }
    val groups = SetupModel.GROUPS.map { it to SetupModel.visible(it.items, known, showAll) { k -> SetupCtl.exists(k) } }
    val hidden = SetupModel.GROUPS.sumOf { it.items.size } - groups.sumOf { it.second.size }
    val sia = SetupModel.service(SetupCtl.raw("sia"))
    val oil = SetupModel.service(SetupCtl.raw("oil"))

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { SetupHero(st.tunnel, ready, SetupCtl.available(), st.status, result, LinkManager.fileProblem(de.mib2mods.aafahrzeug.link.RadioPaths.SETUP)) }
        if (!known || showAll || sia != null || oil != null) item {
            Section("Service", Icons.Rounded.Settings) {
                KeyValue("Inspektion", sia ?: "--")
                KeyValue("Ölwechsel", oil ?: "--")
            }
        }
        items(groups.filter { it.second.isNotEmpty() }, key = { it.first.id }) { (g, list) ->
            Section(g.title, subtitle = list.filter { it.kind != Kind.ACTION && it.kind != Kind.STEP }.take(2)
                .joinToString("  ·  ") { "${it.label.substringBefore(" (")} ${SetupModel.text(it, SetupCtl.value(it.key))}" }.ifEmpty { null }) {
                for (it in list) SetupRow(it, ready, ok, err) { confirm = it }
            }
        }
        item { ShowUnavailableRow(showAll, hidden, known) { showAll = it; Prefs.showUnavailable = it } }
    }

    confirm?.let { item ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(item.label) },
            text = { Text(item.confirm) },
            confirmButton = { TextButton(onClick = { confirm = null; ok(SetupCtl.send(item.key, null, err)) }) { Text("Ja") } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Abbrechen") } },
        )
    }
}

/** Schalter "Im Auto nicht vorhandene Optionen zeigen" (gilt fuer Sound und Fahrzeug, Prefs.showUnavailable). */
@Composable
fun ShowUnavailableRow(on: Boolean, hidden: Int, known: Boolean, onChange: (Boolean) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Im Auto nicht vorhandene Optionen zeigen", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Switch(on, onChange)
        }
        Text(when {
            !known -> "Noch kein Stand vom Radio: alles wird gezeigt, bis das Radio meldet, was verbaut ist."
            on -> "Nicht vorhandene Optionen sind sichtbar und gesperrt."
            hidden > 0 -> "$hidden Optionen ausgeblendet, weil das Radio sie als nicht vorhanden meldet."
            else -> "Das Radio meldet alle Optionen als vorhanden."
        }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Alter des Werte-Stands fuer die Statuszeile ("gerade eben", "vor 5 min"). */
fun ageText(ts: Long): String {
    if (ts <= 0) return "unbekannt"
    val s = (System.currentTimeMillis() - ts) / 1000
    return when {
        s < 60 -> "gerade eben"
        s < 3600 -> "vor ${s / 60} min"
        s < 86400 -> "vor ${s / 3600} h"
        else -> "vor ${s / 86400} Tagen"
    }
}

@Composable
private fun SetupHero(tunnel: Boolean, ready: Boolean, fresh: Boolean, status: String, result: String, problem: String?) {
    Card(shape = RoundedCornerShape(28.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Box(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(Cyan.copy(alpha = 0.20f), Violet.copy(alpha = 0.16f)))).padding(20.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusDot(ready, busy = tunnel && !ready)
                    Spacer(Modifier.width(10.dp))
                    Text("Fahrzeug", fontSize = 26.sp, fontWeight = FontWeight.Bold)
                }
                val age = ageText(DataHub.ts("cs.ok"))
                Text(when {
                    !tunnel && SetupCtl.known() -> "Kein Radio verbunden, Stand von $age. Ändern geht über die Verbindung zum Radio (Android Auto + Tunnel oder WLAN direkt). $status"
                    !tunnel -> "Kein Radio verbunden. Die Einstellungen gehen über die Verbindung zum Radio (Android Auto + Tunnel oder WLAN direkt). $status"
                    !ready -> "Warte auf Werte vom Radio … " + (problem ?: "(HMI-Erweiterung mit aasetup nötig)")
                    !SetupCtl.canSet() -> "Nur anzeigen: Ändern ist im Radio gesperrt (GEM: AA Fahrzeug-Einstellungen)."
                    !fresh -> "Stand von $age, wird im Hintergrund abgeglichen." + (problem?.let { " $it" } ?: "")
                    else -> "VW-Fahrzeugmenü und Radio-Einstellungen. Es erscheint nur, was das Auto meldet."
                }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (result.startsWith("ERR")) Text(result, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

/** Eine Zeile je Menuepunkt: Schalter, Auswahl-Chips, Regler, −/+-Schritt oder Aktion mit Rueckfrage. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SetupRow(item: Item, ready: Boolean, ok: (Boolean) -> Unit, err: (String) -> Unit, onAction: () -> Unit) {
    val present = !ready || SetupCtl.exists(item.key)
    val on = ready && present && SetupCtl.enabled(item.key)
    val v = SetupCtl.value(item.key)
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        when (item.kind) {
            Kind.TOGGLE -> Row(verticalAlignment = Alignment.CenterVertically) {
                Text(item.label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                Switch(v == 1, { c -> ok(SetupCtl.send(item.key, if (c) 1 else 0, err)) }, enabled = on && v != null)
            }
            Kind.CHOICE -> {
                Text(item.label, style = MaterialTheme.typography.bodyLarge)
                if (item.options.size > 8) {
                    // Zeitzone: 35 Eintraege -> Schritt statt Chips
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { v?.let { if (it > 0) ok(SetupCtl.send(item.key, it - 1, err)) } }, enabled = on && v != null) { Icon(Icons.Rounded.Remove, "zurück") }
                        Text(SetupModel.text(item, v), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                        IconButton(onClick = { v?.let { if (it < item.max) ok(SetupCtl.send(item.key, it + 1, err)) } }, enabled = on && v != null) { Icon(Icons.Rounded.Add, "weiter") }
                    }
                } else FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item.options.forEachIndexed { i, n ->
                        if (n.isNotEmpty()) FilterChip(selected = v == i, onClick = { if (v != i) ok(SetupCtl.send(item.key, i, err)) }, label = { Text(n) }, enabled = on)
                    }
                }
            }
            Kind.VALUE -> {
                var drag by remember(item.key) { mutableStateOf<Float?>(null) }
                val shown = drag?.let { (it / item.step).roundToInt() * item.step } ?: v
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(item.label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Text(SetupModel.text(item, shown), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.widthIn(min = 48.dp))
                }
                Slider(
                    value = (drag ?: v?.toFloat() ?: item.min.toFloat()).coerceIn(item.min.toFloat(), item.max.toFloat()),
                    onValueChange = { drag = it },
                    onValueChangeFinished = {
                        drag?.let { val n = ((it / item.step).roundToInt() * item.step).coerceIn(item.min, item.max); if (n != v) ok(SetupCtl.send(item.key, n, err)) }
                        drag = null
                    },
                    valueRange = item.min.toFloat()..item.max.toFloat(),
                    steps = maxOf(0, (item.max - item.min) / item.step - 1),
                    enabled = on && v != null,
                )
            }
            Kind.STEP -> Row(verticalAlignment = Alignment.CenterVertically) {
                Text(item.label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                IconButton(onClick = { ok(SetupCtl.send(item.key, -1, err)) }, enabled = on) { Icon(Icons.Rounded.Remove, "weniger") }
                Text(SetupModel.text(item, v), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.widthIn(min = 48.dp))
                IconButton(onClick = { ok(SetupCtl.send(item.key, 1, err)) }, enabled = on) { Icon(Icons.Rounded.Add, "mehr") }
            }
            Kind.ACTION -> FilledTonalButton(onClick = onAction, enabled = on) { Text(item.label) }
        }
        val ws = SetupCtl.status(item.key)
        if (ws != null) WriteStatus(ws)
        else if (ready && !present) Text("im Auto nicht vorhanden", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        else if (ready && !SetupCtl.enabled(item.key)) Text("gerade nicht verfügbar", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Rueckmeldung nach dem Schreiben (WriteCheck): grau = wird gesetzt, gruen = übernommen, rot = Fehler. */
@Composable
fun WriteStatus(s: de.mib2mods.aafahrzeug.data.WriteCheck.Status?) {
    if (s == null) return
    val c = when (s.phase) {
        de.mib2mods.aafahrzeug.data.WriteCheck.Phase.OK -> androidx.compose.ui.graphics.Color(0xFF2E7D32)
        de.mib2mods.aafahrzeug.data.WriteCheck.Phase.FAIL -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Text(s.text, style = MaterialTheme.typography.bodySmall, color = c)
}
