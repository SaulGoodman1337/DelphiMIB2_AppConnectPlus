package de.mib2mods.aafahrzeug.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.material3.Switch
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import de.mib2mods.aafahrzeug.dash.DashConfig
import de.mib2mods.aafahrzeug.dash.DashPage
import de.mib2mods.aafahrzeug.dash.DashRenderer
import de.mib2mods.aafahrzeug.dash.GaugeCfg
import de.mib2mods.aafahrzeug.dash.GaugeStyle
import de.mib2mods.aafahrzeug.data.PhoneSensors
import de.mib2mods.aafahrzeug.data.Signals
import de.mib2mods.aafahrzeug.link.LinkManager
import de.mib2mods.aafahrzeug.obd.ObdSource

/**
 * Dashboard-Editor mit Live-Vorschau (gleicher Renderer wie in Android Auto,
 * Seitenverhaeltnis 800x480 wie das Radio). Aenderungen gelten sofort auch im
 * Auto.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DashboardTab() {
    val pages by DashConfig.pages.collectAsState()
    val compact by DashConfig.compact.collectAsState()
    val debugOn by DashConfig.debugPage.collectAsState()
    val headerOn by DashConfig.headerValues.collectAsState()
    var sel by remember { mutableIntStateOf(0) }
    var rename by remember { mutableStateOf<Int?>(null) }
    val density = LocalDensity.current.density
    val renderer = remember { DashRenderer(density * 0.75f) }
    val compactRenderer = remember { DashRenderer(density * 0.75f) }
    var frame by remember { mutableLongStateOf(0L) }
    DisposableEffect(Unit) {
        LinkManager.acquire(); ObdSource.acquire(); PhoneSensors.acquire()
        onDispose { LinkManager.release(); ObdSource.release(); PhoneSensors.release() }
    }
    LaunchedEffect(Unit) { while (true) withFrameMillis { frame = it } }
    val total = pages.size + if (debugOn) 1 else 0
    if (sel >= total) sel = maxOf(0, total - 1)
    // sel == pages.size: Diagnose-Seite (nur Vorschau, nicht editierbar)
    val page = pages.getOrNull(sel)

    fun update(f: (MutableList<DashPage>) -> Unit) {
        val l = pages.toMutableList(); f(l); DashConfig.save(l)
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Column(Modifier.padding(start = 4.dp, top = 8.dp)) {
                Text("Dashboard", style = MaterialTheme.typography.headlineMedium)
                Hint("Zweite App in Android Auto: „AC+ Dashboard“. Wischen, Tippen oder die Pfeile im Auto blättern die Seiten (sie gleiten weich). Im geteilten Bildschirm (Kachel) zeigt es automatisch die Kompaktansicht.")
            }
        }
        item {
            Box(Modifier.fillMaxWidth().aspectRatio(800f / 480f).clip(RoundedCornerShape(20.dp))
                .clickable { if (total > 0) sel = (sel + 1) % total }) {
                Canvas(Modifier.fillMaxSize()) {
                    if (frame < 0) return@Canvas   // liest frame: neu zeichnen je Bild
                    drawIntoCanvas { c ->
                        renderer.drawDeck(c.nativeCanvas, 0f, 0f, size.width, size.height, pages, debugOn, sel, if (headerOn) compact else null)
                    }
                }
            }
        }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(pages) { i, p ->
                    FilterChip(selected = i == sel, onClick = { sel = i }, label = { Text(p.name) })
                }
                if (debugOn) item {
                    FilterChip(selected = sel == pages.size, onClick = { sel = pages.size }, label = { Text("Diagnose") },
                        leadingIcon = { Icon(Icons.Rounded.BugReport, null) })
                }
                item {
                    FilterChip(selected = false, onClick = {
                        update { it.add(DashPage("Seite ${it.size + 1}", listOf(GaugeCfg("v.oil", GaugeStyle.RING)))) }; sel = pages.size
                    }, label = { Text("Neue Seite") }, leadingIcon = { Icon(Icons.Rounded.Add, null) })
                }
            }
        }
        item {
            Column(Modifier.padding(start = 4.dp)) {
                SwitchRow("Diagnose-Seite im Auto", "Letzte Seite mit Link-, Tunnel-, Dongle- und SD-Zustand, Dongle-Latenz, Alter der Radiowerte, OBD und App-Version als Text mit Icons. Fragt die Dongle-Latenz nur ab, solange die Seite sichtbar ist.",
                    debugOn) { DashConfig.setDebugPage(it) }
                SwitchRow("Zusatzwerte in der Kopfzeile", "Werte der Kompaktauswahl, die die Seite nicht schon zeigt, als kleine Chips neben dem Seitennamen.",
                    headerOn) { DashConfig.setHeaderValues(it) }
            }
        }
        if (page == null && debugOn && sel == pages.size) {
            item { Hint("Die Diagnose-Seite ist fest aufgebaut und nicht editierbar. Ausschalten mit dem Schalter oben.") }
        }
        if (page != null) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(page.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).padding(start = 4.dp))
                    IconButton(onClick = { rename = sel }) { Icon(Icons.Rounded.Edit, "Umbenennen") }
                    IconButton(onClick = { update { it.removeAt(sel) } }, enabled = pages.size > 1) { Icon(Icons.Rounded.Delete, "Seite löschen") }
                }
            }
            itemsIndexed(page.gauges) { gi, g ->
                GaugeEditor(g, onChange = { ng ->
                    update { l -> l[sel] = page.copy(gauges = page.gauges.toMutableList().also { it[gi] = ng }) }
                }, onRemove = {
                    update { l -> l[sel] = page.copy(gauges = page.gauges.toMutableList().also { it.removeAt(gi) }) }
                })
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        update { l -> l[sel] = page.copy(gauges = page.gauges + GaugeCfg("gps.speed", GaugeStyle.NEEDLE)) }
                    }, enabled = page.gauges.size < DashConfig.MAX_GAUGES) {
                        Icon(Icons.Rounded.Add, null); Spacer(Modifier.width(6.dp)); Text("Instrument")
                    }
                    OutlinedButton(onClick = { DashConfig.reset(); sel = 0 }) {
                        Icon(Icons.Rounded.RestartAlt, null); Spacer(Modifier.width(6.dp)); Text("Standard")
                    }
                }
            }
        }

        item {
            Column(Modifier.padding(start = 4.dp, top = 12.dp)) {
                Text("Kompaktansicht (geteilter Bildschirm)", style = MaterialTheme.typography.titleMedium)
                Hint("Bis zu ${DashConfig.MAX_COMPACT} Werte als große Zahlen mit Balken. Erscheint, wenn das Dashboard in Android Auto nur eine Kachel hat. Reihenfolge = Reihenfolge der Auswahl.")
            }
        }
        item {
            Box(Modifier.fillMaxWidth().aspectRatio(2.1f).clip(RoundedCornerShape(20.dp))) {
                Canvas(Modifier.fillMaxSize()) {
                    if (frame < 0) return@Canvas
                    drawIntoCanvas { c -> compactRenderer.drawCompact(c.nativeCanvas, 0f, 0f, size.width, size.height, compact) }
                }
            }
        }
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (d in Signals.all()) {
                    val on = d.key in compact
                    FilterChip(selected = on, onClick = {
                        DashConfig.saveCompact(if (on) compact - d.key else compact + d.key)
                    }, enabled = on || compact.size < DashConfig.MAX_COMPACT, label = { Text(d.label) })
                }
            }
        }
        item {
            OutlinedButton(onClick = { DashConfig.saveCompact(DashConfig.COMPACT_DEFAULT) }) {
                Icon(Icons.Rounded.RestartAlt, null); Spacer(Modifier.width(6.dp)); Text("Kompakt: Standard")
            }
        }
        // Navi-Vorschlagskarte (bis 1.0.50 unter Werkzeuge > AA-Flags): zeigt genau diese Kompaktwerte, darum hier.
        item {
            var nav by remember { mutableStateOf(de.mib2mods.aafahrzeug.navkarte.NavCardProvider.enabled) }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 4.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("Auch in der Navi-Vorschlagskarte von Android Auto", style = MaterialTheme.typography.bodyMedium)
                    Hint("LSPosed-Modul mit Scope Android Auto nötig (kein Root). Wirkt nach Neustart von Android Auto.")
                }
                Switch(nav, { nav = it; de.mib2mods.aafahrzeug.navkarte.NavCardProvider.enabled = it })
            }
        }
    }

    rename?.let { idx ->
        var name by remember(idx) { mutableStateOf(pages.getOrNull(idx)?.name ?: "") }
        AlertDialog(
            onDismissRequest = { rename = null },
            title = { Text("Seite umbenennen") },
            text = { OutlinedTextField(name, { name = it.take(24) }, singleLine = true) },
            confirmButton = { TextButton(onClick = { update { it[idx] = it[idx].copy(name = name.ifBlank { "Seite" }) }; rename = null }) { Text("OK") } },
            dismissButton = { TextButton(onClick = { rename = null }) { Text("Abbrechen") } },
        )
    }
}

@Composable
private fun SwitchRow(title: String, hint: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Hint(hint)
        }
        Spacer(Modifier.width(8.dp))
        Switch(on, onChange)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GaugeEditor(g: GaugeCfg, onChange: (GaugeCfg) -> Unit, onRemove: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val def = Signals.def(g.key)
    Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    TextButton(onClick = { menu = true }) {
                        Text("${def?.label ?: g.key}  ·  ${def?.source ?: "?"}", style = MaterialTheme.typography.titleSmall)
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        for (d in Signals.all()) DropdownMenuItem(text = { Text("${d.label} (${d.unit}) · ${d.source}") }, onClick = {
                            menu = false; onChange(g.copy(key = d.key, min = null, max = null))
                        })
                    }
                }
                IconButton(onClick = onRemove) { Icon(Icons.Rounded.Delete, "Entfernen") }
            }
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                GaugeStyle.entries.forEachIndexed { i, s ->
                    SegmentedButton(selected = g.style == s, onClick = { onChange(g.copy(style = s)) },
                        shape = SegmentedButtonDefaults.itemShape(i, GaugeStyle.entries.size), label = { Text(s.label.substringBefore(' '), maxLines = 1) })
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumField("Min", g.key, g.min ?: def?.min, Modifier.weight(1f)) { onChange(g.copy(min = it)) }
                NumField("Max", g.key, g.max ?: def?.max, Modifier.weight(1f)) { onChange(g.copy(max = it)) }
            }
        }
    }
}

@Composable
private fun NumField(label: String, resetKey: String, v: Double?, modifier: Modifier, onSet: (Double?) -> Unit) {
    var t by remember(resetKey) { mutableStateOf(v?.let { if (it == Math.floor(it)) it.toLong().toString() else it.toString() } ?: "") }
    OutlinedTextField(t, { s -> t = s; s.replace(',', '.').toDoubleOrNull()?.let(onSet) }, modifier = modifier, label = { Text(label) }, singleLine = true)
}
