package de.mib2mods.aafahrzeug.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.mib2mods.aafahrzeug.BuildConfig
import de.mib2mods.aafahrzeug.LimitService
import de.mib2mods.aafahrzeug.core.Prefs
import de.mib2mods.aafahrzeug.data.DataHub
import de.mib2mods.aafahrzeug.data.Signals
import de.mib2mods.aafahrzeug.flash.FlashState
import de.mib2mods.aafahrzeug.link.LinkManager
import de.mib2mods.aafahrzeug.obd.ObdSource
import kotlinx.coroutines.delay

@Composable
fun HomeTab(onOpenPackages: () -> Unit) {
    val st by LinkManager.state.collectAsState()
    val values by DataHub.values.collectAsState()
    val fp by FlashState.progress.collectAsState()
    val obd by ObdSource.status.collectAsState()
    DisposableEffect(Unit) {
        LinkManager.acquire(); ObdSource.acquire()
        onDispose { LinkManager.release(); ObdSource.release() }
    }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(2000); tick++ } }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { Hero(st.aa, st.tunnel, st.searching, st.status, st.dongle, st.card, st.way, st.direct) }
        if (fp.running || fp.done || fp.error != null) item {
            Card(onClick = onOpenPackages, shape = RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.SystemUpdate, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(10.dp))
                        Text("${fp.title}: ${fp.phase}" + if (fp.percent >= 0 && fp.running) " · ${fp.percent} %" else "", style = MaterialTheme.typography.titleMedium)
                    }
                    if (fp.running) {
                        if (fp.percent >= 0) LinearProgressIndicator(progress = { fp.percent / 100f }, modifier = Modifier.fillMaxWidth())
                        else LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    Hint(fp.error ?: fp.detail, if (fp.error != null) Warn else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item {
            Text("Live-Werte", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 4.dp, top = 4.dp))
        }
        val shown = Signals.all().filter { d -> values[d.key]?.let { System.currentTimeMillis() - it.ts < DataHub.STALE_MS } == true }
        if (shown.isEmpty()) item {
            Section("Noch keine Werte", subtitle = if (!st.aa) "Werte kommen, sobald Android Auto über den Dongle verbunden ist." else "Radio liefert über den Tunnel, OBD-Adapter: $obd") {}
        } else {
            items(shown.chunked(3).size) { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    for (d in shown.chunked(3)[row]) {
                        val s = values[d.key]
                        MiniGauge(d.label, s?.value, s?.text ?: "--", d.unit, d.min, d.max, d.warn, Modifier.weight(1f))
                    }
                    repeat(3 - shown.chunked(3)[row].size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        item { LimitCard(tick) }
        item {
            Text("AppConnect+ ${BuildConfig.VERSION_NAME} · Daten über Dongle-Tunnel, OBD: $obd", style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(4.dp))
        }
    }
}

@Composable
private fun Hero(aa: Boolean, tunnel: Boolean, searching: Boolean, status: String, dongle: String, card: String, way: String, direct: String) {
    Card(shape = RoundedCornerShape(28.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Box(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(Cyan.copy(alpha = 0.18f), Violet.copy(alpha = 0.22f)))).padding(20.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("AppConnect+", fontSize = 26.sp, fontWeight = FontWeight.Bold)
                        Text(if (tunnel) "Verbunden mit dem Radio ($way)" else if (aa) "Suche Radio ..." else "Android Auto nicht verbunden",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { LinkManager.refresh() }) { Icon(Icons.Rounded.Refresh, "Neu prüfen") }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Stage("Handy", true, false)
                    Line(aa)
                    Stage("Android Auto", aa, false)
                    Line(aa && tunnel)
                    Stage(if (way.startsWith("WLAN")) "WLAN" else "Dongle", aa && (dongle != "-" || way.startsWith("WLAN")), aa && searching)
                    Line(tunnel)
                    Stage("Radio", tunnel, aa && searching)
                }
                AnimatedVisibility(aa && !tunnel) { Hint(status) }
                val ctx = LocalContext.current
                AnimatedVisibility(aa && !way.startsWith("WLAN") && de.mib2mods.aafahrzeug.core.Prefs.wlanDirect && direct.isNotEmpty() && direct != "noch nicht versucht") {
                    Column {
                        Hint("WLAN direkt nicht aktiv: $direct")
                        TextButton(onClick = { openHotspotSettings(ctx) }) { Text("Hotspot einschalten") }
                    }
                }
                if (card.isNotEmpty()) Hint("Karte: $card")
            }
        }
    }
}

@Composable
private fun Stage(label: String, on: Boolean, busy: Boolean) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        StatusDot(on, busy)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.Line(on: Boolean) {
    Box(Modifier.weight(1f).height(2.dp).padding(horizontal = 4.dp).background(if (on) Ok.copy(alpha = 0.7f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)))
}

@Composable
private fun LimitCard(@Suppress("UNUSED_PARAMETER") tick: Int) {
    val ctx = LocalContext.current
    var on by remember { mutableStateOf(Prefs.limitOn) }
    Section("Tempolimit fürs Kombi", Icons.Rounded.Speed, subtitle = LimitService.describe()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Handy-GPS + HERE/OpenStreetMap, alle 5 s ins Radio (aacar {limapp}). Startet automatisch, sobald Android Auto verbunden ist, und endet mit der Verbindung.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            Switch(on, {
                on = it; Prefs.limitOn = it
                if (it) { if (LinkManager.aaConnected) LimitService.start(ctx) } else LimitService.stop(ctx)
            })
        }
        // Ab 1.0.52 kein "Jetzt starten" mehr (LimitAuto). Nur wenn Android den Start verweigert, die zwei Einstellungen dafuer.
        val pm = ctx.getSystemService(android.os.PowerManager::class.java)
        val battOk = pm?.isIgnoringBatteryOptimizations(ctx.packageName) == true
        val bgLoc = android.os.Build.VERSION.SDK_INT < 29 || ctx.checkSelfPermission(android.Manifest.permission.ACCESS_BACKGROUND_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (on && (!battOk || !bgLoc)) {
            Hint("Damit Android den Dienst ohne geöffnete App starten darf: Akku-Optimierung aus und Standort „Immer erlauben“.", Warn)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!battOk) androidx.compose.material3.OutlinedButton(onClick = {
                    @android.annotation.SuppressLint("BatteryLife")
                    val i = android.content.Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, android.net.Uri.parse("package:" + ctx.packageName))
                    try { ctx.startActivity(i) } catch (_: Exception) { }
                }) { Text("Akku-Optimierung aus") }
                if (!bgLoc) androidx.compose.material3.OutlinedButton(onClick = {
                    val i = android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:" + ctx.packageName))
                    try { ctx.startActivity(i) } catch (_: Exception) { }
                }) { Text("Standort: immer") }
            }
        }
    }
}
