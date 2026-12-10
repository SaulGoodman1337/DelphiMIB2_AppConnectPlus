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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull
import java.io.FileNotFoundException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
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
    /** Letzter vollstaendiger Werte-Abgleich (Sound/Fahrzeug/Radio, 0 = noch keiner). */
    val lastSync: Long = 0,
    /** Android Auto nur ueber die Rueckverbindung des Dongles erkannt (CarConnection meldete nichts). */
    val aaByBridge: Boolean = false,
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
 *
 * Ab 1.0.52 (Daniel 10.12.: "Verbindungserkennung nicht zuverlaessig, man muss Refresh druecken"):
 *   - Statusfrage alle 5 s bei laufendem Tunnel, alle 2 s ohne Tunnel; die WLAN-Direktsuche (Netzscan bis
 *     10 s) laeuft in einer eigenen Schleife und haelt die Statusfrage nicht mehr auf.
 *   - Eine tote Verbindung (eingefrorene App, Android beendet ihre Sockets) wird bei der Statusfrage sofort
 *     durch eine frische ersetzt (DongleLink.raw, RetryPolicy).
 *   - [wake]: App in den Vordergrund, neues WLAN, neue Rueckverbindung des Dongles oder Bluetooth zum Radio
 *     -> sofort pruefen; startet die Schleife neu, falls sie nicht laeuft. Ein Fehler in einem Durchlauf
 *     beendet die Schleife nicht mehr.
 *   - Android Auto gilt auch als verbunden, wenn der Dongle sich in den letzten 90 s per Rueckverbindung
 *     gemeldet hat (CarConnection meldet bei eingefrorener App gelegentlich nichts).
 *   - Werte-Abgleich [syncAll]: beim Verbinden und danach alle [SYNC_MS] im Hintergrund "snd get", "car get",
 *     "rad get" und alle Wertedateien lesen (Sound/Fahrzeug/Radio bleiben im DataHub-Cache); nach jedem
 *     Schreiben einer Einstellung [syncAfterWrite].
 *   - Tempolimit: [LimitAuto] startet LimitService, solange Android Auto verbunden ist.
 */
object LinkManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(LinkState())
    val state: StateFlow<LinkState> = _state
    private val users = AtomicInteger(0)
    private var loop: Job? = null
    private lateinit var app: Context
    @Volatile private var infoRead = false

    /** Verbindung auch ohne erkannte Android-Auto-Verbindung versuchen (Tools > Verbindung). */
    var force: Boolean
        get() = Prefs.sp.getBoolean("link_force", false)
        set(v) {
            Prefs.sp.edit().putBoolean("link_force", v).apply(); evaluate()
        }

    @Volatile private var aaType = CarConnection.CONNECTION_TYPE_NOT_CONNECTED

    /** Hintergrund-Abgleich aller Einstellungsdateien bei laufendem Tunnel. */
    const val SYNC_MS = 60_000L
    /** Rueckverbindung des Dongles, die als "Android Auto laeuft" zaehlt. */
    private const val BRIDGE_AA_MS = 90_000L
    private val kick = Channel<Unit>(Channel.CONFLATED)
    @Volatile private var lastTick = 0L
    private var directLoop: Job? = null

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
            // Neues WLAN (Dongle, Hotspot) -> sofort pruefen statt bis zu 5 s zu warten
            try {
                val cm = app.getSystemService(android.net.ConnectivityManager::class.java)
                cm?.registerNetworkCallback(android.net.NetworkRequest.Builder()
                    .addTransportType(android.net.NetworkCapabilities.TRANSPORT_WIFI).build(),
                    object : android.net.ConnectivityManager.NetworkCallback() {
                        override fun onAvailable(network: android.net.Network) = wake("WLAN verfuegbar")
                        override fun onLost(network: android.net.Network) = wake("WLAN weg")
                    })
            } catch (e: Exception) { AppLog.log("Verbindung: WLAN-Beobachter nicht moeglich: ${e.message}") }
            // App in den Vordergrund -> sofort pruefen (tote Sockets nach dem Einfrieren ersetzen)
            androidx.lifecycle.ProcessLifecycleOwner.get().lifecycle.addObserver(object : androidx.lifecycle.DefaultLifecycleObserver {
                override fun onStart(owner: androidx.lifecycle.LifecycleOwner) = wake("App im Vordergrund")
            })
        }
        // Jede neue Rueckverbindung des Dongles (9998/9999) zeigt: AA-Sitzung ueber den Dongle laeuft
        de.mib2mods.aafahrzeug.ReverseBridge.onAccept = Runnable { if (!_state.value.tunnel) wake("Rueckverbindung vom Dongle") }
    }

    /** Dongle hat sich per Rueckverbindung gemeldet, CarConnection aber nicht. */
    private fun aaByBridge(): Boolean = aaType != CarConnection.CONNECTION_TYPE_PROJECTION && ::app.isInitialized &&
        (DongleLink.get(app).bridgeRecent(BRIDGE_AA_MS) || DongleLink.get(app).tunnel())

    val aaConnected: Boolean get() = aaType == CarConnection.CONNECTION_TYPE_PROJECTION || force || aaByBridge()

    /**
     * Sofort pruefen (ab 1.0.52): startet die Verbindungsschleife, falls sie nicht laeuft, und
     * weckt sie aus der Wartepause. Aufrufer: App im Vordergrund, WLAN-Wechsel, Rueckverbindung
     * des Dongles, Bluetooth zum Radio, Knopf "Verbindung pruefen".
     */
    fun wake(reason: String) {
        if (!::app.isInitialized) return
        val since = System.currentTimeMillis() - lastTick
        if (loop?.isActive == true && lastTick > 0 && since > 20_000) AppLog.log("Verbindung: Schleife seit ${since / 1000} s ohne Durchlauf (Wecken: $reason)")
        evaluate()
        kick.trySend(Unit)
    }

    @Synchronized
    private fun evaluate() {
        if (!::app.isInitialized) return
        val on = aaConnected
        val byBridge = on && aaByBridge() && !force
        _state.update { it.copy(aa = aaType == CarConnection.CONNECTION_TYPE_PROJECTION || byBridge, aaByBridge = byBridge) }
        beaconLock(on)
        if (on && loop?.isActive != true) {
            if (byBridge) AppLog.log("Verbindung: Android Auto ueber die Rueckverbindung des Dongles erkannt (CarConnection meldet nichts)")
            loop = scope.launch { run() }
        }
        if (on && directLoop?.isActive != true) directLoop = scope.launch { runDirect() }
        if (on) LimitAuto.aaOn(app)
        if (!on && (loop != null || directLoop != null)) {
            loop?.cancel(); loop = null
            directLoop?.cancel(); directLoop = null
            infoRead = false
            openSeen = false
            wasTunnel = false
            UpdateCheck.resetSd()
            DongleLink.get(app).dropDirect("Android Auto getrennt")
            WlanAuto.stop("Android Auto getrennt")
            LimitAuto.aaOff(app)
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

    /** Sofort neu pruefen (Knopf "Verbindung pruefen"): Radio-Info neu lesen, Werte neu abgleichen. */
    fun refresh() {
        infoRead = false
        lastSyncAt = 0
        wake("Knopf")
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
            AppLog.log("Radio: Link-Protokoll $info, Karte: $ver, Layout ${if (RadioPaths.layoutV2) 2 else 1}")
            // SD-Update-Pruefung: eigener Scope, blockiert diese Schleife nicht (auch offline nicht)
            UpdateCheck.checkSd(app, verTxt ?: "")
        } catch (e: Exception) {
            AppLog.log("Radio-Info nicht lesbar: ${e.message}")
        }
    }

    /**
     * Hauptschleife (1 s Takt, [wake] verkuerzt die Pause): Statusfrage, Werte, open.txt, MFA, Tempolimit.
     * Kein Fehler eines Durchlaufs beendet sie (vor 1.0.52 starb sie an einer unerwarteten Ausnahme und
     * erst "Verbindung pruefen" oder ein neues Android Auto brachte die Verbindung zurueck).
     */
    private suspend fun run() {
        var tick = 0
        var lastProbe = 0L
        var kicked = true
        while (currentCoroutineContext().isActive && aaConnected) {
            lastTick = System.currentTimeMillis()
            try {
                if (!FlashState.busy) {
                    val every = if (_state.value.tunnel) 5000 else 2000
                    if (kicked || lastTick - lastProbe >= every) { probeOnce(); lastProbe = System.currentTimeMillis() }
                    val tun = _state.value.tunnel
                    onTunnel(tun)
                    if (tun) {
                        if (users.get() > 0 && tick % 2 == 0) pollValues()
                        if (System.currentTimeMillis() - lastSyncAt >= SYNC_MS) syncAll("Intervall")
                        aaappNames = aaappList()
                        checkOpen(aaappNames)
                        de.mib2mods.aafahrzeug.car.CarOpen.tick()
                    } else aaappNames = null
                    // Wunsch 1 + 2: Benachrichtigungen und Playlist in die MFA (aanotif), Titelwahl zurueck
                    if (tun && !mfaTunnel) de.mib2mods.aafahrzeug.notif.MfaBridge.reset()
                    mfaTunnel = tun
                    if (tun) try { de.mib2mods.aafahrzeug.notif.MfaBridge.tick(app, DongleLink.get(app).files(), aaappNames) } catch (e: Exception) { AppLog.log("MFA: ${e.javaClass.simpleName} ${e.message}") }
                    if (tick % 5 == 0) LimitAuto.ensure(app, tun)
                    if (tun && tick % 10 == 0) try { PhoneBattery.tick(app, DongleLink.get(app)) } catch (e: Exception) { AppLog.log("Handy-Akku: ${e.javaClass.simpleName} ${e.message}") }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                AppLog.log("Verbindung: Fehler im Durchlauf (Schleife laeuft weiter): ${e.javaClass.simpleName} ${e.message}")
            }
            tick++
            kicked = withTimeoutOrNull(1000) { kick.receive() } != null
        }
        // Android Auto weg (auch: Rueckverbindung des Dongles seit 90 s still): Zustand zuruecksetzen
        if (currentCoroutineContext().isActive) scope.launch { evaluate() }
    }

    /**
     * WLAN direkt in eigener Schleife (alle 5 s): App-Hotspot/Zugangsdaten (WlanAuto) und Suche nach aaappd.
     * Der Netzscan dauert bis 10 s (Befund 10.12.: 9677 ms) und hielt vor 1.0.52 die Statusfrage auf.
     */
    private suspend fun runDirect() {
        while (currentCoroutineContext().isActive && aaConnected) {
            try {
                if (!FlashState.busy) {
                    try { WlanAuto.tick(app, DongleLink.get(app)) } catch (e: Exception) { AppLog.log("WLAN auto: ${e.javaClass.simpleName} ${e.message}") }
                    if (!DongleLink.get(app).isDirect()) tryDirect()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                AppLog.log("WLAN direkt: Fehler (Schleife laeuft weiter): ${e.javaClass.simpleName} ${e.message}")
            }
            delay(5000)
        }
    }

    @Volatile private var wasTunnel = false
    @Volatile private var lostAt = 0L

    /** Wechsel Tunnel an/aus: protokollieren, beim Verbinden alle Werte abgleichen. */
    private fun onTunnel(tun: Boolean) {
        if (tun == wasTunnel) return
        wasTunnel = tun
        val now = System.currentTimeMillis()
        if (tun) {
            AppLog.log("Verbindung: ${_state.value.way} aktiv" + (if (lostAt > 0) " (nach ${(now - lostAt) / 1000} s Unterbrechung)" else ""))
            PhoneBattery.reset()
            syncAll("Verbindung")
        } else {
            lostAt = now
            AppLog.log("Verbindung: weg (${_state.value.status}), neuer Versuch alle 2 s")
        }
    }

    /** Tunnelzustand beim letzten Durchlauf (MfaBridge.reset bei neuem Tunnel). */
    private var mfaTunnel = false

    /**
     * Inhalt von ram/aaapp/ aus dem aktuellen Durchlauf (null = unbekannt, dann wird wie vor 1.0.52 direkt gelesen).
     * Ab 1.0.52 (Logs 10.12.: 3902 READs auf ein fehlendes open.txt pro Fahrt, dazu play.txt): ein LIST pro Sekunde
     * statt je ein READ auf open.txt und play.txt; gelesen wird nur, was wirklich daliegt. LIST protokolliert
     * link.c nicht (quiet), aalink.log verliert damit auch die ENOENT-Zeilen.
     */
    @Volatile private var aaappNames: Set<String>? = null

    private fun aaappList(): Set<String>? = try {
        DongleLink.get(app).files().list(RadioPaths.AAAPP_DIR).toHashSet()
    } catch (_: FileNotFoundException) {
        emptySet()
    } catch (_: Exception) {
        null
    }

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
    private fun checkOpen(names: Set<String>?) {
        if (names != null && RadioPaths.OPEN.substringAfterLast('/') !in names) { openSeen = true; return }
        val f = DongleLink.get(app).files()
        val txt = try { f.readText(RadioPaths.OPEN) } catch (_: FileNotFoundException) { openSeen = true; return } catch (e: Exception) { return }
        val first = !openSeen
        // Ab 1.0.52 (Logs 10.12.: Taste 8 s nach AA-Start ging verloren): die erste Anfrage nach dem Verbinden
        // nicht mehr blind verwerfen, sondern mit der Radio-Uhr vergleichen (aaapp v8 schreibt "ms=" in values.txt).
        // Ohne "ms" (altes HMI-Jar) bleibt es beim Verwerfen.
        var fresh = false
        if (first) {
            val radioMs = try { RadioValues.parse(RadioPaths.VALUES, f.readText(RadioPaths.VALUES))["ms"]?.toLongOrNull() } catch (_: Exception) { null }
            val reqMs = txt.trim().substringBefore(' ').toLongOrNull()
            fresh = radioMs != null && reqMs != null && de.mib2mods.aafahrzeug.data.SoundModel.openFresh(reqMs, radioMs)
            if (radioMs != null && reqMs != null && !fresh) AppLog.log("Radio: alte Tasten-Anfrage verworfen (${(radioMs - reqMs) / 1000} s alt)")
        }
        val removed = try { f.remove(RadioPaths.OPEN) } catch (e: Exception) { false }
        openSeen = true
        if ((first && !fresh) || (!first && !removed && txt == openLast)) { openLast = txt; return }
        openLast = txt
        val page = de.mib2mods.aafahrzeug.data.SoundModel.parseOpen(txt) ?: return
        AppLog.log("Radio: Taste fordert App-Seite '$page' an")
        onOpen?.invoke(page)
    }

    /** Wertedateien fuer offene Seiten (alle 2 s, solange jemand [acquire] hat). */
    private fun pollValues() {
        // aa_battery nicht mehr lesen: Stock-AA schickt keinen Akku, die App schreibt ihn selbst (PhoneBattery)
        val files = ArrayList(listOf(RadioPaths.VALUES, RadioPaths.AA_CAR))
        if (de.mib2mods.aafahrzeug.data.SoundModel.active) files += RadioPaths.SOUND
        if (de.mib2mods.aafahrzeug.data.SetupModel.active) files += RadioPaths.SETUP
        if (de.mib2mods.aafahrzeug.data.RadioModel.active) files += RadioPaths.RADIO
        readFiles(files)
    }

    /** Stand je Einstellungsdatei: "ok" oder Grund, warum sie fehlt (Anzeige in den Seiten). */
    private val fileState = ConcurrentHashMap<String, String>()
    /** Antwort des Radios auf den letzten "… get" je Komponente ("snd", "car", "rad"). */
    private val compAnswer = ConcurrentHashMap<String, String>()

    /** Warum Sound/Fahrzeug/Radio keine frischen Werte haben (null = Datei kommt an). */
    fun fileProblem(path: String): String? = fileState[path]?.takeIf { it != "ok" }

    private fun prefixOf(path: String): String? = when (path) {
        RadioPaths.SOUND -> "snd."
        RadioPaths.SETUP -> "cs."
        RadioPaths.RADIO -> "rad."
        else -> null
    }

    private fun readFiles(files: List<String>) {
        val f = DongleLink.get(app).files()
        val m = HashMap<String, String>()
        for (p in files) {
            try {
                val parsed = RadioValues.parse(p, f.readText(p))
                val pre = prefixOf(p)
                // Einstellungsdatei komplett gelesen: Cache dieses Praefixes ersetzen (auch entfallene Punkte)
                if (pre != null) {
                    if (parsed.isNotEmpty()) de.mib2mods.aafahrzeug.data.DataHub.replacePrefix(pre, parsed)
                    fileState[p] = "ok"
                } else m.putAll(parsed)
            } catch (_: FileNotFoundException) {
                prefixOf(p)?.let { fileState[p] = missingText(p) }
            } catch (e: Exception) {
                _state.update { it.copy(status = "Werte: ${e.message}") }
                break
            }
        }
        DataHub.putRadio(m)
        _state.update { it.copy(lastValues = System.currentTimeMillis()) }
    }

    /** Erklaerung fuer eine fehlende Einstellungsdatei aus der Antwort auf "… get". */
    private fun missingText(path: String): String {
        val (comp, name) = when (path) {
            RadioPaths.SOUND -> "snd" to "aasound"
            RadioPaths.SETUP -> "car" to "aasetup"
            else -> "rad" to "aaradio v4"
        }
        val a = compAnswer[comp]
        return when {
            a == null -> "${path.substringAfterLast('/')} fehlt noch (Abgleich läuft)"
            a.startsWith("ERR") -> a.removePrefix("ERR").trim()
            else -> "${path.substringAfterLast('/')} fehlt: $name läuft im Radio nicht (HMI-Jar ohne $name, Schalter HMI_OFF_$name oder on=0 in der cfg)"
        }
    }

    @Volatile private var lastSyncAt = 0L
    private val syncing = AtomicBoolean(false)

    /**
     * Werte-Abgleich im Hintergrund (ab 1.0.52): "snd get", "car get", "rad get" wecken aasound/aasetup/aaradio
     * (sie schreiben ihre Datei nur 30 s nach einer Anfrage), danach alle Wertedateien lesen. Laeuft beim
     * Verbinden, alle [SYNC_MS] und auf Knopfdruck, nie doppelt. Eine Komponente, die laut Radio im HMI-Jar
     * fehlt, wird erst beim naechsten Verbinden wieder gefragt.
     */
    fun syncAll(reason: String) {
        if (!::app.isInitialized || !syncing.compareAndSet(false, true)) return
        lastSyncAt = System.currentTimeMillis()
        scope.launch {
            try {
                val read = ArrayList(listOf(RadioPaths.VALUES, RadioPaths.AA_CAR))
                for ((comp, path) in listOf("snd" to RadioPaths.SOUND, "car" to RadioPaths.SETUP, "rad" to RadioPaths.RADIO)) {
                    val prev = compAnswer[comp]
                    if (reason == "Intervall" && prev != null && prev.contains("fehlt im HMI-Jar")) continue
                    val r = command("$comp get")
                    compAnswer[comp] = r
                    if (r != prev && (reason != "Intervall" || r.startsWith("ERR"))) AppLog.log("Werte-Abgleich ($reason): $comp get -> $r")
                    if (r.startsWith("OK")) read += path
                }
                delay(1300)   // Komponenten schreiben ihre Datei im 1-s-Takt
                readFiles(read)
                lastSyncAt = System.currentTimeMillis()
                _state.update { it.copy(lastSync = lastSyncAt) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                AppLog.log("Werte-Abgleich ($reason): ${e.javaClass.simpleName} ${e.message}")
            } finally {
                syncing.set(false)
            }
        }
    }

    /**
     * Nach dem Schreiben einer Einstellung die betroffene Datei nach 1,5 s und 4,5 s nachlesen, auch wenn
     * keine Seite offen ist (z. B. aus Android Auto); die Rueckmeldung (WriteCheck) vergleicht damit.
     */
    fun syncAfterWrite(path: String) {
        if (!::app.isInitialized) return
        scope.launch {
            delay(1500)
            if (_state.value.tunnel) readFiles(listOf(path))
            delay(3000)
            if (_state.value.tunnel) readFiles(listOf(path))
        }
    }

    /**
     * Befehl an die HMI-Komponente aaapp (cmd.txt -> res.txt, z. B. "rdk_set").
     * Blockiert bis 6 s. Rueckgabe "OK ..." oder "ERR ...".
     */
    // eine Befehlsdatei fuer alle (Sound, Fahrzeug, Reifen, Abgleich): nie zwei Befehle gleichzeitig.
    // Eigenes Schloss (ab 1.0.52): vorher sperrte ein laufender Befehl (bis 6 s) auch evaluate()/wake(),
    // die vom Main-Thread kommen.
    private val cmdLock = Any()

    fun command(cmd: String): String = synchronized(cmdLock) { commandLocked(cmd) }

    private fun commandLocked(cmd: String): String {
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
