package de.mib2mods.aafahrzeug.link

import android.content.Context
import android.os.BatteryManager
import de.mib2mods.aafahrzeug.core.AppLog
import de.mib2mods.aafahrzeug.data.DataHub

/**
 * Handy-Akku fuer die MFA (aacar {phonebatt}) ab 1.0.52.
 *
 * Befund Logs 10.12. 09:06 (RE fahrten-auswertung/test-20261210-0906-auswertung.md): Das Stock-AA am Pixel schickt
 * kein BatteryStatus (aa6.log ohne B-Zeile), also schreibt RC31+ nie /ramdisk/sdmods/aa_battery; die MFA zeigte
 * dauerhaft "Handy --", und die App fragte die fehlende Datei jede 2 s ab (3462x st=-2 in aalink.log).
 *
 * Jetzt schreibt die App die Datei selbst: Tunnel-Nachricht "ram=aa_battery|<prozent> 0 <kritisch>" (link.c ab RC43,
 * gleiches Format wie RC31: "<percent> <seconds left> <critical 0/1>", aacar Values.aaBattery). Gesendet bei jeder
 * Prozent-Aenderung und sonst alle 5 min (aacar nimmt die Datei nur, solange sie juenger als 15 min ist).
 * Der Wert geht ausserdem direkt ins DataHub (phone.batt), aa_battery wird nicht mehr gelesen.
 */
object PhoneBattery {
    private var lastSent = ""
    private var lastAt = 0L

    fun tick(c: Context, d: DongleLink) {
        val bm = c.getSystemService(BatteryManager::class.java) ?: return
        val pct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        if (pct !in 0..100) return
        val crit = if (pct <= 15 && !bm.isCharging) 1 else 0
        DataHub.putAll(mapOf("phone.batt" to pct.toString(), "phone.batt_crit" to crit.toString()))
        val text = "$pct 0 $crit"
        val now = System.currentTimeMillis()
        if (text == lastSent && now - lastAt < 5 * 60_000) return
        if (d.send("ram=aa_battery|$text")) {
            if (lastSent.substringBefore(' ') != text.substringBefore(' ')) AppLog.log("Handy-Akku ans Radio: $pct %" + if (crit == 1) " (kritisch)" else "")
            lastSent = text; lastAt = now
        }
    }

    /** Neue Verbindung: sofort wieder senden. */
    fun reset() { lastSent = ""; lastAt = 0 }
}
