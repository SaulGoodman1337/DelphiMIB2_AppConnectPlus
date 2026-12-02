package de.mib2mods.aafahrzeug.obd

/**
 * Ein eigener Lesebefehl fuer den OBDLink MX+ (ELM327/STN-Befehlssatz).
 *
 *  header   CAN-ID der Anfrage, z. B. "7E0" (Motor, 11 Bit) oder leer = OBD-
 *           Broadcast 7DF. Wird mit ATSH gesetzt; bei 29 Bit 8 Hex-Stellen,
 *           die App schaltet dann auf Protokoll 7 (ISO 15765, 29 Bit, 500k).
 *  request  Hex-Anfrage ohne Leerzeichen, z. B. "010C" (OBD Mode 01 PID 0C)
 *           oder "22F40C" (UDS ReadDataByIdentifier). Beginnt sie mit "AT"
 *           oder "ST", wird sie als Adapterbefehl geschickt (z. B. "ATRV"
 *           Batteriespannung am OBD-Stecker); die Formel bekommt dann V.
 *  formula  siehe [Formula]; A = erstes Datenbyte nach Service-Echo + PID/DID.
 *  everyMs  Abfrageabstand; die App fragt reihum ab, schneller als die Bus-
 *           Antwortzeit (ca. 30-60 ms je Befehl) geht es nicht.
 *
 * Gespeichert als eine Zeile je Befehl, Felder mit | getrennt:
 *   key|label|header|request|formula|unit|min|max|everyMs
 */
data class ObdCommand(
    val key: String,
    val label: String,
    val header: String,
    val request: String,
    val formula: String,
    val unit: String,
    val min: Double,
    val max: Double,
    val everyMs: Int = 1000,
) {
    val adapter: Boolean get() = request.uppercase().let { it.startsWith("AT") || it.startsWith("ST") }

    fun line(): String = listOf(key, label, header, request, formula, unit, fmt(min), fmt(max), everyMs.toString())
        .joinToString("|") { it.replace("|", "/").replace("\n", " ") }

    companion object {
        private fun fmt(d: Double) = if (d == Math.floor(d)) d.toLong().toString() else d.toString()

        fun parse(l: String): ObdCommand? {
            val f = l.split("|")
            if (f.size < 8 || f[0].isBlank() || f[3].isBlank()) return null
            return ObdCommand(
                f[0].trim().lowercase().replace(Regex("[^a-z0-9_]"), "_"), f[1].trim(), f[2].trim().uppercase(),
                f[3].trim().uppercase().replace(" ", ""), f[4].trim(), f[5].trim(),
                f[6].trim().toDoubleOrNull() ?: 0.0, f[7].trim().toDoubleOrNull() ?: 100.0,
                f.getOrNull(8)?.trim()?.toIntOrNull()?.coerceIn(100, 600000) ?: 1000,
            )
        }

        fun parseAll(text: String): List<ObdCommand> = text.lineSequence().mapNotNull { parse(it) }.toList()

        /**
         * Vorbelegung: nur genormte OBD-II-Werte (SAE J1979, jeder Motor-
         * steuergeraet-Hersteller muss sie liefern) und die Spannung am Stecker.
         * VW-spezifische UDS-Kennungen (z. B. Oeltemperatur, Ladedruck-Soll,
         * DSG-Temperatur) folgen, wenn sie am Auto geprueft sind.
         */
        val DEFAULTS = listOf(
            ObdCommand("rpm", "Drehzahl", "7E0", "010C", "u16(A,B)/4", "1/min", 0.0, 5000.0, 250),
            ObdCommand("speed", "Geschwindigkeit", "7E0", "010D", "A", "km/h", 0.0, 240.0, 500),
            ObdCommand("coolant", "Kühlmittel", "7E0", "0105", "A-40", "°C", 0.0, 130.0, 3000),
            ObdCommand("iat", "Ansaugluft", "7E0", "010F", "A-40", "°C", -20.0, 80.0, 3000),
            ObdCommand("map", "Saugrohrdruck", "7E0", "010B", "A/100", "bar", 0.0, 2.6, 300),
            ObdCommand("load", "Motorlast", "7E0", "0104", "A*100/255", "%", 0.0, 100.0, 500),
            ObdCommand("throttle", "Gaspedal", "7E0", "0149", "A*100/255", "%", 0.0, 100.0, 300),
            ObdCommand("volt", "Spannung OBD", "", "ATRV", "V", "V", 10.0, 16.0, 5000),
        )
    }
}
