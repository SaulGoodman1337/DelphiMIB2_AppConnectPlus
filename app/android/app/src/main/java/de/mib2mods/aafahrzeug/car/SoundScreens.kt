package de.mib2mods.aafahrzeug.car

import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.model.Action
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.Pane
import androidx.car.app.model.PaneTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.car.app.model.Toggle
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import de.mib2mods.aafahrzeug.core.AppLog
import de.mib2mods.aafahrzeug.data.DataHub
import de.mib2mods.aafahrzeug.data.SoundModel
import de.mib2mods.aafahrzeug.data.SoundModel.Slider
import de.mib2mods.aafahrzeug.link.LinkManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Sound-Menue des Radios in Android Auto (Seiten wie VW: Lautstaerke, Klangcharakter,
 * Klangfokus, Touchscreen-Ton, keine Navi-Ansagen bei Telefonaten). Befehle laufen
 * nacheinander ueber aaapp -> aasound; pro Schluessel wird nur der neueste Wert gesendet,
 * die Anzeige zeigt ihn sofort (bis zu 5 s, dann gilt wieder der Radiowert).
 */
object SoundCtl {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private val latest = ConcurrentHashMap<String, String>()
    private val shown = ConcurrentHashMap<String, Pair<Int, Long>>()
    private val open = AtomicInteger(0)
    private var keep: Job? = null
    private var worker: Job? = null
    private val queue = Channel<Triple<String, String, CarContext>>(Channel.UNLIMITED)
    @Volatile var lastResult: String = ""

    fun value(key: String): Int? {
        shown[key]?.let { (v, t) -> if (System.currentTimeMillis() - t < 5000) return v else shown.remove(key) }
        return DataHub.get("snd.$key")?.text?.trim()?.toIntOrNull()
    }

    fun range(s: Slider) = SoundModel.range(s, DataHub.get("snd.${s.key}.r")?.text)
    fun available() = DataHub.get("snd.ok") != null
    fun canSet() = DataHub.get("snd.set")?.text != "0"

    /** Sendet "snd <key> <werte>"; [show] = sofort angezeigter Wert fuer [showKey]. */
    fun send(c: CarContext, key: String, vararg v: Int, showKey: String = key, show: Int? = null) {
        if (!canSet()) {
            CarToast.makeText(c, "Ändern im Radio gesperrt (GEM: AA Sound)", CarToast.LENGTH_LONG).show(); return
        }
        if (show != null) shown[showKey] = show to System.currentTimeMillis()
        val cmd = SoundModel.cmd(key, *v)
        // Reihenfolge bleibt erhalten (z. B. erst charmode 0, dann bass); pro Schluessel nur der neueste Wert.
        if (latest.put(key, cmd) == null) queue.trySend(Triple(key, showKey, c))
        if (worker == null) synchronized(this) {
            if (worker == null) worker = scope.launch {
                for ((k, sk, ctx) in queue) {
                    val todo = latest.remove(k) ?: continue
                    val r = lock.withLock { LinkManager.command(todo) }
                    lastResult = r
                    if (!r.startsWith("OK")) {
                        shown.remove(sk)
                        AppLog.log("Sound: $todo -> $r")
                        withContext(Dispatchers.Main) { CarToast.makeText(ctx, r, CarToast.LENGTH_LONG).show() }
                    }
                }
            }
        }
    }

    /** Sound-Seite sichtbar: sound.txt mitlesen und das Radio alle 10 s wach halten ("snd get"). */
    fun opened() {
        if (open.incrementAndGet() == 1) {
            SoundModel.active = true
            keep?.cancel()
            keep = scope.launch {
                while (true) {
                    lock.withLock { lastResult = LinkManager.command("snd get") }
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

/** Basis der Sound-Seiten: Werte mitlesen, solange sichtbar. */
abstract class SoundBase(c: CarContext) : LiveScreen(c, 1000) {
    init {
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) = SoundCtl.opened()
            override fun onStop(owner: LifecycleOwner) = SoundCtl.closed()
        })
    }

    override fun key(): String = DataHub.values.value.entries.filter { it.key.startsWith("snd.") }
        .joinToString { it.key + it.value.text } + SoundCtl.lastResult + LinkManager.state.value.tunnel

    /** Hinweiszeile, wenn (noch) keine Werte vom Radio da sind; null = alles gut. */
    fun hint(): Row? = when {
        !LinkManager.state.value.tunnel -> Row.Builder().setTitle("Keine Verbindung zum Radio").addText(LinkManager.state.value.status).build()
        !SoundCtl.available() -> Row.Builder().setTitle("Warte auf Werte vom Radio")
            .addText(if (SoundCtl.lastResult.startsWith("ERR")) SoundCtl.lastResult else "HMI-Erweiterung mit aasound nötig (SD-Paket)").build()
        else -> null
    }

    fun list(title: String, rows: List<Row>): Template {
        val max = limit(androidx.car.app.constraints.ConstraintManager.CONTENT_LIMIT_TYPE_LIST, 6)
        val l = ItemList.Builder()
        var n = 0
        hint()?.let { l.addItem(it); n++ }
        for (r in rows) { if (n >= max) break; l.addItem(r); n++ }
        return ListTemplate.Builder().setTitle(title).setHeaderAction(Action.BACK).setSingleList(l.build()).build()
    }

    fun nav(title: String, text: String, open: () -> androidx.car.app.Screen): Row =
        Row.Builder().setTitle(title).addText(text).setBrowsable(true).setOnClickListener { screenManager.push(open()) }.build()
}

class SoundScreen(c: CarContext) : SoundBase(c) {
    override fun onGetTemplate(): Template {
        val ch = SoundCtl.value("char")
        val fm = SoundCtl.value("focusmode")
        val fo = SoundCtl.value("focus")
        val rows = ArrayList<Row>()
        rows += nav("Lautstärke", "Ansagen, Einschaltlautstärke, GALA, AUX") { SoundVolumeScreen(carContext) }
        rows += nav("Dynaudio Klangcharakter",
            (if (SoundCtl.value("charmode") == 0) "Individuell" else ch?.let { SoundModel.CHARACTERS.getOrNull(it) } ?: "--") +
                "  ·  Sub ${SoundModel.signed(SoundCtl.value("sub"))} Bass ${SoundModel.signed(SoundCtl.value("bass"))}") { SoundCharacterScreen(carContext) }
        rows += nav("Dynaudio Klangfokus", if (fm == 0) "Individuell" else fo?.let { SoundModel.FOCUS.getOrNull(it) } ?: "--") { SoundFocusScreen(carContext) }
        val touch = SoundCtl.value("touch")
        rows += Row.Builder().setTitle("Touchscreen-Ton").setToggle(Toggle.Builder { on ->
            SoundCtl.send(carContext, "touch", if (on) 1 else 0, show = if (on) 1 else 0); invalidate()
        }.setChecked(touch == 1).build()).build()
        val call = SoundCtl.value("navcall")
        rows += Row.Builder().setTitle("Keine Navi-Ansagen bei Telefonaten").setToggle(Toggle.Builder { on ->
            // Radio schaltet um; Anzeige: 0 = keine Ansagen waehrend Telefonat
            SoundCtl.send(carContext, "navcall", showKey = "navcall", show = if (on) 0 else 1); invalidate()
        }.setChecked(call == 0).build()).build()
        return list("Sound", rows)
    }
}

class SoundVolumeScreen(c: CarContext) : SoundBase(c) {
    override fun onGetTemplate(): Template {
        val rows = ArrayList<Row>()
        for (s in SoundModel.VOLUMES) {
            val r = SoundCtl.range(s)
            rows += nav(s.label, "${SoundCtl.value(s.key) ?: "--"}  (${r.first} … ${r.last})") { SoundAdjustScreen(carContext, s) }
        }
        val aux = SoundCtl.value("aux")
        rows += nav("AUX-Lautstärke", aux?.let { SoundModel.AUX.getOrNull(it) } ?: "--") { SoundChoiceScreen(carContext, "AUX-Lautstärke", "aux", SoundModel.AUX) }
        return list("Lautstärke", rows)
    }
}

class SoundCharacterScreen(c: CarContext) : SoundBase(c) {
    override fun onGetTemplate(): Template {
        val mode = SoundCtl.value("charmode")
        val cur = SoundCtl.value("char")
        val rows = ArrayList<Row>()
        SoundModel.CHARACTERS.forEachIndexed { i, name ->
            val on = mode != 0 && cur == i
            rows += Row.Builder().setTitle(if (on) "● $name" else name).addText(if (on) "aktiv" else "wählen").setOnClickListener {
                SoundCtl.send(carContext, "char", i, show = i)
                if (mode != 1) SoundCtl.send(carContext, "charmode", 1, show = 1)
                invalidate()
            }.build()
        }
        rows += nav(if (mode == 0) "● Individuell" else "Individuell",
            SoundModel.TONES.joinToString("  ") { "${it.label.take(4)} ${SoundModel.signed(SoundCtl.value(it.key))}" }) { SoundTonesScreen(carContext) }
        return list("Klangcharakter", rows)
    }
}

class SoundTonesScreen(c: CarContext) : SoundBase(c) {
    override fun onGetTemplate(): Template {
        val rows = ArrayList<Row>()
        for (s in SoundModel.TONES) {
            val r = SoundCtl.range(s)
            rows += nav(s.label, "${SoundModel.signed(SoundCtl.value(s.key))}  (${r.first} … ${r.last})") { SoundAdjustScreen(carContext, s) }
        }
        rows += Row.Builder().setTitle("Alle auf 0").addText("Subwoofer, Bass, Mitten, Höhen").setOnClickListener {
            for (s in SoundModel.TONES) SoundCtl.send(carContext, s.key, 0, show = 0)
            invalidate()
        }.build()
        return list("Individuell", rows)
    }
}

class SoundFocusScreen(c: CarContext) : SoundBase(c) {
    override fun onGetTemplate(): Template {
        val mode = SoundCtl.value("focusmode")
        val cur = SoundCtl.value("focus")
        val rows = ArrayList<Row>()
        SoundModel.FOCUS.forEachIndexed { i, name ->
            val on = mode != 0 && cur == i
            rows += Row.Builder().setTitle(if (on) "● $name" else name).addText(if (on) "aktiv" else "wählen").setOnClickListener {
                if (mode != 1) SoundCtl.send(carContext, "focusmode", 1, show = 1)
                SoundCtl.send(carContext, "focus", i, show = i)
                invalidate()
            }.build()
        }
        rows += nav(if (mode == 0) "● Individuell" else "Individuell",
            "Balance ${SoundModel.signed(SoundCtl.value("bal"))}  Fader ${SoundModel.signed(SoundCtl.value("fad"))}") { SoundBalFadScreen(carContext) }
        return list("Klangfokus", rows)
    }
}

class SoundBalFadScreen(c: CarContext) : SoundBase(c) {
    override fun onGetTemplate(): Template {
        val rows = ArrayList<Row>()
        for (s in listOf(SoundModel.BALANCE, SoundModel.FADER)) {
            val r = SoundCtl.range(s)
            rows += nav(s.label, "${SoundModel.signed(SoundCtl.value(s.key))}  (${r.first} … ${r.last})") { SoundAdjustScreen(carContext, s) }
        }
        rows += Row.Builder().setTitle("Mitte").addText("Balance 0, Fader 0").setOnClickListener {
            if (SoundCtl.value("focusmode") != 0) SoundCtl.send(carContext, "focusmode", 0, show = 0)
            SoundCtl.send(carContext, "balfad", 0, 0, showKey = "bal", show = 0)
            invalidate()
        }.build()
        return list("Klangfokus individuell", rows)
    }
}

/** Ein Regler: aktueller Wert, "−" und "+" (je ein Schritt, wie die Tasten im VW-Menue). */
class SoundAdjustScreen(c: CarContext, private val s: Slider) : SoundBase(c) {
    private fun change(delta: Int) {
        val r = SoundCtl.range(s)
        val n = SoundModel.step(SoundCtl.value(s.key), delta, r) ?: return
        when (s.key) {
            "sub", "bass", "mid", "treble" -> {
                if (SoundCtl.value("charmode") == 1) SoundCtl.send(carContext, "charmode", 0, show = 0)
                SoundCtl.send(carContext, s.key, n, show = n)
            }
            "bal", "fad" -> {
                if (SoundCtl.value("focusmode") != 0) SoundCtl.send(carContext, "focusmode", 0, show = 0)
                val bal = if (s.key == "bal") n else SoundCtl.value("bal") ?: 0
                val fad = if (s.key == "fad") n else SoundCtl.value("fad") ?: 0
                SoundCtl.send(carContext, "balfad", bal, fad, showKey = s.key, show = n)
            }
            else -> SoundCtl.send(carContext, s.key, n, show = n)
        }
        invalidate()
    }

    override fun onGetTemplate(): Template {
        val r = SoundCtl.range(s)
        val v = SoundCtl.value(s.key)
        val p = Pane.Builder()
        hint()?.let { p.addRow(it) }
        p.addRow(Row.Builder().setTitle(if (s.min < 0) SoundModel.signed(v) else (v?.toString() ?: "--"))
            .addText("Bereich ${r.first} … ${r.last}").build())
        p.addAction(Action.Builder().setTitle("  −  ").setOnClickListener { change(-1) }.build())
        p.addAction(Action.Builder().setTitle("  +  ").setOnClickListener { change(1) }.build())
        return PaneTemplate.Builder(p.build()).setTitle(s.label).setHeaderAction(Action.BACK).build()
    }
}

/** Auswahl aus wenigen festen Werten (AUX leise/mittel/laut). */
class SoundChoiceScreen(c: CarContext, private val title: String, private val key: String, private val names: List<String>) : SoundBase(c) {
    override fun onGetTemplate(): Template {
        val cur = SoundCtl.value(key)
        val rows = names.mapIndexed { i, n ->
            Row.Builder().setTitle(if (cur == i) "● $n" else n).setOnClickListener {
                SoundCtl.send(carContext, key, i, show = i); invalidate()
            }.build()
        }
        return list(title, rows)
    }
}
