package de.mib2mods.aafahrzeug.car

import android.content.Intent
import androidx.car.app.CarAppService
import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.constraints.ConstraintManager
import androidx.car.app.model.Action
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.MessageTemplate
import androidx.car.app.model.Pane
import androidx.car.app.model.PaneTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.car.app.model.Toggle
import androidx.car.app.validation.HostValidator
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import de.mib2mods.aafahrzeug.R
import de.mib2mods.aafahrzeug.data.DataHub
import de.mib2mods.aafahrzeug.data.SetupCtl
import de.mib2mods.aafahrzeug.data.SetupModel
import de.mib2mods.aafahrzeug.data.SetupModel.Item
import de.mib2mods.aafahrzeug.data.SetupModel.Kind
import de.mib2mods.aafahrzeug.link.LinkManager

/*
 * Dritte App in Android Auto: "Fahrzeug-Einstellungen" = VW-Menue CAR -> Einstellungen
 * (Licht, Spiegel und Wischer, Oeffnen und Schliessen, Einparkhilfe, Auto Hold, Multifunktionsanzeige,
 * Service, Reifen), ab 1.0.49 dazu aus dem Radio-SETUP Anzeige, Uhrzeit und Datum, Einheiten sowie
 * Oelwechsel-Reset und Fahrzeug-Werkseinstellungen (mit Rueckfrage). Auch als Kachel "Fahrzeug" in AppConnect+. Eigener Eintrag im AA-Startbildschirm (eigener CarAppService, Kategorie IOT).
 * Gezeigt wird nur, was das Radio als im Auto vorhanden meldet (HMI-Komponente aasetup, cs.*).
 * Befehle ueber SetupCtl; das Radio loest dieselben HMI-Events aus wie das VW-Menue.
 */
class SetupCarService : CarAppService() {
    override fun createHostValidator(): HostValidator = HostValidator.ALLOW_ALL_HOSTS_VALIDATOR

    override fun onCreateSession(): Session = object : Session() {
        /** SETUP-Taste (aakeys "radiosetup" -> open.txt "setupradio"): Startseite unten, Radio-Einstellungen oben. */
        override fun onCreateScreen(intent: Intent): Screen {
            if (intent.getStringExtra(CarOpen.EXTRA) != "setupradio") return SetupScreen(carContext)
            carContext.getCarService(androidx.car.app.ScreenManager::class.java).push(SetupScreen(carContext))
            return SetupRadioScreen(carContext)
        }

        /** CAR-/SETUP-Taste, App laeuft schon: Startseite bzw. Radio-Einstellungen zeigen. */
        override fun onNewIntent(intent: Intent) {
            val sm = carContext.getCarService(androidx.car.app.ScreenManager::class.java)
            if (intent.getStringExtra(CarOpen.EXTRA) == "setupradio") {
                if (sm.top is SetupRadioScreen) return
                sm.popToRoot(); sm.push(SetupRadioScreen(carContext))
            } else sm.popToRoot()
        }
    }
}

/** Basis der Einstellungsseiten: Werte mitlesen, solange sichtbar; Fehler als CarToast. */
abstract class SetupBase(c: CarContext) : LiveScreen(c, 1000) {
    init {
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) = SetupCtl.opened()
            override fun onStop(owner: LifecycleOwner) = SetupCtl.closed()
        })
    }

    override fun key(): String = DataHub.values.value.entries.filter { it.key.startsWith("cs.") }
        .joinToString { it.key + it.value.text } + SetupCtl.lastResult + SetupCtl.rev.value + LinkManager.state.value.tunnel + SetupCtl.check.signature()

    val err: (String) -> Unit = { r -> CarToast.makeText(carContext, r, CarToast.LENGTH_LONG).show() }

    fun done(ok: Boolean) {
        if (!ok) CarToast.makeText(carContext, "Ändern im Radio gesperrt (GEM: AA Fahrzeug-Einstellungen)", CarToast.LENGTH_LONG).show()
        invalidate()
    }

    fun hint(): Row? = when {
        !LinkManager.state.value.tunnel -> Row.Builder().setTitle("Keine Verbindung zum Radio").addText(LinkManager.state.value.status).build()
        !SetupCtl.available() -> Row.Builder().setTitle("Warte auf Werte vom Radio")
            .addText(if (SetupCtl.lastResult.startsWith("ERR")) SetupCtl.lastResult else "HMI-Erweiterung mit aasetup nötig (SD-Paket)").build()
        else -> null
    }

    /**
     * Liste mit Hinweiszeile; passt sie nicht auf eine Seite (ConstraintManager, im Fahren oft 6 Zeilen),
     * fuehrt die letzte Zeile "Weitere ..." auf die Folgeseite.
     */
    fun list(title: String, rows: List<Row>, more: ((Int) -> Screen)? = null): Template {
        val max = limit(ConstraintManager.CONTENT_LIMIT_TYPE_LIST, 6)
        val l = ItemList.Builder()
        var n = 0
        hint()?.let { l.addItem(it); n++ }
        val room = max - n
        if (rows.size <= room || more == null || room < 2) {
            for (r in rows) { if (n >= max) break; l.addItem(r); n++ }
        } else {
            val shown = room - 1
            rows.take(shown).forEach { l.addItem(it) }
            l.addItem(Row.Builder().setTitle("Weitere …").addText("${rows.size - shown} Punkte").setBrowsable(true)
                .setOnClickListener { screenManager.push(more(shown)) }.build())
        }
        if (n == 0 && rows.isEmpty()) l.addItem(Row.Builder().setTitle("Nichts vorhanden").addText("Das Auto meldet hier keine Einstellungen.").build())
        return ListTemplate.Builder().setTitle(title).setHeaderAction(Action.BACK).setSingleList(l.build()).build()
    }

    /** Zeile zu einem Menuepunkt: Schalter direkt, Auswahl/Regler/Aktion oeffnen eine Unterseite. */
    fun row(item: Item): Row {
        val on = SetupCtl.enabled(item.key)
        val v = SetupCtl.value(item.key)
        val b = Row.Builder().setTitle(item.label)
        // Rueckmeldung nach dem Schreiben (wird gesetzt / übernommen / Fehler) hat Vorrang vor "nicht verfügbar"
        val st = SetupCtl.status(item.key)
        if (st != null) b.addText(st.text) else if (!on) b.addText("gerade nicht verfügbar")
        when {
            item.kind == Kind.TOGGLE && on && v != null -> b.setToggle(Toggle.Builder { checked ->
                done(SetupCtl.send(item.key, if (checked) 1 else 0, err))
            }.setChecked(v == 1).build())
            item.kind == Kind.TOGGLE -> b.addText(SetupModel.text(item, v))
            !on -> if (item.kind != Kind.ACTION) b.addText(SetupModel.text(item, v))
            else -> {
                if (item.kind != Kind.ACTION) b.addText(SetupModel.text(item, v))
                b.setBrowsable(true).setOnClickListener {
                    screenManager.push(when (item.kind) {
                        Kind.CHOICE -> SetupChoiceScreen(carContext, item)
                        Kind.VALUE -> SetupAdjustScreen(carContext, item)
                        Kind.STEP -> SetupStepScreen(carContext, item)
                        else -> SetupConfirmScreen(carContext, item)
                    })
                }
            }
        }
        return b.build()
    }
}

/** Startseite: Gruppen wie im VW-Menue, leere Gruppen (im Auto nicht vorhanden) werden ausgeblendet. */
class SetupScreen(c: CarContext) : SetupBase(c) {
    override fun onGetTemplate(): Template {
        val rows = ArrayList<Row>()
        for (g in SetupModel.GROUPS) {
            val have = g.items.filter { SetupCtl.exists(it.key) }
            if (have.isEmpty()) continue
            val summary = have.filter { it.kind != Kind.ACTION }.take(2).joinToString("  ·  ") { "${short(it.label)} ${SetupModel.text(it, SetupCtl.value(it.key))}" }
            rows += Row.Builder().setTitle(g.title).addText(summary.ifEmpty { "${have.size} Punkte" }).setBrowsable(true)
                .setOnClickListener { screenManager.push(SetupGroupScreen(carContext, g.title, have)) }.build()
        }
        val sia = SetupModel.service(SetupCtl.raw("sia"))
        val oil = SetupModel.service(SetupCtl.raw("oil"))
        if (sia != null || oil != null) rows += Row.Builder().setTitle("Service").addText("Inspektion ${sia ?: "--"}")
            .addText("Ölwechsel ${oil ?: "--"}").build()
        rows += Row.Builder().setTitle("Reifen").addText("Reifendruck speichern (SET)").setImage(icon(R.drawable.ic_tyre)).setBrowsable(true)
            .setOnClickListener { screenManager.push(TyresScreen(carContext)) }.build()
        return list("Fahrzeug-Einstellungen", rows) { shown -> SetupRowsScreen(carContext, "Fahrzeug-Einstellungen", rows.drop(shown)) }
    }

    private fun short(s: String) = s.substringBefore(" (").let { if (it.length > 18) it.take(17) + "…" else it }
}

/**
 * Radio-Einstellungen (wie das VW-Menue der SETUP-Taste, soweit nachgebaut): Anzeige, Uhrzeit und Datum, Einheiten.
 * Ziel der SETUP-Taste am Radio (Daniel 10.12. 08:54: "Setup-Menue in AA neben der App").
 */
class SetupRadioScreen(c: CarContext) : SetupBase(c) {
    override fun onGetTemplate(): Template {
        val rows = SetupModel.GROUPS.filter { it.id in SetupModel.RADIO_GROUPS }.map { g ->
            val have = g.items.filter { SetupCtl.exists(it.key) }.ifEmpty { g.items }
            Row.Builder().setTitle(g.title).addText(have.filter { it.kind != Kind.ACTION && it.kind != Kind.STEP }.take(2)
                .joinToString("  ·  ") { "${it.label.substringBefore(" (")} ${SetupModel.text(it, SetupCtl.value(it.key))}" }.ifEmpty { "${have.size} Punkte" })
                .setBrowsable(true).setOnClickListener { screenManager.push(SetupGroupScreen(carContext, g.title, have)) }.build()
        }
        return list("Radio-Einstellungen", rows)
    }
}

/** Eine Gruppe (z. B. Licht). */
class SetupGroupScreen(c: CarContext, private val title: String, private val items: List<Item>) : SetupBase(c) {
    override fun onGetTemplate(): Template = list(title, items.map { row(it) }) { shown ->
        SetupGroupScreen(carContext, title, items.drop(shown))
    }
}

/** Folgeseite fuer feste Zeilen (Startseite). */
class SetupRowsScreen(c: CarContext, private val title: String, private val rows: List<Row>) : SetupBase(c) {
    override fun onGetTemplate(): Template = list(title, rows)
}

/** Auswahl aus festen Werten (Einschaltzeitpunkt, Auto Hold, Einheiten, Zeitzone mit Folgeseiten ab [from]). */
class SetupChoiceScreen(c: CarContext, private val item: Item, private val from: Int = 0) : SetupBase(c) {
    override fun onGetTemplate(): Template {
        val cur = SetupCtl.value(item.key)
        val st = SetupCtl.status(item.key)
        val rows = item.options.mapIndexed { i, n -> i to n }.filter { it.second.isNotEmpty() }.drop(from).map { (i, n) ->
            Row.Builder().setTitle(if (cur == i) "✓ $n" else n).apply { if (cur == i && st != null) addText(st.text) }.setOnClickListener {
                if (cur != i) done(SetupCtl.send(item.key, i, err))
            }.build()
        }
        return list(item.label, rows) { shown -> SetupChoiceScreen(carContext, item, from + shown) }
    }
}

/** Radio-Uhr/Datum: −/+ zaehlt im Radio einen Schritt weiter (wie die Pfeile im VW-Menue SETUP -> Uhrzeit und Datum). */
class SetupStepScreen(c: CarContext, private val item: Item) : SetupBase(c) {
    override fun onGetTemplate(): Template {
        val p = Pane.Builder()
        hint()?.let { r -> p.addRow(r) }
        val clock = "${SetupModel.text(SetupModel.item("time.h")!!, SetupCtl.value("time.h"))}:${SetupModel.text(SetupModel.item("time.m")!!, SetupCtl.value("time.m"))}"
        val date = "${SetupModel.text(SetupModel.item("date.d")!!, SetupCtl.value("date.d"))}.${SetupModel.text(SetupModel.item("date.mo")!!, SetupCtl.value("date.mo"))}.${SetupCtl.value("date.y") ?: "--"}"
        p.addRow(Row.Builder().setTitle("${item.label}: ${SetupModel.text(item, SetupCtl.value(item.key))}").addText("Radio: $clock   $date")
            .apply { SetupCtl.status(item.key)?.let { addText(it.text) } }.build())
        p.addAction(Action.Builder().setIcon(icon(R.drawable.ic_snd_minus)).setTitle("−").setOnClickListener { done(SetupCtl.send(item.key, -1, err)) }.build())
        p.addAction(Action.Builder().setIcon(icon(R.drawable.ic_snd_plus)).setTitle("+").setOnClickListener { done(SetupCtl.send(item.key, 1, err)) }.build())
        return PaneTemplate.Builder(p.build()).setTitle(item.label).setHeaderAction(Action.BACK).build()
    }
}

/** Regler mit −/+ (Schrittweite wie im VW-Menue). */
class SetupAdjustScreen(c: CarContext, private val item: Item) : SetupBase(c) {
    private fun change(dir: Int) {
        val n = SetupModel.step(item, SetupCtl.value(item.key), dir) ?: return
        done(SetupCtl.send(item.key, n, err))
    }

    override fun onGetTemplate(): Template {
        val v = SetupCtl.value(item.key)
        val p = Pane.Builder()
        hint()?.let { r -> p.addRow(r) }
        val steps = (item.max - item.min) / item.step
        val filled = if (v == null || steps <= 0) 0 else ((v - item.min) / item.step).coerceIn(0, steps)
        val bar = if (steps in 1..20) "▰".repeat(filled) + "▱".repeat(steps - filled) else ""
        p.addRow(Row.Builder().setTitle("${item.label}: ${SetupModel.text(item, v)}").addText("$bar   Bereich ${item.min} … ${item.max} ${item.unit}".trim())
            .apply { SetupCtl.status(item.key)?.let { addText(it.text) } }.build())
        p.addAction(Action.Builder().setIcon(icon(R.drawable.ic_snd_minus)).setTitle("−").setOnClickListener { change(-1) }.build())
        p.addAction(Action.Builder().setIcon(icon(R.drawable.ic_snd_plus)).setTitle("+").setOnClickListener { change(1) }.build())
        return PaneTemplate.Builder(p.build()).setTitle(item.label).setHeaderAction(Action.BACK).build()
    }
}

/** Rueckfrage vor einer Aktion (Bordcomputer zuruecksetzen). */
class SetupConfirmScreen(c: CarContext, private val item: Item) : SetupBase(c) {
    override fun onGetTemplate(): Template = MessageTemplate.Builder(item.confirm).setTitle(item.label).setHeaderAction(Action.BACK)
        .addAction(Action.Builder().setTitle("Ja").setFlags(Action.FLAG_PRIMARY).setOnClickListener {
            val ok = SetupCtl.send(item.key, null, err)
            done(ok)
            if (ok) screenManager.pop()
        }.build())
        .addAction(Action.Builder().setTitle("Abbrechen").setOnClickListener { screenManager.pop() }.build())
        .build()
}
