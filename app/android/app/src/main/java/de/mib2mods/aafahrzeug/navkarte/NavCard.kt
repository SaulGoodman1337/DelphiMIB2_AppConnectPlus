package de.mib2mods.aafahrzeug.navkarte

/**
 * Inhalt der AA-Navi-Vorschlagskarte (Coolwalk, oben rechts). Android Auto zeigt dort
 * die Vorschlaege der Navi-App (Google Maps: "Zuhause 9 min"). Das LSPosed-Modul
 * [NavCardHook] schreibt in AA Name und Zeit jedes Vorschlags um; die Werte holt es
 * ueber [NavCardProvider] aus dieser App.
 *
 * Eine Zeile pro Vorschlag: [name] gross (weiss), [tta] klein (farbig).
 * Reine Logik ohne Android, damit sie im JVM-Test laeuft.
 */
data class NavSlot(val name: String, val tta: String)

object NavCard {
    /** Hoechstens so viele Vorschlaege zeigt Coolwalk (gesehen: 2). */
    const val MAX_SLOTS = 3

    /**
     * Baut die Zeilen aus (Schluessel, Name, Wert-Text, Einheit). Werte ohne Daten
     * (null) fallen weg; sind gar keine Werte da, kommt eine leere Liste und die
     * Karte bleibt unveraendert (Maps-Vorschlaege).
     */
    fun slots(values: List<Triple<String, String?, String>>): List<NavSlot> =
        values.filter { it.second != null }
            .take(MAX_SLOTS)
            .map { (label, value, unit) -> NavSlot(label, if (unit.isEmpty()) value!! else "$value $unit") }
}
