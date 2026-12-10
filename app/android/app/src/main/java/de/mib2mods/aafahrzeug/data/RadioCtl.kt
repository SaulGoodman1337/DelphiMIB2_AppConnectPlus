package de.mib2mods.aafahrzeug.data

import de.mib2mods.aafahrzeug.core.AppLog
import de.mib2mods.aafahrzeug.link.LinkManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * Steuerung des Handy-Tabs "Radio" (ui/RadioTab.kt). Gleiches Muster wie SetupCtl/SoundCtl: Befehle nacheinander ueber
 * aaapp -> aaradio (LinkManager.command, je bis 6 s), pro Schluessel nur der neueste (ein Schieberegler sendet nur den
 * Endwert). Rueckmeldung mit WriteCheck: Erfolg erst, wenn radio.txt den Zielwert zeigt. Schluessel der Rueckmeldung:
 *   tune        Ist = rad.khz          play        Ist = rad.play
 *   p.<b>.<i>   Ist = kHz des Platzes (0 = leer)
 *   n.<b>.<i>   Ist = RadioModel.nameHash(Name des Platzes)
 *   o.<b>       Ist = RadioModel.orderHash(kHz aller Plaetze)
 * aaradio liest selbst auch zurueck ("OK ..." bestaetigt, "OK? ..." gesendet, aber noch nicht gesehen); entscheidend fuer
 * die Anzeige ist der Ist-Wert in radio.txt.
 */
object RadioCtl {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val latest = ConcurrentHashMap<String, String>()
    private val shown = ConcurrentHashMap<String, Pair<Int, Long>>()
    private val open = java.util.concurrent.atomic.AtomicInteger(0)
    private var keep: Job? = null
    private var worker: Job? = null
    private val queue = Channel<Pair<String, ((String) -> Unit)?>>(Channel.UNLIMITED)

    private val _result = MutableStateFlow("")
    val result: StateFlow<String> = _result

    private val _rev = MutableStateFlow(0)
    val rev: StateFlow<Int> = _rev

    private fun text(k: String) = DataHub.get(k)?.text

    /** Ist-Wert je Rueckmelde-Schluessel aus radio.txt. */
    fun actual(key: String): Int? = when {
        key == "tune" -> text("rad.khz")?.trim()?.toIntOrNull()
        key == "play" -> text("rad.play")?.trim()?.toIntOrNull()
        key.startsWith("p.") -> if (text("rad.$key") == null) null else RadioModel.station(text("rad.$key"))?.khz ?: 0
        key.startsWith("n.") -> RadioModel.station(text("rad.p.${key.substring(2)}"))?.let { RadioModel.nameHash(it.name) }
        key.startsWith("o.") -> key.substring(2).toIntOrNull()?.let { b -> presets(b).takeIf { it.isNotEmpty() }?.let { p -> RadioModel.orderHash(p.map { it.khz }) } }
        else -> null
    }

    val check = WriteCheck(::actual)
    fun status(key: String) = check.status(key)

    fun available() = DataHub.get("rad.ok")?.let { System.currentTimeMillis() - it.ts < DataHub.STALE_MS } == true
    fun playing() = text("rad.play")?.trim() == "1"
    fun stationName() = text("rad.name")?.trim().orEmpty()
    fun list() = RadioModel.list(::text)
    fun presets(band: Int) = RadioModel.presets(band, ::text)

    /** Aktuelle Frequenz; ein gerade gesendeter Wert wird bis 8 s angezeigt (Radio braucht bis ~4 s fuer den Quellwechsel). */
    fun khz(): Int? {
        shown["tune"]?.let { (v, t) -> if (System.currentTimeMillis() - t < 8000) return v else shown.remove("tune") }
        return text("rad.khz")?.trim()?.toIntOrNull()?.takeIf { it > 0 }
    }

    fun tune(khz: Int, onError: ((String) -> Unit)? = null) {
        shown["tune"] = khz to System.currentTimeMillis(); _rev.value++
        send("tune", khz, RadioModel.cmdTune(khz), onError)
    }

    fun play(on: Boolean, onError: ((String) -> Unit)? = null) =
        send("play", if (on) 1 else 0, if (on) "rad play" else "rad pause", onError)

    fun store(band: Int, idx: Int, khz: Int, onError: ((String) -> Unit)? = null) =
        send("p.$band.$idx", khz, RadioModel.cmdSet(band, idx, khz), onError)

    fun delete(band: Int, idx: Int, onError: ((String) -> Unit)? = null) =
        send("p.$band.$idx", 0, RadioModel.cmdDel(band, idx), onError)

    fun rename(band: Int, idx: Int, name: String, onError: ((String) -> Unit)? = null) =
        send("n.$band.$idx", RadioModel.nameHash(name), RadioModel.cmdName(band, idx, name), onError)

    /** Platz [from] nach [to] verschieben, die dazwischen ruecken nach (Zielreihenfolge fuer die Rueckmeldung vorab berechnet). */
    fun move(band: Int, from: Int, to: Int, onError: ((String) -> Unit)? = null) {
        val p = presets(band)
        if (from !in p.indices || to !in p.indices || from == to) return
        val o = RadioModel.moveOrder(p.size, from, to)
        send("o.$band", RadioModel.orderHash(o.map { p[it].khz }), RadioModel.cmdMove(band, from, to), onError)
    }

    private fun send(key: String, want: Int?, cmd: String, onError: ((String) -> Unit)?) {
        check.start(key, want)
        if (latest.put(key, cmd) == null) queue.trySend(key to onError)
        if (worker == null) synchronized(this) {
            if (worker == null) worker = scope.launch {
                for ((k, err) in queue) {
                    val todo = latest.remove(k) ?: continue
                    val r = LinkManager.command(todo)
                    _result.value = r
                    check.sent(k, r)
                    LinkManager.syncAfterWrite(de.mib2mods.aafahrzeug.link.RadioPaths.RADIO)
                    AppLog.log("Radio: $todo -> $r")
                    if (!r.startsWith("OK")) {
                        if (k == "tune") shown.remove("tune")
                        _rev.value++
                        if (err != null) withContext(Dispatchers.Main) { err(r) }
                    }
                }
            }
        }
    }

    /** Radio-Tab sichtbar: radio.txt mitlesen und das Radio alle 10 s wach halten ("rad get"). */
    fun opened() {
        if (open.incrementAndGet() == 1) {
            RadioModel.active = true
            keep?.cancel()
            keep = scope.launch {
                while (true) {
                    if (LinkManager.state.value.tunnel) _result.value = LinkManager.command("rad get")
                    delay(10_000)
                }
            }
        }
    }

    fun closed() {
        if (open.decrementAndGet() <= 0) {
            open.set(0)
            RadioModel.active = false
            keep?.cancel()
        }
    }
}
