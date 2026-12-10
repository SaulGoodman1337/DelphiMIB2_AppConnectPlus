package de.mib2mods.aafahrzeug.ui

import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.mib2mods.aafahrzeug.data.DataHub
import de.mib2mods.aafahrzeug.data.SoundCtl
import de.mib2mods.aafahrzeug.data.SoundModel
import de.mib2mods.aafahrzeug.link.LinkManager
import kotlin.math.roundToInt

/**
 * Handy-Tab "Sound" (09.12., Wunsch Daniel): das VW-Soundmenue mit echten Schiebereglern.
 * Gleicher Weg wie die AA-Seiten (SoundCtl -> aaapp -> aasound), braucht also die Verbindung
 * zum Radio (Android Auto verbunden + Tunnel oder WLAN direkt). Werte kommen aus sound.txt,
 * solange der Tab offen ist (SoundCtl.opened: "snd get" alle 10 s, LinkManager liest alle 2 s).
 */
@Composable
fun SoundTab() {
    val ctx = LocalContext.current
    val st by LinkManager.state.collectAsState()
    @Suppress("UNUSED_VARIABLE") val values by DataHub.values.collectAsState()
    @Suppress("UNUSED_VARIABLE") val rev by SoundCtl.rev.collectAsState()
    val result by SoundCtl.result.collectAsState()
    DisposableEffect(Unit) {
        LinkManager.acquire(); SoundCtl.opened()
        onDispose { SoundCtl.closed(); LinkManager.release() }
    }
    val err: (String) -> Unit = { Toast.makeText(ctx, it, Toast.LENGTH_LONG).show() }
    val ok: (Boolean) -> Unit = { if (!it) Toast.makeText(ctx, "Ändern im Radio gesperrt (GEM: AA Sound)", Toast.LENGTH_LONG).show() }
    // ab 1.0.52: Stand aus dem Cache (DataHub), bedienbar sobald der Tunnel steht; Hintergrund-Abgleich in LinkManager
    val known = SoundCtl.known()
    val ready = st.tunnel && known
    var showAll by remember { mutableStateOf(de.mib2mods.aafahrzeug.core.Prefs.showUnavailable) }
    // im Auto vorhanden = das Radio meldet den Wert (ohne bekannten Stand alles zeigen); Schalter unten zeigt alles
    fun has(k: String) = showAll || SoundCtl.present(k)
    val allKeys = (SoundModel.TONES + SoundModel.VOLUMES + listOf(SoundModel.BALANCE, SoundModel.FADER)).map { it.key } +
        listOf("char", "focus", "aux", "touch", "navcall")
    val hidden = if (!known) 0 else allKeys.count { !SoundCtl.present(it) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { SoundHero(st.tunnel, ready, SoundCtl.available(), st.status, result, LinkManager.fileProblem(de.mib2mods.aafahrzeug.link.RadioPaths.SOUND)) }
        if (has("char") || SoundModel.TONES.any { has(it.key) }) item {
            val mode = SoundCtl.value("charmode")
            val cur = SoundCtl.value("char")
            val tones = SoundModel.TONES.map { SoundCtl.value(it.key) ?: 0 }
            val curve = if (mode == 0) tones else SoundModel.characterCurve(cur ?: 0).toList()
            Section("Dynaudio Klangcharakter", Icons.Rounded.GraphicEq,
                subtitle = if (mode == 0) "Individuell" else cur?.let { SoundModel.CHARACTERS.getOrNull(it) + " · " + SoundModel.CHARACTER_TEXT[it] } ?: "--") {
                EqCurve(curve, Modifier.fillMaxWidth().height(110.dp).padding(vertical = 6.dp))
                if (has("char")) {
                    Chips(SoundModel.CHARACTERS + "Individuell", if (mode == 0) 4 else cur, ready) { i ->
                        if (i < 4) ok(SoundCtl.setCharacter(i, err))
                        else ok(SoundCtl.send("charmode", 0, show = 0, onError = err))
                    }
                    WriteStatus(SoundCtl.status("char") ?: SoundCtl.status("charmode"))
                }
                for (s in SoundModel.TONES) if (has(s.key)) SoundSlider(s, ready, ok, err)
                TextButton(onClick = { var all = true; for (s in SoundModel.TONES) all = SoundCtl.setTone(s.key, 0, err) && all; ok(all) }, enabled = ready) {
                    Text("Alle auf 0")
                }
            }
        }
        if (has("focus") || has("bal") || has("fad")) item {
            val mode = SoundCtl.value("focusmode")
            val cur = SoundCtl.value("focus")
            Section("Dynaudio Klangfokus", Icons.Rounded.MyLocation,
                subtitle = if (mode == 0) "Individuell: Balance ${SoundModel.signed(SoundCtl.value("bal"))}, Fader ${SoundModel.signed(SoundCtl.value("fad"))}"
                    else cur?.let { SoundModel.FOCUS.getOrNull(it) } ?: "--") {
                if (has("focus")) {
                    Chips(SoundModel.FOCUS + "Individuell", if (mode == 0) 4 else cur, ready) { i ->
                        if (i < 4) ok(SoundCtl.setFocus(i, err))
                        else ok(SoundCtl.send("focusmode", 0, show = 0, onError = err))
                    }
                    WriteStatus(SoundCtl.status("focus") ?: SoundCtl.status("focusmode"))
                }
                if (has("bal") && has("fad")) {
                    val p = if (mode == 0) (SoundCtl.value("bal") ?: 0) to (SoundCtl.value("fad") ?: 0) else SoundModel.focusPoint(cur ?: 2)
                    FocusPad(p.first, p.second, ready, Modifier.fillMaxWidth().padding(vertical = 8.dp)) { b, f -> ok(SoundCtl.setBalFad(b, f, err)) }
                    Hint("Punkt ziehen oder tippen: links/rechts = Balance, oben/unten = Fader (vorn/hinten).")
                }
                if (has("bal")) SoundSlider(SoundModel.BALANCE, ready, ok, err)
                if (has("fad")) SoundSlider(SoundModel.FADER, ready, ok, err)
            }
        }
        item {
            Section("Lautstärke", Icons.Rounded.VolumeUp, subtitle = "Ansagen, Einschaltlautstärke, GALA, AUX") {
                for (s in SoundModel.VOLUMES) if (has(s.key)) SoundSlider(s, ready, ok, err)
                if (has("aux")) {
                    Text("AUX-Lautstärke", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 6.dp))
                    Chips(SoundModel.AUX, SoundCtl.value("aux"), ready) { i -> ok(SoundCtl.send("aux", i, show = i, onError = err)) }
                    WriteStatus(SoundCtl.status("aux"))
                }
            }
        }
        item {
            Section("Weitere", Icons.Rounded.Tune) {
                if (has("touch")) {
                    SwitchRow("Touchscreen-Ton", SoundCtl.value("touch") == 1, ready) { on ->
                        ok(SoundCtl.send("touch", if (on) 1 else 0, show = if (on) 1 else 0, onError = err))
                    }
                    WriteStatus(SoundCtl.status("touch"))
                }
                if (has("navcall")) {
                    SwitchRow("Keine Navi-Ansagen bei Telefonaten", SoundCtl.value("navcall") == 0, ready) { on ->
                        ok(SoundCtl.send("navcall", show = if (on) 0 else 1, onError = err))
                    }
                    WriteStatus(SoundCtl.status("navcall"))
                }
            }
        }
        item { ShowUnavailableRow(showAll, hidden, known) { showAll = it; de.mib2mods.aafahrzeug.core.Prefs.showUnavailable = it } }
        item {
            Text("Werte und Befehle laufen über die HMI-Erweiterung (aasound) im Radio, dieselben Events wie das VW-Menü. " +
                "Das VW-Menü zeigt Änderungen sofort mit an.", style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(4.dp))
        }
    }
}

@Composable
private fun SoundHero(tunnel: Boolean, ready: Boolean, fresh: Boolean, status: String, result: String, problem: String?) {
    Card(shape = RoundedCornerShape(28.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Box(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(Violet.copy(alpha = 0.22f), Cyan.copy(alpha = 0.18f)))).padding(20.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusDot(ready, busy = tunnel && !ready)
                    Spacer(Modifier.width(10.dp))
                    Text("Sound", fontSize = 26.sp, fontWeight = FontWeight.Bold)
                }
                val age = ageText(DataHub.ts("snd.ok"))
                Text(when {
                    !tunnel && SoundCtl.known() -> "Kein Radio verbunden, Stand von $age. Ändern geht über die Verbindung zum Radio (Android Auto + Tunnel oder WLAN direkt). $status"
                    !tunnel -> "Kein Radio verbunden. Der Sound geht über die Verbindung zum Radio (Android Auto + Tunnel oder WLAN direkt). $status"
                    !ready -> "Warte auf Werte vom Radio … " + (problem ?: "(HMI-Erweiterung mit aasound nötig)")
                    !SoundCtl.canSet() -> "Nur anzeigen: Ändern ist im Radio gesperrt (GEM: AA Sound)."
                    !fresh -> "Stand von $age, wird im Hintergrund abgeglichen." + (problem?.let { " $it" } ?: "")
                    else -> "Verbunden. Änderungen gehen sofort ans Radio, wie im VW-Menü."
                }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (result.startsWith("ERR")) Hint(result, Warn)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Chips(names: List<String>, selected: Int?, enabled: Boolean, onPick: (Int) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        names.forEachIndexed { i, n ->
            FilterChip(selected = selected == i, onClick = { onPick(i) }, label = { Text(n) }, enabled = enabled)
        }
    }
}

@Composable
private fun SwitchRow(label: String, on: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Switch(on, onChange, enabled = enabled)
    }
}

/**
 * Schieberegler fuer einen Wert des VW-Menues. Waehrend des Ziehens geht jeder neue ganze Wert
 * an SoundCtl (das nur den neuesten an das Radio schickt), damit man das Ergebnis im Auto hoert.
 */
@Composable
private fun SoundSlider(s: SoundModel.Slider, enabled: Boolean, ok: (Boolean) -> Unit, err: (String) -> Unit) {
    val r = SoundCtl.range(s)
    val cur = SoundCtl.value(s.key)
    var drag by remember(s.key) { mutableStateOf<Float?>(null) }
    var sent by remember(s.key) { mutableStateOf<Int?>(null) }
    val shown = drag?.roundToInt() ?: cur
    fun push(v: Int) { if (v != sent) { sent = v; ok(SoundCtl.set(s, v, err)) } }
    Column(Modifier.padding(top = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(s.label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text(if (r.first < 0) SoundModel.signed(shown) else (shown?.toString() ?: "--"),
                style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.widthIn(min = 36.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { SoundModel.step(cur, -1, r)?.let { sent = null; push(it) } }, enabled = enabled && cur != null) { Icon(Icons.Rounded.Remove, "weniger") }
            Slider(
                value = (drag ?: cur?.toFloat() ?: r.first.toFloat()).coerceIn(r.first.toFloat(), r.last.toFloat()),
                onValueChange = { drag = it; push(it.roundToInt()) },
                onValueChangeFinished = { drag?.let { push(it.roundToInt()) }; drag = null; sent = null },
                valueRange = r.first.toFloat()..r.last.toFloat(),
                steps = maxOf(0, r.last - r.first - 1),
                enabled = enabled && cur != null,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { SoundModel.step(cur, 1, r)?.let { sent = null; push(it) } }, enabled = enabled && cur != null) { Icon(Icons.Rounded.Add, "mehr") }
        }
        WriteStatus(SoundCtl.status(s.key))
    }
}

/** Klangkurve wie in AA: 4 Saeulen (Sub, Bass, Mitten, Hoehen) und eine weiche Linie. */
@Composable
private fun EqCurve(v: List<Int>, modifier: Modifier) {
    val line = MaterialTheme.colorScheme.onSurface
    val grid = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
    val label = MaterialTheme.colorScheme.onSurfaceVariant
    Column(modifier) {
        Canvas(Modifier.fillMaxWidth().weight(1f)) {
            val mid = size.height / 2
            val w = size.width / v.size
            drawLine(grid, Offset(0f, mid), Offset(size.width, mid), 2f)
            val pts = v.mapIndexed { i, x -> Offset(w * i + w / 2, mid - (size.height / 2 - 4) * x.coerceIn(-9, 9) / 9f) }
            pts.forEach { p ->
                drawRoundRect(Brush.verticalGradient(listOf(Cyan.copy(alpha = 0.55f), Violet.copy(alpha = 0.35f))),
                    Offset(p.x - w * 0.28f, minOf(p.y, mid)), Size(w * 0.56f, kotlin.math.abs(p.y - mid).coerceAtLeast(2f)), CornerRadius(10f, 10f))
            }
            val path = Path().apply {
                moveTo(0f, pts[0].y); lineTo(pts[0].x, pts[0].y)
                for (i in 1 until pts.size) {
                    val cx = (pts[i - 1].x + pts[i].x) / 2
                    cubicTo(cx, pts[i - 1].y, cx, pts[i].y, pts[i].x, pts[i].y)
                }
                lineTo(size.width, pts.last().y)
            }
            drawPath(path, line, style = Stroke(5f, cap = StrokeCap.Round))
        }
        Row(Modifier.fillMaxWidth()) {
            listOf("Sub", "Bass", "Mitten", "Höhen").forEach {
                Text(it, style = MaterialTheme.typography.labelSmall, color = label, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
    }
}

/**
 * Hoerposition als Flaeche (Draufsicht Innenraum): Punkt ziehen oder tippen.
 * x = Balance -9..9 (links..rechts), y = Fader +9 oben (vorn) .. -9 unten (hinten).
 */
@Composable
private fun FocusPad(bal: Int, fad: Int, enabled: Boolean, modifier: Modifier, onSet: (Int, Int) -> Unit) {
    var drag by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var last by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    val (b, f) = drag ?: (bal to fad)
    val outline = MaterialTheme.colorScheme.outline
    val seat = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
    fun toVal(o: Offset, w: Float, h: Float): Pair<Int, Int> {
        val x = ((o.x / w) * 2 - 1).coerceIn(-1f, 1f)
        val y = ((o.y / h) * 2 - 1).coerceIn(-1f, 1f)
        return (x * 9).roundToInt() to (-y * 9).roundToInt()
    }
    fun send(p: Pair<Int, Int>) { if (p != last) { last = p; onSet(p.first, p.second) } }
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(
            Modifier.widthIn(max = 260.dp).fillMaxWidth().aspectRatio(0.8f)
                .then(if (!enabled) Modifier else Modifier
                    .pointerInput(Unit) { detectTapGestures { o -> val p = toVal(o, size.width.toFloat(), size.height.toFloat()); drag = null; send(p) } }
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragStart = { o -> drag = toVal(o, size.width.toFloat(), size.height.toFloat()) },
                            onDragEnd = { drag?.let { send(it) }; drag = null; last = null },
                            onDragCancel = { drag = null; last = null },
                        ) { ch, _ -> val p = toVal(ch.position, size.width.toFloat(), size.height.toFloat()); drag = p; send(p) }
                    }),
        ) {
            val cr = CornerRadius(size.width * 0.18f, size.width * 0.18f)
            drawRoundRect(seat, cornerRadius = cr)
            drawRoundRect(outline, cornerRadius = cr, style = Stroke(3f))
            drawLine(outline, Offset(size.width * 0.2f, size.height * 0.16f), Offset(size.width * 0.8f, size.height * 0.16f), 4f, cap = StrokeCap.Round)
            for ((cx, cy) in listOf(0.3f to 0.38f, 0.7f to 0.38f, 0.3f to 0.72f, 0.7f to 0.72f)) {
                drawRoundRect(seat, Offset(size.width * (cx - 0.13f), size.height * (cy - 0.09f)), Size(size.width * 0.26f, size.height * 0.18f), CornerRadius(14f, 14f))
            }
            drawLine(outline.copy(alpha = 0.4f), Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), 1.5f)
            drawLine(outline.copy(alpha = 0.4f), Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 1.5f)
            val p = Offset(size.width * (0.5f + 0.5f * b / 9f), size.height * (0.5f - 0.5f * f / 9f))
            val c = if (enabled) Cyan else outline
            drawCircle(c.copy(alpha = 0.15f), size.width * 0.16f, p)
            drawCircle(c.copy(alpha = 0.3f), size.width * 0.1f, p)
            drawCircle(c, size.width * 0.055f, p)
        }
    }
}
