package de.mib2mods.aafahrzeug

import de.mib2mods.aafahrzeug.data.LiveLogCore
import de.mib2mods.aafahrzeug.data.SdCfg
import de.mib2mods.aafahrzeug.data.SdModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.FileNotFoundException

/** SD-Einstellungen (SdCfg, SdModel) und Livelog-Kern (LiveLogCore), reines Kotlin. */
class SdSettingsTest {
    @Test fun cfgGet() {
        val t = "# Kopf\nvim=2   # Kommentar\n#dpi=130\nradio=3\nradio=4\n"
        assertEquals("2", SdCfg.get(t, "vim"))
        assertNull(SdCfg.get(t, "dpi"))
        assertEquals("3", SdCfg.get(t, "radio"))
        assertNull(SdCfg.get(null, "vim"))
        assertEquals(listOf("vim", "radio"), SdCfg.keys(t))
    }

    @Test fun cfgSet() {
        val t = "# Kopf\nvim=2\n#dpi=130\nradio=3\nradio=4\n\n"
        // ersetzt erste aktive Zeile, Doppel wird auskommentiert
        val a = SdCfg.set(t, "radio", "1")
        assertEquals("1", SdCfg.get(a, "radio"))
        assertTrue(a.contains("#radio=4"))
        // auskommentierte Zeile wird aktiviert (an ihrer Stelle)
        val b = SdCfg.set(t, "dpi", "120")
        assertEquals("# Kopf\nvim=2\ndpi=120\nradio=3\nradio=4\n\n", b)
        // neuer Schlüssel vor die abschließenden Leerzeilen
        val c = SdCfg.set(t, "neu", "5")
        assertTrue(c.endsWith("radio=4\nneu=5\n\n"))
        // "" = auskommentieren (Standard des Radios)
        val d = SdCfg.set(t, "vim", "")
        assertNull(SdCfg.get(d, "vim"))
        assertTrue(d.contains("#vim=2"))
        // CRLF bleibt CRLF
        val e = SdCfg.set("a=1\r\nb=2\r\n", "b", "3")
        assertEquals("a=1\r\nb=3\r\n", e)
        // Zeilenende wird ergänzt
        assertEquals("a=1\nb=2\n", SdCfg.set("a=1", "b", "2"))
        assertEquals("make=Google\nmodel=X\n", SdCfg.setAll("make=VW\n", mapOf("make" to "Google", "model" to "X")))
    }

    @Test fun modelConsistent() {
        val ids = SdModel.ALL.map { it.id }
        assertEquals("doppelte ids: " + ids.groupBy { it }.filter { it.value.size > 1 }.keys, ids.size, ids.toSet().size)
        val keys = SdModel.ALL.map { it.store to it.key }
        assertEquals("doppelte Schlüssel je Datei", keys.size, keys.toSet().size)
        for (s in SdModel.ALL) {
            assertTrue("${s.id}: Bezeichnung fehlt", s.label.isNotBlank())
            if (s.def.isNotEmpty()) assertNull("${s.id}: Standard ${s.def} ungültig", SdModel.validate(s, s.def))
            when (val k = s.kind) {
                is SdModel.Kind.Choice -> assertTrue("${s.id}: zu wenig Optionen", k.options.size >= 2)
                is SdModel.Kind.Number -> {
                    assertTrue("${s.id}: min>max", k.min <= k.max)
                    for (p in k.presets) assertNull("${s.id}: Vorgabe $p", SdModel.validate(s, p.toString()))
                }
                else -> {}
            }
            if (s.invert || s.content) assertEquals(SdModel.Store.SWITCH, s.store)
            assertTrue("${s.id}: Schlüssel mit Leerzeichen", !s.key.contains(' '))
        }
        assertNotNull(SdModel.byId(SdModel.ALL.first().id))
    }

    @Test fun modelLabels() {
        val num = SdModel.ALL.first { it.kind is SdModel.Kind.Number }
        assertEquals("unbekannt", SdModel.label(num, null))
        assertEquals("keine Zahl", SdModel.validate(num, "x"))
        val tog = SdModel.ALL.first { it.kind is SdModel.Kind.Toggle && it.store != SdModel.Store.SWITCH }
        val k = tog.kind as SdModel.Kind.Toggle
        assertEquals("an", SdModel.label(tog, k.on))
        assertEquals("aus", SdModel.label(tog, k.off))
        assertEquals(SdModel.GOOGLE, SdModel.identOf("Desktop Head Unit"))
        assertEquals(SdModel.RADIO, SdModel.identOf(""))
    }

    /** Fake-Quelle: Dateien als wachsende Byte-Puffer, wie RadioFiles.size/readAt. */
    private class Fake : LiveLogCore.Source {
        val files = HashMap<String, StringBuilder>()
        var reads = 0
        override fun size(path: String): Long = (files[path] ?: throw FileNotFoundException(path)).toString().toByteArray().size.toLong()
        override fun readAt(path: String, off: Long, len: Int): ByteArray {
            reads++
            val b = (files[path] ?: throw FileNotFoundException(path)).toString().toByteArray()
            if (off >= b.size) return ByteArray(0)
            return b.copyOfRange(off.toInt(), minOf(b.size, off.toInt() + len))
        }
    }

    @Test fun liveLogTail() {
        val f = Fake()
        val sb = StringBuilder()
        for (i in 1..2000) sb.append("zeile $i\n")
        f.files["mods/log/aa6.log"] = sb
        val core = LiveLogCore(f)
        core.select(listOf("aa6.log"))
        val first = core.tick(backlog = 100)
        // angeschnittene erste Zeile verworfen, letzte vollständige Zeile da
        assertTrue(first.isNotEmpty())
        assertTrue(first.all { Regex("zeile \\d+").matches(it.text) })
        assertEquals("zeile 2000", first.last().text)
        assertTrue(first.size < 15)
        // inkrementell, halbe Zeile wartet auf ihr Ende
        sb.append("neu A\nneu B halb")
        assertEquals(listOf("neu A"), core.tick().map { it.text })
        sb.append("fertig\n")
        assertEquals(listOf("neu B halbfertig"), core.tick().map { it.text })
        assertTrue(core.tick().isEmpty())
    }

    @Test fun liveLogRotateAndHmi() {
        val f = Fake()
        f.files["mods/log/hmi-ext.log"] = StringBuilder("12 aaradio: Sender\n13 W aacar Fehler beim Lesen\nohne komponente\n")
        val core = LiveLogCore(f)
        core.select(listOf("hmi-ext.log"))
        val l = core.tick()
        assertEquals(listOf("aaradio", "aacar", null), l.map { it.comp })
        assertEquals(2, l[1].level)
        // Datei neu begonnen (kürzer als Offset): nach RECHECK leeren Runden von vorn
        f.files["mods/log/hmi-ext.log"] = StringBuilder("1 aakeys neu\n")
        val got = ArrayList<LiveLogCore.Line>()
        repeat(LiveLogCore.RECHECK + 2) { got += core.tick() }
        assertTrue(got.any { it.text.contains("neu begonnen") })
        assertTrue(got.any { it.comp == "aakeys" })
        // fehlende Datei: Fehlerzeile, kein Absturz
        core.select(listOf("hmi-ext.log", "fehlt.log"))
        assertTrue(core.tick().any { it.file == "fehlt.log" && it.level == 2 })
    }

    @Test fun liveLogModules() {
        assertEquals("AA 6.x" to "AA", LiveLogCore.moduleOf("aa6.log"))
        assertEquals("AA 6.x" to "AA", LiveLogCore.moduleOf("aa6.old.log"))
        assertEquals("Sonstige", LiveLogCore.moduleOf("xyz.log").second)
        assertNull(LiveLogCore.compOf("aa6.log", "12 aaradio x"))
        assertTrue(LiveLogCore.isLog("boot.log"))
        assertTrue(!LiveLogCore.isLog("core.12"))
    }
}
