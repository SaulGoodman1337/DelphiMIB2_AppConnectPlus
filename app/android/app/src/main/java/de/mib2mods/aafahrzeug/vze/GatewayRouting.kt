package de.mib2mods.aafahrzeug.vze

import java.util.zip.CRC32

/**
 * Nachladbares Routing im Gateway J533 (5Q0 907 530 AJ, SW 1244, Lear) – reine
 * Logik, Host-Test [de.mib2mods.aafahrzeug.PureLogicTest]. Portiert aus
 * tools/gw-routing/gwroute.py (privates Repo) / docs/analysis/gateway-
 * nachladbares-routing.md.
 *
 * Das Gateway hat 10 frei beschreibbare Routing-Regeln. Jede leitet eine
 * CAN-ID von einem Bus auf einen anderen. Darüber bekommen wir die vom
 * OBD-Stecker (Diagnose-CAN) gesendeten BAP-Frames auf den Komfort-/Kombi-Bus,
 * auf dem der Tacho lauscht – ohne Gateway-Flash, nur ein Tabelleneintrag.
 *
 * Schreiben per UDS WriteDataByIdentifier 0x2E, DID 0x05F0..0x05F9 = Regel 0..9,
 * genau 12 Datenbytes:
 *   [0]     aktiv 0x01 / inaktiv 0x00
 *   [1]     Quellbus  0x10..0x15
 *   [2..5]  Empfangs-CAN-ID auf dem Quellbus (Big Endian, < 0x20000000)
 *   [6]     Zielbus   0x10..0x15, != Quellbus
 *   [7..10] Sende-CAN-ID auf dem Zielbus (Big Endian, < 0x20000000)
 *   [11]    Prüfbyte = oberstes Byte der CRC-32 (zlib) über Byte 1..10.
 *           FUN_000b4718/FUN_00061020: der Standard-CRC-32-Wert wird big-endian
 *           zurückgegeben, das Gateway nimmt dessen unterstes Byte = (crc>>24).
 *           Am Auto lehnte das Gateway diesen Wert dennoch ab -> VzeMx sucht das
 *           Prüfbyte bei NRC 0x31 automatisch (0x00..0xFF).
 * Wirksam erst nach Gateway-Neustart (Zündung aus/an). Falsche Prüfsumme ->
 * Gateway verwirft die Tabelle (fahrsicher).
 */
object GatewayRouting {
    /** Buscodes aus FUN_0003737c + Descriptor-Auswahl FUN_0009edec. */
    val BUS = linkedMapOf(
        "diag" to 0x10,     // Diagnose-CAN (OBD Pin 6/14)
        "airbag" to 0x11,   // Bus mit Airbag_01
        "kombi" to 0x12,    // Komfort/Kombi-CAN (KOMBI_01, VZA-ASG 0x17332101)
        "info" to 0x13,     // Infotainment-CAN (Radio)
        "eps" to 0x14,      // Bus mit LH_EPS_03
        "ext" to 0x15,      // Extended-CAN (Kamera, VZA-FSG 0x17332110)
    )
    val BUS_NAME: Map<Int, String> = BUS.entries.associate { (k, v) -> v to k }

    /** Login 20103: Key = Seed + 0x4E87 (Security Access 0x27 0x03/0x04). */
    const val KEY_OFFSET = 0x4E87L
    const val DID_BASE = 0x05F0
    const val RULE_COUNT = 10

    fun busCode(s: String): Int {
        BUS[s.trim().lowercase()]?.let { return it }
        return s.trim().removePrefix("0x").removePrefix("0X").toInt(16)
    }

    /** Key aus einem Seed (aus der Antwort 67 03 xx xx xx xx). */
    fun key(seed: Long): Long = (seed + KEY_OFFSET) and 0xFFFFFFFFL

    /** 4-Byte-Seed aus den Datenbytes der Antwort auf 27 03. */
    fun seedFromBytes(data: IntArray): Long {
        require(data.size >= 4) { "Seed braucht 4 Bytes, hat ${data.size}" }
        return ((data[0].toLong() and 0xFF) shl 24) or ((data[1].toLong() and 0xFF) shl 16) or
            ((data[2].toLong() and 0xFF) shl 8) or (data[3].toLong() and 0xFF)
    }

    /** Eine 12-Byte-Regel bauen. rxId/txId sind 29- oder 11-Bit-CAN-IDs. */
    fun rule(active: Boolean, src: Int, rxId: Long, dst: Int, txId: Long): IntArray {
        require(src != dst) { "Quellbus == Zielbus wird vom Gateway abgelehnt (NRC 0x31)" }
        for (b in intArrayOf(src, dst)) require(b in 0x10..0x15) { "Bus muss 0x10..0x15 sein, ist ${hex(b)}" }
        for (i in longArrayOf(rxId, txId)) require(i in 0 until 0x20000000L) { "CAN-ID muss < 0x20000000 sein" }
        val body = intArrayOf(
            src,
            ((rxId shr 24) and 0xFF).toInt(), ((rxId shr 16) and 0xFF).toInt(), ((rxId shr 8) and 0xFF).toInt(), (rxId and 0xFF).toInt(),
            dst,
            ((txId shr 24) and 0xFF).toInt(), ((txId shr 16) and 0xFF).toInt(), ((txId shr 8) and 0xFF).toInt(), (txId and 0xFF).toInt(),
        )
        val chk = (crc32(body) ushr 24) and 0xFF
        return intArrayOf(if (active) 1 else 0) + body + intArrayOf(chk)
    }

    private fun crc32(bytes: IntArray): Int {
        val c = CRC32()
        for (b in bytes) c.update(b and 0xFF)
        return c.value.toInt()
    }

    /** Regel mit frei gesetztem Prüfbyte (für die Prüfbyte-Autosuche). */
    fun ruleWithCheck(active: Boolean, src: Int, rxId: Long, dst: Int, txId: Long, check: Int): IntArray {
        val r = rule(active, src, rxId, dst, txId)
        r[11] = check and 0xFF
        return r
    }

    fun didOf(slot: Int): Int = DID_BASE + slot

    /** UDS-Dienst zum Schreiben einer Regel: 2E <DID hi> <DID lo> <12 Byte>. */
    fun writeRequest(slot: Int, data: IntArray): IntArray {
        val did = didOf(slot)
        return intArrayOf(0x2E, (did shr 8) and 0xFF, did and 0xFF) + data
    }

    /** UDS-Dienst zum Lesen einer Regel (Backup): 22 <DID hi> <DID lo>. */
    /** Werkstattcode (DID 0xF198, 6 Byte). Das Gateway prueft den Inhalt nicht. */
    val WORKSHOP_CODE = intArrayOf(0, 0, 0, 0, 0, 0)
    fun workshopCodeRequest(): IntArray = intArrayOf(0x2E, 0xF1, 0x98) + WORKSHOP_CODE

    fun readRequest(slot: Int): IntArray {
        val did = didOf(slot)
        return intArrayOf(0x22, (did shr 8) and 0xFF, did and 0xFF)
    }

    fun hex(bytes: IntArray, sep: String = ""): String = bytes.joinToString(sep) { "%02X".format(it and 0xFF) }
    fun hex(b: Int): String = "0x%02X".format(b and 0xFF)

    /** Lesbare Zusammenfassung einer gelesenen 12-Byte-Regel. */
    fun describe(data: IntArray): String {
        if (data.size < 12) return "ungültig (${data.size} Byte)"
        val active = data[0] == 1
        val src = data[1]
        val rx = ((data[2].toLong()) shl 24) or ((data[3].toLong()) shl 16) or ((data[4].toLong()) shl 8) or data[5].toLong()
        val dst = data[6]
        val tx = ((data[7].toLong()) shl 24) or ((data[8].toLong()) shl 16) or ((data[9].toLong()) shl 8) or data[10].toLong()
        val name = { b: Int -> BUS_NAME[b] ?: hex(b) }
        return (if (active) "aktiv" else "aus") + ": ${name(src)} 0x%08X -> ${name(dst)} 0x%08X".format(rx, tx)
    }

    data class RuleSpec(val slot: Int, val src: Int, val dst: Int, val rx: Long, val tx: Long)

    /**
     * Vorbelegung: Regel 0 = VZA-FSG vom OBD (Diagnose) auf den Kombi-Bus,
     * Regel 1 = Antworten/Anfragen des Kombis (VZA-ASG) zurück zum OBD zum Mitlesen.
     */
    val DEFAULT_RULES = """
        # slot quelle ziel rx-id tx-id   (Busse: diag airbag kombi info eps ext oder hex)
        0 diag kombi 17332110 17332110
        1 kombi diag 17332101 17332101
    """.trimIndent()

    fun parseRules(text: String): List<RuleSpec> {
        val out = ArrayList<RuleSpec>()
        for ((n, raw) in text.lines().withIndex()) {
            val l = raw.substringBefore('#').trim()
            if (l.isEmpty()) continue
            val f = l.split(Regex("\\s+"))
            require(f.size == 5) { "Zeile ${n + 1}: slot quelle ziel rx tx erwartet" }
            val slot = f[0].toIntOrNull() ?: throw IllegalArgumentException("Zeile ${n + 1}: Slot keine Zahl")
            require(slot in 0 until RULE_COUNT) { "Zeile ${n + 1}: Slot 0..9" }
            val src = busCode(f[1]); val dst = busCode(f[2])
            val rx = f[3].removePrefix("0x").toLong(16); val tx = f[4].removePrefix("0x").toLong(16)
            rule(true, src, rx, dst, tx)   // prüft Grenzen
            require(out.none { it.slot == slot }) { "Zeile ${n + 1}: Slot $slot doppelt" }
            out += RuleSpec(slot, src, dst, rx, tx)
        }
        require(out.isNotEmpty()) { "keine Regeln" }
        return out
    }

    class UdsError(msg: String) : Exception(msg)

    /**
     * Antwort des ELM/STN (ATH0, ATCAF1, ATS1) in die UDS-Bytes ab dem
     * positiven Service-Byte zerlegen. Mehrteilig kommt sie als
     *   "00F" / "0: 62 05 F0 00 00 00" / "1: .." / "2: .. AA AA"
     * Die erste Zeile ist die ISO-TP-Länge (hex); alles danach ist Füllbyte
     * (z. B. AA) und wird abgeschnitten. Zeilen dürfen auch per Leerzeichen
     * zusammengefügt sein.
     */
    fun parseUds(resp: String, service: Int): IntArray {
        val up = resp.uppercase().replace('\r', '\n')
        for (e in listOf("NO DATA", "CAN ERROR", "UNABLE TO CONNECT", "BUS INIT", "STOPPED", "BUFFER FULL"))
            if (up.contains(e)) throw UdsError(e)
        if (up.trim() == "?") throw UdsError("Adapter kennt den Befehl nicht (?)")
        val toks = up.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val all = ArrayList<Int>()
        var len = -1
        val multi = toks.any { Regex("^[0-9A-F]:$").matches(it) }
        for ((i, t) in toks.withIndex()) {
            if (multi && i == 0 && t.length == 3) { len = t.toIntOrNull(16) ?: -1; continue }
            if (Regex("^[0-9A-F]:$").matches(t)) continue
            if (t.length == 2) t.toIntOrNull(16)?.let { all += it }
        }
        var data: List<Int> = if (len in 1..all.size) all.subList(0, len) else all
        // "7F <SID> 78" = responsePending (Gateway schreibt ins EEPROM). Davor
        // stehende Pending-Meldungen ueberspringen; bleibt nichts, ist die
        // endgueltige Antwort noch nicht da.
        var pending = false
        while (data.size >= 3 && data[0] == 0x7F && data[2] == 0x78) { data = data.drop(3); pending = true }
        if (pending && data.isEmpty()) throw UdsError("Antwort ausstehend (NRC 78, responsePending)")
        if (data.size >= 3 && data[0] == 0x7F) throw UdsError("negative Antwort NRC %02X auf Dienst %02X".format(data[2], data[1]))
        val pos = data.indexOf(service + 0x40)
        if (pos < 0) throw UdsError("keine positive Antwort (${data.joinToString(" ") { "%02X".format(it) }})")
        return data.subList(pos, data.size).toIntArray()
    }
}
