package de.mib2mods.aafahrzeug.link

import android.content.Context
import de.mib2mods.aafahrzeug.LimitService
import de.mib2mods.aafahrzeug.core.AppLog
import de.mib2mods.aafahrzeug.core.Prefs

/**
 * Tempolimit ohne "Jetzt starten" (ab 1.0.52, Daniel 10.12.: "Sicherstellen, dass Tempolimit immer
 * automatisch seinen Dienst tut").
 *
 * Befund: LimitService startete nur, wenn Android Auto die App-Sitzung "AppConnect+" oeffnete
 * (FahrzeugService.onStart) oder "VZE automatisch" mit MX+ lief. Ohne geoeffnete AA-App blieb das
 * Tempolimit trotz Schalter "an" aus (Startseite "-- (aus)").
 *
 * Jetzt startet LinkManager den Dienst, sobald Android Auto verbunden ist (CarConnection oder
 * Rueckverbindung des Dongles), auch nach einem Neustart der App, und prueft alle 5 s nach. Er endet
 * mit der Android-Auto-Verbindung, ausser "VZE automatisch" laeuft (der Dienst beendet ihn dann selbst).
 * Hat sich der Dienst nach 15 min ohne Radio selbst beendet, startet er erst wieder, wenn das Radio
 * erreichbar ist.
 *
 * Start aus dem Hintergrund: Android 12+ erlaubt einen Vordergrunddienst nur mit ausgeschalteter
 * Akku-Optimierung (oder wenn die App sichtbar ist); GPS im Hintergrund braucht Standort "Immer erlauben".
 * Scheitert der Start, steht der Grund in LimitService.status und auf der Startseite; beim naechsten
 * Oeffnen der App startet [ensure] erneut (App sichtbar = erlaubt).
 */
object LimitAuto {
    @Volatile private var lastTry = 0L
    @Volatile private var lastStatus = ""

    fun aaOn(c: Context) = ensure(c, LinkManager.state.value.tunnel)

    fun ensure(c: Context, tunnel: Boolean) {
        if (!Prefs.limitOn) return
        if (LimitService.isRunning()) { lastStatus = ""; return }
        if (LimitService.status.startsWith("aus (15 min") && !tunnel) return
        val now = System.currentTimeMillis()
        if (now - lastTry < 15_000) return
        lastTry = now
        LimitService.start(c)
        val st = LimitService.status
        if (st != lastStatus) {
            lastStatus = st
            AppLog.log("Tempolimit: automatischer Start (Android Auto verbunden) -> $st")
        }
    }

    fun aaOff(c: Context) {
        lastTry = 0
        if (de.mib2mods.aafahrzeug.vze.VzeAutoService.running) return
        if (LimitService.isRunning()) {
            AppLog.log("Tempolimit: Android Auto getrennt, Dienst endet")
            LimitService.stop(c)
        }
    }
}
