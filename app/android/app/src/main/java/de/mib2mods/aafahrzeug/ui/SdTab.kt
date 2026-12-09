package de.mib2mods.aafahrzeug.ui

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Camera
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.PhoneIphone
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.SdCard
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SettingsInputAntenna
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.mib2mods.aafahrzeug.data.SdModel
import de.mib2mods.aafahrzeug.data.SdModel.Effect
import de.mib2mods.aafahrzeug.data.SdModel.Kind
import de.mib2mods.aafahrzeug.data.SdModel.Setting
import de.mib2mods.aafahrzeug.data.SdModel.Store
import de.mib2mods.aafahrzeug.data.SdSettings
import de.mib2mods.aafahrzeug.link.LinkManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Seite "SD-Einstellungen" (Daniel 10.12.2026): alle Schalter und cfg-Werte der SD-Karte,
 * gruppiert und erklärt, im Stil der Tabs Sound und Fahrzeug. Immer sichtbar; ohne Verbindung
 * stehen die Werte auf "unbekannt" und die Bedienelemente sind gesperrt. Jeder Schreibvorgang
 * wird von der Karte zurückgelesen und mit ✓/✗ quittiert (SdSettings).
 * Eingehängt von der Tools-Seite (Thread "Werkzeuge-Tab neu ordnen") bzw. als eigener Tab.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SdTab() {
    val ctx = LocalContext.current
    val link by LinkManager.state.collectAsState()
    val sd by SdSettings.state.collectAsState()
    val writes by SdSettings.writes.collectAsState()
    DisposableEffect(Unit) {
        LinkManager.acquire()
        onDispose { LinkManager.release() }
    }
    LaunchedEffect(link.tunnel) {
        if (link.tunnel && !sd.loading && (!sd.loaded || System.currentTimeMillis() - sd.loadedAt > 60_000)) SdSettings.load(ctx)
    }
    var query by rememberSaveable { mutableStateOf("") }
    var devOnly by rememberSaveable { mutableStateOf(false) }
    var confirmReboot by remember { mutableStateOf(false) }
    val online = link.tunnel && sd.loaded

    val groups = SdModel.GROUPS.map { g ->
        g to g.items.filter { SdSettings.matches(it, query) && (!devOnly || it.dev) }
    }.filter { it.second.isNotEmpty() }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { SdHero(link.tunnel, sd, link.card, link.status, onReload = { SdSettings.load(ctx) }, onReboot = { confirmReboot = true }) }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                    leadingIcon = { Icon(Icons.Rounded.Search, null) },
                    trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, "leeren") } },
                    placeholder = { Text("Suchen: Name, Schlüssel, Beschreibung") }, shape = RoundedCornerShape(16.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = devOnly, onClick = { devOnly = !devOnly }, label = { Text("Nur Logger (Dev)") })
                    for (e in listOf(Effect.HMI10, Effect.REBOOT, Effect.ONCE)) EffectBadge(e)
                }
            }
        }
        if (query.isBlank() && !devOnly) item { VariantSection(online, sd, writes[ "variant" ]) }
        items(groups, key = { it.first.id }) { (g, list) ->
            val summary = if (!online) "${list.size} Werte" else list.filter { it.kind !is Kind.Once && it.kind !is Kind.Text }.take(3)
                .joinToString("  ·  ") { "${it.label.substringBefore(" (").take(22)}: ${SdModel.label(it, SdSettings.value(it, sd))}" }
            Section(g.title, iconFor(g.icon), subtitle = if (query.isNotBlank()) "${list.size} Treffer" else summary,
                collapsible = true, startOpen = query.isNotBlank() || devOnly) {
                Hint(g.subtitle)
                for ((i, s) in list.withIndex()) {
                    if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.18f))
                    SdRow(s, SdSettings.value(s, sd), online && !SdSettings.missing(s, sd), SdSettings.missing(s, sd), writes[s.id]) { v -> SdSettings.write(ctx, s, v) }
                }
            }
        }
        if (query.isBlank() && !devOnly) {
            item { LeftoverSection(online, sd, writes) }
            item { ExpertSection(online, sd, writes) }
        }
        item {
            Hint("Alle Werte stehen auf der SD-Karte unter mods/config (cfg-Dateien) und mods/config/schalter (leere Dateien). " +
                "Das GEM-Menü AA-Mods bedient dieselben Dateien. Ein Paket-Flash ersetzt die cfg-Dateien durch die des Pakets.")
        }
    }

    if (confirmReboot) AlertDialog(
        onDismissRequest = { confirmReboot = false },
        title = { Text("Radio neu starten?") },
        text = { Text("Geänderte Werte, die einen Neustart brauchen, wirken danach. Android Auto trennt sich dabei kurz.") },
        confirmButton = {
            TextButton(onClick = {
                confirmReboot = false
                SdSettings.reboot(ctx) { _, msg -> android.os.Handler(android.os.Looper.getMainLooper()).post { Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show() } }
            }) { Text("Neu starten") }
        },
        dismissButton = { TextButton(onClick = { confirmReboot = false }) { Text("Abbrechen") } },
    )
}

private fun iconFor(name: String): ImageVector = when (name) {
    "aa" -> Icons.Rounded.PhoneIphone
    "video" -> Icons.Rounded.Videocam
    "audio" -> Icons.Rounded.MusicNote
    "services" -> Icons.Rounded.SettingsInputAntenna
    "gps" -> Icons.Rounded.GpsFixed
    "touch" -> Icons.Rounded.TouchApp
    "wifi" -> Icons.Rounded.Wifi
    "cluster" -> Icons.Rounded.Speed
    "nav" -> Icons.Rounded.Navigation
    "keys" -> Icons.Rounded.Keyboard
    "notif" -> Icons.Rounded.Notifications
    "camera" -> Icons.Rounded.Camera
    "carplay" -> Icons.Rounded.DirectionsCar
    "extension" -> Icons.Rounded.Extension
    "install" -> Icons.Rounded.Download
    "logs" -> Icons.Rounded.Description
    else -> Icons.Rounded.SdCard
}

@Composable
private fun SdHero(tunnel: Boolean, sd: SdSettings.State, card: String, status: String, onReload: () -> Unit, onReboot: () -> Unit) {
    Card(shape = RoundedCornerShape(28.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Box(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(Cyan.copy(alpha = 0.20f), Violet.copy(alpha = 0.16f)))).padding(20.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusDot(tunnel && sd.loaded, busy = sd.loading)
                    Spacer(Modifier.width(10.dp))
                    Text("SD-Karte", fontSize = 26.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    IconButton(onClick = onReload, enabled = tunnel && !sd.loading) { Icon(Icons.Rounded.Refresh, "neu lesen") }
                }
                Text(when {
                    !tunnel -> "Kein Radio verbunden. Werte sind unbekannt, bis Android Auto mit Tunnel oder WLAN direkt steht. $status"
                    sd.loading -> "Lese Einstellungen von der Karte …"
                    sd.error != null -> "Lesen fehlgeschlagen: ${sd.error}"
                    sd.loaded -> "Alle Schalter und Werte der Karte. Jede Änderung wird zurückgelesen und mit ✓ bestätigt."
                    else -> "Warte auf die Karte …"
                }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (card.isNotEmpty()) KeyValue("Paket", card)
                if (sd.loaded) {
                    KeyValue("AA-Variante beim Start", SdSettings.cardVariant(sd) ?: "–")
                    KeyValue("Gelesen", SimpleDateFormat("HH:mm:ss", Locale.GERMANY).format(Date(sd.loadedAt)))
                }
                if (sd.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                AnimatedVisibility(sd.rebootNeeded) {
                    Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = Amber.copy(alpha = 0.18f))) {
                        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Geänderte Werte wirken erst nach einem Radio-Neustart.", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                            FilledTonalButton(onClick = onReboot, enabled = tunnel) {
                                Icon(Icons.Rounded.RestartAlt, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Neu starten")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EffectBadge(e: Effect) {
    val c = when (e) {
        Effect.HMI10, Effect.NOW -> Ok
        Effect.ONCE -> Violet
        else -> Amber
    }
    Text(e.label, Modifier.clip(RoundedCornerShape(50)).background(c.copy(alpha = 0.16f)).padding(horizontal = 10.dp, vertical = 4.dp),
        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface)
}

@Composable
private fun DevBadge() {
    Text("nur Dev", Modifier.clip(RoundedCornerShape(50)).background(Cyan.copy(alpha = 0.16f)).padding(horizontal = 8.dp, vertical = 3.dp),
        style = MaterialTheme.typography.labelSmall)
}

/** ✓/✗-Zeile unter einem Wert (gleiche Farben wie WriteStatus im Fahrzeug-Tab). */
@Composable
fun SdWriteLine(w: SdSettings.Write?) {
    if (w == null) return
    // gleiche Anzeige wie Fahrzeug/Sound (WriteStatus in SetupTab.kt), dazu ein Balken während des Schreibens
    val phase = when (w.phase) {
        SdSettings.Phase.OK -> de.mib2mods.aafahrzeug.data.WriteCheck.Phase.OK
        SdSettings.Phase.FAIL -> de.mib2mods.aafahrzeug.data.WriteCheck.Phase.FAIL
        else -> de.mib2mods.aafahrzeug.data.WriteCheck.Phase.PENDING
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (w.phase == SdSettings.Phase.PENDING) LinearProgressIndicator(Modifier.width(36.dp).padding(end = 8.dp))
        WriteStatus(de.mib2mods.aafahrzeug.data.WriteCheck.Status(phase, w.text))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SdRow(s: Setting, value: String?, enabled0: Boolean, missing: Boolean, w: SdSettings.Write?, onSet: (String) -> Unit) {
    val pending = w?.phase == SdSettings.Phase.PENDING
    val enabled = enabled0 && value != null && !pending
    var more by remember(s.id) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(s.label, style = MaterialTheme.typography.titleSmall)
                Text(if (missing) "${s.store.title} fehlt auf der Karte" else if (s.kind is Kind.Toggle || s.kind == Kind.Once) "${keyText(s)} · ${SdModel.label(s, value)}"
                    else keyText(s), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, fontFamily = FontFamily.Monospace,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val k = s.kind
            if (k is Kind.Toggle) Switch(checked = value == k.on || (value == "" && s.def == k.on), onCheckedChange = { onSet(if (it) k.on else k.off) }, enabled = enabled)
            else if (k !is Kind.Once) Text(SdModel.label(s, value), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        when (val k = s.kind) {
            is Kind.Choice -> FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val eff = value?.ifEmpty { s.def }
                for (o in k.options) FilterChip(selected = eff == o.value, onClick = { if (eff != o.value) onSet(o.value) }, label = { Text(o.label) }, enabled = enabled)
            }
            is Kind.Preset -> FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((o, _) in k.options) FilterChip(selected = value == o.value, onClick = { if (value != o.value) onSet(o.value) }, label = { Text(o.label) }, enabled = enabled)
            }
            is Kind.Number -> NumberEditor(s, k, value, enabled, onSet)
            is Kind.Text -> TextEditor(s, value, enabled, onSet)
            Kind.Once -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val waiting = value == "wartet auf Neustart"
                if (waiting) OutlinedButton(onClick = { onSet("") }, enabled = enabled) { Text("Zurücknehmen") }
                else FilledTonalButton(onClick = { onSet("1") }, enabled = enabled) { Text("Beim nächsten Start ausführen") }
            }
            else -> {}
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            EffectBadge(s.effect)
            if (s.dev) DevBadge()
            if (value == "" && s.kind !is Kind.Toggle && s.kind != Kind.Once && s.kind !is Kind.Text)
                Text("nicht gesetzt" + if (s.def.isNotEmpty()) ", Standard ${s.def}" else ", Radio-Standard", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (s.desc.isNotEmpty()) Text(s.desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = if (more) 30 else 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.clickable { more = !more })
        SdWriteLine(w)
    }
}

private fun keyText(s: Setting) = if (s.store == Store.SWITCH) "schalter/${s.key}" else "${s.store.title} · ${s.key}"

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NumberEditor(s: Setting, k: Kind.Number, value: String?, enabled: Boolean, onSet: (String) -> Unit) {
    var edit by remember(s.id) { mutableStateOf(false) }
    var txt by remember(s.id, value) { mutableStateOf(value ?: "") }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val eff = value?.ifEmpty { s.def }
        for (p in k.presets) FilterChip(selected = eff == p.toString(), onClick = { if (eff != p.toString()) onSet(p.toString()) },
            label = { Text(if (k.unit.isEmpty()) "$p" else "$p ${k.unit}") }, enabled = enabled)
        FilterChip(selected = edit, onClick = { edit = !edit }, label = { Text("eigener Wert") }, enabled = enabled,
            leadingIcon = { Icon(Icons.Rounded.Edit, null, Modifier.size(16.dp)) })
    }
    if (edit) {
        val err = if (txt.isEmpty()) null else SdModel.validate(s, txt)
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(txt, { txt = it.filter { c -> c.isDigit() || c == '-' } }, Modifier.weight(1f), singleLine = true,
                label = { Text("${k.min}..${k.max} ${k.unit}".trim()) }, isError = err != null, supportingText = err?.let { { Text(it) } })
            TextButton(onClick = { onSet(txt); edit = false }, enabled = enabled && txt.isNotEmpty() && err == null) { Text("Setzen") }
        }
    }
}

@Composable
private fun TextEditor(s: Setting, value: String?, enabled: Boolean, onSet: (String) -> Unit) {
    var txt by remember(s.id, value) { mutableStateOf(value ?: "") }
    val err = SdModel.validate(s, txt)
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(txt, { txt = it }, Modifier.weight(1f), singleLine = (s.kind as Kind.Text).maxLen <= 40, enabled = enabled,
            isError = err != null, supportingText = err?.let { { Text(it) } }, textStyle = MaterialTheme.typography.bodyMedium)
        TextButton(onClick = { onSet(txt) }, enabled = enabled && err == null && txt != value) { Text("Speichern") }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VariantSection(online: Boolean, sd: SdSettings.State, w: SdSettings.Write?) {
    val ctx = LocalContext.current
    val cur = SdSettings.cardVariant(sd)
    Section("AA-Variante", Icons.Rounded.PhoneIphone, subtitle = if (online) "beim nächsten Start: ${cur ?: "–"}" else "unbekannt",
        collapsible = true, startOpen = false) {
        Hint("Die RC-Variante ist das gepatchte AndroidAuto-Programm. Es lädt immer der höchste Schalter AA_RC<n>, zu dem die Datei auf der Karte liegt. Auswahl hier legt genau diesen einen Schalter an.")
        if (online && sd.variants.isEmpty()) Hint("Keine Variante in mods/bin/aa gefunden.")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (v in sd.variants) FilterChip(selected = v == cur, onClick = { if (v != cur) SdSettings.setVariant(ctx, v) }, label = { Text(v) },
                enabled = online && w?.phase != SdSettings.Phase.PENDING)
        }
        EffectBadge(Effect.REBOOT)
        SdWriteLine(w)
    }
}

/** Schalterdateien, die kein bekannter Eintrag nutzt: Reste alter Pakete, einzeln löschbar. */
@Composable
private fun LeftoverSection(online: Boolean, sd: SdSettings.State, writes: Map<String, SdSettings.Write>) {
    val ctx = LocalContext.current
    val list = SdSettings.unknownSwitches(sd)
    if (!online || list.isEmpty()) return
    Section("Alte Schalter auf der Karte", Icons.Rounded.Delete, subtitle = "${list.size} Datei(en), die kein Programm mehr liest", collapsible = true, startOpen = false) {
        Hint("Diese Dateien in mods/config/schalter gehören zu entfernten Funktionen (z. B. THERM_LOG, NET_TEST, BT_WIDEBAND, ENABLE_AAAPP) oder sind unbekannt. Löschen ändert nichts am Verhalten.")
        for (n in list) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(n, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium)
                    SdWriteLine(writes["rm.$n"])
                }
                IconButton(onClick = { SdSettings.removeSwitchFile(ctx, n) }) { Icon(Icons.Rounded.Delete, "löschen") }
            }
        }
    }
}

/** Experten: eine cfg-Datei als Text bearbeiten (z. B. Tastenregeln in aakeys.cfg). */
@Composable
private fun ExpertSection(online: Boolean, sd: SdSettings.State, writes: Map<String, SdSettings.Write>) {
    val ctx = LocalContext.current
    var store by rememberSaveable { mutableStateOf(Store.AAKEYS) }
    var text by remember(store, sd.texts[store]) { mutableStateOf(sd.texts[store] ?: "") }
    Section("Experten: Datei direkt bearbeiten", Icons.Rounded.Edit, subtitle = "cfg-Datei als Text, z. B. Tastenregeln in aakeys.cfg", collapsible = true, startOpen = false) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (s in Store.values().filter { it != Store.SWITCH }) FilterChip(selected = s == store, onClick = { store = s }, label = { Text(s.title) })
        }
        val have = sd.texts.containsKey(store)
        val orig = sd.texts[store]
        if (!online) Hint("Kein Radio verbunden.")
        else if (have && orig == null) Hint("${store.title} fehlt auf der Karte.")
        else {
            OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth().heightIn(min = 220.dp),
                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 12.sp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { SdSettings.writeRaw(ctx, store, text) }, enabled = text != orig && writes["raw.${store.name}"]?.phase != SdSettings.Phase.PENDING) { Text("Speichern") }
                TextButton(onClick = { text = orig ?: "" }, enabled = text != orig) { Text("Verwerfen") }
                EffectBadge(store.effect)
            }
            SdWriteLine(writes["raw.${store.name}"])
            Hint("Die alte Fassung bleibt als ${store.title}.bak auf der Karte.")
        }
    }
}
