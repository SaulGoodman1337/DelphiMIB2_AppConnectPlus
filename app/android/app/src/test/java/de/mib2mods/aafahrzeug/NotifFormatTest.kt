package de.mib2mods.aafahrzeug

import de.mib2mods.aafahrzeug.notif.NotifFormat
import de.mib2mods.aafahrzeug.notif.NotifFormat.Note
import de.mib2mods.aafahrzeug.notif.NotifFormat.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Wunsch 1 + 2: Dateiformate fuer die HMI-Komponente aanotif (Gegenstueck: test/aanotif/HostTest.java). */
class NotifFormatTest {
    @Test fun clean() {
        assertEquals("a b c", NotifFormat.clean("a\tb\n\nc ", 50))
        assertEquals("abc", NotifFormat.clean("abcdef", 3))
        assertEquals("", NotifFormat.clean(null, 5))
    }

    @Test fun wanted() {
        assertTrue(NotifFormat.wanted("com.whatsapp", "msg", false, false, false, "Anna", "Hallo"))
        assertFalse(NotifFormat.wanted("com.spotify.music", "transport", false, false, true, "Song", "Band"))
        assertFalse(NotifFormat.wanted("com.whatsapp", "msg", false, true, false, "WhatsApp", "3 Nachrichten"))
        assertFalse(NotifFormat.wanted("com.google.android.projection.gearhead", null, false, false, false, "x", "y"))
        assertFalse(NotifFormat.wanted("com.x", null, true, false, false, "laeuft", ""))
        assertFalse(NotifFormat.wanted("com.x", null, false, false, false, "", ""))
    }

    @Test fun allowed() {
        assertTrue(NotifFormat.allowed("com.whatsapp", false, setOf("com.whatsapp")))
        assertFalse(NotifFormat.allowed("com.gmail", false, setOf("com.whatsapp")))
        assertTrue(NotifFormat.allowed("com.gmail", true, emptySet()))
    }

    @Test fun listAndFile() {
        var l = NotifFormat.add(emptyList(), Note("k1", "WhatsApp", "Anna", "Hallo", 1000))!!
        assertNull(NotifFormat.add(l, Note("k1", "WhatsApp", "Anna", "Hallo", 2000)))
        l = NotifFormat.add(l, Note("k2", "Gmail", "Bank", "Auszug", 3000))!!
        l = NotifFormat.add(l, Note("k1", "WhatsApp", "Anna", "Bin da", 4000))!!
        assertEquals(listOf("k1", "k2"), l.map { it.key })
        assertEquals("n 7 2\nWhatsApp\tAnna\tBin da\nGmail\tBank\tAuszug\n", NotifFormat.notifFile(7, l, 6500))
        var big = emptyList<Note>()
        for (i in 0 until 15) big = NotifFormat.add(big, Note("k$i", "A", "T$i", "x", i.toLong()))!!
        assertEquals(NotifFormat.MAX_MSG, big.size)
        assertEquals("T14", big[0].title)
    }

    @Test fun queue() {
        val q = (1L..30L).map { Track(it, "S$it", "B") }
        val w = NotifFormat.window(q, 10)
        assertEquals(20, w.size)
        assertEquals(8L, w[0].id)
        assertEquals(11L, NotifFormat.window(q, 30)[0].id)
        val body = NotifFormat.queueBody("spotify", 2, q.take(2))
        assertEquals("2\tspotify\n1\tS1\tB\n2\tS2\tB\n", body)
        assertEquals("q 4 2\tspotify\n1\tS1\tB\n2\tS2\tB\n", NotifFormat.queueFile(4, body))
        assertEquals(42L, NotifFormat.parsePlay("1733770000000 42\n"))
        assertNull(NotifFormat.parsePlay("1733770000000"))
        assertNull(NotifFormat.parsePlay(null))
    }
}
