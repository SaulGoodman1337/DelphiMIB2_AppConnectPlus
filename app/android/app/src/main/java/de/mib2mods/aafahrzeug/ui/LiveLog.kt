package de.mib2mods.aafahrzeug.ui

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.VerticalAlignBottom
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.mib2mods.aafahrzeug.core.AppLog
import de.mib2mods.aafahrzeug.core.Prefs
import de.mib2mods.aafahrzeug.data.LiveLogCore
import de.mib2mods.aafahrzeug.link.DongleLink
import de.mib2mods.aafahrzeug.link.LinkManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Livelog der SD-Karte (Daniel 10.12.2026): neue Zeilen aus mods/log live, nach Modul (Logdatei)
 * und bei hmi-ext.log nach HMI-Komponente filterbar. Keine neue Radio-Funktion: jede Sekunde ein
 * READ ab dem gemerkten Offset je Datei (LiveLogCore + RadioFiles.readAt). Der Puffer bleibt
 * beim Verlassen der Seite erhalten (Objekt LiveLog), gelesen wird nur, solange die Seite offen ist.
 */
object LiveLog {
    const val MAX_FILES = 8
    private val lock = Any()
    @Volatile private var appCtx: Context? = null

    private val core = LiveLogCore(object : LiveLogCore.Source {
        override fun size(path: String): Long = files().size(path)
        override fun readAt(path: String, off: Long, len: Int): ByteArray = files().readAt(path, off, len)
    })

    private fun files() = DongleLink.get(appCtx ?: throw IllegalStateException("kein Kontext")).files()

    private val _lines = MutableStateFlow<List<LiveLogCore.Line>>(emptyList())
    val lines: StateFlow<List<LiveLogCore.Line>> = _lines
    private val _available = MutableStateFlow<List<String>?>(null)
    /** Dateien in mods/log (null = noch nicht gelesen). */
    val available: StateFlow<List<String>?> = _available
    private val _selected = MutableStateFlow(loadSel())
    val selected: StateFlow<Set<String>> = _selected
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

    private fun loadSel(): Set<String> = try {
        Prefs.sp.getString("livelog_sel", null)?.split(',')?.filter { it.isNotBlank() }?.toSet()
    } catch (_: Exception) { null } ?: setOf("boot.log", "aa6.log", "hmi-ext.log")

    fun init(c: Context) { appCtx = c.applicationContext }

    /** Dateiliste neu lesen; Auswahl auf vorhandene Dateien beschränken. */
    suspend fun refreshList() = withContext(Dispatchers.IO) {
        try {
            val names = files().list(LiveLogCore.DIR).filter { LiveLogCore.isLog(it) }.sorted()
            _available.value = names
            _error.value = null
            val sel = _selected.value.filter { it in names }.toSet()
            synchronized(lock) { core.select(sel) }
        } catch (e: Exception) {
            _error.value = "Ordner ${LiveLogCore.DIR}: ${e.message}"
        }
    }

    /** Datei an/aus; false, wenn schon [MAX_FILES] gewählt sind. */
    fun toggle(file: String): Boolean {
        val cur = _selected.value
        val next = if (file in cur) cur - file else if (cur.size >= MAX_FILES) return false else cur + file
        _selected.value = next
        try { Prefs.sp.edit().putString("livelog_sel", next.joinToString(",")).apply() } catch (_: Exception) {}
        val avail = _available.value
        synchronized(lock) { core.select(if (avail == null) next else next.filter { it in avail }) }
        return true
    }

    /** Eine Leserunde (IO-Thread). */
    suspend fun tick() = withContext(Dispatchers.IO) {
        val snap = synchronized(lock) {
            core.tick()
            core.lines.toList()
        }
        if (snap.size != _lines.value.size || snap.lastOrNull()?.seq != _lines.value.lastOrNull()?.seq) _lines.value = snap
    }

    fun clear() {
        synchronized(lock) { core.clear() }
        _lines.value = emptyList()
    }
}

/** Farbe je Logdatei für das Modul-Etikett (stabil über den Dateinamen). */
private val TAG_COLORS = listOf(Cyan, Violet, Ok, Amber, Color(0xFF40C4FF), Color(0xFFFF80AB), Color(0xFFB2FF59), Color(0xFFFFD740))
private fun tagColor(file: String) = TAG_COLORS[Math.floorMod(file.hashCode(), TAG_COLORS.size)]

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LiveLogPage() {
    val ctx = LocalContext.current
    val link by LinkManager.state.collectAsState()
    val lines by LiveLog.lines.collectAsState()
    val available by LiveLog.available.collectAsState()
    val selected by LiveLog.selected.collectAsState()
    val error by LiveLog.error.collectAsState()
    var paused by rememberSaveable { mutableStateOf(false) }
    var follow by remember { mutableStateOf(true) }
    var query by rememberSaveable { mutableStateOf("") }
    var onlyWarn by rememberSaveable { mutableStateOf(false) }
    var comps by remember { mutableStateOf(setOf<String>()) }   // leer = alle Komponenten
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    DisposableEffect(Unit) {
        LiveLog.init(ctx)
        LinkManager.acquire()
        onDispose { LinkManager.release() }
    }
    LaunchedEffect(link.tunnel) { if (link.tunnel) LiveLog.refreshList() }
    LaunchedEffect(link.tunnel, paused) {
        if (!link.tunnel || paused) return@LaunchedEffect
        while (isActive) {
            try { LiveLog.tick() } catch (e: Exception) { AppLog.log("Livelog: ${e.message}") }
            delay(1000)
        }
    }

    val hmiSel = "hmi-ext.log" in selected
    val seenComps = remember(lines.size, hmiSel) { if (!hmiSel) emptyList() else lines.mapNotNull { it.comp }.distinct().sorted() }
    val shown = remember(lines, query, onlyWarn, comps, selected) {
        lines.filter { l ->
            l.file in selected &&
                (!onlyWarn || l.level > 0) &&
                (comps.isEmpty() || l.file != "hmi-ext.log" || l.comp in comps) &&
                (query.isBlank() || l.text.contains(query, ignoreCase = true))
        }
    }
    val header = 3   // Kopf, Filter, Status vor den Zeilen

    // Mitlaufen: nach neuen Zeilen ans Ende; wer hochscrollt, hält an, wer ganz unten ankommt, läuft wieder mit.
    LaunchedEffect(shown.size, follow) { if (follow && shown.isNotEmpty()) listState.scrollToItem(header + shown.size - 1) }
    LaunchedEffect(listState.isScrollInProgress) { if (!listState.isScrollInProgress) follow = !listState.canScrollForward }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(16.dp, 16.dp, 16.dp, 88.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)) {
            item {
                LiveHero(link.tunnel, paused, lines.size, shown.size, selected.size,
                    onPause = { paused = !paused },
                    onClear = { LiveLog.clear() },
                    onShare = { share(ctx, shown) })
                Spacer(Modifier.padding(6.dp))
            }
            item {
                Section("Module", subtitle = if (available == null) "Liste nach Verbindung" else "${selected.size} von ${available?.size ?: 0} Logdateien gewählt (max. ${LiveLog.MAX_FILES})",
                    collapsible = true, startOpen = true) {
                    val av = available
                    if (av == null) Hint(if (link.tunnel) "Lese ${LiveLogCore.DIR} …" else "Ohne Verbindung zum Radio unbekannt.")
                    else if (av.isEmpty()) Hint("mods/log ist leer. Stabil-Pakete schreiben nur wenige Logs; ausführliche Logger gibt es im Dev-Kanal.")
                    else {
                        val byGroup = av.groupBy { LiveLogCore.moduleOf(it).second }
                        for (g in LiveLogCore.GROUPS) {
                            val fs = byGroup[g] ?: continue
                            Text(g, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                for (f in fs) FilterChip(selected = f in selected,
                                    onClick = { if (!LiveLog.toggle(f)) Toast.makeText(ctx, "Höchstens ${LiveLog.MAX_FILES} Dateien gleichzeitig", Toast.LENGTH_SHORT).show() },
                                    label = { Text(LiveLogCore.moduleOf(f).first) })
                            }
                        }
                    }
                    if (hmiSel && seenComps.isNotEmpty()) {
                        Text("HMI-Komponenten (hmi-ext.log)", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(selected = comps.isEmpty(), onClick = { comps = emptySet() }, label = { Text("alle") })
                            for (c in seenComps) FilterChip(selected = c in comps,
                                onClick = { comps = if (c in comps) comps - c else comps + c }, label = { Text(c) })
                        }
                    }
                    IconButton(onClick = { if (link.tunnel) scope.launch { LiveLog.refreshList() } }) {
                        Icon(Icons.Rounded.Refresh, "Dateiliste neu lesen")
                    }
                }
            }
            item {
                Column(Modifier.padding(top = 10.dp, bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                        leadingIcon = { Icon(Icons.Rounded.Search, null) },
                        trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, "leeren") } },
                        placeholder = { Text("Zeilen filtern") }, shape = RoundedCornerShape(16.dp))
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = onlyWarn, onClick = { onlyWarn = !onlyWarn }, label = { Text("Nur Warnungen/Fehler") })
                        FilterChip(selected = follow, onClick = { follow = !follow }, label = { Text("Mitlaufen") })
                    }
                    error?.let { Hint(it, Warn) }
                    if (!link.tunnel) Hint("Keine Verbindung zum Radio. Der Livelog startet, sobald Tunnel oder WLAN direkt steht.")
                    else if (selected.isEmpty()) Hint("Oben mindestens ein Modul wählen.")
                    else if (shown.isEmpty()) Hint(if (lines.isEmpty()) "Warte auf Zeilen … (Start zeigt die letzten ~6 KB je Datei)" else "Kein Treffer für die Filter.")
                }
            }
            items(shown, key = { it.seq }) { l -> LogLine(l, multi = selected.size > 1) }
        }
        if (!follow && shown.isNotEmpty()) {
            androidx.compose.material3.SmallFloatingActionButton(onClick = { follow = true },
                modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp)) {
                Icon(Icons.Rounded.VerticalAlignBottom, "Ans Ende")
            }
        }
    }
}

@Composable
private fun LiveHero(tunnel: Boolean, paused: Boolean, total: Int, shown: Int, files: Int, onPause: () -> Unit, onClear: () -> Unit, onShare: () -> Unit) {
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(26.dp), colors = CardDefaults.cardColors(containerColor = Color.Transparent)) {
        Box(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(Violet.copy(alpha = 0.32f), Cyan.copy(alpha = 0.16f)))).padding(18.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusDot(on = tunnel && !paused, busy = tunnel && paused)
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Livelog", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                        Text(when {
                            !tunnel -> "wartet auf Verbindung"
                            paused -> "angehalten"
                            else -> "liest $files Datei(en) jede Sekunde"
                        }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = onPause) { Icon(if (paused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause, if (paused) "Weiter" else "Anhalten") }
                    IconButton(onClick = onClear) { Icon(Icons.Rounded.DeleteSweep, "Leeren") }
                    IconButton(onClick = onShare) { Icon(Icons.Rounded.Share, "Teilen") }
                }
                Text("$shown von $total Zeilen sichtbar · Puffer 4000 Zeilen", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun LogLine(l: LiveLogCore.Line, multi: Boolean) {
    val base = when (l.level) {
        2 -> Warn
        1 -> Amber
        else -> MaterialTheme.colorScheme.onSurface
    }
    val tc = tagColor(l.file)
    val txt = buildAnnotatedString {
        if (multi || l.comp != null) withStyle(SpanStyle(color = tc, fontWeight = FontWeight.SemiBold)) {
            append(l.comp ?: LiveLogCore.moduleOf(l.file).first)
            append("  ")
        }
        withStyle(SpanStyle(color = base)) { append(l.text) }
    }
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(RoundedCornerShape(6.dp))
        .background(if (l.level == 2) Warn.copy(alpha = 0.08f) else Color.Transparent).padding(horizontal = 4.dp, vertical = 1.dp)) {
        Box(Modifier.width(3.dp).fillMaxHeight().padding(vertical = 2.dp).clip(RoundedCornerShape(2.dp)).background(tc.copy(alpha = 0.7f)))
        Spacer(Modifier.width(6.dp))
        Text(txt, fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 14.sp)
    }
}

private fun share(ctx: Context, lines: List<LiveLogCore.Line>) {
    if (lines.isEmpty()) {
        Toast.makeText(ctx, "Keine Zeilen zum Teilen", Toast.LENGTH_SHORT).show(); return
    }
    val text = lines.takeLast(2000).joinToString("\n") { "[${it.file}] ${it.text}" }
    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
        .putExtra(Intent.EXTRA_SUBJECT, "AppConnect+ Livelog").putExtra(Intent.EXTRA_TEXT, text), "Livelog teilen")
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
