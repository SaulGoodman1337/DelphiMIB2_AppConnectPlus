package de.mib2mods.aafahrzeug.link

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.car.app.connection.CarConnection
import de.mib2mods.aafahrzeug.core.AppLog
import de.mib2mods.aafahrzeug.core.Prefs
import de.mib2mods.aafahrzeug.data.DataHub
import de.mib2mods.aafahrzeug.data.RadioValues
import de.mib2mods.aafahrzeug.flash.FlashState
import de.mib2mods.aafahrzeug.update.UpdateCheck
import de.mib2mods.aafahrzeug.update.UpdateLogic
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import java.io.FileNotFoundException
import java.util.concurrent.atomic.AtomicInteger

/** Zustand der Verbindung zum Radio, fuer UI und Android-Auto-Seiten. */
data class LinkState(
    /** Android Auto ist verbunden (CarConnection: PROJECTION). */
    val aa: Boolean = false,
    val searching: Boolean = false,
    /** Hook antwortet und meldet aa=1: Daten zum Radio moeglich. */
    val tunnel: Boolean = false,
    val dongle: String = "-",
    val status: String = "Warte auf Android Auto",
    val hook: String = "",
    val radio: String = "",
    val card: String = "",
    val lastValues: Long = 0,
    /** Aktiver Weg zum Radio: "Tunnel" oder "WLAN direkt <ip>". */
    val way: String = "Tunnel",
    /** Stand der WLAN-Direktverbindung (Text fuer Werkzeuge). */
    val direct: String = "",
)

/**
 * Verbindungsverwaltung. Grundsatz (Daniel, 2026-12-02): die App baut die
 * Verbindung nur auf, solange Android Auto verbunden ist. CarConnection meldet
 * das (Typ PROJECTION, auch bei Wireless AA ueber den Dongle). Dann:
 *   - alle 5 s zuerst WLAN direkt versuchen (ab 1.0.41 ohne Tunnel: UDP-Beacon
 *     des Radios, letzte Adresse, Netzscan im Handy-Hotspot), dann Statusfrage
 *     (DongleLink.probe: direkt zum Radio oder an den Hook, Dongle-Suche automatisch);
 *   - beim ersten aktiven Tunnel einmal Radio-Info und VERSION.txt lesen,
 *     danach SD-Update-Pruefung (UpdateCheck.checkSd, im Hintergrund);
 *   - solange jemand Werte braucht (Dashboard, Werte-Seite: [acquire]),
 *     alle 2 s die Wertedateien im RAM des Radios lesen.
 * Waehrend ein Paket auf die Karte geht, ruhen Statusfrage und Werte, damit
 * der Flash die ganze Tunnel-Bandbreite bekommt.
 */
object LinkManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(LinkState())
    val state: StateFlow<LinkState> = _state
    private val users = AtomicInteger(0)
    private var loop: Job? = null
    private lateinit var app: Context
    @Volatile private var infoRead = false

    /** Verbindung auch ohne erkannte Android-Auto-Verbindung versuchen (Werkzeuge > Verbindung). */
    var force: Boolean
        get() = Prefs.sp.getBoolean("link_force", false)
        set(v) {
            Prefs.sp.edit().putBoolean("link_force", v).apply(); evaluate()
        }

    @Volatile private var aaType = CarConnection.CONNECTION_TYPE_NOT_CONNECTED

    fun init(c: Context) {
        app = c.applicationContext
        Handler(Looper.getMainLooper()).post {
            CarConnection(app).type.observeForever { t ->
                aaType = t ?: CarConnection.CONNECTION_TYPE_NOT_CONNECTED
                AppLog.log("Android Auto: " + when (aaType) {
                    CarConnection.CONNECTION_TYPE_PROJECTION -> "verbunden"
                    CarConnection.CONNECTION_TYPE_NATIVE -> "Automotive"
                    else -> "getrennt"
                })
                evaluate()
            }
        }
    }

    val aaConnected: Boolean get() = aaType == CarConnection.CONNECTION_TYPE_PROJECTION || force

    @Synchronized
    private fun evaluate() {
        val on = aaConnected
        _state.update { it.copy(aa = aaType == CarConnection.CONNECTION_TYPE_PROJECTION) }
        beaconLock(on)
        if (on && loop?.isActive != true) {
            loop = scope.launch { run() }
        } else if (!on) {
            loop?.cancel(); loop = null
            infoRead = false
            openSeen = false
            UpdateCheck.resetSd()
            if (::app.isInitialized) DongleLink.get(app).dropDirect("Android Auto getrennt")
            WlanAuto.stop("Android Auto getrennt")
            _state.update { it.copy(tunnel = false, searching = false, status = "Warte auf Android Auto") }
        }
    }

    private var mlock: android.net.wifi.WifiManager.MulticastLock? = null

    /**
     * Im Dongle-WLAN (Handy ist dort Client) filtert der WLAN-Chip im Stromsparmodus
     * Broadcasts; der MulticastLock laesst den Beacon des Radios durch. Nur solange
     * Android Auto verbunden ist. Im Handy-Hotspot (Handy = Access Point) nicht noetig.
     */
    private fun beaconLock(on: Boolean) {
        if (!::app.isInitialized) return
        try {
            if (on && mlock == null) {
                val wm = app.getSystemService(android.net.wifi.WifiManager::class.java) ?: return
                mlock = wm.createMulticastLock("acp-radio-beacon").apply { setReferenceCounted(false); acquire() }
            } else if (!on) {
                mlock?.release(); mlock = null
            }
        } catch (e: Exception) {
            AppLog.log("MulticastLock: ${e.message}")
        }
    }

    /** Werte-Abruf an (Zaehler); jeder acquire braucht ein release. */
    fun acquire() {
        users.incrementAndGet()
    }

    fun release() {
        if (users.decrementAndGet() < 0) users.set(0)
    }

    /** Sofort neu pruefen (Knopf "Verbindung pruefen"). */
    fun refresh() {
        infoRead = false
        scope.launch { probeOnce() }
    }

    private fun probeOnce() {
        val d = DongleLink.get(app)
        _state.update { it.copy(searching = !it.tunnel) }
        val ok = d.probe()
        _state.update { it.copy(tunnel = ok, searching = false, dongle = d.host(), status = d.status(), hook = d.hookInfo, way = d.way(), direct = d.directStatus) }
        if (ok && !infoRead) readInfo(d)
    }

    private fun tryDirect() {
        val d = DongleLink.get(app)
        if (d.isDirect() && Prefs.wlanDirect) return
        try { d.tryDirect() } catch (e: Exception) { AppLog.log("WLAN direkt: ${e.javaClass.simpleName} ${e.message}") }
        _state.update { it.copy(way = d.way(), direct = d.directStatus, status = d.status()) }
    }

    /** Sofort neu versuchen (Schalter in Werkzeuge). */
    fun retryDirect() {
        scope.launch { tryDirect() }
    }

    private fun readInfo(d: DongleLink) {
        try {
            val f = d.files()
            val info = f.info()
            val verTxt = try { f.readText(RadioPaths.VERSION) } catch (e: FileNotFoundException) { null }
            // Paketstand (SD-n) und AA-Variante getrennt anzeigen; laufende Variante aus dem RAM des Radios
            val running = try { f.readText("ram/AndroidAuto.variant") } catch (e: Exception) { null }
            val ver = UpdateLogic.cardLabel(verTxt, running)
            RadioPaths.layoutV2 = try { f.exists(RadioPaths.PROBE_V2) } catch (e: Exception) { true }
            infoRead = true
            _state.update { it.copy(radio = info, card = ver) }
            AppLog.log("Radio: $info, Karte: $ver, Layout ${if (RadioPaths.layoutV2) 2 else 1}")
            // SD-Update-Pruefung: eigener Scope, blockiert diese Schleife nicht (auch offline nicht)
            UpdateCheck.checkSd(app, verTxt ?: "")
        } catch (e: Exception) {
            AppLog.log("Radio-Info nicht lesbar: ${e.message}")
        }
    }

    private suspend fun run() {
        var tick = 0
        while (currentCoroutineContext().isActive && aaConnected) {
            if (!FlashState.busy) {
                // WLAN direkt zuerst (ab 1.0.41 auch ohne Tunnel, also ohne MITM am Dongle):
                // Beacon/letzte Adresse kosten nichts, der Netzscan begrenzt sich selbst auf 1x/60 s.
                // Ist der Direktweg offen, laeuft die Statusfrage "?" direkt zum Radio.
                if (tick % 5 == 0) {
                    // ab 1.0.42: App-Hotspot starten und Zugangsdaten durch den Tunnel ans Radio (WlanAuto)
                    try { WlanAuto.tick(app, DongleLink.get(app)) } catch (e: Exception) { AppLog.log("WLAN auto: ${e.javaClass.simpleName} ${e.message}") }
                    if (!DongleLink.get(app).isDirect()) tryDirect()
                    probeOnce()
                }
                if (users.get() > 0 && _state.value.tunnel && tick % 2 == 0) pollValues()
                if (_state.value.tunnel) checkOpen()
                // Wunsch 1 + 2: Benachrichtigungen und Playlist in die MFA (aanotif), Titelwahl zurueck
                val tun = _state.value.tunnel
                if (tun && !mfaTunnel) de.mib2mods.aafahrzeug.notif.MfaBridge.reset()
                mfaTunnel = tun
                if (tun) try { de.mib2mods.aafahrzeug.notif.MfaBridge.tick(app, DongleLink.get(app).files()) } catch (e: Exception) { AppLog.log("MFA: ${e.javaClass.simpleName} ${e.message}") }
            }
            tick++
            delay(1000)
        }
    }

    /** Tunnelzustand beim letzten Durchlauf (MfaBridge.reset bei neuem Tunnel). */
    private var mfaTunnel = false

    /** false bis zum ersten Lesen von open.txt nach Tunnelaufbau (siehe [checkOpen]). */
    @Volatile private var openSeen = false
    private var openLast = ""
    /** Empfaenger fuer "Seite oeffnen" (car/CarOpen, gesetzt in App.onCreate). */
    @Volatile var onOpen: ((String) -> Unit)? = null

    /**
     * SOUND-Taste am Radio (aakeys v4.2): aakeys schreibt ram/aaapp/open.txt ("<ms> sound").
     * Jede Sekunde lesen (kleine Datei, fehlt sie: FileNotFound, ein Paket hin und zurueck),
     * danach loeschen, damit dieselbe Anfrage nicht zweimal wirkt (klappt das Loeschen nicht,
     * schuetzt der Vergleich mit dem letzten Inhalt). Eine Anfrage, die beim Tunnelaufbau schon
     * dalag, stammt evtl. aus einer frueheren AA-Verbindung und wird nur geloescht, nicht ausgefuehrt.
     */
    private fun checkOpen() {
        val f = DongleLink.get(app).files()
        val txt = try { f.readText(RadioPaths.OPEN) } catch (_: FileNotFoundException) { openSeen = true; return } catch (e: Exception) { return }
        val removed = try { f.remove(RadioPaths.OPEN) } catch (e: Exception) { false }
        val first = !openSeen
        openSeen = true
        if (first || (!removed && txt == openLast)) { openLast = txt; return }
        openLast = txt
        val page = de.mib2mods.aafahrzeug.data.SoundModel.parseOpen(txt) ?: return
        AppLog.log("Radio: Taste fordert App-Seite '$page' an")
        onOpen?.invoke(page)
    }

    private fun pollValues() {
        val f = DongleLink.get(app).files()
        val m = HashMap<String, String>()
        val files = ArrayList(listOf(RadioPaths.VALUES, RadioPaths.AA_CAR, RadioPaths.AA_BATTERY))
        if (de.mib2mods.aafahrzeug.data.SoundModel.active) files += RadioPaths.SOUND
        if (de.mib2mods.aafahrzeug.data.SetupModel.active) files += RadioPaths.SETUP
        if (de.mib2mods.aafahrzeug.data.RadioModel.active) files += RadioPaths.RADIO
        for (p in files) {
            try {
                m.putAll(RadioValues.parse(p, f.readText(p)))
            } catch (_: FileNotFoundException) {
            } catch (e: Exception) {
                _state.update { it.copy(status = "Werte: ${e.message}") }
                return
            }
        }
        DataHub.putRadio(m)
        _state.update { it.copy(lastValues = System.currentTimeMillis()) }
    }

    /**
     * Befehl an die HMI-Komponente aaapp (cmd.txt -> res.txt, z. B. "rdk_set").
     * Blockiert bis 6 s. Rueckgabe "OK ..." oder "ERR ...".
     */
    @Synchronized // eine Befehlsdatei fuer alle (Sound, Fahrzeug, Reifen): nie zwei Befehle gleichzeitig
    fun command(cmd: String): String {
        val f = DongleLink.get(app).files()
        val id = (System.currentTimeMillis() % 100000).toString()
        return try {
            f.write(RadioPaths.CMD, "$id $cmd\n".toByteArray())
            val end = System.currentTimeMillis() + 6000
            while (System.currentTimeMillis() < end) {
                Thread.sleep(700)
                val r = try { f.readText(RadioPaths.RES).trim() } catch (e: FileNotFoundException) { "" }
                if (r.startsWith("$id ")) return r.substring(id.length + 1)
            }
            "ERR keine Antwort der HMI-Komponente aaapp (im HMI-Jar aktiv?)"
        } catch (e: Exception) {
            "ERR ${e.message}"
        }
    }
}
