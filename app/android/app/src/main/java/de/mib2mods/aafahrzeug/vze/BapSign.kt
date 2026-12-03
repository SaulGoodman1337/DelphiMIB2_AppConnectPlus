package de.mib2mods.aafahrzeug.vze

/**
 * BAP-Frames für das Verkehrszeichen (VZA) im Kombi – reine Logik, Host-Test
 * [de.mib2mods.aafahrzeug.PureLogicTest].
 *
 * WICHTIG, EHRLICH: Die genaue Byte-Belegung der VZA-StatusAll-Nachricht ist
 * öffentlich NICHT dokumentiert (opendbc/BAP_RE kennen nur die CAN-IDs, nicht
 * die Nutzdaten). Darum ist die Frame-Vorlage frei editierbar. Die Vorbelegung
 * ist eine begründete Annahme (FSG 0x17332110, ein 8-Byte-Frame, Tempo als
 * Index Tempo/5) und MUSS durch Mitschneiden an einem VZE-Fahrzeug oder am
 * Prüfstand bestätigt werden. Erst dann zeigt der Tacho sicher das Schild.
 *
 * Vorlagenformat (eine Zeile je Frame):
 *   <CAN-ID hex>  <Datenbytes hex mit Platzhaltern>
 *   # Zeilen mit # sind Kommentare, Leerzeilen werden übersprungen.
 * Platzhalter im Datenteil:
 *   {SPD}   Tempo als ein Hex-Byte               (50 -> 32)
 *   {SPD5}  Tempo/5 als ein Hex-Byte (VW-Index)  (50 -> 0A)
 *   {SPD10} Tempo/10 als ein Hex-Byte            (50 -> 05)
 * Jede ID darf 11 Bit (3 Hex) oder 29 Bit (bis 8 Hex) sein; das Senden macht
 * die App per STPX über den MX+ (raw CAN, keine ISO-TP-Formatierung).
 */
object BapSign {
    /** VZA-Funktion, Quellen aus BAP_RE: FSG (Kamera) 0x17332110, ASG Kombi 0x17332101. */
    const val VZA_FSG = 0x17332110L
    const val VZA_ASG_KOMBI = 0x17332101L

    /**
     * Vorbelegung – ANNAHME, am Fahrzeug zu prüfen. Sendet als FSG-Quelle:
     * eine kurze BAP-OperationState/Heartbeat-Zeile und eine StatusAll-Zeile
     * mit dem Tempo. Bytes sind bewusst konservativ und klar als Vorlage
     * gedacht; echte Belegung aus dem Mitschnitt hier eintragen.
     */
    val DEFAULT_TEMPLATE = """
        # VZA-FSG (Kamera-Quelle) 0x17332110. Belegung ist eine Annahme – am Auto prüfen!
        # 1) OperationState/Heartbeat (BAP FCT 0x0F, "Normal") – alle paar 100 ms
        17332110 7F 0F 01
        # 2) StatusAll (BAP FCT 0x04) mit Tempo als Index Tempo/5
        17332110 04 04 01 {SPD5} 00 00 00 00
    """.trimIndent()

    data class Frame(val id: Long, val data: IntArray, val id29: Boolean) {
        fun idHex(): String = if (id29) "%08X".format(id) else "%03X".format(id)
        fun dataHex(): String = data.joinToString(" ") { "%02X".format(it and 0xFF) }
        /** STPX-Befehl für den MX+: raw senden, keine Antwort erwarten. */
        fun stpx(): String = "STPX h:${idHex()}, d:${data.joinToString("") { "%02X".format(it and 0xFF) }}, r:0"
    }

    class TemplateError(msg: String) : Exception(msg)

    /** Vorlage + Tempo (km/h) in konkrete Frames umsetzen. */
    fun build(template: String, speed: Int): List<Frame> {
        val frames = ArrayList<Frame>()
        for ((n, rawLine) in template.lines().withIndex()) {
            val line = rawLine.substringBefore('#').trim()
            if (line.isEmpty()) continue
            val sp = line.split(Regex("\\s+"), limit = 2)
            if (sp.size < 2) throw TemplateError("Zeile ${n + 1}: CAN-ID und Daten erwartet")
            val id = sp[0].removePrefix("0x").removePrefix("0X").toLongOrNull(16)
                ?: throw TemplateError("Zeile ${n + 1}: CAN-ID '${sp[0]}' ist kein Hex")
            if (id < 0 || id >= 0x20000000L) throw TemplateError("Zeile ${n + 1}: CAN-ID zu groß")
            val id29 = sp[0].length > 3 || id > 0x7FF
            val sub = sp[1]
                .replace("{SPD}", "%02X".format(speed and 0xFF))
                .replace("{SPD5}", "%02X".format((speed / 5) and 0xFF))
                .replace("{SPD10}", "%02X".format((speed / 10) and 0xFF))
            val bytes = ArrayList<Int>()
            for (tok in sub.split(Regex("\\s+"))) {
                if (tok.isEmpty()) continue
                val b = tok.toIntOrNull(16) ?: throw TemplateError("Zeile ${n + 1}: '$tok' ist kein Hex-Byte")
                if (b !in 0..0xFF) throw TemplateError("Zeile ${n + 1}: '$tok' ist kein Byte (00..FF)")
                bytes += b
            }
            if (bytes.isEmpty()) throw TemplateError("Zeile ${n + 1}: keine Datenbytes")
            if (bytes.size > 8) throw TemplateError("Zeile ${n + 1}: mehr als 8 Datenbytes (ein CAN-Frame)")
            frames += Frame(id, bytes.toIntArray(), id29)
        }
        if (frames.isEmpty()) throw TemplateError("keine Frames in der Vorlage")
        return frames
    }

    /** Vorlage auf Fehler prüfen (Tempo 50 als Probe); null = in Ordnung. */
    fun check(template: String): String? = try {
        build(template, 50); null
    } catch (e: TemplateError) {
        e.message
    }
}
