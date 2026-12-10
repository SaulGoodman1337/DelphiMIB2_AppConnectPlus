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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Steuerung des Radio-Soundmenues, gemeinsam fuer die AA-Seiten (car/SoundScreens.kt) und den
 * Handy-Tab "Sound" (ui/SoundTab.kt). Befehle laufen nacheinander ueber aaapp -> aasound
 * (LinkManager.command, je bis 6 s); pro Schluessel wird nur der neueste Wert gesendet
 * (ein Schieberegler am Handy erzeugt viele Werte, das Radio bekommt nur den letzten).
 * Die Anzeige zeigt einen gesendeten Wert sofort (bis 5 s, danach gilt wieder sound.txt).
 */
object SoundCtl {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private val latest = ConcurrentHashMap<String, String>()
    private val shown = ConcurrentHashMap<String, Pair<Int, Long>>()
    private val open = AtomicInteger(0)
    private var keep: Job? = null
    private var worker: Job? = null
    private val queue = Channel<Triple<String, String, ((String) -> Unit)?>>(Channel.UNLIMITED)

    private val _result = MutableStateFlow("")
    /** Letzte Antwort des Radios ("OK ..." / "ERR ..."). */
    val result: StateFlow<String> = _result
    val lastResult: String get() = _result.value

    private val _rev = MutableStateFlow(0)
    /** Zaehlt jede lokale Aenderung (sofort angezeigter Wert), damit Oberflaechen neu zeichnen. */
    val rev: StateFlow<Int> = _rev

    /** Rueckmeldung pro Regler/Auswahl (Ist-Wert aus sound.txt ohne die sofort angezeigte Annahme). */
    val check = WriteCheck({ k -> DataHub.get("snd.$k")?.text?.trim()?.toIntOrNull() })
    fun status(key: String) = check.status(key)

    fun value(key: String): Int? {
        shown[key]?.let { (v, t) -> if (System.currentTimeMillis() - t < 5000) return v else shown.remove(key) }
        return DataHub.get("snd.$key")?.text?.trim()?.toIntOrNull()
    }

    fun range(s: SoundModel.Slider) = SoundModel.range(s, DataHub.get("snd.${s.key}.r")?.text)
    /** Werte kommen gerade frisch vom Radio (sound.txt in den letzten 10 s gelesen). */
    fun available() = DataHub.fresh("snd.ok") != null
    /** Es gibt einen Stand (frisch oder aus dem Cache der letzten Verbindung, ab 1.0.52). */
    fun known() = DataHub.get("snd.ok") != null
    /** Das Radio meldet diesen Wert (im Auto vorhanden); ohne bekannten Stand immer true. */
    fun present(key: String) = !known() || DataHub.get("snd.$key") != null
    fun canSet() = DataHub.get("snd.set")?.text != "0"

    /**
     * Sendet "snd <key> <werte>"; [show] = sofort angezeigter Wert fuer [showKey].
     * [onError] laeuft auf dem Main-Thread, wenn das Radio nicht mit OK antwortet.
     * Rueckgabe false = Aendern ist im Radio gesperrt (aasound.cfg set=0), nichts gesendet.
     */
    fun send(key: String, vararg v: Int, showKey: String = key, show: Int? = null, onError: ((String) -> Unit)? = null): Boolean {
        if (!canSet()) return false
        if (show != null) { shown[showKey] = show to System.currentTimeMillis(); _rev.value++ }
        check.start(showKey, show)
        val cmd = SoundModel.cmd(key, *v)
        // Reihenfolge bleibt erhalten (z. B. erst charmode 0, dann bass); pro Schluessel nur der neueste Wert.
        if (latest.put(key, cmd) == null) queue.trySend(Triple(key, showKey, onError))
        if (worker == null) synchronized(this) {
            if (worker == null) worker = scope.launch {
                for ((k, sk, err) in queue) {
                    val todo = latest.remove(k) ?: continue
                    val r = lock.withLock { LinkManager.command(todo) }
                    _result.value = r
                    check.sent(sk, r)
                    LinkManager.syncAfterWrite(de.mib2mods.aafahrzeug.link.RadioPaths.SOUND)
                    if (!r.startsWith("OK")) {
                        shown.remove(sk); _rev.value++
                        AppLog.log("Sound: $todo -> $r")
                        if (err != null) withContext(Dispatchers.Main) { err(r) }
                    }
                }
            }
        }
        return true
    }

    /** Tonwert (sub/bass/mid/treble) setzen: schaltet vorher auf "Individuell" (wie das VW-Menue). */
    fun setTone(key: String, v: Int, onError: ((String) -> Unit)? = null): Boolean {
        if (!canSet()) return false
        if (value("charmode") != 0) send("charmode", 0, show = 0, onError = onError)
        return send(key, v, show = v, onError = onError)
    }

    /** Balance/Fader setzen: schaltet vorher den Klangfokus auf "Individuell". */
    fun setBalFad(bal: Int, fad: Int, onError: ((String) -> Unit)? = null): Boolean {
        if (!canSet()) return false
        if (value("focusmode") != 0) send("focusmode", 0, show = 0, onError = onError)
        shown["fad"] = fad to System.currentTimeMillis()
        return send("balfad", bal, fad, showKey = "bal", show = bal, onError = onError)
    }

    /** Dynaudio-Preset waehlen (Authentic/Soft/Dynamic/Speech). */
    fun setCharacter(i: Int, onError: ((String) -> Unit)? = null): Boolean {
        if (!send("char", i, show = i, onError = onError)) return false
        if (value("charmode") != 1) send("charmode", 1, show = 1, onError = onError)
        return true
    }

    /** Klangfokus-Preset waehlen (Fahrer/Beifahrer/Alle/Hinten). */
    fun setFocus(i: Int, onError: ((String) -> Unit)? = null): Boolean {
        if (!canSet()) return false
        if (value("focusmode") != 1) send("focusmode", 1, show = 1, onError = onError)
        return send("focus", i, show = i, onError = onError)
    }

    /** Ein Regler aus SoundModel (Lautstaerke, Ton, Balance/Fader) auf [v]. */
    fun set(s: SoundModel.Slider, v: Int, onError: ((String) -> Unit)? = null): Boolean = when (s.key) {
        "sub", "bass", "mid", "treble" -> setTone(s.key, v, onError)
        "bal" -> setBalFad(v, value("fad") ?: 0, onError)
        "fad" -> setBalFad(value("bal") ?: 0, v, onError)
        else -> send(s.key, v, show = v, onError = onError)
    }

    /** Sound-Seite/Tab sichtbar: sound.txt mitlesen und das Radio alle 10 s wach halten ("snd get"). */
    fun opened() {
        if (open.incrementAndGet() == 1) {
            SoundModel.active = true
            keep?.cancel()
            keep = scope.launch {
                while (true) {
                    if (LinkManager.state.value.tunnel) lock.withLock { _result.value = LinkManager.command("snd get") }
                    delay(10_000)
                }
            }
        }
    }

    fun closed() {
        if (open.decrementAndGet() <= 0) {
            open.set(0)
            SoundModel.active = false
            keep?.cancel()
        }
    }
}
