package de.mib2mods.aafahrzeug.link

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import de.mib2mods.aafahrzeug.RadioFiles
import de.mib2mods.aafahrzeug.WsLink
import de.mib2mods.aafahrzeug.core.AppLog
import de.mib2mods.aafahrzeug.core.Prefs
import java.io.IOException
import java.net.Inet4Address
import java.net.SocketTimeoutException

/**
 * Einziger Weg zum Radio: der Tunnel im Android-Auto-Datenstrom ueber den
 * Wireless-AA-Dongle (aa-proxy-rs mit WASM-Hook mib2link, Radio AndroidAuto
 * RC43+ mit link=1). Der fruehere Direktweg zu aaappd ueber Bluetooth-PAN
 * oder ein gemeinsames WLAN ist seit 1.0 entfernt.
 *
 * Dongle-Suche (automatisch, keine Eingabe noetig): Kandidaten in dieser
 * Reihenfolge, der erste, dessen WebSocket /ws auf "?" mit "ok ..." antwortet,
 * gewinnt:
 *   1. manuelle Adresse (nur wenn gesetzt, Werkzeuge > Verbindung)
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
    @Synchronized
    @Throws(IOException::class)
    private fun conn(): WsLink {
        val n = wifi()
        if (n == null) {
            drop(); host = "-"
            throw IOException("kein WLAN: Android Auto laeuft nicht ueber den Dongle (Kabel?)")
        }
        if (!LinkManager.aaConnected) throw IOException("Android Auto ist nicht verbunden: keine Verbindung zum Radio")
        ws?.let { return it }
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
            else "kein Dongle im WLAN gefunden (aa-proxy-rs Webserver auf Port 80?)"
        )
    }

    /**
     * Eine rohe Anfrage an den Hook ("?", "get", "b:<base64>" oder
     * "key=value"), fuer RadioFiles. Wirft bei Netzfehlern und Timeouts.
     */
    @Synchronized
    @Throws(IOException::class)
    fun raw(payload: String): String {
        try {
            val r = conn().request(TOPIC, payload, 4000)
            lastOk = System.currentTimeMillis()
            if (r.startsWith("ok")) lastAa = r.contains(" aa=1")
            return r
        } catch (e: SocketTimeoutException) {
            drop()
            throw IOException("Hook mib2link antwortet nicht (nicht installiert?)")
        } catch (e: IOException) {
            drop(); status = e.message ?: "Fehler"
            throw e
        } catch (e: RuntimeException) {
            drop()
            throw IOException(e.toString())
        }
    }

    private var files: RadioFiles? = null

    /** Dateizugriff auf die SD-Karte im Radio ueber diesen Dongle (RC43+, Hook 0.2). */
    @Synchronized
    fun files(): RadioFiles = files ?: RadioFiles { raw(it) }.also { files = it }

    /** Prueft den Tunnel mit "?" (Statusfrage an den Hook, geht nicht ans Radio). */
    fun probe(): Boolean = try {
        val r = raw("?")
        hookInfo = r
        status = when {
            r.contains(" aa=1") -> "Tunnel aktiv"
            r.startsWith("ok") -> "Dongle bereit, Android Auto laeuft nicht ueber den Dongle"
            else -> "Dongle meldet: $r"
        }
        r.contains(" aa=1")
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
            status = if (r.contains(" aa=1")) "Tunnel aktiv" else "Dongle bereit, Android Auto laeuft nicht ueber den Dongle"
            r.contains(" aa=1")
        } else {
            failed++; status = "Dongle lehnt ab: $r"; false
        }
    } catch (e: IOException) {
        failed++; status = e.message ?: "Fehler"; false
    }
}
