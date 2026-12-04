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
        # Antworten für "Kamera spielen": ANTWORT <Funktion> <Daten>
        # 0x0F FSG_OperationState: 00 = normal (Annahme)
        ANTWORT 0F 00
        # 0x10 = erste VZA-Funktion (Kamera-Typ CBAPVzaOnSer -> VZA ein/aus?), 01 = ein (Annahme)
        ANTWORT 10 01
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
            if (line.startsWith("ANTWORT", true)) continue   // nur für "Kamera spielen"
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

    // --- FSG-Antwortmodus (Kamera spielen) ------------------------------------

    /** Zerlegter BAP-Header eines empfangenen Frames. */
    data class Bap(val op: Int, val lsg: Int, val fct: Int, val data: List<Int>) {
        override fun toString() = "%s LSG %02X Fkt %02X%s".format(OP_NAME.getOrElse(op) { "Op$op" }, lsg, fct,
            if (data.isEmpty()) "" else " Daten " + data.joinToString(" ") { "%02X".format(it) })
    }
    val OP_NAME = listOf("Set", "Get", "SetGet", "HeartbeatStatus", "Status", "StatusAck", "Ack", "Error")

    /**
     * Eine Empfangszeile des MX+ (ATH1, 29 Bit: "17 33 21 01 18 42") in ID +
     * BAP zerlegen. Nur Einzelframes (erstes Datenbyte < 0x80); Mehrteiler -> null.
     */
    fun parseRx(line: String): Pair<Long, Bap>? {
        val b = line.trim().split(Regex("\\s+")).mapNotNull { if (it.length == 2) it.toIntOrNull(16) else null }
        if (b.size < 6) return null
        val id = (b[0].toLong() shl 24) or (b[1].toLong() shl 16) or (b[2].toLong() shl 8) or b[3].toLong()
        val d = b.drop(4)
        if (d[0] and 0x80 != 0) return null
        val h = (d[0] shl 8) or d[1]
        return id to Bap((h shr 12) and 7, (h shr 6) and 0x3F, h and 0x3F, d.drop(2))
    }

    /**
     * Kandidaten für die Antwort auf "Get BAP_Config" (Fkt 0x02), 6 Byte:
     * BAP-Version Major/Minor, Klasse, Unterklasse, Datenformat Major/Minor.
     * Belegung nach öffentlichem BAP-Reverse-Engineering, NICHT bestätigt;
     * der Kombi zeigt eine Annahme dadurch, dass er danach Fkt 0x03 fragt.
     * Datenformat-Kandidaten aus der Kamera-Analyse: 3.0, 3.3, 4.3.
     */
    val CONFIG_CANDIDATES: List<IntArray> = buildList {
        // 1) Aus der Kamera-Firmware 5Q0 980 653 G SW 0060 (FD_1DATA 0x8F04, BAP-
        //    Konfigtabelle der Kamera): "03 00 19 00 04 01" (LSG 0x19) und
        //    "03 00 21 00 03 04" (LSG 0x21) = BAP 3.0, Klasse = LSG, DF 3.4.
        add(intArrayOf(0x03, 0x00, 0x21, 0x00, 0x03, 0x04))
        // 2) Klasse = LSG mit anderen Datenformaten
        for (df in listOf(3 to 0, 3 to 3, 3 to 5, 4 to 0, 4 to 1, 4 to 3))
            add(intArrayOf(0x03, 0x00, 0x21, 0x00, df.first, df.second))
        // 3) alte Rasterkandidaten (Klasse 0)
        for (df in listOf(3 to 0, 3 to 3, 4 to 3, 4 to 0, 2 to 0, 1 to 0))
            for (bap in listOf(3 to 0, 3 to 1, 3 to 2, 3 to 3, 4 to 0, 2 to 0))
                add(intArrayOf(bap.first, bap.second, 0, 0, df.first, df.second))
    }

    /** Standard-Antworten, falls die Vorlage keine ANTWORT-Zeile für die Funktion hat. */
    val DEFAULT_ANSWERS: Map<Int, IntArray> = mapOf(0x0F to intArrayOf(0x00), 0x10 to intArrayOf(0x01))

    /** ANTWORT-Zeilen der Vorlage (über die Standards gelegt). */
    fun answers(template: String, speed: Int): Map<Int, IntArray> {
        val m = LinkedHashMap(DEFAULT_ANSWERS)
        for ((n, raw) in template.lines().withIndex()) {
            val l = raw.substringBefore('#').trim()
            if (!l.startsWith("ANTWORT", true)) continue
            val t = l.split(Regex("\\s+"))
            val f = t.getOrNull(1)?.toIntOrNull(16)?.takeIf { it in 0..0x3F } ?: throw TemplateError("Zeile ${n + 1}: ANTWORT <Funktion> <Daten>")
            m[f] = parseBytes(t.drop(2).joinToString(" "), speed, n).toIntArray()
        }
        return m
    }

    /** StatusAll (Antwort auf GetAll, Fkt 0x01): Daten aller Eigenschaften ab 0x0F in Funktionsreihenfolge. */
    fun statusAll(ans: Map<Int, IntArray>): IntArray =
        ans.keys.filter { it >= 0x0F }.sorted().fold(IntArray(0)) { acc, f -> acc + ans.getValue(f) }

    /** FunctionList (Fkt 0x03): 8 Byte Bitfeld, Bit 7 von Byte 0 = Fkt 0. */
    fun functionList(fcts: List<Int>): IntArray {
        val b = IntArray(8)
        for (f in fcts) if (f in 0..63) b[f / 8] = b[f / 8] or (0x80 shr (f % 8))
        return b
    }
    val SUPPORTED_FCTS = listOf(0x01, 0x02, 0x03, 0x04, 0x0E, 0x0F, 0x10)

    /** Vorlage auf Fehler prüfen (Tempo 50 als Probe); null = in Ordnung. */
    fun check(template: String): String? = try {
        build(template, 50); null
    } catch (e: TemplateError) {
        e.message
    }
}
