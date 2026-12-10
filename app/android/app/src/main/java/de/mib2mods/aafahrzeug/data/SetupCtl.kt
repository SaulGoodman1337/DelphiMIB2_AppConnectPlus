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
import java.util.concurrent.atomic.AtomicInteger

/**
 * Steuerung des VW-Fahrzeugmenues (AA-App "Fahrzeug-Einstellungen", car/SetupScreens.kt).
 * Gleiches Muster wie SoundCtl: Befehle nacheinander ueber aaapp -> aasetup (LinkManager.command,
 * je bis 6 s), pro Schluessel nur der neueste Wert; ein gesendeter Wert wird bis 8 s sofort
 * angezeigt (Steuergeraete im Auto antworten ueber BAP langsamer als der Verstaerker).
 * Sound-, Fahrzeug- und Reifenseite teilen sich die eine Befehlsdatei cmd.txt; LinkManager.command
 * ist deshalb synchronisiert (ein Befehl nach dem anderen).
 */
object SetupCtl {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val latest = ConcurrentHashMap<String, String>()
    private val shown = ConcurrentHashMap<String, Pair<Int, Long>>()
    private val open = AtomicInteger(0)
    private val seq = AtomicInteger(0)
    private var keep: Job? = null
    private var worker: Job? = null
    private val queue = Channel<Pair<String, ((String) -> Unit)?>>(Channel.UNLIMITED)

    private val _result = MutableStateFlow("")
    val result: StateFlow<String> = _result
    val lastResult: String get() = _result.value

    private val _rev = MutableStateFlow(0)
    val rev: StateFlow<Int> = _rev

    /** Rueckmeldung pro Punkt (Ist-Wert ohne die sofort angezeigte Annahme). */
    val check = WriteCheck({ k -> DataHub.get("cs.$k")?.text?.trim()?.toIntOrNull() })
    fun status(key: String) = check.status(key)

    fun value(key: String): Int? {
        shown[key]?.let { (v, t) -> if (System.currentTimeMillis() - t < 8000) return v else shown.remove(key) }
        return DataHub.get("cs.$key")?.text?.trim()?.toIntOrNull()
    }

    /** Im Auto vorhanden (Radio hat den Punkt geschrieben). */
    fun exists(key: String) = DataHub.get("cs.$key.a") != null
    /** Gerade bedienbar (VW: ausgegraut, z. B. Zündung aus). */
    fun enabled(key: String) = DataHub.get("cs.$key.a")?.text != "0"
    fun raw(key: String) = DataHub.get("cs.$key")?.text
    /** Werte kommen gerade frisch vom Radio (setup.txt in den letzten 10 s gelesen). */
    fun available() = DataHub.fresh("cs.ok") != null
    /** Es gibt einen Stand (frisch oder aus dem Cache der letzten Verbindung, ab 1.0.52). */
    fun known() = DataHub.get("cs.ok") != null
    fun canSet() = DataHub.get("cs.set")?.text != "0"

    /**
     * Sendet "car <key> [v]". [onError] laeuft auf dem Main-Thread, wenn das Radio nicht mit OK antwortet.
     * Rueckgabe false = Aendern im Radio gesperrt (aasetup.cfg set=0), nichts gesendet.
     */
    fun send(key: String, v: Int? = null, onError: ((String) -> Unit)? = null): Boolean {
        if (!canSet()) return false
        // STEP (Radio-Uhr/Datum): "+1"/"-1" ist kein Zielwert -> nicht als Wert anzeigen und nicht zusammenfassen
        val step = SetupModel.item(key)?.kind == SetupModel.Kind.STEP
        if (v != null && !step) { shown[key] = v to System.currentTimeMillis(); _rev.value++ }
        val slot = if (step) "$key#${seq.incrementAndGet()}" else key
        check.start(key, if (step) null else v, step = step)
        if (latest.put(slot, SetupModel.cmd(key, v)) == null) queue.trySend(slot to onError)
        if (worker == null) synchronized(this) {
            if (worker == null) worker = scope.launch {
                for ((k, err) in queue) {
                    val todo = latest.remove(k) ?: continue
                    val r = LinkManager.command(todo)
                    _result.value = r
                    check.sent(k.substringBefore('#'), r)
                    LinkManager.syncAfterWrite(de.mib2mods.aafahrzeug.link.RadioPaths.SETUP)
                    AppLog.log("Fahrzeug: $todo -> $r")
                    if (!r.startsWith("OK")) {
                        shown.remove(k.substringBefore('#')); _rev.value++
                        if (err != null) withContext(Dispatchers.Main) { err(r) }
                    }
                }
            }
        }
        return true
    }

    /** Einstellungsseite sichtbar: setup.txt mitlesen und das Radio alle 10 s wach halten ("car get"). */
    fun opened() {
        if (open.incrementAndGet() == 1) {
            SetupModel.active = true
            keep?.cancel()
            keep = scope.launch {
                while (true) {
                    if (LinkManager.state.value.tunnel) _result.value = LinkManager.command("car get")
                    delay(10_000)
                }
            }
        }
    }

    fun closed() {
        if (open.decrementAndGet() <= 0) {
            open.set(0)
            SetupModel.active = false
            keep?.cancel()
        }
    }
}
