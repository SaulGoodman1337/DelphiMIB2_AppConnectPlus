package de.mib2mods.aafahrzeug.car

import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarIcon
import androidx.car.app.model.GridItem
import androidx.car.app.model.GridTemplate
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.Pane
import androidx.car.app.model.PaneTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.car.app.model.Toggle
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import de.mib2mods.aafahrzeug.R
import de.mib2mods.aafahrzeug.data.DataHub
import de.mib2mods.aafahrzeug.data.SoundCtl
import de.mib2mods.aafahrzeug.data.SoundModel
import de.mib2mods.aafahrzeug.data.SoundModel.Slider
import de.mib2mods.aafahrzeug.link.LinkManager

/*
 * Sound-Menue des Radios in Android Auto, v2 (09.12.): Seiten wie im VW-Menue, aber mit gezeichneten
 * Bildern (SoundArt): Klangkurve, Hoerposition im Innenraum, Wert als Bogen. Klangcharakter und
 * Klangfokus als Kachelraster (GridTemplate), Regler als Seite mit grossem Bogen und −/+.
 * Befehle laufen ueber SoundCtl (gemeinsam mit dem Handy-Tab "Sound").
 */

/** Basis der Sound-Seiten: Werte mitlesen, solange sichtbar; Fehler als CarToast. */
abstract class SoundBase(c: CarContext) : LiveScreen(c, 1000) {
    init {
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) = SoundCtl.opened()
            override fun onStop(owner: LifecycleOwner) = SoundCtl.closed()
        })
    }

    override fun key(): String = DataHub.values.value.entries.filter { it.key.startsWith("snd.") }
        .joinToString { it.key + it.value.text } + SoundCtl.lastResult + SoundCtl.rev.value + LinkManager.state.value.tunnel + SoundCtl.check.signature()

    val err: (String) -> Unit = { r -> CarToast.makeText(carContext, r, CarToast.LENGTH_LONG).show() }

    /** Ergebnis eines SoundCtl-Aufrufs: false = im Radio gesperrt -> Hinweis. */
    fun done(ok: Boolean) {
        if (!ok) CarToast.makeText(carContext, "Ändern im Radio gesperrt (GEM: AA Sound)", CarToast.LENGTH_LONG).show()
        invalidate()
    }

    /** Hinweiszeile, wenn (noch) keine Werte vom Radio da sind; null = alles gut. */
    fun hint(): Row? = when {
        !LinkManager.state.value.tunnel -> Row.Builder().setTitle("Keine Verbindung zum Radio").addText(LinkManager.state.value.status).build()
        !SoundCtl.known() -> Row.Builder().setTitle("Warte auf Werte vom Radio")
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

    /** Kachelraster; ohne Werte vom Radio stattdessen die Hinweisliste. */
    fun grid(title: String, items: List<GridItem>): Template {
        hint()?.let { return list(title, emptyList()) }
        val l = ItemList.Builder()
        items.forEach { l.addItem(it) }
        return GridTemplate.Builder().setTitle(title).setHeaderAction(Action.BACK).setSingleList(l.build()).build()
    }

    fun nav(title: String, text: String, image: CarIcon? = null, large: Boolean = false, open: () -> androidx.car.app.Screen): Row =
        Row.Builder().setTitle(title).addText(text).setBrowsable(true).apply {
            image?.let { setImage(it, if (large) Row.IMAGE_TYPE_LARGE else Row.IMAGE_TYPE_SMALL) }
        }.setOnClickListener { screenManager.push(open()) }.build()

    /** Zeile eines Reglers: "▰▰▰▰▱▱▱▱▱▱  +2", Tipp oeffnet die −/+-Seite. */
    fun sliderRow(s: Slider): Row {
        val r = SoundCtl.range(s)
        val v = SoundCtl.value(s.key)
        val t = if (r.first < 0) SoundModel.signed(v) else (v?.toString() ?: "--")
        val st = SoundCtl.status(s.key)?.text?.let { "   $it" } ?: ""
        return nav(s.label, "${SoundArt.bar(v, r)}   $t$st") { SoundAdjustScreen(carContext, s) }
    }

    /** Aktuelle Klangkurve: Preset-Kurve oder die eigenen Werte (Individuell). */
    fun curve(): IntArray = if (SoundCtl.value("charmode") == 0)
        SoundModel.TONES.map { SoundCtl.value(it.key) ?: 0 }.toIntArray()
    else SoundModel.characterCurve(SoundCtl.value("char") ?: 0)

    /** Aktuelle Hoerposition: Preset-Punkt oder Balance/Fader (Individuell). */
    fun point(): Pair<Int, Int> = if (SoundCtl.value("focusmode") == 0)
        (SoundCtl.value("bal") ?: 0) to (SoundCtl.value("fad") ?: 0)
    else SoundModel.focusPoint(SoundCtl.value("focus") ?: 2)
}

class SoundScreen(c: CarContext) : SoundBase(c) {
    override fun onGetTemplate(): Template {
        val ch = SoundCtl.value("char")
        val fm = SoundCtl.value("focusmode")
        val fo = SoundCtl.value("focus")
        val rows = ArrayList<Row>()
        val chName = if (SoundCtl.value("charmode") == 0) "Individuell" else ch?.let { SoundModel.CHARACTERS.getOrNull(it) } ?: "--"
        val show = de.mib2mods.aafahrzeug.core.Prefs.showUnavailable
        fun has(k: String) = show || SoundCtl.present(k)
        if (has("char") || has("bass")) rows += nav("Klangcharakter", "$chName  ·  Dynaudio", SoundArt.eq(curve(), size = 160), large = true) { SoundCharacterScreen(carContext) }
        val (b, f) = point()
        if (has("focus") || has("bal")) rows += nav("Klangfokus", (if (fm == 0) "Individuell" else fo?.let { SoundModel.FOCUS.getOrNull(it) } ?: "--") + "  ·  Dynaudio",
            SoundArt.focus(b, f, size = 160), large = true) { SoundFocusScreen(carContext) }
        rows += nav("Lautstärke", "Navi ${SoundCtl.value("nav") ?: "--"}  ·  Verkehr ${SoundCtl.value("ta") ?: "--"}  ·  GALA ${SoundCtl.value("gala") ?: "--"}",
            icon(R.drawable.ic_sound)) { SoundVolumeScreen(carContext) }
        val touch = SoundCtl.value("touch")
        if (has("touch")) rows += Row.Builder().setTitle("Touchscreen-Ton").setImage(icon(R.drawable.ic_snd_touch)).setToggle(Toggle.Builder { on ->
            done(SoundCtl.send("touch", if (on) 1 else 0, show = if (on) 1 else 0, onError = err))
        }.setChecked(touch == 1).build()).build()
        val call = SoundCtl.value("navcall")
        if (has("navcall")) rows += Row.Builder().setTitle("Keine Navi-Ansagen bei Telefonaten").setImage(icon(R.drawable.ic_snd_call)).setToggle(Toggle.Builder { on ->
            // Radio schaltet um; Anzeige: 0 = keine Ansagen waehrend Telefonat
            done(SoundCtl.send("navcall", show = if (on) 0 else 1, onError = err))
        }.setChecked(call == 0).build()).build()
        return list("Sound", rows)
    }
}

class SoundVolumeScreen(c: CarContext) : SoundBase(c) {
    override fun onGetTemplate(): Template {
        val rows = ArrayList<Row>()
        val show = de.mib2mods.aafahrzeug.core.Prefs.showUnavailable
        for (s in SoundModel.VOLUMES) if (show || SoundCtl.present(s.key)) rows += sliderRow(s)
        val aux = SoundCtl.value("aux")
        if (show || SoundCtl.present("aux")) rows += nav("AUX-Lautstärke", aux?.let { SoundModel.AUX.getOrNull(it) } ?: "--") { SoundChoiceScreen(carContext, "AUX-Lautstärke", "aux", SoundModel.AUX) }
        return list("Lautstärke", rows)
    }
}

class SoundCharacterScreen(c: CarContext) : SoundBase(c) {
    override fun onGetTemplate(): Template {
        val mode = SoundCtl.value("charmode")
        val cur = SoundCtl.value("char")
        val items = ArrayList<GridItem>()
        SoundModel.CHARACTERS.forEachIndexed { i, name ->
            val on = mode != 0 && cur == i
            items += GridItem.Builder().setTitle(if (on) "✓ $name" else name).setText(SoundModel.CHARACTER_TEXT[i])
                .setImage(SoundArt.eq(SoundModel.characterCurve(i), active = on), GridItem.IMAGE_TYPE_LARGE)
                .setOnClickListener { done(SoundCtl.setCharacter(i, err)) }.build()
        }
        val tones = SoundModel.TONES.map { SoundCtl.value(it.key) ?: 0 }.toIntArray()
        items += GridItem.Builder().setTitle(if (mode == 0) "✓ Individuell" else "Individuell").setText("Sub, Bass, Mitten, Höhen")
            .setImage(SoundArt.eq(tones, active = mode == 0), GridItem.IMAGE_TYPE_LARGE)
            .setOnClickListener {
                if (mode != 0) SoundCtl.send("charmode", 0, show = 0, onError = err)
                screenManager.push(SoundTonesScreen(carContext))
            }.build()
        return grid("Klangcharakter", items)
    }
}

class SoundTonesScreen(c: CarContext) : SoundBase(c) {
    override fun onGetTemplate(): Template {
        val rows = ArrayList<Row>()
        for (s in SoundModel.TONES) rows += sliderRow(s)
        rows += Row.Builder().setTitle("Alle auf 0").addText("Subwoofer, Bass, Mitten, Höhen").setOnClickListener {
            var ok = true
            for (s in SoundModel.TONES) ok = SoundCtl.setTone(s.key, 0, err) && ok
            done(ok)
        }.build()
        return list("Individuell", rows)
    }
}

class SoundFocusScreen(c: CarContext) : SoundBase(c) {
    override fun onGetTemplate(): Template {
        val mode = SoundCtl.value("focusmode")
        val cur = SoundCtl.value("focus")
        val items = ArrayList<GridItem>()
        SoundModel.FOCUS.forEachIndexed { i, name ->
            val on = mode != 0 && cur == i
            val (b, f) = SoundModel.focusPoint(i)
            items += GridItem.Builder().setTitle(if (on) "✓ $name" else name)
                .setImage(SoundArt.focus(b, f, active = on), GridItem.IMAGE_TYPE_LARGE)
                .setOnClickListener { done(SoundCtl.setFocus(i, err)) }.build()
        }
        val bal = SoundCtl.value("bal") ?: 0
        val fad = SoundCtl.value("fad") ?: 0
        items += GridItem.Builder().setTitle(if (mode == 0) "✓ Individuell" else "Individuell")
            .setText("Bal ${SoundModel.signed(bal)}  Fad ${SoundModel.signed(fad)}")
            .setImage(SoundArt.focus(bal, fad, active = mode == 0), GridItem.IMAGE_TYPE_LARGE)
            .setOnClickListener { screenManager.push(SoundBalFadScreen(carContext)) }.build()
        return grid("Klangfokus", items)
    }
}

class SoundBalFadScreen(c: CarContext) : SoundBase(c) {
    override fun onGetTemplate(): Template {
        val rows = ArrayList<Row>()
        val bal = SoundCtl.value("bal") ?: 0
        val fad = SoundCtl.value("fad") ?: 0
        rows += Row.Builder().setTitle("Hörposition").addText("Balance ${SoundModel.signed(bal)}  ·  Fader ${SoundModel.signed(fad)}")
            .setImage(SoundArt.focus(bal, fad, size = 160), Row.IMAGE_TYPE_LARGE).build()
        rows += sliderRow(SoundModel.BALANCE)
        rows += sliderRow(SoundModel.FADER)
        rows += Row.Builder().setTitle("Mitte").addText("Balance 0, Fader 0").setOnClickListener {
            done(SoundCtl.setBalFad(0, 0, err))
        }.build()
        return list("Klangfokus individuell", rows)
    }
}

/**
 * Ein Regler: grosser Bogen mit Wert (Pane-Bild, ab Car-API 4) und "−"/"+" (je ein Schritt, wie die
 * Tasten im VW-Menue). Bei Werten mit Vorzeichen setzt "0" in der Kopfleiste auf die Mitte.
 */
class SoundAdjustScreen(c: CarContext, private val s: Slider) : SoundBase(c) {
    private fun change(delta: Int) {
        val n = SoundModel.step(SoundCtl.value(s.key), delta, SoundCtl.range(s)) ?: return
        done(SoundCtl.set(s, n, err))
    }

    override fun onGetTemplate(): Template {
        val r = SoundCtl.range(s)
        val v = SoundCtl.value(s.key)
        val text = if (r.first < 0) SoundModel.signed(v) else (v?.toString() ?: "--")
        val p = Pane.Builder()
        hint()?.let { p.addRow(it) }
        val api = try { carContext.carAppApiLevel } catch (e: Exception) { 1 }
        if (api >= 4) p.setImage(SoundArt.dial(v, r, text))
        p.addRow(Row.Builder().setTitle(if (api >= 4) s.label else "${s.label}: $text").addText("${SoundArt.bar(v, r, 14)}   Bereich ${r.first} … ${r.last}")
            .apply { SoundCtl.status(s.key)?.let { addText(it.text) } }.build())
        p.addAction(Action.Builder().setIcon(icon(R.drawable.ic_snd_minus)).setTitle("Leiser".takeIf { s in SoundModel.VOLUMES } ?: "−")
            .setOnClickListener { change(-1) }.build())
        p.addAction(Action.Builder().setIcon(icon(R.drawable.ic_snd_plus)).setTitle("Lauter".takeIf { s in SoundModel.VOLUMES } ?: "+")
            .setOnClickListener { change(1) }.build())
        val t = PaneTemplate.Builder(p.build()).setTitle(s.label).setHeaderAction(Action.BACK)
        if (r.first < 0) t.setActionStrip(ActionStrip.Builder().addAction(Action.Builder().setTitle("0").setOnClickListener {
            if (v != 0) done(SoundCtl.set(s, 0, err))
        }.build()).build())
        return t.build()
    }
}

/** Auswahl aus wenigen festen Werten (AUX leise/mittel/laut). */
class SoundChoiceScreen(c: CarContext, private val title: String, private val key: String, private val names: List<String>) : SoundBase(c) {
    override fun onGetTemplate(): Template {
        val cur = SoundCtl.value(key)
        val st = SoundCtl.status(key)
        val rows = names.mapIndexed { i, n ->
            Row.Builder().setTitle(if (cur == i) "✓ $n" else n).apply { if (cur == i && st != null) addText(st.text) }.setOnClickListener {
                done(SoundCtl.send(key, i, show = i, onError = err))
            }.build()
        }
        return list(title, rows)
    }
}
