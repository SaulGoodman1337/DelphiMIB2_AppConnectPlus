package de.mib2mods.aafahrzeug.data

/**
 * Livelog der SD-Karte (Logdateien in mods/log) ohne neue Radio-Funktion: die App liest nur den neuen Teil
 * jeder Datei mit READ ab dem gemerkten Offset (RadioFiles.readAt), Startpunkt über
 * RadioFiles.size (Sondieren). Reines Kotlin, JVM-Test PureLogicTest.liveLog mit einer Fake-Quelle.
 *
 * Modul = Logdatei (aa6.log = "AA 6.x" usw.). hmi-ext.log enthält alle HMI-Komponenten; deren Name
 * steht am Zeilenanfang hinter der Laufzeit ("123 aaradio: …", "45 aacar …"), daraus wird der
 * Komponentenfilter.
 */
class LiveLogCore(private val src: Source, private val maxLines: Int = 4000) {
    interface Source {
        fun size(path: String): Long
        fun readAt(path: String, off: Long, len: Int): ByteArray
    }

    data class Line(val seq: Long, val file: String, val comp: String?, val text: String, val level: Int)

    private class Tail(val file: String) {
        var off = -1L
        var partial = ByteArray(0)
        var idle = 0
    }

    private val tails = LinkedHashMap<String, Tail>()
    private val skipFirst = HashSet<String>()
    private var seq = 0L
    val lines = ArrayDeque<Line>()

    /** Ausgewählte Dateien (Namen in mods/log). Neue beginnen mit den letzten [backlog] Bytes. */
    fun select(files: Collection<String>) {
        tails.keys.retainAll(files.toSet())
        for (f in files) tails.getOrPut(f) { Tail(f) }
    }

    fun selected(): Set<String> = tails.keys.toSet()

    /**
     * Eine Runde: je Datei höchstens [maxReads] READs ab dem Offset. Gibt die neuen Zeilen zurück
     * (auch in [lines] angehängt). Fehler einer Datei landen als Zeile mit level 2, die Runde läuft weiter.
     */
    fun tick(backlog: Int = 6000, maxReads: Int = 8): List<Line> {
        val out = ArrayList<Line>()
        for (t in tails.values.toList()) {
            val path = "$DIR/${t.file}"
            try {
                if (t.off < 0) {
                    val sz = src.size(path)
                    t.off = maxOf(0L, sz - backlog)
                    t.partial = ByteArray(0)
                    if (t.off > 0) skipFirst.add(t.file)   // erste (angeschnittene) Zeile verwerfen
                }
                var got = false
                for (r in 0 until maxReads) {
                    val d = src.readAt(path, t.off, CHUNK)
                    if (d.isEmpty()) break
                    got = true
                    t.off += d.size
                    feed(t, d, out)
                    if (d.size < CHUNK) break
                }
                if (got) t.idle = 0 else if (++t.idle >= RECHECK) {
                    // Datei kürzer als der Offset (neu angelegt, umbenannt nach .old)? Dann von vorn.
                    t.idle = 0
                    val sz = src.size(path)
                    if (sz < t.off) {
                        out += add(t.file, null, "── ${t.file} neu begonnen (${sz} Bytes) ──", 1)
                        t.off = 0; t.partial = ByteArray(0)
                    }
                }
            } catch (e: Exception) {
                if (t.idle++ % RECHECK == 0) out += add(t.file, null, "── ${t.file}: ${e.message} ──", 2)
                if (e is java.io.FileNotFoundException) t.off = -1
            }
        }
        return out
    }

    private fun feed(t: Tail, d: ByteArray, out: MutableList<Line>) {
        val all = t.partial + d
        var start = 0
        for (i in all.indices) {
            if (all[i] == '\n'.code.toByte()) {
                val s = String(all, start, i - start, Charsets.UTF_8).trimEnd('\r')
                start = i + 1
                if (skipFirst.remove(t.file)) continue
                if (s.isNotEmpty()) out += add(t.file, compOf(t.file, s), s, levelOf(s))
            }
        }
        t.partial = all.copyOfRange(start, all.size)
        if (t.partial.size > 16384) {   // Zeile ohne Ende: trotzdem zeigen
            val s = String(t.partial, Charsets.UTF_8)
            t.partial = ByteArray(0)
            skipFirst.remove(t.file)
            out += add(t.file, compOf(t.file, s), s, levelOf(s))
        }
    }

    private fun add(file: String, comp: String?, text: String, level: Int): Line {
        val l = Line(++seq, file, comp, text, level)
        lines.addLast(l)
        while (lines.size > maxLines) lines.removeFirst()
        return l
    }

    fun clear() = lines.clear()

    companion object {
        const val DIR = "mods/log"
        const val CHUNK = 4000
        const val RECHECK = 20

        private val COMP = Regex("^\\d+\\s+(?:[WE]\\s+)?(aa[a-z0-9]+)\\b")

        /** HMI-Komponente einer hmi-ext.log-Zeile, sonst null. */
        fun compOf(file: String, s: String): String? = if (file != "hmi-ext.log") null else COMP.find(s)?.groupValues?.get(1)

        private val ERR = Regex("(?i)(FEHLER|\\bERR(OR)?\\b|exception|SIGSEGV|SIGILL|SIGBUS|SIGABRT|crash|\\bfail)")
        private val WARN = Regex("(?i)(\\bWARN|achtung|hinweis|timeout|\\bW\\s)")

        /** 2 Fehler, 1 Warnung, 0 normal (nur zur Einfärbung). */
        fun levelOf(s: String): Int = if (ERR.containsMatchIn(s)) 2 else if (WARN.containsMatchIn(s)) 1 else 0

        /** Anzeigename und Gruppe einer Logdatei. */
        fun moduleOf(file: String): Pair<String, String> = MODULES[file.removeSuffix(".old.log").removeSuffix(".log") + ".log"]
            ?: (file.removeSuffix(".log") to "Sonstige")

        /** Nur Textlogs werden angeboten (keine Cores, keine Unterordner). */
        fun isLog(name: String) = name.endsWith(".log") || name.endsWith(".txt") && name.startsWith("b")

        val GROUPS = listOf("AA", "HMI", "Verbindung", "System", "Sonstige")

        private val MODULES: Map<String, Pair<String, String>> = mapOf(
            "aa6.log" to ("AA 6.x" to "AA"), "media.log" to ("Medien" to "AA"), "nav.log" to ("Navi" to "AA"),
            "phone.log" to ("Telefon" to "AA"), "profile.log" to ("Profil" to "AA"), "gps.log" to ("GPS" to "AA"),
            "bt.log" to ("BT/Kanäle" to "AA"), "aatrace.log" to ("Protokoll" to "AA"), "jitter.log" to ("Jitter" to "AA"),
            "tlat.log" to ("Touch-Rundlauf" to "AA"), "plat.log" to ("Ping" to "AA"), "vim.log" to ("Video in Fahrt" to "AA"),
            "carsens.log" to ("Fahrzeugsensoren" to "AA"), "sysaudio.log" to ("Systemton" to "AA"), "radio.log" to ("AA-Radio" to "AA"),
            "cmedia.log" to ("Medien vom Auto" to "AA"), "aalink.log" to ("App-Link" to "AA"), "logio.log" to ("Log-Puffer" to "AA"),
            "crash.log" to ("Absturz/Start" to "AA"),
            "hmi-ext.log" to ("HMI-Erweiterung" to "HMI"), "aacar.log" to ("Fahrzeugwerte" to "HMI"), "aakeys.log" to ("Tasten" to "HMI"),
            "aatouch.log" to ("Touch" to "HMI"), "wlanap.log" to ("WLAN-Aushandlung" to "HMI"), "rvcdyn-native.log" to ("Rückfahrlinien" to "HMI"),
            "wlan.log" to ("WLAN direkt" to "Verbindung"), "wlanign.log" to ("WLAN ohne Zündung" to "Verbindung"), "btpers.log" to ("BT-Kopplung" to "Verbindung"),
            "btaudio.log" to ("BT-Audio" to "Verbindung"), "ssh.log" to ("SSH" to "Verbindung"),
            "boot.log" to ("Start (boot.sh)" to "System"), "menu.log" to ("GEM-Menü" to "System"), "flash.log" to ("Flash" to "System"),
            "reboot.log" to ("Neustart" to "System"), "watch.log" to ("Wächter" to "System"), "cpupin.log" to ("Kerne" to "System"),
            "mcp.log" to ("Decoder" to "System"), "mcplog.log" to ("Decoder intern" to "System"), "backup.log" to ("Backup" to "System"),
            "gst.log" to ("GStreamer" to "System"), "chipid.log" to ("Chip-ID" to "System"), "sysinfo.log" to ("Systeminfo" to "System"),
            "cp-profile.log" to ("CarPlay-Profil" to "System"), "cp-starter.log" to ("CarPlay-Start" to "System"),
        )
    }
}
