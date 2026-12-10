package de.mib2mods.aafahrzeug.data

/**
 * Wertedateien des Radios in Schluessel -> Text umsetzen (reines Kotlin,
 * hosttest/RadioValuesTest).
 *  - ram/aaapp/values.txt: "key=value" je Zeile; uebernommen werden v.*, ts,
 *    aacar, rdk.* (car./snd./bt. Rohdumps bleiben aussen vor).
 *  - ram/aaapp/sound.txt (aasound): snd.* = Werte des VW-Sound-Menues.
 *  - ram/aaapp/setup.txt (aasetup): cs.* = Werte des VW-Fahrzeugmenues (CAR -> Einstellungen).
 *  - ram/aaapp/radio.txt (aaradio v4): rad.* = Sender, Senderliste, Speicherplaetze (Radio-Tab).
 *  - ram/aa_car: "name=ganzzahl" je Zeile -> car.<name>; temp_c10 -> car.temp
 *    in Grad.
 *  - ram/aa_battery: "level time_s critical" -> phone.batt, phone.batt_crit.
 */
object RadioValues {
    fun parse(path: String, text: String): Map<String, String> {
        val m = LinkedHashMap<String, String>()
        when {
            path.endsWith("aa_battery") -> {
                val p = text.trim().split(Regex("\\s+"))
                if (p.isNotEmpty() && p[0].toIntOrNull() != null) m["phone.batt"] = p[0]
                if (p.size >= 3) m["phone.batt_crit"] = p[2]
            }
            path.endsWith("aa_car") -> for (l in text.lineSequence()) {
                val e = l.indexOf('=')
                if (e <= 0) continue
                val k = l.substring(0, e).trim()
                val v = l.substring(e + 1).trim()
                if (k == "temp_c10") v.toLongOrNull()?.let { m["car.temp"] = String.format(java.util.Locale.ROOT, "%.1f", it / 10.0) }
                else m["car.$k"] = v
            }
            else -> for (l in text.lineSequence()) {
                val e = l.indexOf('=')
                if (e <= 0) continue
                val k = l.substring(0, e).trim()
                if (k.startsWith("v.") || k == "ts" || k == "ms" || k == "aacar" || k.startsWith("rdk.") ||
                    (path.endsWith("sound.txt") && k.startsWith("snd.")) ||
                    (path.endsWith("setup.txt") && k.startsWith("cs.")) ||
                    (path.endsWith("radio.txt") && k.startsWith("rad."))) m[k] = l.substring(e + 1).trim()
            }
        }
        return m
    }

    /** Erste Zahl im Text ("87", "-3,5", "5.3 l/100km"), sonst null. "--" = kein Wert. */
    fun number(s: String?): Double? {
        if (s == null) return null
        val r = Regex("-?\\d+(?:[.,]\\d+)?").find(s) ?: return null
        return r.value.replace(',', '.').toDoubleOrNull()
    }
}
