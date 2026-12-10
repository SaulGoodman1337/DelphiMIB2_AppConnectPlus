package de.mib2mods.aafahrzeug.link

import android.content.Context
import android.net.wifi.SoftApConfiguration
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import de.mib2mods.aafahrzeug.core.AppLog
import de.mib2mods.aafahrzeug.core.Prefs
import java.net.Inet4Address
import java.net.NetworkInterface

/**
 * WLAN-Aushandlung ueber den Tunnel (ab 1.0.42, Thread "Hotspot per App und WLAN ueber
 * Tunnel aushandeln", 07.12.2026).
 *
 * Ablauf, solange Android Auto verbunden ist und WLAN direkt noch nicht steht:
 *  1. WifiManager.startLocalOnlyHotspot(): Android erzeugt einen Hotspot mit zufaelliger
 *     SSID und zufaelligem Passwort (ohne Root, ohne Tethering-Recht). Er laeuft, solange
 *     die App die Reservierung haelt und der Prozess lebt.
 *  2. Zugangsdaten als Text durch den bestehenden Tunnel (Hook mib2link mit MITM oder
 *     aa-proxy-Patch plain_link):  wlanap=<id> <enc> <ssid hex> <passwort hex>
 *     link.c im Radio (RC43+) legt das unter /ramdisk/sdmods/aalink/wlanap.txt ab, die
 *     HMI-Komponente aawlan verbindet das Radio damit (DSIWLAN.requestConnectNetwork wie das
 *     VW-WLAN-Menue). Hex, damit beliebige Zeichen den Filter von link.c (druckbares ASCII,
 *     200 Bytes) passieren; die id unterscheidet Auftraege, Wiederholungen alle 20 s
 *     ignoriert das Radio.
 *  3. Danach findet RadioFinder das Radio im Hotspot-Netz (Beacon 7314 / Netzscan 7315),
 *     LinkManager schaltet auf "WLAN direkt" um.
 *
 * Fester Handy-Hotspot (ab 1.0.52, Daniel 10.12.: Stock-Pixel kann den Hotspot dauerhaft an
 * lassen): Prefs.hotspotFixed + SSID/Passwort, einmal in Tools > Verbindung eingetragen (Android
 * gibt normalen Apps die Tethering-Zugangsdaten nicht heraus). Dann kein Local-Only-Hotspot; die
 * App schickt "wlanap=f<crc> 7 <ssid hex> <pw hex> p" durch den Tunnel, das Radio verbindet und
 * behaelt das Netz in seinen bekannten Netzen. Ab dann verbindet sich das Radio bei jedem Start
 * selbst mit dem Hotspot, auch ohne Tunnel/MITM; die App sendet nur, solange WLAN direkt fehlt.
 *
 * Protokolliert (debug.log): Start/Fehler des Hotspots, SSID, Sicherheitstyp, Band laut
 * SoftApConfiguration (toString, Passwort ausgeblendet), Schnittstelle + Adresse des Hotspots,
 * jede Sendung und den Status des Radios (ram/aaapp/wlanap.txt).
 */
object WlanAuto {
    @Volatile var status = "aus"
        private set
    @Volatile private var reservation: WifiManager.LocalOnlyHotspotReservation? = null
    @Volatile private var starting = false
    @Volatile private var ssid = ""
    @Volatile private var psk = ""
    @Volatile private var enc = 7
    @Volatile private var id = ""
    private var lastSend = 0L
    private var sends = 0
    private var lastRadioState = ""
    private var failCount = 0
    private var nextStart = 0L

    /** Hotspot aktiv (Reservierung gehalten). */
    val active: Boolean get() = reservation != null

    /** Alle 5 s aus LinkManager (nur solange Android Auto verbunden ist). */
    fun tick(app: Context, d: DongleLink) {
        if (!Prefs.wlanAuto || !Prefs.wlanDirect) {
            if (active || starting) stop("in der App ausgeschaltet")
            status = "aus (Tools > Verbindung)"
            return
        }
        val now = System.currentTimeMillis()
        if (Prefs.hotspotFixed && Prefs.hotspotSsid.isNotEmpty()) { fixed(d, now); return }
        if (reservation == null) {
            if (d.isDirect()) { status = "nicht noetig (WLAN direkt steht schon)"; return }
            if (!starting && now >= nextStart) start(app)
            return
        }
        if (d.isDirect()) {
            radioState(d)
            status = "WLAN direkt ueber App-Hotspot '$ssid' aktiv"
            return
        }
        if (!d.tunnel()) {
            status = "Hotspot '$ssid' an, warte auf Tunnel (MITM-Hook oder plain_link) fuer die Zugangsdaten"
            return
        }
        radioState(d)
        if (now - lastSend >= 20000 && sends < 30) {
            val msg = message()
            if (msg == null) { status = "SSID/Passwort zu lang fuer den Tunnel (max. 200 Zeichen)"; return }
            val ok = d.send(msg)
            lastSend = now; sends++
            AppLog.log("WLAN auto: Zugangsdaten an Radio gesendet (Auftrag $id, Versuch $sends, ${if (ok) "angenommen" else "nicht angenommen: " + d.status()})")
            status = "Zugangsdaten gesendet ($sends×), warte auf Radio"
        }
    }

    private var lastTether = ""
    private var fixedSession = ""

    /** Fester Handy-Hotspot: Zugangsdaten ans Radio, solange WLAN direkt fehlt. */
    private fun fixed(d: DongleLink, now: Long) {
        if (active || starting) stop("fester Handy-Hotspot gewaehlt")
        val fs = Prefs.hotspotSsid
        val fp = Prefs.hotspotPsk
        val t = apInterfaces()
        if (t != lastTether) { lastTether = t; AppLog.log("WLAN fest: Hotspot-Schnittstellen am Handy: $t") }
        if (d.isDirect()) {
            radioState(d)
            status = "WLAN direkt ueber festen Hotspot '$fs' aktiv"
            return
        }
        if (!d.tunnel()) {
            status = "fester Hotspot '$fs': Radio verbindet sich selbst, wenn es das Netz schon kennt (Hotspot an? ${t}); erstes Mal braucht den Tunnel"
            return
        }
        radioState(d)
        if (now - lastSend >= 20000 && sends < 30) {
            // je AA-Sitzung eine neue id: gab das Radio in einer Sitzung auf (Hotspot war aus), versucht es die naechste wieder
            if (sends == 0) fixedSession = java.lang.Long.toString(now / 1000 % 46656, 36)
            val fid = fixedId(fs, fp) + fixedSession
            val msg = build(fid, if (fp.isEmpty()) 1 else 7, fs, fp, true)
            if (msg == null) { status = "SSID/Passwort zu lang fuer den Tunnel (max. 200 Zeichen)"; return }
            val ok = d.send(msg)
            lastSend = now; sends++
            AppLog.log("WLAN fest: Zugangsdaten '$fs' (Passwort ${fp.length} Zeichen) an Radio gesendet (Auftrag $fid, Versuch $sends, ${if (ok) "angenommen" else "nicht angenommen: " + d.status()})")
            status = "fester Hotspot '$fs': Zugangsdaten gesendet ($sends×), warte auf Radio"
        }
    }

    /** Feste id je SSID/Passwort: das Radio verbindet einmal pro Start, Wiederholungen ignoriert es. */
    @JvmStatic
    internal fun fixedId(s: String, p: String): String {
        val c = java.util.zip.CRC32(); c.update("$s\n$p".toByteArray(Charsets.UTF_8))
        return "f" + java.lang.Long.toString(c.value, 36)
    }

    /** Auftragstext, oder null wenn zu lang. */
    internal fun message(): String? = build(id, enc, ssid, psk)

    @JvmStatic
    internal fun build(id: String, enc: Int, ssid: String, psk: String, fixed: Boolean = false): String? {
        val m = "wlanap=$id $enc ${hex(ssid)} ${if (psk.isEmpty()) "-" else hex(psk)}${if (fixed) " p" else ""}"
        return if (m.length <= 200) m else null
    }

    @JvmStatic
    internal fun hex(s: String): String = s.toByteArray(Charsets.UTF_8).joinToString("") { "%02x".format(it.toInt() and 0xff) }

    /** Status der HMI-Komponente aawlan (ram/aaapp/wlanap.txt), Aenderungen ins Log. */
    private fun radioState(d: DongleLink) {
        val t = try { d.files().readText("ram/aaapp/wlanap.txt") } catch (e: Exception) { return }
        val m = t.lines().mapNotNull { l -> l.indexOf('=').takeIf { it > 0 }?.let { l.substring(0, it) to l.substring(it + 1) } }.toMap()
        val s = "${m["id"]} ${m["state"]} ${m["res"]} ${m["text"]}"
        if (s != lastRadioState) {
            lastRadioState = s
            AppLog.log("WLAN auto: Radio meldet Auftrag ${m["id"]}: ${m["state"]} (res=${m["res"]}, ${m["text"]})")
        }
    }

    private fun start(app: Context) {
        val wm = app.applicationContext.getSystemService(WifiManager::class.java) ?: return
        starting = true
        status = "Hotspot wird gestartet"
        AppLog.log("WLAN auto: starte Local-Only-Hotspot")
        try {
            wm.startLocalOnlyHotspot(object : WifiManager.LocalOnlyHotspotCallback() {
                override fun onStarted(r: WifiManager.LocalOnlyHotspotReservation) {
                    starting = false
                    failCount = 0
                    reservation = r
                    readConfig(r)
                    id = java.lang.Long.toString(System.currentTimeMillis() % 2176782336L, 36)
                    sends = 0; lastSend = 0; lastRadioState = ""
                    status = "Hotspot '$ssid' an"
                    AppLog.log("WLAN auto: Hotspot an, SSID '$ssid', Passwort ${psk.length} Zeichen, Auftrag $id, ${apInterfaces()}")
                }

                override fun onStopped() {
                    starting = false
                    reservation = null
                    status = "Hotspot vom System beendet"
                    AppLog.log("WLAN auto: Hotspot vom System beendet (onStopped)")
                    nextStart = System.currentTimeMillis() + 15000
                }

                override fun onFailed(reason: Int) {
                    starting = false
                    reservation = null
                    failCount++
                    val why = when (reason) {
                        ERROR_NO_CHANNEL -> "kein Kanal frei (ERROR_NO_CHANNEL)"
                        ERROR_GENERIC -> "allgemeiner Fehler (ERROR_GENERIC)"
                        ERROR_INCOMPATIBLE_MODE -> "unvertraeglicher Modus (ERROR_INCOMPATIBLE_MODE: Tethering-Hotspot an oder App nicht im Vordergrund)"
                        ERROR_TETHERING_DISALLOWED -> "Tethering per Richtlinie verboten (ERROR_TETHERING_DISALLOWED)"
                        else -> "Fehler $reason"
                    }
                    status = "Hotspot-Start fehlgeschlagen: $why" +
                        if (reason == ERROR_INCOMPATIBLE_MODE) ". Läuft der normale Handy-Hotspot? Dann in Tools > Verbindung „Fester Handy-Hotspot“ einschalten und Name/Passwort eintragen." else ""
                    AppLog.log("WLAN auto: Hotspot-Start fehlgeschlagen: $why (Versuch $failCount)")
                    nextStart = System.currentTimeMillis() + minOf(300000L, 15000L * failCount)
                }
            }, Handler(Looper.getMainLooper()))
        } catch (e: SecurityException) {
            starting = false; failCount++
            status = "keine Berechtigung: ${e.message} (Standort an? Geraete in der Naehe erlaubt?)"
            AppLog.log("WLAN auto: Hotspot-Start verweigert: ${e.message}")
            nextStart = System.currentTimeMillis() + 60000
        } catch (e: Exception) {
            starting = false; failCount++
            status = "Hotspot-Start: ${e.javaClass.simpleName} ${e.message}"
            AppLog.log("WLAN auto: Hotspot-Start Ausnahme ${e.javaClass.simpleName}: ${e.message}")
            nextStart = System.currentTimeMillis() + 60000
        }
    }

    @Suppress("DEPRECATION")
    private fun readConfig(r: WifiManager.LocalOnlyHotspotReservation) {
        if (Build.VERSION.SDK_INT >= 30) {
            val c: SoftApConfiguration = r.softApConfiguration
            ssid = if (Build.VERSION.SDK_INT >= 33) c.wifiSsid?.let { unquote(it.toString()) } ?: (c.ssid ?: "") else c.ssid ?: ""
            psk = c.passphrase ?: ""
            // SoftApConfiguration.SECURITY_TYPE_*: 0 offen, 1 WPA2-PSK, 2 WPA3-SAE-Uebergang, 3 WPA3-SAE
            val sec = c.securityType
            enc = if (psk.isEmpty()) 1 else 7
            AppLog.log("WLAN auto: Sicherheit ${secName(sec)}${if (sec == 3) " (WPA3 only: das Radio kann nur WPA2, Verbindung wird scheitern)" else ""}, an Radio enc=$enc (CM_WPA2_AES_CCMP)")
            AppLog.log("WLAN auto: SoftApConfiguration ${c.toString().replace(psk.ifEmpty { "\u0000" }, "***")}")
            bandInfo(c)
        } else {
            val w = r.wifiConfiguration
            ssid = unquote(w?.SSID ?: "")
            psk = unquote(w?.preSharedKey ?: "")
            enc = if (psk.isEmpty()) 1 else 7
            AppLog.log("WLAN auto: (Android < 11) WifiConfiguration SSID '$ssid'")
        }
    }

    /** Band/Kanal: oeffentlich gibt es keinen Getter (getBand/getChannels sind System-API), also per Reflexion versuchen. */
    private fun bandInfo(c: SoftApConfiguration) {
        val out = ArrayList<String>()
        for (m in listOf("getBand", "getChannel", "getChannels")) {
            try {
                val v = c.javaClass.getMethod(m).invoke(c)
                out += "$m=${v}${if (m == "getBand" && v is Int) " (" + bandName(v) + ")" else ""}"
            } catch (e: Throwable) {
                out += "$m=nicht lesbar (${e.javaClass.simpleName})"
            }
        }
        AppLog.log("WLAN auto: Band laut Konfiguration: ${out.joinToString(", ")}")
    }

    private fun bandName(b: Int): String {
        val l = ArrayList<String>()
        if (b and 1 != 0) l += "2,4 GHz"
        if (b and 2 != 0) l += "5 GHz"
        if (b and 4 != 0) l += "6 GHz"
        if (b and 8 != 0) l += "60 GHz"
        return if (l.isEmpty()) "?" else l.joinToString("+")
    }

    private fun secName(s: Int) = when (s) {
        0 -> "offen"; 1 -> "WPA2-PSK"; 2 -> "WPA3-SAE-Uebergang (WPA2 geht)"; 3 -> "WPA3-SAE"; else -> "Typ $s"
    }

    private fun unquote(s: String) = if (s.length >= 2 && s.startsWith("\"") && s.endsWith("\"")) s.substring(1, s.length - 1) else s

    /** Schnittstellen, die nach Hotspot aussehen (ap*, swlan*, wlan1..), mit IPv4. */
    private fun apInterfaces(): String = try {
        NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            .filter { it.isUp && (it.name.startsWith("ap") || it.name.startsWith("swlan") || it.name.startsWith("wlan") || it.name.startsWith("rndis")) }
            .joinToString("; ") { ni -> ni.name + " " + ni.interfaceAddresses.mapNotNull { a -> (a.address as? Inet4Address)?.hostAddress?.let { "$it/${a.networkPrefixLength}" } }.joinToString(",") }
            .ifEmpty { "keine Hotspot-Schnittstelle sichtbar" }
    } catch (e: Exception) { "Schnittstellen nicht lesbar" }

    /** Hotspot freigeben (Android Auto getrennt, Schalter aus). */
    fun stop(reason: String) {
        val r = reservation
        reservation = null
        starting = false
        nextStart = 0; failCount = 0
        sends = 0; lastSend = 0
        if (r != null) {
            try { r.close() } catch (_: Exception) { }
            AppLog.log("WLAN auto: Hotspot '$ssid' beendet ($reason)")
        }
        status = "aus ($reason)"
    }
}
