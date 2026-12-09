package de.mib2mods.aafahrzeug.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EditOff
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.List
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.mib2mods.aafahrzeug.data.DataHub
import de.mib2mods.aafahrzeug.data.RadioCtl
import de.mib2mods.aafahrzeug.data.RadioModel
import de.mib2mods.aafahrzeug.data.RadioModel.Preset
import de.mib2mods.aafahrzeug.link.LinkManager
import kotlinx.coroutines.delay

/**
 * Handy-Tab "Radio" (Daniel 10.12. 00:04): Sender wechseln, Frequenz-Schieberegler, Senderliste und VW-Speicherplaetze
 * (Favoriten) bearbeiten: speichern, loeschen, umbenennen, verschieben. Weg RadioCtl -> aaapp ("rad ...") -> HMI-Komponente
 * aaradio v4, Werte aus ram/aaapp/radio.txt. Aufbau wie Sound-/Fahrzeug-Tab: die ganze Seite ist immer sichtbar, auch ohne
 * Verbindung; unbekannte Werte bleiben leer ("--"), Bedienelemente sind dann gesperrt. Jede Aenderung zeigt per WriteStatus,
 * ob das Radio den Wert zurueckmeldet (grau wird gesetzt, gruen uebernommen, rot Fehler).
 * Die Favoriten sind dieselben Speicherplaetze wie im VW-Radiomenue und in der AA-Radio-App (RC51+).
 */
@Composable
fun RadioTab() {
    val ctx = LocalContext.current
    val st by LinkManager.state.collectAsState()
    @Suppress("UNUSED_VARIABLE") val values by DataHub.values.collectAsState()
    @Suppress("UNUSED_VARIABLE") val rev by RadioCtl.rev.collectAsState()
    val result by RadioCtl.result.collectAsState()
    DisposableEffect(Unit) {
        LinkManager.acquire(); RadioCtl.opened()
        onDispose { RadioCtl.closed(); LinkManager.release() }
    }
    // WriteStatus blendet nach Zeit aus: einmal pro Sekunde neu zeichnen, solange der Tab offen ist
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(1000); tick++ } }
    @Suppress("UNUSED_VARIABLE") val redraw = tick

    val err: (String) -> Unit = { Toast.makeText(ctx, it, Toast.LENGTH_LONG).show() }
    val ready = st.tunnel && RadioCtl.available()
    val khz = if (ready) RadioCtl.khz() else null
    val list = if (ready) RadioCtl.list() else emptyList()
    var band by remember { mutableIntStateOf(RadioModel.FM) }
    LaunchedEffect(khz) { khz?.let { RadioModel.band(it) }?.takeIf { it >= 0 }?.let { band = it } }
    val presets = if (ready) RadioCtl.presets(band) else emptyList()
    var edit by remember { mutableStateOf(false) }
    var rename by remember { mutableStateOf<Preset?>(null) }
    var remove by remember { mutableStateOf<Preset?>(null) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { RadioHero(st.tunnel, ready, st.status, result, khz, list, err) }
        item {
            Section("Frequenz", Icons.Rounded.Tune, subtitle = khz?.let { "${RadioModel.freqText(it)} ${RadioModel.unit(it)}" }) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (b in listOf(RadioModel.FM, RadioModel.AM)) FilterChip(selected = band == b, onClick = { band = b }, label = { Text(RadioModel.bandName(b)) })
                }
                FreqSlider(band, khz, ready, err)
            }
        }
        item {
            Section("Favoriten ${RadioModel.bandName(band)}", Icons.Rounded.Star,
                subtitle = if (ready) "${presets.count { !it.empty }} von ${presets.size} belegt" else "--") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (edit) "Bearbeiten: verschieben, umbenennen, löschen, aktuellen Sender auf leeren Platz speichern"
                        else "Antippen = Sender einstellen. Gleiche Speicherplätze wie im VW-Radio und in der AA-Radio-App.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    IconButton(onClick = { edit = !edit }, enabled = ready) { Icon(if (edit) Icons.Rounded.EditOff else Icons.Rounded.Edit, if (edit) "fertig" else "bearbeiten") }
                }
                if (!ready) Hint("Die Speicherplätze erscheinen, sobald das Radio verbunden ist.")
                for (p in presets) PresetRow(p, presets.size, khz, edit, err, onRename = { rename = p }, onDelete = { remove = p })
            }
        }
        item {
            Section("Senderliste ${RadioModel.bandName(band)}", Icons.Rounded.List, collapsible = true, startOpen = true,
                subtitle = if (ready) "${list.count { RadioModel.band(it.khz) == band }} Sender" else "--") {
                val l = list.filter { RadioModel.band(it.khz) == band }
                if (!ready) Hint("Die Senderliste kommt vom Radio, sobald es verbunden ist.")
                else if (l.isEmpty()) Hint("Das Radio meldet in diesem Band keine Sender (Liste im VW-Radio einmal aktualisieren).")
                for (s in l) StationRow(s, khz, presets, err)
            }
        }
    }

    rename?.let { p ->
        var name by remember(p) { mutableStateOf(p.name) }
        AlertDialog(
            onDismissRequest = { rename = null },
            title = { Text("Platz ${p.idx + 1} umbenennen") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${RadioModel.freqText(p.khz)} ${RadioModel.unit(p.khz)}. Der Name bleibt, bis der Platz neu belegt wird oder im VW-Menü „Sendername fixieren“ benutzt wird.",
                        style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(name, { if (it.length <= 40) name = it }, singleLine = true, label = { Text("Name") })
                }
            },
            confirmButton = { TextButton(enabled = RadioModel.clean(name).isNotEmpty(), onClick = { rename = null; RadioCtl.rename(p.band, p.idx, name, err) }) { Text("Speichern") } },
            dismissButton = { TextButton(onClick = { rename = null }) { Text("Abbrechen") } },
        )
    }
    remove?.let { p ->
        AlertDialog(
            onDismissRequest = { remove = null },
            title = { Text("Platz ${p.idx + 1} löschen?") },
            text = { Text("${p.name.ifEmpty { "Sender" }} (${RadioModel.freqText(p.khz)} ${RadioModel.unit(p.khz)}) wird aus den VW-Speicherplätzen entfernt.") },
            confirmButton = { TextButton(onClick = { remove = null; RadioCtl.delete(p.band, p.idx, err) }) { Text("Löschen") } },
            dismissButton = { TextButton(onClick = { remove = null }) { Text("Abbrechen") } },
        )
    }
}

@Composable
private fun RadioHero(tunnel: Boolean, ready: Boolean, status: String, result: String, khz: Int?, list: List<RadioModel.Station>, err: (String) -> Unit) {
    val playing = ready && RadioCtl.playing()
    Card(shape = RoundedCornerShape(28.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Box(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(Cyan.copy(alpha = 0.20f), Violet.copy(alpha = 0.16f)))).padding(20.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusDot(ready, busy = tunnel && !ready)
                    Spacer(Modifier.width(10.dp))
                    Text("Radio", fontSize = 26.sp, fontWeight = FontWeight.Bold)
                }
                Text(
                    if (ready) RadioCtl.stationName().ifEmpty { if (khz != null) "${RadioModel.bandName(RadioModel.band(khz))}-Sender" else "--" } else "--",
                    fontSize = 22.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    (khz?.let { "${RadioModel.freqText(it)} ${RadioModel.unit(it)}" } ?: "-- MHz") + if (ready) (if (playing) "  ·  spielt" else "  ·  Quelle ist nicht das Radio") else "",
                    style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary,
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    IconButton(onClick = { RadioModel.neighbour(list, khz ?: 0, -1)?.let { RadioCtl.tune(it.khz, err) } }, enabled = ready && list.isNotEmpty()) {
                        Icon(Icons.Rounded.SkipPrevious, "vorheriger Sender")
                    }
                    FilledIconButton(onClick = { RadioCtl.play(!playing, err) }, enabled = ready, modifier = Modifier.size(56.dp)) {
                        Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (playing) "Pause" else "Radio an")
                    }
                    IconButton(onClick = { RadioModel.neighbour(list, khz ?: 0, 1)?.let { RadioCtl.tune(it.khz, err) } }, enabled = ready && list.isNotEmpty()) {
                        Icon(Icons.Rounded.SkipNext, "nächster Sender")
                    }
                }
                WriteStatus(RadioCtl.status("tune"))
                WriteStatus(RadioCtl.status("play"))
                Text(when {
                    !tunnel -> "Kein Radio verbunden. Der Radio-Tab geht über die Verbindung zum Radio (Android Auto + Tunnel oder WLAN direkt). $status"
                    !ready && result.startsWith("ERR unbekannter") -> "Das Radio kennt den Radio-Tab noch nicht: HMI-Erweiterung mit aaradio v4 / aaapp v7 nötig (neues SD-Paket)."
                    !ready -> "Warte auf Werte vom Radio … (HMI-Erweiterung mit aaradio v4 nötig)"
                    else -> "Der Ton kommt vom VW-Tuner; Pause gibt die Quelle an Android Auto zurück."
                }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (result.startsWith("ERR")) Text(result, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

/** Schieberegler im Band-Raster (UKW 100 kHz, MW 9 kHz), −/+ im Feinschritt (UKW 50 kHz); gesendet wird beim Loslassen. */
@Composable
private fun FreqSlider(band: Int, khz: Int?, ready: Boolean, err: (String) -> Unit) {
    var drag by remember(band) { mutableStateOf<Float?>(null) }
    val inBand = khz?.takeIf { RadioModel.band(it) == band }
    val shown = drag?.let { RadioModel.snap(band, it) } ?: inBand
    val lo = RadioModel.lo(band); val hi = RadioModel.hi(band)
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { val c = inBand ?: lo; RadioCtl.tune((c - RadioModel.fineStep(band)).coerceAtLeast(lo), err) }, enabled = ready) { Icon(Icons.Rounded.Remove, "tiefer") }
        Text(shown?.let { "${RadioModel.freqText(it)} ${RadioModel.unit(it)}" } ?: "--", style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        IconButton(onClick = { val c = inBand ?: lo; RadioCtl.tune((c + RadioModel.fineStep(band)).coerceAtMost(hi), err) }, enabled = ready) { Icon(Icons.Rounded.Add, "höher") }
    }
    Slider(
        value = (drag ?: inBand?.toFloat() ?: lo.toFloat()).coerceIn(lo.toFloat(), hi.toFloat()),
        onValueChange = { drag = it },
        onValueChangeFinished = { drag?.let { val n = RadioModel.snap(band, it); if (n != inBand) RadioCtl.tune(n, err) }; drag = null },
        valueRange = lo.toFloat()..hi.toFloat(),
        enabled = ready,
    )
    Row {
        Text("${RadioModel.freqText(lo)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text("${RadioModel.freqText(hi)} ${if (band == RadioModel.AM) "kHz" else "MHz"}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun PresetRow(p: Preset, count: Int, khz: Int?, edit: Boolean, err: (String) -> Unit, onRename: () -> Unit, onDelete: () -> Unit) {
    val current = !p.empty && p.khz == khz
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().clickable(enabled = !edit && !p.empty) { RadioCtl.tune(p.khz, err) }.padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("${p.idx + 1}", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.widthIn(min = 28.dp))
            Column(Modifier.weight(1f)) {
                Text(if (p.empty) "leer" else p.name.ifEmpty { "${RadioModel.freqText(p.khz)} ${RadioModel.unit(p.khz)}" },
                    style = MaterialTheme.typography.bodyLarge, fontWeight = if (current) FontWeight.Bold else FontWeight.Normal,
                    color = if (p.empty) MaterialTheme.colorScheme.onSurfaceVariant else if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!p.empty && p.name.isNotEmpty()) Text("${RadioModel.freqText(p.khz)} ${RadioModel.unit(p.khz)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (edit) {
                if (p.empty) {
                    IconButton(onClick = { khz?.takeIf { RadioModel.band(it) == p.band }?.let { RadioCtl.store(p.band, p.idx, it, err) } ?: err("Kein Sender dieses Bands eingestellt") }, enabled = khz != null) {
                        Icon(Icons.Rounded.Add, "aktuellen Sender hier speichern")
                    }
                } else {
                    IconButton(onClick = { RadioCtl.move(p.band, p.idx, p.idx - 1, err) }, enabled = p.idx > 0) { Icon(Icons.Rounded.KeyboardArrowUp, "nach oben") }
                    IconButton(onClick = { RadioCtl.move(p.band, p.idx, p.idx + 1, err) }, enabled = p.idx < count - 1) { Icon(Icons.Rounded.KeyboardArrowDown, "nach unten") }
                    IconButton(onClick = onRename) { Icon(Icons.Rounded.Edit, "umbenennen") }
                    IconButton(onClick = onDelete) { Icon(Icons.Rounded.Delete, "löschen") }
                }
            } else if (current) Icon(Icons.Rounded.Radio, "läuft", tint = MaterialTheme.colorScheme.primary)
        }
        WriteStatus(RadioCtl.status("p.${p.band}.${p.idx}"))
        WriteStatus(RadioCtl.status("n.${p.band}.${p.idx}"))
        if (p.idx == 0) WriteStatus(RadioCtl.status("o.${p.band}"))
    }
}

@Composable
private fun StationRow(s: RadioModel.Station, khz: Int?, presets: List<Preset>, err: (String) -> Unit) {
    val current = s.khz == khz
    val slot = RadioModel.presetOf(presets, s.khz)
    Row(Modifier.fillMaxWidth().clickable { RadioCtl.tune(s.khz, err) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(s.name.ifEmpty { "${RadioModel.freqText(s.khz)} ${RadioModel.unit(s.khz)}" }, style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (current) FontWeight.Bold else FontWeight.Normal,
                color = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${RadioModel.freqText(s.khz)} ${RadioModel.unit(s.khz)}" + if (slot >= 0) "  ·  Platz ${slot + 1}" else "",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton(onClick = {
            if (slot >= 0) err("Schon auf Platz ${slot + 1}")
            else {
                val b = RadioModel.band(s.khz)
                val free = RadioModel.firstFree(presets)
                if (free < 0) err("Alle Speicherplätze belegt: im Bearbeiten-Modus einen löschen") else RadioCtl.store(b, free, s.khz, err)
            }
        }) { Icon(if (slot >= 0) Icons.Rounded.Star else Icons.Rounded.StarBorder, if (slot >= 0) "Favorit" else "als Favorit speichern") }
    }
}
