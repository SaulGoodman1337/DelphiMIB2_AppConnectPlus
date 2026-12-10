package de.mib2mods.aafahrzeug.link

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import de.mib2mods.aafahrzeug.DirectTransport
import de.mib2mods.aafahrzeug.RadioFinder
import de.mib2mods.aafahrzeug.RadioFiles
import de.mib2mods.aafahrzeug.WsLink
import de.mib2mods.aafahrzeug.core.AppLog
import de.mib2mods.aafahrzeug.core.Prefs
import java.io.FileNotFoundException
import java.io.IOException
import java.net.Inet4Address
import java.net.SocketTimeoutException

/**
 * Wege zum Radio (ab 1.0.2 zwei, automatische Auswahl):
 *
 * 1. WLAN direkt (bevorzugt): Ist das Radio Client im aa-proxy-WLAN (gleiches
 *    Netz wie das Handy) und laeuft dort aaappd v3 (Karte: Schalter
 *    WLAN_DIREKT), liest die App ueber den Tunnel ram/aaapp/wlan.txt mit der
 *    Radio-Adresse, prueft per TCP 7315 ("P"-Ping -> "aaappd 3") und schickt
 *    danach alle Anfragen direkt (DirectTransport, gleiches Dateiprotokoll).
 *    Jeder Fehler auf dem Direktweg schaltet sofort auf den Tunnel zurueck;
 *    alle 30 s wird der Direktweg erneut versucht.
 * 2. Tunnel (Rueckfall, immer vorhanden): im Android-Auto-Datenstrom ueber den
 * Wireless-AA-Dongle (aa-proxy-rs mit WASM-Hook mib2link, Radio AndroidAuto
 * RC43+ mit link=1). Der fruehere Direktweg zu aaappd ueber Bluetooth-PAN
 * oder ein gemeinsames WLAN ist seit 1.0 entfernt.
 *
 * Dongle-Suche (automatisch, keine Eingabe noetig): Kandidaten in dieser
 * Reihenfolge, der erste, dessen WebSocket /ws auf "?" mit "ok ..." antwortet,
 * gewinnt:
 *   1. manuelle Adresse (nur wenn gesetzt, Tools > Verbindung)
 *   2. zuletzt gefundene Adresse
 *   3. Default-Gateway des WLANs (aa-proxy-rs: 10.0.0.1)
 *   4. DHCP-Server des WLANs (Access Point ohne Default-Route, ab Android 11)
 *   5. .1 im eigenen /24-Netz, dann bekannte Standards 10.0.0.1, 192.168.4.1
 * Antwortet nur der WebSocket, aber nicht der Hook, meldet die App "Hook fehlt".
 *
 * Alle Aufrufe blockieren und gehoeren auf einen Arbeitsthread.
 */
class DongleLink private constructor(private val app: Context) {
    companion object {
        const val TOPIC = "mib2link"
        @Volatile private var instance: DongleLink? = null

        @JvmStatic
        fun get(c: Context): DongleLink =
            instance ?: synchronized(this) { instance ?: DongleLink(c.applicationContext).also { instance = it } }
    }

    private var ws: WsLink? = null
    private var wsHost: String? = null
    @Volatile private var status = "noch nicht benutzt"
    @Volatile private var host = "-"
    @Volatile var hookInfo = ""
        private set
    @Volatile private var lastOk = 0L
    @Volatile private var lastAa = false
    @Volatile var sent = 0
        private set
    @Volatile var failed = 0
        private set

    fun status(): String = status
    fun host(): String = host
    fun online(): Boolean = System.currentTimeMillis() - lastOk < 15000
    /** Letzte Hook-Antwort meldete aa=1: Android-Auto-Daten fliessen durch den Dongle. */
    fun tunnel(): Boolean = online() && lastAa
    fun describe(): String = "$status (Dongle $host, gesendet $sent, Fehler $failed)"

    private fun wifi(): Network? {
        val cm = app.getSystemService(ConnectivityManager::class.java) ?: return null
        @Suppress("DEPRECATION")
        for (n in cm.allNetworks) {
            val c = cm.getNetworkCapabilities(n) ?: continue
            if (c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return n
        }
        return null
    }

    internal fun candidates(n: Network): List<String> {
        val out = LinkedHashSet<String>()
        Prefs.dongle.takeIf { it.isNotEmpty() }?.let { return listOf(it) }
        Prefs.lastDongle.takeIf { it.isNotEmpty() }?.let { out += it }
        val cm = app.getSystemService(ConnectivityManager::class.java)
        val lp: LinkProperties? = cm?.getLinkProperties(n)
        if (lp != null) {
            for (r in lp.routes) if (r.isDefaultRoute && r.gateway is Inet4Address) out += r.gateway!!.hostAddress!!
            if (Build.VERSION.SDK_INT >= 30) lp.dhcpServerAddress?.hostAddress?.let { out += it }
            for (a in lp.linkAddresses) {
                val ad = a.address
                if (ad is Inet4Address) {
                    val b = ad.address
                    out += "${b[0].toInt() and 255}.${b[1].toInt() and 255}.${b[2].toInt() and 255}.1"
                }
            }
        }
        out += "10.0.0.1"
        out += "192.168.4.1"
        return out.toList()
    }

    @Synchronized
    private fun drop() {
        ws?.close()
        ws = null
    }

    private fun open(t: String, n: Network, timeout: Int): WsLink {
        val colon = t.lastIndexOf(':')
        val h = if (colon > 0) t.substring(0, colon) else t
        val port = if (colon > 0) t.substring(colon + 1).toInt() else 80
        return WsLink(h, port, "/ws", timeout) { s -> n.bindSocket(s) }
    }

    /** Sucht den Dongle (siehe Klassenkommentar) und haelt die Verbindung offen. */
    /** Rueckverbindung des Dongles (aa-proxy-rs reverse bridge, Handy-Port 9998), siehe ReverseBridge. */
    private val bridge: de.mib2mods.aafahrzeug.ReverseBridge = de.mib2mods.aafahrzeug.ReverseBridge.get()

    fun bridgeStatus(): String = bridge.status()

    /**
     * Weg 0 (ab 1.0.29, bevorzugt): Der Dongle verbindet sich selbst zum Handy (Port 9998) und
     * reicht die Verbindung an seinen Webserver weiter. Funktioniert auch, wenn Android Auto das
     * Dongle-WLAN fuer sich allein angefordert hat (WifiNetworkSpecifier) und die App dort keine
     * eigenen Verbindungen aufbauen darf.
     */
    private fun viaBridge(waitMs: Long): WsLink? {
        for (i in 0 until 3) {
            val sock = bridge.take(if (i == 0) waitMs else 1500) ?: return null
            val addr = sock.inetAddress?.hostAddress ?: "Dongle"
            var w: WsLink? = null
            try {
                w = WsLink(sock, addr, "/ws", 3000)
                val r = w.request(TOPIC, "?", 3000)
                if (r.startsWith("ok") || r.startsWith("err")) {
                    ws = w; wsHost = "bridge"; host = "$addr (Rueckverbindung 9998)"
                    if (Prefs.lastDongle != "bridge") {
                        AppLog.log("Dongle ueber Rueckverbindung 9998 erreicht: $addr ($r)")
                    }
                    hookInfo = r
                    return w
                }
                w.close()
            } catch (e: SocketTimeoutException) {
                w?.close()
                host = "$addr (Rueckverbindung)"
                if (w != null) throw IOException("Dongle $addr ueber Rueckverbindung erreicht, aber der Hook mib2link antwortet nicht (mitm aus oder Hook nicht geladen?)")
            } catch (e: Exception) {
                try { w?.close() ?: sock.close() } catch (_: Exception) { }
                AppLog.log("Rueckverbindung 9998: ${e.javaClass.simpleName} ${e.message}")
            }
        }
        return null
    }

    @Synchronized
    @Throws(IOException::class)
    private fun conn(): WsLink {
        if (!LinkManager.aaConnected) throw IOException("Android Auto ist nicht verbunden: keine Verbindung zum Radio")
        ws?.let { return it }
        val n = wifi()
        viaBridge(if (n == null) 4000 else 600)?.let { return it }
        if (n == null) {
            drop(); host = "-"
            throw IOException("kein Dongle erreichbar: kein eigenes WLAN und keine Rueckverbindung vom Dongle (" + bridge.status() + ")")
        }
        var wsOnly: String? = null
        for (t in candidates(n)) {
            var w: WsLink? = null
            try {
                w = open(t, n, 1500)
                val r = w.request(TOPIC, "?", 1500)
                if (r.startsWith("ok") || r.startsWith("err")) {
                    ws = w; wsHost = t; host = t
                    if (Prefs.lastDongle != t) {
                        Prefs.lastDongle = t
                        AppLog.log("Dongle gefunden: $t ($r)")
                    }
                    hookInfo = r
                    return w
                }
                w.close()
            } catch (e: SocketTimeoutException) {
                w?.close()
                if (w != null) wsOnly = t     // WebSocket da, Hook schweigt
            } catch (e: Exception) {
                w?.close()
            }
        }
        host = wsOnly ?: "-"
        throw IOException(
            if (wsOnly != null) "Dongle $wsOnly gefunden, aber der Hook mib2link antwortet nicht (nicht installiert oder mitm aus?)"
            else "kein Dongle gefunden: WLAN-Suche erfolglos, Rueckverbindung: " + bridge.status()
        )
    }

    /**
     * Eine rohe Anfrage an den Hook ("?", "get", "b:<base64>" oder
     * "key=value"), fuer RadioFiles. Wirft bei Netzfehlern und Timeouts.
     */
    @Volatile private var direct: DirectTransport? = null
    @Volatile var directStatus = "noch nicht versucht"
        private set

    /** True, solange der Direktweg ueber WLAN offen ist. */
    fun isDirect(): Boolean = direct?.isOpen() == true

    /** Kurzname des aktiven Wegs fuer die Oberflaeche. */
    fun way(): String = direct?.takeIf { it.isOpen() }?.let { "WLAN direkt ${it.host}" } ?: "Tunnel"

    @Synchronized
    private fun fallback(reason: String) {
        val d = direct ?: return
        direct = null
        d.close(reason)
        files?.pollMs = 40
        directStatus = "getrennt: $reason"
        AppLog.log("WLAN direkt ${d.host} getrennt ($reason), weiter ueber den Tunnel")
    }

    /** Direktweg schliessen (Android Auto getrennt, Schalter aus). */
    fun dropDirect(reason: String) = fallback(reason)

    /** Findet aaappd ohne Tunnel: UDP-Beacon 7314 und Netzscan (ab 1.0.41), siehe RadioFinder. */
    private val finder: RadioFinder = RadioFinder(RadioFinder.BEACON_PORT).also { it.start() }
    @Volatile private var lastScan = 0L
    @Volatile var finderInfo = ""
        private set

    fun finderStatus(): String = finder.status()

    /** Eigenes Dongle-WLAN (falls die App es sieht) als a.b.c-Praefixe. */
    private fun wifiPrefixes(n: Network?): List<String> {
        if (n == null) return emptyList()
        val cm = app.getSystemService(ConnectivityManager::class.java) ?: return emptyList()
        return cm.getLinkProperties(n)?.linkAddresses?.mapNotNull { a ->
            (a.address as? Inet4Address)?.hostAddress?.let { RadioFinder.prefix(it) }
        }.orEmpty()
    }

    /** Eigene IPv4-Adressen des Handys (nie das Radio). */
    private fun ownAddresses(): List<String> = try {
        java.net.NetworkInterface.getNetworkInterfaces()?.toList().orEmpty().flatMap { ni ->
            ni.interfaceAddresses.mapNotNull { (it.address as? Inet4Address)?.hostAddress }
        }
    } catch (e: Exception) { emptyList() }

    /**
     * Versucht den Direktweg zu aaappd v3 (TCP 7315). Ab 1.0.41 braucht er den Tunnel
     * nicht mehr (Thread "Tunnel App zum Radio ohne MITM", 07.12.2026). Kandidaten:
     *   1. Beacon des Radios (UDP 7314, hoechstens 10 s alt),
     *   2. zuletzt erfolgreiche Radio-Adresse,
     *   3. ram/aaapp/wlan.txt ueber den Tunnel (nur wenn er gerade laeuft, also mit MITM),
     *   4. Netzscan Port 7315 in allen lokalen /24-Netzen (Handy-Hotspot), hoechstens alle 60 s.
     * Im Dongle-WLAN wird der Socket an dieses Netz gebunden, sonst ungebunden (Handy-Hotspot:
     * Android routet Hotspot-Clients ueber die lokale Route, Tabelle local_network).
     * Jeder Kandidat muss den Ping mit "aaappd 3" beantworten.
     */
    fun tryDirect(): String {
        if (!Prefs.wlanDirect) { dropDirect("in der App ausgeschaltet"); return "aus (Tools > Verbindung)" }
        if (isDirect()) return "aktiv"
        val n = wifi()
        val dnet = wifiPrefixes(n)
        fun binder(ip: String): DirectTransport.Binder? =
            if (n != null && RadioFinder.prefix(ip) in dnet) DirectTransport.Binder { s -> n.bindSocket(s) } else null

        val cands = LinkedHashMap<String, Pair<Int, String>>()   // ip -> (rport, Herkunft)
        for (b in finder.fresh(10000)) cands.putIfAbsent(b.ip, b.rport to "Beacon")
        Prefs.lastRadio.takeIf { it.isNotEmpty() }?.let { cands.putIfAbsent(it, RadioFinder.DEFAULT_RPORT to "zuletzt") }
        if (tunnel() && direct == null) {
            try {
                DirectTransport.WlanInfo.parse(files().readText(RadioPaths.WLAN))?.let { info ->
                    for (ip in info.ips) cands.putIfAbsent(ip, info.rport to "wlan.txt")
                }
            } catch (_: Exception) { }
        }
        connectAny(cands) { binder(it) }?.let { return it }
        val last = if (cands.isNotEmpty()) directStatus else ""

        val now = System.currentTimeMillis()
        if (now - lastScan >= 60000) {
            lastScan = now
            val prefixes = RadioFinder.localPrefixes(null)
            if (prefixes.isNotEmpty()) {
                val t0 = System.currentTimeMillis()
                val hits = RadioFinder.scan(prefixes, 1, 254, RadioFinder.DEFAULT_RPORT, 400, 32, ownAddresses()) { binder(it) }
                finderInfo = "Scan ${prefixes.joinToString(",") { "$it.0/24" }}: ${hits.size} Treffer in ${System.currentTimeMillis() - t0} ms"
                AppLog.log("WLAN direkt: $finderInfo ${hits.joinToString(",")}")
                val sc = LinkedHashMap<String, Pair<Int, String>>()
                for (ip in hits) sc[ip] = RadioFinder.DEFAULT_RPORT to "Scan"
                connectAny(sc) { binder(it) }?.let { return it }
            } else finderInfo = "kein lokales WLAN-Netz (Hotspot aus?)"
        }
        return setDirect(
            if (last.isNotEmpty()) last
            else "Radio nicht gefunden (kein Beacon, Scan: ${finderInfo.ifEmpty { "-" }}). Radio im Handy-Hotspot? Schalter WLAN_DIREKT an?"
        )
    }

    /** Verbindet den ersten Kandidaten, der "aaappd 3" meldet. Rueckgabe Status oder null. */
    private fun connectAny(cands: Map<String, Pair<Int, String>>, binder: (String) -> DirectTransport.Binder?): String? {
        val errs = ArrayList<String>()
        for ((ip, v) in cands) {
            val (rport, src) = v
            try {
                val dt = DirectTransport(ip, rport, 1500, binder(ip))
                synchronized(this) {
                    direct = dt
                    files?.pollMs = 3
                }
                Prefs.lastRadio = ip
                AppLog.log("WLAN direkt aktiv: $ip:$rport ueber $src (${dt.hello})")
                return setDirect("aktiv: $ip:$rport ($src)", quiet = true)
            } catch (e: IOException) {
                errs += "$ip ($src): ${e.message}"
            }
        }
        if (errs.isNotEmpty()) setDirect("Radio ${errs.joinToString("; ")} nicht erreichbar")
        return null
    }

    private fun setDirect(s: String, quiet: Boolean = false): String {
        if (!quiet && s != directStatus) AppLog.log("WLAN direkt: $s")
        directStatus = s
        return s
    }

    @Synchronized
    @Throws(IOException::class)
    fun raw(payload: String): String {
        direct?.let { dt ->
            if (!LinkManager.aaConnected) { fallback("Android Auto getrennt"); throw IOException("Android Auto ist nicht verbunden: keine Verbindung zum Radio") }
            if (dt.isOpen()) {
                try {
                    val r = dt.request(payload)
                    lastOk = System.currentTimeMillis()
                    lastAa = true
                    return r
                } catch (e: IOException) {
                    fallback(e.message ?: dt.closeReason())
                }
            } else fallback(dt.closeReason())
        }
        // Ab 1.0.52: Eine schon offene Verbindung kann beim Benutzen tot sein (App war eingefroren und
        // Android hat ihre Sockets beendet, oder der Dongle hat sie nach einer Pause geschlossen). Dann
        // einmal sofort mit einer frischen Verbindung wiederholen statt bis zur naechsten Statusfrage zu warten.
        // Nur fuer Anfragen, die doppelt nichts kaputt machen (Statusfrage, Lesen, Info, Liste).
        val reused = ws != null
        val r = try {
            tunnelOnce(payload)
        } catch (e: IOException) {
            if (!reused || !RetryPolicy.idempotent(payload) || !LinkManager.aaConnected) { status = e.message ?: "Fehler"; throw e }
            reconnects++
            AppLog.log("Tunnel: alte Verbindung tot (${e.message}), neuer Versuch mit frischer Verbindung")
            try { tunnelOnce(payload) } catch (e2: IOException) { status = e2.message ?: "Fehler"; throw e2 }
        }
        lastOk = System.currentTimeMillis()
        HookStatus.parse(r)?.let { track.note(it); lastAa = track.up() }
        return r
    }

    /** Antworten des Radios ueber den Tunnel (aa=0 bei stiller AA-Sitzung, siehe HookStatus). */
    private val track = HookStatus.Tracker()

    /** Neuverbindungen nach toter Verbindung (Anzeige Tools > Verbindung). */
    @Volatile var reconnects = 0
        private set

    /** Eine Anfrage ueber den Tunnel; jeder Fehler schliesst die Verbindung (naechster Aufruf verbindet neu). */
    private fun tunnelOnce(payload: String): String = try {
        conn().request(TOPIC, payload, 4000)
    } catch (e: SocketTimeoutException) {
        drop()
        throw IOException("Hook mib2link antwortet nicht (nicht installiert?)")
    } catch (e: IOException) {
        drop()
        throw e
    } catch (e: RuntimeException) {
        drop()
        throw IOException(e.toString())
    }

    /** Rueckverbindungen des Dongles kamen zuletzt an (Zeichen, dass eine AA-Sitzung ueber den Dongle laeuft). */
    fun bridgeRecent(ms: Long): Boolean = System.currentTimeMillis() - bridge.lastAccept() < ms

    private var files: RadioFiles? = null

    /** Dateizugriff auf die SD-Karte im Radio ueber diesen Dongle (RC43+, Hook 0.2). */
    @Synchronized
    fun files(): RadioFiles = files ?: RadioFiles { raw(it) }.also { files = it }

    /** Prueft den Tunnel mit "?" (Statusfrage an den Hook, geht nicht ans Radio). */
    fun probe(): Boolean = try {
        val r = raw("?")
        hookInfo = r
        // Ab 1.0.52: aa=0 heisst nur "Handy gerade still" (VW-Menue, kein Ton). Hat das Radio laenger nicht
        // geantwortet, einmal aktiv fragen (INFO, 2,5 s); antwortet es, ist der Tunnel offen.
        if (direct == null && track.needCheck()) {
            try {
                files().info(2500)
                track.radioAnswered()
                lastAa = true
            } catch (e: IOException) {
                lastAa = track.up()
            }
        }
        val h = track.last
        val up = r.contains(" direct") || lastAa
        status = when {
            r.contains(" direct") -> "WLAN direkt aktiv (${direct?.host ?: "?"})"
            h?.aa == true -> "Tunnel aktiv"
            up -> "Tunnel aktiv (Android Auto gerade still, Radio antwortet)"
            r.startsWith("ok") && h?.ready == false -> "Dongle bereit, aber keine laufende AA-Sitzung am Dongle (rd=0)"
            r.startsWith("ok") && h?.ack == false -> "Dongle bereit, Radio hat den Klartextkanal noch nicht bestaetigt (AA-Sitzung neu oder RC ohne link=1?)"
            r.startsWith("ok") -> "Dongle bereit, Radio antwortet nicht (Android Auto laeuft nicht ueber den Dongle?)"
            else -> "Dongle meldet: $r"
        }
        up
    } catch (e: IOException) {
        status = e.message ?: "Fehler"
        false
    }

    /**
     * Sendet "key=value" ans Radio. True, wenn der Hook es angenommen hat und
     * Android-Auto-Daten fliessen (aa=1).
     */
    fun send(message: String): Boolean = try {
        val r = raw(message)
        if (r.startsWith("ok")) {
            sent++
            val up = r.contains(" direct") || lastAa
            status = if (r.contains(" direct")) "WLAN direkt aktiv (${direct?.host ?: "?"})" else if (up) "Tunnel aktiv" else "Dongle bereit, Radio antwortet nicht"
            up
        } else {
            failed++; status = "Dongle lehnt ab: $r"; false
        }
    } catch (e: IOException) {
        failed++; status = e.message ?: "Fehler"; false
    }
}
