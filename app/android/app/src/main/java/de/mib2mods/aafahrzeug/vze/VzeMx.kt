package de.mib2mods.aafahrzeug.vze

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import de.mib2mods.aafahrzeug.core.AppLog
import de.mib2mods.aafahrzeug.core.Prefs
import de.mib2mods.aafahrzeug.obd.ObdSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

/**
 * VZE-Weg über den OBDLink MX+: Gateway-Routing lesen/schreiben/zurücknehmen
 * und BAP-Schilder testweise senden. Nutzt denselben Adapter wie [ObdSource]
 * (Bluetooth SPP); solange eine VZE-Aktion läuft, wird das OBD-Pollen pausiert.
 *
 * SICHERHEIT: Keine Aktion läuft von selbst. Alles nur auf ausdrückliches
 * Auslösen und nur, wenn [Prefs.vzeArmed] ("scharf") gesetzt ist. Vor dem
 * Schreiben liest [backup] die 10 Regeln; [clearRouting] nimmt sie zurück
 * (enable=0). Jede Zeile an den MX+ und jede Antwort geht mit Zeitstempel ins
 * App-Protokoll (AppLog -> debug.log, Export über Werkzeuge > Logs).
 */
object VzeMx {
    private val SPP: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private lateinit var app: Context

    const val GW_REQ = "710"          // Diagnose-ID Gateway (Anfrage)
    const val GW_RESP = "77A"         // Antwort

    private val _status = MutableStateFlow("bereit")
    val status: StateFlow<String> = _status
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy
    @Volatile private var signJob: Job? = null
    val signing: Boolean get() = signJob?.isActive == true

    fun init(c: Context) {
        app = c.applicationContext
    }

    private fun adapter(): BluetoothAdapter? = app.getSystemService(BluetoothManager::class.java)?.adapter

    private fun log(t: String) = AppLog.log("VZE: $t")

    // --- Verbindung: bleibt zwischen Aktionen offen ---------------------------
    // Der MX+ nimmt nur eine Bluetooth-Verbindung an und braucht nach dem
    // Trennen einige Sekunden, bis er wieder annimmt ("read failed, socket might
    // closed"). Darum bleibt die Verbindung nach einer Aktion IDLE_MS offen und
    // die nächste Aktion nutzt sie weiter; erst danach geht der Adapter ans
    // OBD-Pollen zurück.
    private const val IDLE_MS = 90_000L
    private var link: Pair<BluetoothSocket, Session>? = null
    private var idleJob: Job? = null

    private suspend fun session(name: String): Session {
        idleJob?.cancel(); idleJob = null
        link?.let { return it.second }
        val resumeObd = ObdSource.hardStop()
        val dev = adapter()?.getRemoteDevice(Prefs.obdDevice.ifEmpty { throw IOException("kein Adapter gewählt") })
            ?: throw IOException("Bluetooth aus")
        try { adapter()?.cancelDiscovery() } catch (_: SecurityException) { }   // braucht ab Android 12 BLUETOOTH_SCAN; fuer gekoppelte Geraete unnoetig
        _status.value = "$name: verbinde ..."
        val sock = withContext(Dispatchers.IO) { connectWithRetry(dev, dev.createRfcommSocketToServiceRecord(SPP), resumeObd) }
        val s = Session(sock)
        try { s.init() } catch (e: Exception) { try { sock.close() } catch (_: Exception) {}; throw e }
        link = sock to s
        return s
    }

    private fun closeLink(why: String) {
        idleJob?.cancel(); idleJob = null
        link?.let { (sock, _) ->
            try { sock.close() } catch (_: Exception) {}
            log("MX+-Verbindung getrennt ($why)")
        }
        link = null
        // Während die Kamera läuft (auch beim Neuverbinden) bleibt das OBD-Pollen pausiert,
        // sonst holt sich das Dashboard den MX+ und beide verdrängen sich gegenseitig (Log 05.12. 16:28-16:39).
        if (cameraJob == null) ObdSource.resume()
    }

    private fun scheduleIdleClose() {
        idleJob?.cancel()
        idleJob = scope.launch {
            delay(IDLE_MS)
            mutex.withLock { closeLink("${IDLE_MS / 1000} s ohne Aktion") }
        }
    }

    /** Ein Vorgang mit exklusivem Adapter; pausiert OBD, meldet Fortschritt. */
    private fun op(name: String, block: suspend Session.() -> String) {
        scope.launch {
            if (!mutex.tryLock()) {
                _status.value = "noch beschäftigt"
                return@launch
            }
            _busy.value = true
            _status.value = "$name ..."
            log("== $name ==")
            var ok = false
            try {
                if (!Prefs.vzeArmed) throw IOException("nicht scharf geschaltet")
                val r = session(name).block()
                _status.value = r
                log("fertig: $r")
                ok = true
            } catch (e: CancellationException) {
                log("$name abgebrochen")
            } catch (e: Exception) {
                val m = "$name: ${e.message}"
                _status.value = m
                log("FEHLER $m")
            } finally {
                // Nach einem Fehler ist der Adapterzustand unklar -> neu verbinden.
                if (ok) scheduleIdleClose() else closeLink("nach Fehler")
                _busy.value = false
                mutex.unlock()
            }
        }
    }

    /** MX+ sofort freigeben (z. B. für OBD oder eine andere App). */
    fun disconnect() = scope.launch { mutex.withLock { closeLink("auf Wunsch") } }

    /** Alle 10 Routing-Regeln lesen und ins Log + Status schreiben. */
    fun backup() = op("Backup lesen") {
        val out = StringBuilder()
        for (slot in 0 until GatewayRouting.RULE_COUNT) {
            val data = readDid(slot)
            val line = "Regel $slot (DID %04X): ".format(GatewayRouting.didOf(slot)) +
                if (data == null) "— (nicht gesetzt)" else GatewayRouting.hex(data, " ") + "  = " + GatewayRouting.describe(data)
            log(line)
            out.append(line).append('\n')
        }
        "Backup gelesen – siehe Protokoll (geht beim Log-Export mit)"
    }

    /** Regeln schreiben: Session, Security Access, 2E je Regel, gegenlesen. */
    fun setupRouting(rules: List<GatewayRouting.RuleSpec>) = op("Routing einrichten") {
        security()
        for (r in rules) {
            val data = GatewayRouting.rule(true, r.src, r.rx, r.dst, r.tx)
            val ok = try {
                writeDid(r.slot, data); true
            } catch (e: IOException) {
                if (e.message?.contains("NRC 31") != true || !Prefs.vzeAutoCheck) throw e
                // Gateway lehnt das berechnete Prüfbyte ab -> alle 256 durchprobieren.
                // Ungültige Schreibversuche geben NRC 31 und ändern nichts (ungefährlich).
                log("Prüfbyte ${GatewayRouting.hex(data[11])} abgelehnt, suche das richtige (0x00..0xFF) ...")
                var found = -1
                for (c in 0..0xFF) {
                    if (c == data[11]) continue
                    val d2 = GatewayRouting.ruleWithCheck(true, r.src, r.rx, r.dst, r.tx, c)
                    try { writeDid(r.slot, d2); found = c; break } catch (e2: IOException) {
                        if (e2.message?.contains("NRC 31") != true) throw e2
                    }
                }
                if (found < 0) throw IOException("kein gültiges Prüfbyte gefunden (Regel ${r.slot})")
                log("Prüfbyte gefunden: ${GatewayRouting.hex(found)} (Regel ${r.slot})")
                true
            }
            if (!ok) throw IOException("Regel ${r.slot} nicht geschrieben")
            val back = readDid(r.slot)
            if (back == null || back[1] != r.src || back[6] != r.dst)
                throw IOException("Regel ${r.slot} nicht bestätigt (gelesen: ${back?.let { GatewayRouting.hex(it, " ") }})")
            log("Regel ${r.slot} geschrieben + bestätigt: ${GatewayRouting.describe(back)}")
        }
        "${rules.size} Regel(n) geschrieben. Jetzt Zündung aus/an für den Gateway-Neustart."
    }

    /** Die genutzten Slots wieder abschalten (enable=0) – Rückweg. */
    fun clearRouting(slots: List<Int>) = op("Routing zurücknehmen") {
        security()
        for (slot in slots) {
            val cur = readDid(slot)
            if (cur == null) { log("Regel $slot war nicht gesetzt"); continue }
            // enable-Byte auf 0, Rest inkl. Prüfbyte neu über denselben Inhalt
            val src = cur[1]; val dst = cur[6]
            val rx = ((cur[2].toLong()) shl 24) or ((cur[3].toLong()) shl 16) or ((cur[4].toLong()) shl 8) or cur[5].toLong()
            val tx = ((cur[7].toLong()) shl 24) or ((cur[8].toLong()) shl 16) or ((cur[9].toLong()) shl 8) or cur[10].toLong()
            // Prüfbyte deckt Byte 1..10 ab (nicht das enable-Byte) -> gelesenes übernehmen
            val off = GatewayRouting.ruleWithCheck(false, src, rx, dst, tx, cur[11])
            writeDid(slot, off)
            log("Regel $slot deaktiviert")
        }
        "${slots.size} Regel(n) abgeschaltet. Zündung aus/an, dann ist der Originalzustand wieder aktiv."
    }

    /** Ein Schild einmal senden. */
    fun sendOnce(template: String, speed: Int) = op("Schild senden ($speed)") {
        val frames = BapSign.build(template, speed)
        rawMode()
        for (f in frames) { sendRaw(f); delay(20) }
        "${frames.size} Frame(s) für $speed km/h gesendet"
    }

    /** Dauersenden starten/stoppen (Heartbeat). */
    fun toggleContinuous(template: String, speed: Int, intervalMs: Long) {
        signJob?.let { it.cancel(); signJob = null; _status.value = "Dauersenden gestoppt"; log("Dauersenden gestoppt"); return }
        signJob = scope.launch {
            if (!mutex.tryLock()) { _status.value = "noch beschäftigt"; return@launch }
            _busy.value = true
            var ok = false
            try {
                if (!Prefs.vzeArmed) throw IOException("nicht scharf geschaltet")
                val frames = BapSign.build(template, speed)
                val s = session("Dauersenden")
                s.rawMode()
                log("Dauersenden $speed km/h alle $intervalMs ms (${frames.size} Frames)")
                _status.value = "sende $speed km/h (dauerhaft)"
                while (currentCoroutineContext().isActive) {
                    for (f in frames) s.sendRaw(f)
                    delay(intervalMs)
                }
                ok = true
            } catch (e: CancellationException) {
                ok = true   // Stopp-Knopf: normales Ende, kein Fehler
            } catch (e: Exception) {
                _status.value = "Dauersenden: ${e.message}"; log("FEHLER Dauersenden: ${e.message}")
            } finally {
                if (ok) scheduleIdleClose() else closeLink("nach Fehler")
                _busy.value = false
                mutex.unlock()
            }
        }
    }

    /**
     * Mithören, was über Regel 1 vom Kombi kommt (0x17332100..0x1733210F, 29 Bit).
     * Ist VZE im Kombi codiert, fragt er als BAP-ASG beim Start und zyklisch nach
     * dem Kamera-Steuergerät (GetAll/Heartbeat). Sieht man hier nichts, ist VZE im
     * Kombi nicht aktiv oder Regel 1 nicht wirksam. Nur Lesen, sendet nichts.
     */
    fun listenKombi(seconds: Int) = op("Kombi mithören ($seconds s)") {
        val n = monitor("17332100", "1FFFFFF0", seconds * 1000L)
        if (n == 0) "nichts vom Kombi empfangen ($seconds s) – VZE im Kombi codiert? Zündung an?"
        else "$n Frame(s) vom Kombi empfangen – siehe Protokoll"
    }

    /**
     * Kamera spielen: auf die BAP-Anfragen des Kombis antworten. Probiert für
     * "Get BAP_Config" nacheinander die Kandidaten aus [BapSign.CONFIG_CANDIDATES];
     * fragt der Kombi danach eine andere Funktion (FunctionList 0x03 usw.), gilt
     * der Kandidat als angenommen und wird beibehalten. Antwortet weiter auf
     * FunctionList, Heartbeat, OperationState und sendet danach zyklisch den
     * Heartbeat. Jede Anfrage und Antwort geht dekodiert ins Protokoll.
     */
    fun respondAsCamera(seconds: Int, template: String, speed: Int) = op("Kamera spielen ($seconds s)") {
        BapSign.getAllFromTemplate(template)?.let { getAllVariant = it }
        responder(seconds * 1000L, BapSign.answers(template, speed), alternate = true) { false }
    }

    // --- Kamera dauerhaft ------------------------------------------------------
    @Volatile private var cameraJob: Job? = null
    @Volatile private var cameraStop = false
    val cameraRunning: Boolean get() = cameraJob?.isActive == true
    /** GetAll-Variante, die der Kombi angenommen hat (bleibt über Neuverbindungen). */
    @Volatile var getAllVariant = 1

    /**
     * Kamera dauerhaft spielen, bis Stopp: wie [respondAsCamera], aber ohne
     * Zeitlimit; reißt die Bluetooth-Verbindung ab (1.0.21: 13 s Hänger), wird
     * nach 2 s neu verbunden und weitergemacht. Der Kombi verlangt nach einer
     * Lücke einfach den Handshake neu, den die App sofort beantwortet.
     */
    fun toggleCamera(template: String, speed: Int) {
        if (cameraJob != null) { stopCamera(); return }
        startCamera(template, "$speed km/h") { speed }
    }

    fun stopCamera() {
        if (cameraJob == null) return
        cameraStop = true; _status.value = "Kamera wird gestoppt ..."
    }

    /**
     * Kamera starten; [speedNow] liefert das aktuelle Tempo (0 = kein Schild) und
     * wird laufend abgefragt – bei Änderung geht sofort ein neues Schild raus.
     * [auto] = Hintergrundbetrieb (OSM): ohne Zündung ist der MX+ nicht
     * erreichbar, dann wird mit wachsendem Abstand (bis 30 s) neu versucht.
     */
    fun startCamera(template: String, label: String, auto: Boolean = false, speedNow: () -> Int) {
        if (cameraJob != null) return
        cameraStop = false
        cameraJob = scope.launch {
            if (!mutex.tryLock()) { _status.value = "noch beschäftigt"; cameraJob = null; return@launch }
            _busy.value = true
            log("== Kamera dauerhaft ($label) ==")
            var n = 0
            var fails = 0
            try {
                if (!Prefs.vzeArmed) throw IOException("nicht scharf geschaltet")
                val ans = BapSign.answers(template, 50)
                BapSign.getAllFromTemplate(template)?.let { getAllVariant = it }
                log("Kamera: GetAll-Variante $getAllVariant")
                while (!cameraStop) {
                    try {
                        n++
                        _status.value = "Kamera läuft ($label)" + if (n > 1) ", Verbindung $n" else ""
                        val r = session("Kamera").responder(Long.MAX_VALUE, ans, alternate = false, speedNow = speedNow) { cameraStop }
                        log("Kamera: $r")
                        fails = 0
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        fails++
                        val wait = if (auto) minOf(30_000L, 2000L * fails) else 2000L
                        log("Kamera: Verbindung verloren (${e.message}), neu verbinden in ${wait / 1000} s")
                        closeLink("nach Fehler, Kamera läuft weiter")
                        _status.value = "Kamera wartet auf MX+ ($label)"
                        var t = 0L
                        while (!cameraStop && t < wait) { delay(500); t += 500 }
                    }
                }
                _status.value = "Kamera gestoppt"
            } catch (e: CancellationException) {
                _status.value = "Kamera gestoppt"
            } catch (e: Exception) {
                _status.value = "Kamera: ${e.message}"; log("FEHLER Kamera: ${e.message}")
            } finally {
                log("Kamera dauerhaft beendet")
                scheduleIdleClose()
                _busy.value = false
                cameraJob = null
                if (link == null) ObdSource.resume()
                mutex.unlock()
            }
        }
    }

    /**
     * Der MX+ nimmt nur EINE Bluetooth-Verbindung an. Hatte das OBD-Pollen (z. B.
     * AA-Dashboard bei Zündung an) sie gerade, braucht der Adapter einen Moment,
     * bis er wieder frei ist. Darum: kurz warten und bis zu 4 Versuche.
     */
    @SuppressLint("MissingPermission")
    private fun connectWithRetry(dev: android.bluetooth.BluetoothDevice, first: BluetoothSocket, obdWasActive: Boolean): BluetoothSocket {
        if (obdWasActive) { AppLog.log("VZE: OBD-Verbindung geschlossen, warte 1,5 s auf den Adapter"); Thread.sleep(1500) }
        var sock = first
        var last: IOException? = null
        // 1: sicheres SPP (SDP-Abfrage), 2: unsicheres SPP, 3/4: direkt Kanal 1 ohne SDP
        for (attempt in 1..6) {
            try {
                sock.connect()
                if (attempt > 1) AppLog.log("VZE: verbunden im $attempt. Versuch")
                return sock
            } catch (e: IOException) {
                last = e
                AppLog.log("VZE: Verbinden Versuch $attempt fehlgeschlagen (${e.message})")
                try { sock.close() } catch (_: Exception) {}
                if (attempt == 6) break
                Thread.sleep(1000L + 800L * attempt)
                sock = when (attempt) {
                    1 -> dev.createInsecureRfcommSocketToServiceRecord(SPP)
                    else -> try {
                        dev.javaClass.getMethod("createRfcommSocket", Int::class.javaPrimitiveType).invoke(dev, 1) as BluetoothSocket
                    } catch (_: Exception) { dev.createRfcommSocketToServiceRecord(SPP) }
                }
            }
        }
        throw IOException("MX+ nicht erreichbar nach 6 Versuchen (${last?.message}). Ist eine andere App (z. B. OBDLink, Torque) mit dem MX+ verbunden?")
    }

    // --- Session: eine offene MX+-Verbindung mit UDS/Raw-Hilfen ---------------

    private class Session(sock: BluetoothSocket) {
        private val inp: InputStream = sock.inputStream
        private val out: OutputStream = sock.outputStream
        private var header = ""
        private var raw = false
        var stn = false

        fun cmd(c: String, timeoutMs: Long = 4000): String {
            while (inp.available() > 0) inp.read()
            out.write((c + "\r").toByteArray(Charsets.US_ASCII)); out.flush()
            val sb = StringBuilder()
            val end = System.currentTimeMillis() + timeoutMs
            while (System.currentTimeMillis() < end) {
                if (inp.available() > 0) {
                    val ch = inp.read()
                    if (ch < 0) throw IOException("Verbindung zu")
                    if (ch == '>'.code) { val r = sb.toString().replace("\r", "\n").trim(); AppLog.log("VZE  > $c   < ${r.replace('\n', ' ')}"); return r }
                    sb.append(ch.toChar())
                } else Thread.sleep(4)
            }
            throw IOException("Zeitüberschreitung bei $c")
        }

        fun init() {
            cmd("ATZ", 5000)
            // ATH0 + ATCAF1: Adapter macht ISO-TP, Mehrfachantworten kommen als "0: .." "1: .."
            for (i in listOf("ATE0", "ATL0", "ATS1", "ATH0", "ATCAF1", "ATSP6")) cmd(i)
            // STN-Chip? (OBDLink meldet sich auf ATZ als "ELM327 v1.4b"; STPX gibt es nur beim STN)
            val sti = try { cmd("STI", 2000) } catch (e: IOException) { "?" }
            stn = sti.contains("STN", true)
            AppLog.log(if (stn) "VZE: Adapter $sti" else "VZE: WARNUNG kein STN-Chip ($sti) – Schreiben >7 Byte und Schild-Senden brauchen STPX")
        }

        /** UDS-Dienst am Gateway (ISO-TP, 11 Bit, mit Flow Control). */
        fun uds(req: IntArray, timeoutMs: Long = 4000): IntArray {
            if (raw) { cmd("ATH0"); cmd("ATCAF1"); cmd("ATSP6"); raw = false; header = "" }
            if (header != GW_REQ) {
                cmd("ATSH $GW_REQ"); cmd("ATCRA $GW_RESP"); cmd("ATFCSH $GW_REQ"); cmd("ATFCSD 30 00 00"); cmd("ATFCSM1")
                // Senden mehrteiliger Anfragen (STPX): der STN kennt das Flow-Control-
                // Paar nur fuer 7E0/7E8. Fuer das Gateway 710/77A eigenes Paar, sonst
                // "FC RX TIMEOUT" (FRPM Kap. 9 / STCFCPA).
                try { cmd("STCFCPC"); cmd("STCFCPA $GW_REQ, $GW_RESP") } catch (e: IOException) { AppLog.log("VZE: STCFCPA nicht moeglich: ${e.message}") }
                header = GW_REQ
            }
            val hex = req.joinToString("") { "%02X".format(it and 0xFF) }
            // Bis 7 Byte: normale Zeile (Single Frame). Laenger: STPX, der STN
            // segmentiert (First Frame, wartet auf Flow Control 77A, Consecutive
            // Frames). Eine normale Zeile >7 Byte lehnt der Adapter mit "?" ab.
            val resp = if (req.size > 7) cmd("STPX h:$GW_REQ, d:$hex, r:1", maxOf(timeoutMs, 6000)) else cmd(hex, timeoutMs)
            return parse(resp, req[0])
        }

        fun rawMode() {
            if (!raw) { cmd("ATCAF0"); raw = true }
        }

        /**
         * Rohe 29-Bit-Frames mitlesen (ATSP7, Header an, Filter id/mask), jede
         * Zeile ins Protokoll. Stoppt nach ms mit einem Zeichen (ELM: beliebige
         * Taste beendet ATMA). Gibt die Anzahl empfangener Frames zurück.
         */
        fun monitor(id: String, mask: String, ms: Long): Int {
            rawMode()
            cmd("ATSP7"); cmd("ATH1"); cmd("ATCF $id"); cmd("ATCM $mask")
            while (inp.available() > 0) inp.read()
            out.write("ATMA\r".toByteArray(Charsets.US_ASCII)); out.flush()
            AppLog.log("VZE  > ATMA (Filter $id/$mask, ${ms / 1000} s)")
            var n = 0
            val line = StringBuilder()
            val end = System.currentTimeMillis() + ms
            fun flush() {
                val l = line.toString().trim(); line.setLength(0)
                if (l.isNotEmpty() && l != ">") { AppLog.log("VZE  RX $l"); if (l.length > 8 && l.none { it == '?' }) n++ }
            }
            while (System.currentTimeMillis() < end) {
                if (inp.available() > 0) {
                    val ch = inp.read()
                    if (ch < 0) throw IOException("Verbindung zu")
                    if (ch == '\r'.code || ch == '\n'.code) flush() else line.append(ch.toChar())
                } else Thread.sleep(3)
            }
            out.write("x".toByteArray(Charsets.US_ASCII)); out.flush()
            val stop = System.currentTimeMillis() + 2000
            while (System.currentTimeMillis() < stop) {
                if (inp.available() > 0) {
                    val ch = inp.read()
                    if (ch == '>'.code) break
                    if (ch == '\r'.code || ch == '\n'.code) flush() else line.append(ch.toChar())
                } else Thread.sleep(3)
            }
            flush()
            // Filter zurücksetzen, sonst sieht der nächste UDS-Aufruf nichts
            cmd("ATCRA"); cmd("ATH0"); cmd("ATSP6")
            raw = true   // nächster uds() stellt ATCAF1/Header wieder her
            return n
        }

        /** STPX senden und bis zu n Empfangsframes (Filter ATCRA) einsammeln. */
        private fun stpxCollect(f: BapSign.Frame, n: Int, tMs: Int): List<String> {
            val r = cmd("STPX h:${f.idHex()}, d:${f.data.joinToString("") { "%02X".format(it) }}, t:$tMs, r:$n", tMs + 1500L)
            return r.lines().map { it.trim() }.filter { it.length > 8 && !it.contains("NO DATA") && !it.contains("?") }
        }

        fun responder(ms: Long, ans0: Map<Int, IntArray>, alternate: Boolean, speedNow: (() -> Int)? = null, stop: () -> Boolean): String {
            val ans = LinkedHashMap(ans0)
            var curSpeed = -1
            fun applySpeed(): Boolean {
                val sp = speedNow?.invoke() ?: return false
                if (sp == curSpeed) return false
                curSpeed = sp
                ans[0x10] = BapSign.pad(0x10, if (sp in 5..250) intArrayOf(0x01, sp, 0x00) else IntArray(0))
                AppLog.log("VZE: Tempo jetzt ${if (sp in 5..250) "$sp km/h" else "kein Schild"}")
                return true
            }
            applySpeed()
            rawMode()
            cmd("ATSP7"); cmd("ATH1"); cmd("ATCRA 17332101")
            val fsg = BapSign.VZA_FSG; val lsg = BapSign.VZA_LSG
            fun st(fct: Int, data: IntArray) = BapSign.bapFrames(fsg, 4, lsg, fct, data)
            var cand = 0
            var accepted: IntArray? = null
            var pending: List<BapSign.Frame> = st(0x02, BapSign.CONFIG_CANDIDATES[0])
            AppLog.log("VZE: Kamera spielen – Kandidat 0: " + GatewayRouting.hex(BapSign.CONFIG_CANDIDATES[0], " "))
            val asked = sortedSetOf<Int>()
            var lastHb = 0L
            var lastRx = 0L
            var reqForCand = 0
            var getAllCount = 0
            var lastSign = 0L
            var signToggle = false
            val fctList = (BapSign.SUPPORTED_FCTS + ans.keys).distinct().sorted()
            AppLog.log("VZE: FunctionList ${fctList.joinToString { "%02X".format(it) }}, Antworten ${ans.entries.joinToString { "%02X=".format(it.key) + GatewayRouting.hex(it.value, " ") }}")
            val end = if (ms == Long.MAX_VALUE) Long.MAX_VALUE else System.currentTimeMillis() + ms
            var lastGetAll = 0L
            while (System.currentTimeMillis() < end && !stop()) {
                // Mehrteiler: alle Frames ausser dem letzten ohne Warten senden
                val tMf = System.currentTimeMillis()
                for (f in pending.dropLast(1)) cmd(f.stpx(), 1500)
                if (pending.size > 2) AppLog.log("VZE: ${pending.size} Frames, Senden ${System.currentTimeMillis() - tMf} ms")
                // Antwort senden und im SELBEN Befehl auf die nächste Anfrage warten:
                // so geht die nächste Antwort ohne Verzug nach der Anfrage raus.
                val tSend = System.currentTimeMillis()
                if (lastRx > 0) AppLog.log("VZE: Antwort ${tSend - lastRx} ms nach Anfrage (App-seitig)")
                val rx = stpxCollect(pending.last(), 1, if (accepted == null) 6000 else 900)
                if (rx.isNotEmpty()) lastRx = System.currentTimeMillis() else lastRx = 0
                pending = emptyList()
                var nextGet: Int? = null
                for (l in rx) {
                    val p = BapSign.parseRx(l)
                    if (p == null) { AppLog.log("VZE  RX $l"); continue }
                    AppLog.log("VZE  RX $l  = ${p.second}")
                    if (p.second.op == 1 || p.second.op == 2) nextGet = p.second.fct
                }
                when (nextGet) {
                    null -> {}
                    0x02 -> if (accepted == null && ++reqForCand < 2) {
                        pending = st(0x02, BapSign.CONFIG_CANDIDATES[cand])
                    } else if (accepted == null) {
                        reqForCand = 0
                        cand++
                        if (cand >= BapSign.CONFIG_CANDIDATES.size) return "kein BAP_Config-Kandidat angenommen (${BapSign.CONFIG_CANDIDATES.size} probiert) – siehe Protokoll"
                        AppLog.log("VZE: Kandidat $cand: " + GatewayRouting.hex(BapSign.CONFIG_CANDIDATES[cand], " "))
                        pending = st(0x02, BapSign.CONFIG_CANDIDATES[cand])
                    } else pending = st(0x02, accepted!!)
                    else -> {
                        if (accepted == null) {
                            accepted = BapSign.CONFIG_CANDIDATES[cand]
                            AppLog.log("VZE: *** BAP_Config ANGENOMMEN: ${GatewayRouting.hex(accepted!!, " ")} (Kandidat $cand) ***")
                        }
                        if (asked.add(nextGet!!)) AppLog.log("VZE: Kombi fragt Fkt %02X".format(nextGet))
                        pending = when (nextGet) {
                            0x03 -> st(0x03, BapSign.functionList(fctList))
                            0x04 -> st(0x04, intArrayOf(0x0A))
                            0x01 -> {
                                // GetAll: Format unbekannt -> je Wiederholung eine andere Variante
                                // Angenommene Variante behalten; nur wenn der Kombi binnen 3 s
                                // erneut fragt (= abgelehnt), die nächste probieren.
                                val now0 = System.currentTimeMillis()
                                if (getAllCount > 0 && now0 - lastGetAll < 3000) getAllVariant = (getAllVariant + 1) % 5
                                getAllCount++
                                val v = getAllVariant
                                val d = BapSign.getAllVariant(v, ans)
                                lastGetAll = now0
                                if (d != null) {
                                    AppLog.log("VZE: GetAll -> Variante $v, StatusAll ${d.size} Byte: " + GatewayRouting.hex(d.copyOfRange(0, minOf(12, d.size)), " ") + if (d.size > 12) " .." else "")
                                    st(0x01, d)
                                } else {
                                    AppLog.log("VZE: GetAll -> Variante $v, einzelne Status " + BapSign.props(ans).joinToString { "%02X".format(it) })
                                    BapSign.props(ans).flatMap { st(it, ans.getValue(it)) }
                                }
                            }
                            else -> ans[nextGet]?.let {
                                if (it.size > 6) AppLog.log("VZE: Fkt %02X -> Status %d Byte: %s ..".format(nextGet, it.size, GatewayRouting.hex(it.copyOfRange(0, 6), " ")))
                                st(nextGet!!, it)
                            } ?: run {
                                AppLog.log("VZE: keine ANTWORT-Zeile für Fkt %02X".format(nextGet)); emptyList()
                            }
                        }
                    }
                }
                if (applySpeed()) lastSign = 0L
                if (pending.isEmpty() && accepted != null && getAllCount > 0 && ans[0x10] != null &&
                    System.currentTimeMillis() - lastSign > 6000) {
                    // Wie die Kamera: neues Schild als eigene Status-Nachricht auf Fkt 0x10.
                    // Abwechselnd Tempo und Tempo+10, damit eine Änderung sichtbar wird.
                    lastSign = System.currentTimeMillis()
                    val d = ans.getValue(0x10).copyOf()
                    if (alternate && d[0] == 0x01 && signToggle) d[1] = (d[1] + 10) and 0xFF
                    signToggle = !signToggle
                    AppLog.log("VZE: Schild senden (Status Fkt 10): " + GatewayRouting.hex(d.copyOfRange(0, 3), " ") + " + ${d.size - 3}x 00")
                    pending = st(0x10, d)
                }
                if (pending.isEmpty()) {
                    val now = System.currentTimeMillis()
                    pending = if (accepted != null && now - lastHb > 1000) { lastHb = now; BapSign.bapFrames(fsg, 3, lsg, 0x04, intArrayOf(0x0A)) }
                        else if (accepted == null) st(0x02, BapSign.CONFIG_CANDIDATES[cand])
                        else BapSign.bapFrames(fsg, 3, lsg, 0x04, intArrayOf(0x0A))
                }
            }
            cmd("ATH0"); cmd("ATSP6")
            return if (accepted == null) "BAP_Config nicht angenommen (bis Kandidat $cand) – siehe Protokoll"
            else "BAP_Config angenommen (${GatewayRouting.hex(accepted!!, " ")}), Kombi fragte Fkt ${asked.joinToString { "%02X".format(it) }}"
        }

        fun sendRaw(f: BapSign.Frame) {
            cmd(f.stpx(), 1500)
        }

        private fun parse(resp: String, service: Int): IntArray = try {
            GatewayRouting.parseUds(resp, service)
        } catch (e: GatewayRouting.UdsError) {
            throw IOException(e.message)
        }

        /**
         * Sitzung + Security Access + Werkstattcode, so wie es der Gateway-Code
         * fuer DID 0x05F0..0x05F9 verlangt (Dispatcher 0xBB004, Deskriptor
         * 0xA7788: Zugriff 03, Security-Typ 01, Sitzungsmaske 0C):
         *  - Sitzungsmaske 0x0C = nur Sitzung 0x40 (EOL) oder 0x4F (Entwicklung).
         *    In 0x03 antwortet das Gateway mit NRC 0x31, BEVOR der Regel-Handler
         *    laeuft (darum waren alle 256 Pruefbytes "falsch").
         *  - Sitzungswechsel loescht die Freischaltung (0xA7564) -> erst 10 40,
         *    dann 27 03/04.
         *  - Security-Typ 01 verlangt, dass in dieser Sitzung der Werkstattcode
         *    DID 0xF198 (6 Byte) geschrieben wurde (0xB0498 setzt das Flag),
         *    sonst NRC 0x24.
         */
        fun security() {
            try {
                uds(intArrayOf(0x10, 0x40))
            } catch (e: IOException) {
                AppLog.log("VZE: Sitzung 0x40 abgelehnt (${e.message}), versuche 0x4F")
                uds(intArrayOf(0x10, 0x4F))
            }
            val seedResp = uds(intArrayOf(0x27, 0x03))      // 67 03 <seed..>
            val seedData = seedResp.drop(2).toIntArray()
            if (seedData.size < 4) throw IOException("Seed zu kurz")
            val seed = GatewayRouting.seedFromBytes(seedData)
            if (seed == 0L) AppLog.log("VZE: Seed 0 -> schon freigeschaltet")
            else {
                val k = GatewayRouting.key(seed)
                val keyBytes = intArrayOf(0x27, 0x04, ((k shr 24) and 0xFF).toInt(), ((k shr 16) and 0xFF).toInt(), ((k shr 8) and 0xFF).toInt(), (k and 0xFF).toInt())
                uds(keyBytes)   // 67 04 = ok, sonst NRC
                AppLog.log("VZE: Security Access ok (Seed %08X)".format(seed))
            }
            uds(GatewayRouting.workshopCodeRequest())      // 6E F1 98
            AppLog.log("VZE: Werkstattcode F198 gesetzt")
        }

        fun readDid(slot: Int): IntArray? = try {
            uds(GatewayRouting.readRequest(slot)).drop(3).toIntArray().takeIf { it.isNotEmpty() }
        } catch (e: IOException) {
            if (e.message?.contains("NRC 31") == true || e.message?.contains("NRC 22") == true) null else throw e
        }

        fun writeDid(slot: Int, data: IntArray) {
            try {
                uds(GatewayRouting.writeRequest(slot, data))   // 6E <DID> = ok
            } catch (e: IOException) {
                // Gateway meldet "7F 2E 78" (EEPROM-Schreiben laeuft), die
                // endgueltige Antwort kam nicht mehr mit -> warten und zuruecklesen.
                if (e.message?.contains("NRC 78") != true) throw e
                AppLog.log("VZE: Gateway schreibt noch (NRC 78), lese Regel $slot zur Kontrolle zurück ...")
                Thread.sleep(2500)
                val back = readDid(slot)
                if (back == null || !back.contentEquals(data))
                    throw IOException("Schreiben nicht bestätigt (Regel $slot liest ${back?.let { GatewayRouting.describe(it) } ?: "nichts"})")
            }
        }
    }
}
