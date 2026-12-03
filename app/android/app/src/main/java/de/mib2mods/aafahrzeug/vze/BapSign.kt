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
 * Vorlagenformat (eine Zeile je Frame oder je BAP-Nachricht):
 *   BAP <Opcode> <Funktion> <Daten>   (FSG 0x17332110, LSG 0x21, Header automatisch)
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
        # BAP-Zeile: BAP <Opcode> <Funktion> <Daten>  -> FSG 0x17332110, LSG 0x21
        # Header 1+3+6+6 Bit; Opcode 3 = HeartbeatStatus, 4 = Status. >6 Byte = Mehrteiler.
        # 1) FSG_OperationState (Fkt 0x0F): 00 = normal (Annahme)
        BAP 4 0F 00
        # 2) HeartBeat (Fkt 0x04): Intervall in 100 ms (Annahme)
        BAP 3 04 0A
        # 3) Schild: Funktion/Format noch UNBEKANNT (Kandidaten 0x10, 0x17).
        #    Richtig erst nach Mitschnitt der Kombi-Anfragen ("Kombi mithören").
        BAP 4 10 {SPD} 00
    """.trimIndent()

    /** LSG der Verkehrszeichenerkennung (VZA). */
    const val VZA_LSG = 0x21

    /** BAP-Header (16 Bit): 0 | Opcode(3) | LSG(6) | Funktion(6). */
    fun header(op: Int, lsg: Int, fct: Int): IntArray {
        val h = ((op and 7) shl 12) or ((lsg and 0x3F) shl 6) or (fct and 0x3F)
        return intArrayOf(h shr 8, h and 0xFF)
    }

    /**
     * BAP-Nachricht in CAN-Frames: bis 6 Nutzbytes ein Frame (Header + Daten);
     * länger: Startframe 1 0 kk llll llllllll (Kanal k, l = Anzahl Nutzbytes),
     * Header, 4 Daten; Folgeframes 1 1 kk ssss + 7 Daten. Kanal 0. (Format
     * nach BAP_RE; mit dem Mitschnitt gegenprüfen.)
     */
    fun bapFrames(id: Long, op: Int, lsg: Int, fct: Int, data: IntArray): List<Frame> {
        val h = header(op, lsg, fct)
        if (data.size <= 6) return listOf(Frame(id, h + data, true))
        val out = ArrayList<Frame>()
        val len = data.size
        out += Frame(id, intArrayOf(0x80 or ((len shr 8) and 0x0F), len and 0xFF) + h + data.copyOfRange(0, 4), true)
        var i = 4; var seq = 0
        while (i < len) {
            val end = minOf(i + 7, len)
            out += Frame(id, intArrayOf(0xC0 or (seq and 0x0F)) + data.copyOfRange(i, end), true)
            i = end; seq++
        }
        return out
    }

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
            if (line.startsWith("BAP", true)) {
                val t = line.split(Regex("\\s+"))
                if (t.size < 3) throw TemplateError("Zeile ${n + 1}: BAP <Opcode> <Funktion> <Daten> erwartet")
                val op = t[1].toIntOrNull(16)?.takeIf { it in 0..7 } ?: throw TemplateError("Zeile ${n + 1}: Opcode 0..7")
                val fct = t[2].toIntOrNull(16)?.takeIf { it in 0..0x3F } ?: throw TemplateError("Zeile ${n + 1}: Funktion 00..3F")
                val data = parseBytes(t.drop(3).joinToString(" "), speed, n)
                frames += bapFrames(VZA_FSG, op, VZA_LSG, fct, data.toIntArray())
                continue
            }
            val sp = line.split(Regex("\\s+"), limit = 2)
            if (sp.size < 2) throw TemplateError("Zeile ${n + 1}: CAN-ID und Daten erwartet")
            val id = sp[0].removePrefix("0x").removePrefix("0X").toLongOrNull(16)
                ?: throw TemplateError("Zeile ${n + 1}: CAN-ID '${sp[0]}' ist kein Hex")
            if (id < 0 || id >= 0x20000000L) throw TemplateError("Zeile ${n + 1}: CAN-ID zu groß")
            val id29 = sp[0].length > 3 || id > 0x7FF
            val bytes = parseBytes(sp[1], speed, n)
            if (bytes.isEmpty()) throw TemplateError("Zeile ${n + 1}: keine Datenbytes")
            if (bytes.size > 8) throw TemplateError("Zeile ${n + 1}: mehr als 8 Datenbytes (ein CAN-Frame)")
            frames += Frame(id, bytes.toIntArray(), id29)
        }
        if (frames.isEmpty()) throw TemplateError("keine Frames in der Vorlage")
        return frames
    }

    private fun parseBytes(text: String, speed: Int, n: Int): List<Int> {
        val sub = text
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
        return bytes
    }

    /** Vorlage auf Fehler prüfen (Tempo 50 als Probe); null = in Ordnung. */
    fun check(template: String): String? = try {
        build(template, 50); null
    } catch (e: TemplateError) {
        e.message
    }
}
