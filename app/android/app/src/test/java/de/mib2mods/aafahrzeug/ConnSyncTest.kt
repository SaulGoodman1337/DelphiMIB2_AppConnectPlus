package de.mib2mods.aafahrzeug

import de.mib2mods.aafahrzeug.data.CacheFile
import de.mib2mods.aafahrzeug.data.SetupModel
import de.mib2mods.aafahrzeug.link.HookStatus
import de.mib2mods.aafahrzeug.link.RetryPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

/** 1.0.52: Verbindung (stille AA-Sitzung, Wiederholung), Werte-Cache, Ausblenden nicht vorhandener Punkte. */
class ConnSyncTest {
    private fun st(aa: Int, brx: Int, hu: Int = 0, ss: Int = 1, pr: Int? = 1) =
        "ok aa=$aa q=0 rx=0 tx=0 old=0 md=10 hu=$hu bq=0 btx=$brx ob=0 brx=$brx blost=0" + (if (pr != null) " pl=1 pr=$pr ss=$ss" else "")

    @Test fun hookStatusParse() {
        val h = HookStatus.parse(st(0, 5, 2, 3))!!
        assertTrue(h.ok); assertFalse(h.aa); assertEquals(5L, h.brx); assertEquals(2L, h.hu); assertEquals(3L, h.ss)
        assertTrue(h.plain); assertTrue(h.ack)
        assertFalse(HookStatus.parse(st(1, 0, pr = 0))!!.ack)
        assertTrue(HookStatus.parse(st(1, 0, pr = null))!!.ack)       // WASM-Hook ohne pl/pr
        assertNull(HookStatus.parse("hallo"))
    }

    @Test fun quietSessionStaysUp() {
        var t = 1_000_000L
        val tr = HookStatus.Tracker { t }
        tr.note(HookStatus.parse(st(1, 10))!!)
        assertTrue(tr.up())                                   // aa=1
        t += 1000; tr.note(HookStatus.parse(st(0, 12))!!)    // Handy still, Radio antwortet (brx steigt)
        assertTrue(tr.up())
        t += 15_000; tr.note(HookStatus.parse(st(0, 12))!!)  // 15 s still: noch offen
        assertTrue(tr.up())
        assertTrue(tr.needCheck())                           // > 8 s ohne Antwort -> aktiv pruefen
        assertFalse(tr.needCheck())                          // hoechstens alle 10 s
        tr.radioAnswered()
        t += 19_000; assertTrue(tr.up())
        t += 2_000; assertFalse(tr.up())                     // 21 s ohne Antwort und aa=0 -> zu
    }

    @Test fun newSessionNeedsFreshAnswer() {
        var t = 5_000_000L
        val tr = HookStatus.Tracker { t }
        tr.note(HookStatus.parse(st(0, 1, ss = 1))!!)
        t += 1000; tr.note(HookStatus.parse(st(0, 2, ss = 1))!!)
        assertTrue(tr.up())
        t += 1000; tr.note(HookStatus.parse(st(0, 3, ss = 2))!!)   // neue Sitzung: alte Antworten zaehlen nicht
        assertFalse(tr.up())
        assertFalse(HookStatus.Tracker { t }.apply { note(HookStatus.parse(st(0, 0, pr = 0))!!) }.needCheck())  // pr=0: nicht pruefen
    }

    @Test fun dongleReadyField() {
        var t = 9_000_000L
        val tr = HookStatus.Tracker { t }
        assertNull(HookStatus.parse(st(0, 1))!!.ready)                      // altes Image ohne rd
        tr.note(HookStatus.parse(st(0, 1) + " rd=1")!!)
        assertTrue(tr.up())                                                 // bereit, Handy still
        assertFalse(tr.needCheck())                                         // rd da: keine aktive Pruefung
        t += 60_000; tr.note(HookStatus.parse(st(0, 1) + " rd=1")!!)
        assertTrue(tr.up())                                                 // auch nach 60 s ohne Radio-Antwort
        tr.note(HookStatus.parse(st(0, 5, pr = 0) + " rd=0")!!)
        assertFalse(tr.up())                                                // Sitzung zu, obwohl brx stieg
        tr.note(HookStatus.parse(st(1, 5) + " rd=0")!!)
        assertTrue(tr.up())                                                 // aa=1 gilt immer
    }

    @Test fun openFresh() {
        assertTrue(de.mib2mods.aafahrzeug.data.SoundModel.openFresh(100_000, 108_000))   // Taste 8 s vor dem Lesen
        assertFalse(de.mib2mods.aafahrzeug.data.SoundModel.openFresh(100_000, 200_000))  // alte Anfrage
        assertTrue(de.mib2mods.aafahrzeug.data.SoundModel.openFresh(100_000, 97_000))    // kleine Uhr-Abweichung
        assertEquals("1700000000000", de.mib2mods.aafahrzeug.data.RadioValues.parse("ram/aaapp/values.txt", "ts=5\nms=1700000000000\n")["ms"])
    }

    @Test fun retryPolicy() {
        fun b(vararg x: Int) = "b:" + Base64.getEncoder().encodeToString(ByteArray(x.size) { x[it].toByte() })
        assertTrue(RetryPolicy.idempotent("?"))
        assertTrue(RetryPolicy.idempotent(b(1, 0, 1)))       // INFO
        assertTrue(RetryPolicy.idempotent(b(2, 0, 2, 0)))    // READ
        assertTrue(RetryPolicy.idempotent(b(7, 0, 3)))       // LIST
        assertFalse(RetryPolicy.idempotent(b(4, 0, 4)))      // WRITE
        assertFalse(RetryPolicy.idempotent(b(3, 0, 5)))      // OPENW
        assertFalse(RetryPolicy.idempotent("get"))
        assertFalse(RetryPolicy.idempotent("limit=80 osm"))
        assertFalse(RetryPolicy.idempotent("b:%%%"))
    }

    @Test fun cacheFile() {
        val m = mapOf("snd.bass" to (100L to "3"), "cs.light.drl" to (200L to "1"), "rad.name" to (300L to "1LIVE\tx\ny"))
        val p = CacheFile.parse(CacheFile.format(m))
        assertEquals(100L to "3", p["snd.bass"])
        assertEquals(200L to "1", p["cs.light.drl"])
        assertEquals(300L to "1LIVE x y", p["rad.name"])
        assertTrue(CacheFile.parse("kaputt\nx\t1\n\tq\tw\n").isEmpty())
    }

    @Test fun setupVisible() {
        val items = SetupModel.GROUPS.first { it.id == "light" }.items
        val have = setOf("light.drl", "light.chome")
        assertEquals(items, SetupModel.visible(items, known = false, showAll = false) { it in have })
        assertEquals(listOf("light.drl", "light.chome"), SetupModel.visible(items, known = true, showAll = false) { it in have }.map { it.key })
        assertEquals(items, SetupModel.visible(items, known = true, showAll = true) { it in have })
    }
}
