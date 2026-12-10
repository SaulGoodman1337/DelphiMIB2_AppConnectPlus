package de.mib2mods.aafahrzeug.car

import android.content.Intent
import androidx.car.app.CarAppService
import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.constraints.ConstraintManager
import androidx.car.app.model.Action
import androidx.car.app.model.CarColor
import androidx.car.app.model.CarIcon
import androidx.car.app.model.GridItem
import androidx.car.app.model.GridTemplate
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.MessageTemplate
import androidx.car.app.model.Pane
import androidx.car.app.model.PaneTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.car.app.model.Toggle
import androidx.car.app.validation.HostValidator
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import de.mib2mods.aafahrzeug.LimitService
import de.mib2mods.aafahrzeug.R
import de.mib2mods.aafahrzeug.core.Prefs
import de.mib2mods.aafahrzeug.data.DataHub
import de.mib2mods.aafahrzeug.data.Signals
import de.mib2mods.aafahrzeug.flash.FlashState
import de.mib2mods.aafahrzeug.link.DongleLink
import de.mib2mods.aafahrzeug.link.LinkManager
import de.mib2mods.aafahrzeug.obd.ObdSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Haupt-App in Android Auto ("AppConnect+", Kategorie IOT, Vorlagen). Seiten:
 * Werte, Tempolimit, Sound (VW-Soundmenue, SoundScreens.kt), Reifen, Paket, Verbindung. Sichtbar dank der Kennung
 * "Desktop Head Unit" (private Apps), siehe privat/docs/analysis/aa-private-apps-dhu.md.
 */
class FahrzeugService : CarAppService() {
    override fun createHostValidator(): HostValidator = HostValidator.ALLOW_ALL_HOSTS_VALIDATOR

    override fun onCreateSession(): Session {
        val s = object : Session() {
            override fun onCreateScreen(intent: Intent): Screen {
                CarOpen.started("acp", carContext, intent)
                // Start mit Seitenwunsch (SOUND-Taste ohne laufende Sitzung, CarOpen): Startseite unten, Seite oben
                val page = CarOpen.screenFor(carContext, intent) ?: return HomeScreen(carContext)
                carContext.getCarService(androidx.car.app.ScreenManager::class.java).push(HomeScreen(carContext))
                return page
            }

            override fun onNewIntent(intent: Intent) =
                CarOpen.route(carContext, carContext.getCarService(androidx.car.app.ScreenManager::class.java), intent)
        }
        CarOpen.track("acp", s)
        // Tempolimit (GPS + OSM) laeuft, solange AA die App-Sitzung hat.
        s.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onCreate(owner: LifecycleOwner) {
                CarOpen.carContext = s.carContext; CarOpen.lifecycle = s.lifecycle
            }

            override fun onStart(owner: LifecycleOwner) {
                LimitService.start(s.carContext)
                de.mib2mods.aafahrzeug.vze.VzeAutoService.learnRadio()
                de.mib2mods.aafahrzeug.vze.VzeAutoService.start(s.carContext, "Android Auto", force = true)
            }
            // Fahrt 06.12. 00:03: AA hat die App-Sitzung mitten in der Fahrt beendet -> Tempolimit 4,5 min aus,
            // Kombi zeigte kein Schild. Laeuft "VZE automatisch", gehoert das Tempolimit diesem Dienst
            // (er stoppt es selbst bei Fahrtende); nur ohne ihn endet es mit der AA-Sitzung.
            override fun onDestroy(owner: LifecycleOwner) {
                if (CarOpen.lifecycle === s.lifecycle) { CarOpen.carContext = null; CarOpen.lifecycle = null }
                // Ab 1.0.52 haengt das Tempolimit an der Android-Auto-Verbindung (LimitAuto), nicht an der App-Sitzung
                if (de.mib2mods.aafahrzeug.vze.VzeAutoService.running) {
                    de.mib2mods.aafahrzeug.core.AppLog.log("Android Auto: App-Sitzung beendet, Tempolimit laeuft weiter (VZE automatisch aktiv)")
                } else if (de.mib2mods.aafahrzeug.link.LinkManager.aaConnected) {
                    de.mib2mods.aafahrzeug.core.AppLog.log("Android Auto: App-Sitzung beendet, Tempolimit laeuft weiter (Android Auto verbunden)")
                } else LimitService.stop(s.carContext)
            }
        })
        return s
    }
}

/** Basis: Seite aktualisiert sich alle [everyMs], solange sie sichtbar ist, und nur wenn sich der Inhalt aendert. */
abstract class LiveScreen(c: CarContext, private val everyMs: Long = 2000, private val values: Boolean = true) : Screen(c) {
    private var last = ""
    private var job: kotlinx.coroutines.Job? = null

    init {
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                if (values) LinkManager.acquire()
                job?.cancel()
                job = lifecycleScope.launch {
                    while (true) {
                        delay(everyMs)
                        val k = key()
                        if (k != last) {
                            last = k; invalidate()
                        }
                    }
                }
            }

            override fun onStop(owner: LifecycleOwner) {
                job?.cancel()
                if (values) LinkManager.release()
            }
        })
    }

    /** Inhalt als Text; aendert er sich, wird neu gezeichnet. */
    abstract fun key(): String

    fun icon(res: Int, tint: CarColor? = null): CarIcon =
        CarIcon.Builder(IconCompat.createWithResource(carContext, res)).apply { tint?.let { setTint(it) } }.build()

    fun limit(type: Int, def: Int) = try {
        carContext.getCarService(ConstraintManager::class.java).getContentLimit(type)
    } catch (e: Exception) {
        def
    }
}

class HomeScreen(c: CarContext) : LiveScreen(c) {
    private fun v(k: String): String {
        val s = DataHub.get(k) ?: return "--"
        return s.text + " " + (Signals.def(k)?.unit ?: "")
    }

    override fun key(): String {
        val st = LinkManager.state.value
        return "${st.tunnel}${st.aa}${v("v.oil")}${v("v.cool")}${LimitService.describe()}${FlashState.progress.value.percent}"
    }

    override fun onGetTemplate(): Template {
        val st = LinkManager.state.value
        val fp = FlashState.progress.value
        val green = CarColor.GREEN
        val l = ItemList.Builder()
        l.addItem(GridItem.Builder().setTitle("Werte").setText("Öl ${v("v.oil")}")
            .setImage(icon(R.drawable.ic_temp)).setOnClickListener { screenManager.push(ValuesScreen(carContext)) }.build())
        l.addItem(GridItem.Builder().setTitle("Tempolimit").setText(LimitService.current?.let { if (it == "frei") "frei" else "$it km/h" } ?: "--")
            .setImage(icon(R.drawable.ic_speed)).setOnClickListener { screenManager.push(LimitScreen(carContext)) }.build())
        l.addItem(GridItem.Builder().setTitle("Sound").setText(DataHub.get("snd.char")?.text?.toIntOrNull()
            ?.let { de.mib2mods.aafahrzeug.data.SoundModel.CHARACTERS.getOrNull(it) } ?: "Klang, Lautstärke")
            .setImage(icon(R.drawable.ic_sound)).setOnClickListener { screenManager.push(SoundScreen(carContext)) }.build())
        // Kachel "Fahrzeug" (Daniel 09.12.): dieselben Seiten wie die eigene AA-App "Fahrzeug-Einstellungen".
        // Ersetzt die Kachel "Reifen" (Gitter bleibt bei 6 Kacheln = Fahr-Limit vieler AA-Hosts); Reifen steht dort als Zeile.
        l.addItem(GridItem.Builder().setTitle("Fahrzeug").setText("Einstellungen, Reifen")
            .setImage(icon(R.drawable.ic_setup)).setOnClickListener { screenManager.push(SetupScreen(carContext)) }.build())
        l.addItem(GridItem.Builder().setTitle("SD-Paket").setText(if (fp.running) "${fp.phase} ${maxOf(0, fp.percent)} %" else "Status")
            .setImage(icon(R.drawable.ic_flash)).setOnClickListener { screenManager.push(PackageScreen(carContext)) }.build())
        l.addItem(GridItem.Builder().setTitle("Verbindung").setText(if (st.tunnel) "Tunnel aktiv" else "offline")
            .setImage(icon(R.drawable.ic_link, if (st.tunnel) green else CarColor.RED)).setOnClickListener { screenManager.push(StatusScreen(carContext)) }.build())
        return GridTemplate.Builder().setTitle("AppConnect+").setHeaderAction(Action.APP_ICON).setSingleList(l.build()).build()
    }
}

class ValuesScreen(c: CarContext) : LiveScreen(c) {
    override fun key(): String = DataHub.values.value.entries.joinToString { it.key + it.value.text } + LinkManager.state.value.tunnel

    override fun onGetTemplate(): Template {
        val max = limit(ConstraintManager.CONTENT_LIMIT_TYPE_LIST, 6)
        val l = ItemList.Builder()
        var n = 0
        if (!LinkManager.state.value.tunnel) {
            l.addItem(Row.Builder().setTitle("Keine Verbindung zum Radio").addText(LinkManager.state.value.status).build()); n++
        }
        for (d in Signals.all()) {
            if (n >= max) break
            val s = DataHub.get(d.key) ?: continue
            l.addItem(Row.Builder().setTitle(d.label).addText("${s.text} ${d.unit}  ·  ${d.source}").build()); n++
        }
        if (n == 0) l.addItem(Row.Builder().setTitle("Noch keine Werte").addText("Werte kommen über den Dongle vom Radio und vom OBD-Adapter").build())
        return ListTemplate.Builder().setTitle("Fahrzeugwerte").setHeaderAction(Action.BACK).setSingleList(l.build()).build()
    }
}

class LimitScreen(c: CarContext) : LiveScreen(c, values = false) {
    override fun key() = LimitService.describe() + Prefs.limitOn

    override fun onGetTemplate(): Template {
        val l = ItemList.Builder()
        l.addItem(Row.Builder().setTitle("Tempolimit fürs Kombi").addText("GPS + OpenStreetMap, alle 5 s ans Radio")
            .setToggle(Toggle.Builder { on ->
                Prefs.limitOn = on
                if (on) LimitService.start(carContext) else LimitService.stop(carContext)
                invalidate()
            }.setChecked(Prefs.limitOn).build()).build())
        l.addItem(Row.Builder().setTitle("Aktuell").addText(LimitService.describe()).build())
        return ListTemplate.Builder().setTitle("Tempolimit").setHeaderAction(Action.BACK).setSingleList(l.build()).build()
    }
}

class TyresScreen(c: CarContext) : LiveScreen(c, values = false) {
    private var confirm = false
    private var result: String? = null

    override fun key() = (result ?: "") + confirm

    override fun onGetTemplate(): Template {
        if (confirm) {
            return MessageTemplate.Builder("Reifendruck jetzt speichern?\nNur wenn alle Reifen auf den richtigen Druck gebracht sind.")
                .setTitle("Reifendruck SET").setHeaderAction(Action.BACK)
                .addAction(Action.Builder().setTitle("Speichern").setFlags(Action.FLAG_PRIMARY).setOnClickListener { send() }.build())
                .addAction(Action.Builder().setTitle("Abbrechen").setOnClickListener { confirm = false; invalidate() }.build())
                .build()
        }
        val p = Pane.Builder()
        p.addRow(Row.Builder().setTitle("Reifenkontrolle").addText("Speichert den aktuellen Druck als Sollwert (wie CAR > Reifen > SET).").build())
        p.addRow(Row.Builder().setTitle("Letzte Rückmeldung").addText(result ?: "noch nichts gesendet").build())
        p.addAction(Action.Builder().setTitle("SET speichern").setOnClickListener {
            if (DataHub.get("rdk.cmd")?.text == "0") CarToast.makeText(carContext, "Im Radio gesperrt (rdk=0)", CarToast.LENGTH_LONG).show()
            else { confirm = true; invalidate() }
        }.build())
        return PaneTemplate.Builder(p.build()).setTitle("Reifen").setHeaderAction(Action.BACK).build()
    }

    private fun send() {
        confirm = false
        result = "wird gesendet ..."
        invalidate()
        lifecycleScope.launch {
            val r = withContext(Dispatchers.IO) { LinkManager.command("rdk_set") }
            result = r
            CarToast.makeText(carContext, r, CarToast.LENGTH_LONG).show()
            invalidate()
        }
    }
}

class PackageScreen(c: CarContext) : LiveScreen(c, 1000, values = false) {
    private var state: String? = null

    override fun key() = FlashState.progress.value.toString() + state

    override fun onGetTemplate(): Template {
        val fp = FlashState.progress.value
        val st = LinkManager.state.value
        val p = Pane.Builder()
        p.addRow(Row.Builder().setTitle("Karte").addText(st.card.ifEmpty { "unbekannt" }).build())
        when {
            fp.running -> p.addRow(Row.Builder().setTitle("${fp.title}: ${fp.phase} ${if (fp.percent >= 0) "${fp.percent} %" else ""}").addText(fp.detail).build())
            fp.error != null -> p.addRow(Row.Builder().setTitle("${fp.title}: ${fp.phase}").addText(fp.error).build())
            fp.done -> p.addRow(Row.Builder().setTitle("${fp.title}: fertig").addText(fp.detail).build())
            else -> p.addRow(Row.Builder().setTitle("Kein Vorgang").addText("Pakete wählt man in der Handy-App aus (Tab Pakete).").build())
        }
        state?.let { p.addRow(Row.Builder().setTitle("Paket-Status").addText(it).build()) }
        p.addAction(Action.Builder().setTitle("Status lesen").setOnClickListener {
            lifecycleScope.launch {
                state = withContext(Dispatchers.IO) { try { DongleLink.get(carContext).files().flashState() } catch (e: Exception) { "Fehler: ${e.message}" } }
                invalidate()
            }
        }.build())
        if (fp.running) p.addAction(Action.Builder().setTitle("Abbrechen").setOnClickListener { FlashState.cancel = true }.build())
        return PaneTemplate.Builder(p.build()).setTitle("SD-Paket").setHeaderAction(Action.BACK).build()
    }
}

class StatusScreen(c: CarContext) : LiveScreen(c, values = false) {
    override fun key() = LinkManager.state.value.toString() + ObdSource.status.value

    override fun onGetTemplate(): Template {
        val st = LinkManager.state.value
        val l = ItemList.Builder()
        l.addItem(Row.Builder().setTitle("Tunnel zum Radio").addText(if (st.tunnel) "aktiv über Dongle ${st.dongle}" else st.status).build())
        l.addItem(Row.Builder().setTitle("Radio").addText(st.radio.ifEmpty { "-" }).build())
        l.addItem(Row.Builder().setTitle("Karte").addText(st.card.ifEmpty { "-" }).build())
        l.addItem(Row.Builder().setTitle("OBD-Adapter").addText(ObdSource.status.value).build())
        l.addItem(Row.Builder().setTitle("Neu verbinden").setOnClickListener { LinkManager.refresh(); CarToast.makeText(carContext, "Prüfe Verbindung ...", CarToast.LENGTH_SHORT).show() }.build())
        return ListTemplate.Builder().setTitle("Verbindung").setHeaderAction(Action.BACK).setSingleList(l.build()).build()
    }
}
