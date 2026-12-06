package de.mib2mods.aafahrzeug.vze

/**
 * BAP-Frames für das Verkehrszeichen (VZA) im Kombi – reine Logik, Host-Test
 * [de.mib2mods.aafahrzeug.PureLogicTest].
 *
 * Quellen: Funktionslängen aus der Kamera-Firmware 5Q0 980 653 G SW 0060
 * (FD_1DATA 0x9AC8), RoadSigns-Aufbau aus dem Kamera-ARM-Code (0x80094BCE:
 * je Schild 40 Byte = Typ, Wert, Zusatz + 37 Byte, Typ/Wert aus der
 * Umsetzung 0x800D9B94: Typ 1 = Tempolimit, Wert = km/h). Die Vorlage bleibt
 * frei editierbar; was der Kombi annimmt, zeigt das Protokoll.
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
        # Daten kürzer als die Funktionslänge (Kamera-FW-Tabelle) werden mit 00 aufgefüllt.
        BAP 4 0F 00
        BAP 3 04 0A
        # Fkt 0x10 RoadSigns, 120 Byte = 3 Schilder x 40 Byte [Typ, Wert, Zusatz, 37x 00]
        # Typ 01 = Tempolimit, Wert = km/h (50 -> 32)
        BAP 4 10 01 {SPD} 00
        # GetAll-Antwortformat: 0 Daten am Stück, 1 [Fkt][Länge][Daten] (1.0.21: Schild sichtbar
        # erst nach Variante 1), 2/3 mit Heartbeat, 4 Einzel-Status
        GETALL 1
        # Antworten für "Kamera spielen": ANTWORT <Funktion> <Daten>
        # Längen aus der Kamera-FW (FD_1DATA 0x9AC8): 0D=1 0E=1 0F=1 10=120 11=2 12=1 13=1
        ANTWORT 0D 01
        ANTWORT 0E 00
        ANTWORT 0F 00
        ANTWORT 10 01 {SPD} 00
        ANTWORT 11 00 00
        ANTWORT 12 00
        ANTWORT 13 00
    """.trimIndent()

    /**
     * Datenlängen der LSG-0x21-Funktionen aus der Kamera-Firmware 5Q0 980 653 G
     * SW 0060, FD_1DATA 0x9AC8 (36-Byte-Deskriptoren "21 <fkt> .. 90 <typ> ..
     * <len16>") und Längentabelle 0x9648: 01=146 (GetAll-Puffer), 02=6, 03=8,
     * 04=1, 0D=1, 0E=1, 0F=1, 10=120, 11=2, 12=1, 13=1.
     */
    val FCT_LEN: Map<Int, Int> = mapOf(0x01 to 146, 0x02 to 6, 0x03 to 8, 0x04 to 1, 0x0D to 1, 0x0E to 1,
        0x0F to 1, 0x10 to 120, 0x11 to 2, 0x12 to 1, 0x13 to 1)

    /** Auf die Funktionslänge mit 00 auffüllen (nie kürzen). */
    fun pad(fct: Int, data: IntArray): IntArray {
        val n = FCT_LEN[fct] ?: return data
        return if (fct != 0x01 && data.size < n) data + IntArray(n - data.size) else data
    }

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
            if (line.startsWith("ANTWORT", true) || line.startsWith("GETALL", true)) continue   // nur für "Kamera spielen"
            if (line.startsWith("BAP", true)) {
                val t = line.split(Regex("\\s+"))
                if (t.size < 3) throw TemplateError("Zeile ${n + 1}: BAP <Opcode> <Funktion> <Daten> erwartet")
                val op = t[1].toIntOrNull(16)?.takeIf { it in 0..7 } ?: throw TemplateError("Zeile ${n + 1}: Opcode 0..7")
                val fct = t[2].toIntOrNull(16)?.takeIf { it in 0..0x3F } ?: throw TemplateError("Zeile ${n + 1}: Funktion 00..3F")
                val data = pad(fct, parseBytes(t.drop(3).joinToString(" "), speed, n).toIntArray())
                frames += bapFrames(VZA_FSG, op, VZA_LSG, fct, data)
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
    val DEFAULT_ANSWERS: Map<Int, IntArray> = mapOf(
        0x0D to intArrayOf(0x01), 0x0E to intArrayOf(0x00), 0x0F to intArrayOf(0x00),
        0x10 to pad(0x10, intArrayOf(0x01, 50, 0x00)), 0x11 to intArrayOf(0, 0), 0x12 to intArrayOf(0x00), 0x13 to intArrayOf(0x00))

    /** ANTWORT-Zeilen der Vorlage (über die Standards gelegt). */
    fun answers(template: String, speed: Int): Map<Int, IntArray> {
        val m = LinkedHashMap(DEFAULT_ANSWERS)
        for ((n, raw) in template.lines().withIndex()) {
            val l = raw.substringBefore('#').trim()
            if (!l.startsWith("ANTWORT", true)) continue
            val t = l.split(Regex("\\s+"))
            val f = t.getOrNull(1)?.toIntOrNull(16)?.takeIf { it in 0..0x3F } ?: throw TemplateError("Zeile ${n + 1}: ANTWORT <Funktion> <Daten>")
            m[f] = pad(f, parseBytes(t.drop(2).joinToString(" "), speed, n).toIntArray())
        }
        return m
    }

    /** GETALL-Zeile der Vorlage (0..4), sonst null. */
    fun getAllFromTemplate(template: String): Int? = template.lines()
        .map { it.substringBefore('#').trim() }
        .firstOrNull { it.startsWith("GETALL", true) }
        ?.split(Regex("\\s+"))?.getOrNull(1)?.toIntOrNull()?.takeIf { it in 0..4 }

    /** Eigenschaften (Fkt >= 0x0D) in Funktionsreihenfolge. */
    fun props(ans: Map<Int, IntArray>): List<Int> = ans.keys.filter { it >= 0x0D }.sorted()

    /** StatusAll (Antwort auf GetAll, Fkt 0x01): Daten aller Eigenschaften ab 0x0D am Stück. */
    fun statusAll(ans: Map<Int, IntArray>): IntArray =
        props(ans).fold(IntArray(0)) { acc, f -> acc + ans.getValue(f) }

    /**
     * Varianten für die GetAll-Antwort (Format öffentlich nicht dokumentiert;
     * Kamera-Puffer 146 Byte = 128 Byte Daten von 04,0D..13 + 2 je Funktion + 2,
     * oder 127 Byte von 0D..13 + 2 je Funktion + 5). Der Kombi fragt GetAll bis
     * zu 5x, jede Wiederholung bekommt die nächste Variante:
     *  0 Daten 0D..13 am Stück, 1 [Fkt][Länge][Daten] je 0D..13,
     *  2 Daten 04,0D..13 am Stück, 3 [Fkt][Länge][Daten] je 04,0D..13,
     *  4 einzelne Status-Nachrichten (null = so senden).
     */
    fun getAllVariant(i: Int, ans: Map<Int, IntArray>): IntArray? {
        val hb = intArrayOf(0x0A)
        fun tlv(fs: List<Pair<Int, IntArray>>) = fs.fold(IntArray(0)) { a, (f, d) -> a + intArrayOf(f, d.size) + d }
        val p = props(ans).map { it to ans.getValue(it) }
        return when (i % 5) {
            0 -> statusAll(ans)
            1 -> tlv(p)
            2 -> hb + statusAll(ans)
            3 -> tlv(listOf(0x04 to hb) + p)
            else -> null
        }
    }

    /** FunctionList (Fkt 0x03): 8 Byte Bitfeld, Bit 7 von Byte 0 = Fkt 0. */
    fun functionList(fcts: List<Int>): IntArray {
        val b = IntArray(8)
        for (f in fcts) if (f in 0..63) b[f / 8] = b[f / 8] or (0x80 shr (f % 8))
        return b
    }
    /** Funktionsliste wie die Kamera (Deskriptoren FD_1DATA 0x9AC8): 01-04, 0D-13. */
    val SUPPORTED_FCTS = listOf(0x01, 0x02, 0x03, 0x04, 0x0D, 0x0E, 0x0F, 0x10, 0x11, 0x12, 0x13)

    /** Vorlage auf Fehler prüfen (Tempo 50 als Probe); null = in Ordnung. */
    fun check(template: String): String? = try {
        build(template, 50); null
    } catch (e: TemplateError) {
        e.message
    }
}
