package de.mib2mods.aafahrzeug.link

import de.mib2mods.aafahrzeug.DongleHttp
import de.mib2mods.aafahrzeug.ReverseBridge
import de.mib2mods.aafahrzeug.core.AppLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject

/**
 * Settings and status of the aa-proxy-rs dongle over its HTTP API. The dongle connects to the
 * phone on TCP 9999 while Android Auto runs (companion reverse bridge "HTTP") and pipes that
 * connection to its web server (127.0.0.1:80). One request per bridged connection.
 * Only reachable during an AA session; the aa-proxy companion app must not hold port 9999.
 */
object DongleApi {
    /** Keys the app may change (everything else stays web UI only). */
    val EDITABLE = listOf(
        "wifi_channel_width", "usb_gadget_write_transfer_bytes", "usb_gadget_write_pipelined",
        "phone_keepawake_ms", "phone_tcp_quickack", "latency_stats", "stats_interval",
        "plain_link", "mitm", "quick_reconnect", "legacy", "debug",
    )

    /** Latency profile "Maximal" and "Kompatibel" (all keys apply after a dongle reboot). */
    val PROFILE_MAX = linkedMapOf(
        "wifi_channel_width" to "0", "usb_gadget_write_transfer_bytes" to "16384",
        "usb_gadget_write_pipelined" to "true", "phone_keepawake_ms" to "0", "phone_tcp_quickack" to "true",
    )
    val PROFILE_COMPAT = linkedMapOf(
        "wifi_channel_width" to "20", "usb_gadget_write_transfer_bytes" to "0",
        "usb_gadget_write_pipelined" to "false", "phone_keepawake_ms" to "0", "phone_tcp_quickack" to "false",
    )

    fun bridgeStatus(): String = ReverseBridge.http().status()

    /**
     * One request over a fresh bridge socket. A socket that waited in the queue can be dead by the
     * time it is used (dongle closed its idle web connection, or Android destroyed the sockets of the
     * frozen app in the background -> "Software caused connection abort"), so an I/O error is
     * retried with the next socket the dongle opens (it reconnects 1 s after a close). All calls
     * here are idempotent (GET, setting one key to a value).
     */
    private val lock = Any()

    /**
     * Serialised: the dongle opens only ONE bridge connection at a time and reconnects 1 s after it
     * closes, so "Lesen" and the live poll must not race for it (that gave "Dongle nicht erreichbar"
     * after the 4 s wait while the other request held the connection).
     */
    private fun call(method: String, path: String, body: String? = null, waitMs: Long = 6000): DongleHttp.Response =
        synchronized(lock) { callLocked(method, path, body, waitMs) }

    private fun callLocked(method: String, path: String, body: String?, waitMs: Long): DongleHttp.Response {
        var last: java.io.IOException? = null
        repeat(3) {
            val s = ReverseBridge.http().take(waitMs)
                ?: throw IllegalStateException("Dongle nicht erreichbar (läuft Android Auto? ${bridgeStatus()})")
            try {
                return DongleHttp.exchange(s, method, path, body, 5000)
            } catch (e: java.io.IOException) {
                last = e
            }
        }
        throw last ?: java.io.IOException("Dongle: keine Antwort")
    }

    fun version(): String = call("GET", "/version").body

    /**
     * A/B status of the dongle (Dongle-4+): /usr/sbin/ab-boot writes /run/ab.json, swupdate serves
     * it on :8080 as /ab.json. Asked over bridge 9997 (AA session), else directly at 10.0.0.1:8080
     * (phone in the dongle Wi-Fi without AA). Independent of aa-proxy-rs, so it also answers when
     * the proxy on a new slot is broken. null on images before Dongle-4 (404).
     */
    fun abStatus(): String? = synchronized(swuLock) {
        val s = ReverseBridge.swupdate().take(3000)
            ?: java.net.Socket().apply { connect(java.net.InetSocketAddress("10.0.0.1", 8080), 2000) }
        val r = DongleHttp.exchange(s, "GET", "/ab.json", null, 5000)
        if (r.ok() && r.body.trimStart().startsWith("{")) r.body else null
    }
    private val swuLock = Any()

    /**
     * Boot report of the dongle's current boot (dev images: /usr/sbin/bootdiag writes it to RAM,
     * aa-proxy-rs patch 0020 serves it). null while it is not written yet, on a stable image or an
     * older dongle without the endpoint.
     */
    fun bootdiag(): String? {
        val r = call("GET", "/bootdiag", waitMs = 4000)
        return if (r.ok() && r.body.contains("CS317 Boot-Diagnose")) r.body else null
    }

    fun config(): JSONObject = JSONObject(call("GET", "/config").body)

    /** Zuletzt gelesener Stand einer Abfrage: [json] = letzte gute Antwort, [ts] = deren Zeit, [tried] = letzter Versuch. */
    data class Cached(val json: JSONObject? = null, val ts: Long = 0, val tried: Long = 0, val err: String = "")

    private val _lastLatency = MutableStateFlow(Cached())
    private val _lastSysinfo = MutableStateFlow(Cached())

    /**
     * Gemeinsamer Stand fuer alle Leser (Dongle-Seite, Diagnose-Seite im AA-Dashboard): jeder Aufruf von
     * [latency]/[sysinfo] aktualisiert ihn, egal wer fragt. So braucht kein zweiter Poller zu laufen.
     */
    val lastLatency: StateFlow<Cached> = _lastLatency
    val lastSysinfo: StateFlow<Cached> = _lastSysinfo

    private fun cached(flow: MutableStateFlow<Cached>, path: String): JSONObject {
        val t = System.currentTimeMillis()
        return try {
            JSONObject(call("GET", path).body).also { flow.value = Cached(it, System.currentTimeMillis(), t) }
        } catch (e: Exception) {
            flow.value = flow.value.copy(tried = t, err = e.message ?: e.javaClass.simpleName)
            throw e
        }
    }

    fun latency(): JSONObject = cached(_lastLatency, "/latency-stats")

    /** GET /sysinfo (ab Dongle-4, aa-proxy-rs-Patch 0011): Takt, Spannungen, Last, Temperatur, RAM, WLAN. */
    fun sysinfo(): JSONObject = cached(_lastSysinfo, "/sysinfo")

    /**
     * Liest Latenz und Systemwerte nur, wenn der letzte Versuch (von irgendwem) aelter als [maxAgeMs] ist.
     * Laeuft die Dongle-Seite live (alle 10 s), fragt ein Aufrufer mit 12 s also nie zusaetzlich.
     */
    fun refreshIfStale(maxAgeMs: Long) {
        val now = System.currentTimeMillis()
        if (now - _lastLatency.value.tried > maxAgeMs) runCatching { latency() }
        if (now - _lastSysinfo.value.tried > maxAgeMs) runCatching { sysinfo() }
    }

    /** Dev-Modus der Dongle-Seite: Kanalwort aus GET /version "image" (dongle-<n>-<datum> <kanal> <sha>),
     *  sonst der in der App gewählte Dongle-Kanal. */
    fun isDev(versionJson: String?): Boolean {
        val img = runCatching { JSONObject(versionJson ?: "").optString("image") }.getOrDefault("")
        val k = img.split(' ').getOrNull(1)
        return if (!k.isNullOrEmpty()) k == "dev" else de.mib2mods.aafahrzeug.core.Prefs.dongleChannel == "dev"
    }

    /** Kurze Textzeilen aus /sysinfo für die Anzeige (Name to Wert). */
    fun sysLines(s: JSONObject): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        s.optJSONObject("cpu")?.let { c ->
            val cur = c.optLong("cur_mhz", -1); val max = c.optLong("max_mhz", -1); val hw = c.optLong("hw_max_mhz", -1)
            if (cur >= 0) out += "CPU-Takt" to "$cur / $max MHz" + (if (hw > 0 && hw != max) " (HW max $hw)" else "") + " · ${c.optString("governor")}"
            if (c.has("load_pct")) out += "CPU-Last" to "%.0f %% gesamt · aa-proxy %.1f %%".format(c.optDouble("load_pct"), c.optDouble("aa_proxy_pct", 0.0)) +
                (c.optString("loadavg").takeIf { it.isNotEmpty() }?.let { " · load $it" } ?: "")
            c.optJSONArray("idle_states")?.let { a ->
                val deep = (0 until a.length()).map { a.getJSONObject(it) }.filter { it.optString("name") != "WFI" }
                if (deep.isNotEmpty()) out += "CPU-Tiefschlaf" to deep.joinToString { "${it.optString("name")} " + if (it.optBoolean("disabled")) "aus" else "an" }
            }
        }
        s.optJSONArray("regulators")?.let { a ->
            val r = (0 until a.length()).map { a.getJSONObject(it) }
            val arm = r.filter { it.optString("name").contains("arm", true) || it.optString("name").contains("cpu", true) }
            val show = if (arm.isNotEmpty()) arm else r.take(3)
            if (show.isNotEmpty()) out += "Spannung" to show.joinToString { "${it.optString("name")} %.0f mV".format(it.optDouble("mv")) }
        }
        s.optJSONArray("thermal")?.let { a ->
            if (a.length() > 0) out += "Temperatur" to (0 until a.length()).joinToString { a.getJSONObject(it).let { t -> "%.1f °C".format(t.optDouble("c")) + " (${t.optString("type")})" } }
        }
        s.optJSONObject("memory")?.let { m ->
            if (m.has("total_kb")) out += "RAM" to "%d / %d MB frei · aa-proxy %d MB".format(m.optLong("available_kb") / 1024, m.optLong("total_kb") / 1024, m.optLong("aa_proxy_rss_kb") / 1024)
        }
        if (s.has("uptime_s")) s.optLong("uptime_s").let { u -> out += "Laufzeit" to "%d:%02d:%02d h".format(u / 3600, u / 60 % 60, u % 60) }
        s.optJSONObject("wifi")?.let { w ->
            if (w.has("channel")) out += "WLAN" to "${w.optString("band")} Kanal ${w.optInt("channel")} · Breite ${w.optString("width", "?")}" +
                (w.optString("txpower").takeIf { it.isNotEmpty() }?.let { " · $it" } ?: "")
            w.optJSONArray("stations")?.let { a ->
                for (i in 0 until a.length()) {
                    val st = a.getJSONObject(i)
                    out += "Handy-Funk" to "%d dBm · TX %s · RX %s · Retries %d, Fehler %d".format(
                        st.optInt("signal_dbm"), st.optString("tx_bitrate", "?"), st.optString("rx_bitrate", "?"),
                        st.optLong("tx_retries"), st.optLong("tx_failed"))
                }
            }
        }
        if (s.has("dhd_idletime")) out += "SDIO-Schlaf (dhd_idletime)" to s.optString("dhd_idletime") + if (s.optString("dhd_idletime") == "0") " (aus)" else ""
        return out
    }

    /** Sets one key; [raw] is a JSON literal (true, 25, "text"). */
    fun set(key: String, raw: String): Boolean {
        val r = call("POST", "/config-entry", DongleHttp.configEntry(key, raw))
        AppLog.log("Dongle: $key = $raw -> HTTP ${r.status}")
        return r.ok()
    }

    /** Applies a profile, returns a short result text. */
    fun apply(profile: Map<String, String>): String {
        val failed = profile.filter { (k, v) -> !runCatching { set(k, v) }.getOrDefault(false) }.keys
        return if (failed.isEmpty()) "${profile.size} Werte gesetzt, gilt nach Dongle-Neustart" else "Fehler bei: ${failed.joinToString()}"
    }

    fun reboot(): Boolean = runCatching { call("POST", "/reboot").ok() }.getOrDefault(false)

    /** JSON literal for a value typed in the UI, based on the current value's type. */
    fun literal(current: Any?, typed: String): String = when (current) {
        is Boolean -> if (typed.trim().lowercase() in listOf("true", "1", "an", "ja")) "true" else "false"
        is Number -> typed.trim().toLongOrNull()?.toString() ?: throw IllegalArgumentException("Zahl erwartet: $typed")
        else -> DongleHttp.jsonString(typed)
    }
}
