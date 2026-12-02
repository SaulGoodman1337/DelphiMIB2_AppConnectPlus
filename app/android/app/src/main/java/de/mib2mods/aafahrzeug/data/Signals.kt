package de.mib2mods.aafahrzeug.data

/** Ein anzeigbarer Wert: Schluessel, Name, Einheit, Skala fuer Instrumente. */
data class SignalDef(
    val key: String,
    val label: String,
    val unit: String,
    val min: Double,
    val max: Double,
    val decimals: Int = 0,
    val source: String = "Radio",
    /** Ab hier Warnfarbe (null = keine). */
    val warn: Double? = null,
)

data class Sample(val value: Double?, val text: String, val ts: Long)

/**
 * Katalog der bekannten Werte. Quellen:
 *  - Radio, HMI-Komponente aaapp (values.txt, Schluessel v.<name>): Werte, die
 *    die VW-HMI ohnehin bekommt (Kombi-BC, Getriebe, Bordnetz). Laut Fahrt
 *    30.11. live: oil cool out gbx volt brake cons; immer 0 (nicht zugaenglich):
 *    rpm boost kw nm gear Reifen.
 *  - Radio, aacar feed=1 (aa_car, Schluessel car.<name>): Reichweite,
 *    Aussentemperatur, Handbremse, Licht, Drehzahl nur wenn freigegeben.
 *  - Radio, Handy-Akku aus dem AA-Strom (phone.batt).
 *  - Handy: GPS-Geschwindigkeit, Tempolimit aus OpenStreetMap.
 *  - OBDLink MX+ (obd.<name>): eigene Befehle, siehe ObdCommand.
 */
object Signals {
    val builtin: List<SignalDef> = listOf(
        SignalDef("v.oil", "Motoröl", "°C", 0.0, 150.0, warn = 120.0),
        SignalDef("v.cool", "Kühlmittel", "°C", 0.0, 130.0, warn = 110.0),
        SignalDef("v.gbx", "Getriebeöl (DSG)", "°C", 0.0, 140.0, warn = 115.0),
        SignalDef("v.out", "Außentemperatur", "°C", -30.0, 50.0, 1),
        SignalDef("v.volt", "Bordspannung", "V", 10.0, 16.0, 1),
        SignalDef("v.brake", "Bremsdruck", "bar", 0.0, 200.0),
        SignalDef("v.cons", "Verbrauch", "l/100", 0.0, 30.0, 1),
        SignalDef("v.range", "Reichweite", "km", 0.0, 1200.0),
        SignalDef("v.rpm", "Drehzahl", "1/min", 0.0, 5000.0, warn = 4500.0),
        SignalDef("v.boost", "Ladedruck", "bar", 0.0, 2.5, 2),
        SignalDef("v.kw", "Leistung", "kW", 0.0, 150.0),
        SignalDef("v.nm", "Drehmoment", "Nm", 0.0, 400.0),
        SignalDef("v.latg", "Querbeschleunigung", "g", -1.2, 1.2, 2),
        SignalDef("v.longg", "Längsbeschleunigung", "g", -1.2, 1.2, 2),
        SignalDef("car.range_km", "Reichweite (Kombi)", "km", 0.0, 1200.0),
        SignalDef("car.temp", "Außen (Kombi)", "°C", -30.0, 50.0, 1),
        SignalDef("car.rpm", "Drehzahl (aacar)", "1/min", 0.0, 5000.0),
        SignalDef("car.odo_km", "Kilometerstand", "km", 0.0, 400000.0),
        SignalDef("phone.batt", "Handy-Akku", "%", 0.0, 100.0, source = "Radio"),
        SignalDef("gps.speed", "Geschwindigkeit (GPS)", "km/h", 0.0, 240.0, source = "Handy"),
        SignalDef("gps.alt", "Höhe", "m", 0.0, 2500.0, source = "Handy"),
        SignalDef("limit", "Tempolimit (OSM)", "km/h", 0.0, 130.0, source = "Handy"),
    )

    @Volatile var extra: List<SignalDef> = emptyList()

    fun all(): List<SignalDef> = builtin + extra

    fun def(key: String): SignalDef? = all().firstOrNull { it.key == key }
}
