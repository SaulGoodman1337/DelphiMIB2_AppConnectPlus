package de.mib2mods.aafahrzeug.obd

/**
 * Antworten des ELM327/STN-Adapters auswerten (reines Kotlin, Host-Test).
 * Erwartete Einstellungen: ATE0 (kein Echo), ATS1 (Leerzeichen), ATH0 (ohne
 * CAN-Kopf), ATCAF1 (ISO-TP-Formatierung durch den Adapter). Mehrteilige
 * Antworten kommen dann als "0: 62 F4 0C 12", "1: 34 ..." mit einer Laengen-
 * zeile davor; einteilige als "41 0C 1A F8".
 */
object ElmParser {
    class NoData(msg: String) : Exception(msg)

    /** Rohtext bis zum Prompt in Datenbytes der positiven Antwort zerlegen. */
    fun bytes(request: String, raw: String): IntArray {
        val text = raw.replace(">", "").replace("SEARCHING...", "").trim()
        val up = text.uppercase()
        for (e in listOf("NO DATA", "CAN ERROR", "BUS INIT", "UNABLE TO CONNECT", "STOPPED", "?", "BUFFER FULL", "ERROR"))
            if (up.contains(e) && !Regex("[0-9A-F]{2} [0-9A-F]{2}").containsMatchIn(up)) throw NoData(e)
        val lines = up.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val all = ArrayList<Int>()
        val multi = lines.any { Regex("^[0-9A-F]:").containsMatchIn(it) }
        for (l in lines) {
            var s = l
            if (multi) {
                val m = Regex("^([0-9A-F]):\\s*(.*)$").find(s)
                if (m == null) continue      // Laengenzeile "00B"
                s = m.groupValues[2]
            }
            for (t in s.split(Regex("\\s+"))) if (t.length == 2) t.toIntOrNull(16)?.let { all += it }
        }
        val req = request.uppercase().replace(" ", "")
        if (req.length < 2) return all.toIntArray()
        val svc = req.substring(0, 2).toInt(16)
        if (all.size >= 3 && all[0] == 0x7F) throw NoData(String.format("negative Antwort NRC %02X", all[2]))
        val pos = all.indexOf(svc + 0x40)
        if (pos < 0) throw NoData("keine positive Antwort auf $req")
        val echo = (req.length / 2) - 1        // PID/DID-Bytes nach dem Service
        val start = pos + 1 + echo
        return if (start <= all.size) all.subList(start, all.size).toIntArray() else IntArray(0)
    }

    /** Zahl aus einer Text-Antwort wie "12.6V". */
    fun number(raw: String): Double =
        Regex("-?\\d+(?:\\.\\d+)?").find(raw.replace(">", ""))?.value?.toDouble() ?: throw NoData("keine Zahl: $raw")
}
