package de.mib2mods.aafahrzeug.dash

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.PhoneIphone
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SdCard
import androidx.compose.material.icons.rounded.SettingsInputAntenna
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.ui.graphics.vector.ImageVector
import de.mib2mods.aafahrzeug.BuildConfig
import de.mib2mods.aafahrzeug.data.DataHub
import de.mib2mods.aafahrzeug.link.DongleApi
import de.mib2mods.aafahrzeug.link.LinkManager
import de.mib2mods.aafahrzeug.obd.ObdSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale

/** Eine Zeile der Diagnose-Seite. level: 0 neutral, 1 gut, 2 Warnung, 3 Fehler. */
data class DebugRow(val icon: ImageVector, val label: String, val value: String, val level: Int = 0)

/**
 * Daten der Diagnose-Seite im AA-Dashboard (ab 1.0.52, in der Handy-App unter
 * Cockpit schaltbar). Liest nur vorhandene Zustaende (LinkManager.state,
 * ObdSource.status, DataHub) und den gemeinsamen Dongle-Stand
 * (DongleApi.lastLatency/lastSysinfo, den auch die Dongle-Seite fuellt). Nur wenn
 * diesen Stand seit 12 s niemand aufgefrischt hat, die Diagnose-Seite gezeichnet
 * wird ([seen]) und Android Auto verbunden ist, liest sie selbst nach (eigene
 * Coroutine, der Renderthread wartet nie auf das Netz).
 */
object DashDebug {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    @Volatile private var lastSeen = 0L
    /** Von DashCarScreen gesetzt: Groesse und dpi der Surface. */
    @Volatile var surface = "-"

    /** Gemessene Bildrate des Renderers (Bilder/s, vom Renderer gesetzt). */
    @Volatile var fps = 0f

    /** Renderer meldet: Diagnose-Seite ist gerade sichtbar. Startet bei Bedarf die Latenzabfrage. */
    fun seen(now: Long = System.currentTimeMillis()) {
        lastSeen = now
        if (job?.isActive == true) return
        synchronized(this) {
            if (job?.isActive == true) return
            job = scope.launch {
                // Kein eigener Poller: gemeinsamer Stand in DongleApi; gelesen wird nur, wenn ihn seit 12 s
                // niemand aufgefrischt hat (laeuft die Dongle-Seite live, alle 10 s, fragt das hier nie).
                while (isActive && System.currentTimeMillis() - lastSeen < 4000) {
                    if (LinkManager.state.value.aa) DongleApi.refreshIfStale(12_000)
                    delay(5000)
                }
            }
        }
    }

    private fun ago(ts: Long, now: Long): String {
        if (ts <= 0) return "nie"
        val s = (now - ts) / 1000
        return if (s < 120) "vor $s s" else "vor ${s / 60} min"
    }

    private fun ms(v: Double, d: Int = 1) = String.format(Locale.GERMANY, "%.${d}f ms", v)

    fun rows(now: Long = System.currentTimeMillis()): List<DebugRow> {
        val st = LinkManager.state.value
        val out = ArrayList<DebugRow>(20)
        out += DebugRow(Icons.Rounded.DirectionsCar, "Android Auto", if (st.aa) "verbunden" else if (LinkManager.aaConnected) "erzwungen" else "getrennt", if (st.aa) 1 else 3)
        out += DebugRow(if (st.tunnel) Icons.Rounded.Link else Icons.Rounded.LinkOff, "Link zum Radio",
            when { st.tunnel -> "aktiv"; st.searching -> "sucht …"; else -> st.status.ifBlank { "aus" } },
            when { st.tunnel -> 1; st.searching -> 2; else -> 3 })
        val direct = st.way.startsWith("WLAN")
        out += DebugRow(Icons.Rounded.SettingsInputAntenna, "Weg", st.way, if (direct) 1 else 0)
        out += DebugRow(if (direct) Icons.Rounded.Wifi else Icons.Rounded.WifiOff, "WLAN direkt", st.direct.ifBlank { "-" }, if (direct) 1 else 2)
        out += DebugRow(Icons.Rounded.Extension, "Hook", st.hook.ifBlank { "-" }, if (st.hook.isBlank()) 0 else 1)
        out += DebugRow(Icons.Rounded.Router, "Dongle", "${st.dongle} · ${runCatching { DongleApi.bridgeStatus() }.getOrDefault("-")}")
        val age = if (st.lastValues > 0) (now - st.lastValues) / 1000 else -1
        out += DebugRow(Icons.Rounded.Schedule, "Radio-Werte", if (age < 0) "noch keine" else "Alter $age s",
            when { age < 0 -> 3; age <= 5 -> 1; age <= 15 -> 2; else -> 3 })
        out += DebugRow(Icons.Rounded.SdCard, "SD-Paket · RC", st.card.ifBlank { "unbekannt" }, if (st.card.isBlank()) 2 else 0)
        out += DebugRow(Icons.Rounded.Radio, "Radio", st.radio.ifBlank { "-" })

        val lc = DongleApi.lastLatency.value
        val l = lc.json
        val latTs = lc.ts
        val latErr = if (!st.aa) "nur mit Android Auto" else lc.err
        val last = l?.optJSONObject("last")
        fun n(k: String) = last?.optJSONObject(k)?.optLong("n") ?: 0L
        fun p90(k: String) = last?.optJSONObject(k)?.optDouble("p90_ms") ?: 0.0
        when {
            l != null && !l.optBoolean("enabled", true) ->
                out += DebugRow(Icons.Rounded.Insights, "Dongle-Latenz", "latency_stats aus (nur Dev-Image)", 2)
            last == null ->
                out += DebugRow(Icons.Rounded.Insights, "Dongle-Latenz", latErr.ifBlank { "wird abgefragt …" }, if (latErr.isBlank()) 0 else 2)
            else -> {
                val rtt = p90("phone_rtt")
                out += DebugRow(Icons.Rounded.PhoneIphone, "Handy-Ping p90", if (n("phone_rtt") == 0L) "-" else ms(rtt) + if (rtt > 60) " (döst)" else "",
                    when { n("phone_rtt") == 0L -> 0; rtt > 60 -> 3; rtt > 25 -> 2; else -> 1 })
                out += DebugRow(Icons.Rounded.NetworkCheck, "Funk-Nachricht p90", if (n("assembly") == 0L) "-" else ms(p90("assembly")))
                out += DebugRow(Icons.Rounded.Usb, "USB-Schreiben p90", if (n("usb_write") == 0L) "-" else ms(p90("usb_write"), 2))
                out += DebugRow(Icons.Rounded.Speed, "TCP-RTT p90", if (n("tcp_rtt") == 0L) "-" else ms(p90("tcp_rtt")))
                val retr = last.optLong("tcp_retrans")
                out += DebugRow(Icons.Rounded.Timeline, "USB-Stau · Retrans", "${last.optLong("usb_backlog_max")} · $retr · ${ago(latTs, now)}", if (retr > 0) 2 else 0)
            }
        }
        // Systemwerte des Dongles (GET /sysinfo, ab Dongle-4), Auswahl aus DongleApi.sysLines
        DongleApi.lastSysinfo.value.json?.let { sj ->
            val icons = mapOf("CPU-Takt" to Icons.Rounded.Memory, "CPU-Last" to Icons.Rounded.Equalizer, "Temperatur" to Icons.Rounded.Thermostat,
                "WLAN" to Icons.Rounded.Wifi, "Handy-Funk" to Icons.Rounded.SignalCellularAlt)
            for ((k, v) in runCatching { DongleApi.sysLines(sj) }.getOrDefault(emptyList())) {
                val ic = icons[k] ?: continue
                out += DebugRow(ic, "Dongle: $k", v)
            }
        }
        val obd = ObdSource.status.value
        out += DebugRow(Icons.Rounded.Bluetooth, "OBD", obd, if (obd == "aus") 0 else if (obd.startsWith("verbunden")) 1 else 2)
        val gps = DataHub.get("gps.speed")
        out += DebugRow(Icons.Rounded.GpsFixed, "GPS", if (gps == null) "kein Fix" else "${gps.text} km/h", if (gps == null) 2 else 1)
        out += DebugRow(Icons.Rounded.SystemUpdate, "App", "AppConnect+ ${BuildConfig.VERSION_NAME}")
        out += DebugRow(Icons.Rounded.Dashboard, "Anzeige", "$surface · ${String.format(Locale.GERMANY, "%.0f", fps)} B/s")
        return out
    }
}
