package de.mib2mods.aafahrzeug.obd

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import de.mib2mods.aafahrzeug.core.AppLog
import de.mib2mods.aafahrzeug.core.Prefs
import de.mib2mods.aafahrzeug.data.DataHub
import de.mib2mods.aafahrzeug.data.SignalDef
import de.mib2mods.aafahrzeug.data.Signals
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

/**
 * Zweite Datenquelle neben dem Radio: OBDLink MX+ (STN2255, Bluetooth Classic
 * SPP) direkt am Handy. Unabhaengig vom Dongle-Tunnel und vom Radio, liest per
 * ISO 15765-4 (CAN 11 Bit 500 kbit/s, ATSP6) die eigenen Befehle aus
 * [ObdCommand] reihum. Nur lesend (Mode 01 / UDS 0x22); keine Schreib- oder
 * Codierdienste.
 *
 * Laeuft nur, solange jemand Werte braucht ([acquire], z. B. Dashboard sichtbar)
 * und in den Werkzeugen "OBD an" gesetzt ist. Verbindungsabbruch: neuer
 * Versuch nach 5 s.
 *
 * Init-Folge: ATZ (Reset), ATE0 (kein Echo), ATL0, ATS1, ATH0, ATCAF1,
 * ATAT1 (adaptive Wartezeit), ATSP6. Je Befehl ATSH <header> nur bei Wechsel.
 * Passives Mitschneiden (STP 31 / STMA) ist hier bewusst noch nicht drin, das
 * kommt mit den CAN-IDs aus der Fahrzeugforschung.
 */
object ObdSource {
    private val SPP: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val users = AtomicInteger(0)
    private var job: Job? = null
    private lateinit var app: Context
    private val _status = MutableStateFlow("aus")
    val status: StateFlow<String> = _status

    @Volatile var commands: List<ObdCommand> = emptyList()
        private set

    fun init(c: Context) {
        app = c.applicationContext
        reload()
    }

    /** Befehle aus den Einstellungen laden (leer = Vorbelegung). */
    fun reload() {
        val t = Prefs.obdCommands
        commands = if (t.isBlank()) ObdCommand.DEFAULTS else ObdCommand.parseAll(t)
        Signals.extra = commands.map {
            SignalDef("obd.${it.key}", it.label, it.unit, it.min, it.max, if (it.max - it.min <= 5) 2 else if (it.max - it.min <= 50) 1 else 0, "OBD")
        }
    }

    fun save(list: List<ObdCommand>) {
        Prefs.obdCommands = list.joinToString("\n") { it.line() }
        reload()
    }

    @Synchronized
    fun acquire() {
        users.incrementAndGet()
        evaluate()
    }

    @Synchronized
    fun release() {
        if (users.decrementAndGet() <= 0) users.set(0)
        evaluate()
    }

    @Synchronized
    fun evaluate() {
        val on = !paused && Prefs.obdOn && Prefs.obdDevice.isNotEmpty() && users.get() > 0
        if (on && job?.isActive != true) job = scope.launch { loop() }
        else if (!on) {
            job?.cancel(); job = null
            _status.value = if (!Prefs.obdOn) "aus" else if (Prefs.obdDevice.isEmpty()) "kein Adapter gewählt" else "bereit (nur bei sichtbarem Dashboard aktiv)"
        }
    }

    /** Gesetzt, solange ein anderer Teil (VZE) den Adapter exklusiv braucht. */
    @Volatile private var paused = false
    /** Aktuell offene Verbindung des Pollers (zum aktiven Schliessen). */
    @Volatile private var current: BluetoothSocket? = null

    /**
     * Pollen sofort beenden und die Bluetooth-Verbindung aktiv schliessen, damit
     * VZE den MX+ (nur eine SPP-Verbindung moeglich) bekommt. Bis [resume] startet
     * das Pollen auch dann nicht neu, wenn Dashboard/AA es anfordern.
     * Rueckgabe true = hatte eine Verbindung/lief.
     */
    @Synchronized
    fun hardStop(): Boolean {
        paused = true
        val was = job?.isActive == true || current != null
        job?.cancel(); job = null
        try { current?.close() } catch (_: Exception) { }   // loest blockierende Lese-/Verbindungsaufrufe
        current = null
        if (was) _status.value = "pausiert (VZE nutzt den Adapter)"
        return was
    }

    @Synchronized
    fun resume() {
        paused = false
        evaluate()
    }

    @SuppressLint("MissingPermission")
    fun bonded(): List<Pair<String, String>> = try {
        adapter()?.bondedDevices?.map { (it.name ?: it.address) to it.address }?.sortedBy { !it.first.contains("OBD", true) } ?: emptyList()
    } catch (e: SecurityException) {
        emptyList()
    }

    private fun adapter(): BluetoothAdapter? = app.getSystemService(BluetoothManager::class.java)?.adapter

    private class Conn(val sock: BluetoothSocket) {
        val inp: InputStream = sock.inputStream
        val out: OutputStream = sock.outputStream

        fun cmd(c: String, timeoutMs: Long = 3000): String {
            while (inp.available() > 0) inp.read()
            out.write((c + "\r").toByteArray(Charsets.US_ASCII))
            out.flush()
            val sb = StringBuilder()
            val end = System.currentTimeMillis() + timeoutMs
            while (System.currentTimeMillis() < end) {
                if (inp.available() > 0) {
                    val ch = inp.read()
                    if (ch < 0) throw IOException("Verbindung zu")
                    if (ch == '>'.code) return sb.toString().replace("\r", "\n").trim()
                    sb.append(ch.toChar())
                } else Thread.sleep(5)
            }
            throw IOException("Zeitüberschreitung bei $c")
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun loop() {
        while (currentCoroutineContext().isActive) {
            var sock: BluetoothSocket? = null
            try {
                val dev: BluetoothDevice = adapter()?.getRemoteDevice(Prefs.obdDevice) ?: throw IOException("Bluetooth aus")
                _status.value = "verbinde mit ${dev.name ?: dev.address} ..."
                try { adapter()?.cancelDiscovery() } catch (_: SecurityException) { }   // braucht ab Android 12 BLUETOOTH_SCAN; fuer gekoppelte Geraete unnoetig
                sock = dev.createRfcommSocketToServiceRecord(SPP)
                current = sock
                sock.connect()
                val c = Conn(sock)
                val id = c.cmd("ATZ", 5000)
                for (i in listOf("ATE0", "ATL0", "ATS1", "ATH0", "ATCAF1", "ATAT1", "ATSP6")) c.cmd(i)
                _status.value = "verbunden: ${id.lines().lastOrNull { it.isNotBlank() } ?: "ELM"}"
                AppLog.log("OBD verbunden: $id")
                poll(c)
            } catch (e: SecurityException) {
                _status.value = "Bluetooth-Berechtigung fehlt"
            } catch (e: Exception) {
                if (!currentCoroutineContext().isActive) break
                _status.value = "Fehler: ${e.message}, neuer Versuch in 5 s"
                AppLog.log("OBD: ${e.message}")
            } finally {
                try { sock?.close() } catch (_: Exception) { }
                if (current === sock) current = null
                DataHub.remove("obd.")
            }
            delay(5000)
        }
    }

    private suspend fun poll(c: Conn) {
        val next = HashMap<String, Long>()
        var header = ""
        var proto29 = false
        var errors = 0
        while (currentCoroutineContext().isActive) {
            val now = System.currentTimeMillis()
            val due = commands.filter { (next[it.key] ?: 0) <= now }
            if (due.isEmpty()) {
                delay(20); continue
            }
            for (cmd in due) {
                next[cmd.key] = System.currentTimeMillis() + cmd.everyMs
                try {
                    val v: Double
                    if (cmd.adapter) {
                        v = Formula(cmd.formula).eval(IntArray(0), ElmParser.number(c.cmd(cmd.request)))
                    } else {
                        val h = cmd.header.ifEmpty { "7DF" }
                        if (h != header) {
                            val want29 = h.length > 3
                            if (want29 != proto29) {
                                c.cmd(if (want29) "ATSP7" else "ATSP6"); proto29 = want29
                            }
                            c.cmd("ATSH $h"); header = h
                        }
                        val raw = c.cmd(cmd.request, 2000)
                        v = Formula(cmd.formula).eval(ElmParser.bytes(cmd.request, raw))
                    }
                    val def = Signals.def("obd.${cmd.key}")
                    val dec = def?.decimals ?: 0
                    DataHub.put("obd.${cmd.key}", v, String.format(Locale.GERMANY, "%.${dec}f", v))
                    errors = 0
                } catch (e: ElmParser.NoData) {
                    next[cmd.key] = System.currentTimeMillis() + maxOf(cmd.everyMs, 10_000)   // nicht unterstuetzt: seltener fragen
                } catch (e: IOException) {
                    throw e
                } catch (e: Exception) {
                    if (++errors > 50) throw IOException("zu viele Fehler: ${e.message}")
                }
            }
        }
    }
}
