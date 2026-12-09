package de.mib2mods.aafahrzeug.notif

/**
 * Android-freie Logik fuer Wunsch 1 + 2 (Benachrichtigungen und Playlist in der MFA,
 * HMI-Komponente aanotif im Radio). Dateiformate siehe features/aa-hmi-ext/src/aanotif/Store.java:
 *   notif.txt  "n <seq> <alter_s>\n" + bis 10 Zeilen "<App>\t<Titel>\t<Text>" (neueste zuerst)
 *   queue.txt  "q <seq> <aktive id>\t<App>\n" + bis 20 Zeilen "<id>\t<Titel>\t<Interpret>"
 *   play.txt   "<ms> <id>" (vom Radio, Auswahl im Kombi)
 * Texte werden auf eine Zeile gebracht (Tabs/Umbrueche -> Leerzeichen) und gekuerzt, damit
 * eine Datei klein bleibt (eine Schreibanfrage durch den Tunnel).
 */
object NotifFormat {
    const val MAX_MSG = 10
    const val MAX_QUEUE = 20
    const val MAX_TEXT = 160
    const val MAX_TITLE = 60

    data class Note(val key: String, val app: String, val title: String, val text: String, val postedMs: Long)
    data class Track(val id: Long, val title: String, val artist: String)

    /** Pakete, deren Benachrichtigungen nie ins Auto gehen (System, Android Auto, die App selbst). */
    val SKIP_PACKAGES = setOf(
        "android", "com.android.systemui", "com.google.android.projection.gearhead",
        "com.google.android.gms", "com.android.vending", "de.mib2mods.aafahrzeug",
    )

    /** Kategorien ohne Inhalt fuer den Fahrer (Medien, Navigation, Dienste, Fortschritt). */
    val SKIP_CATEGORIES = setOf("transport", "navigation", "service", "progress", "sys", "status", "recommendation", "location_sharing", "stopwatch", "workout")

    fun clean(s: CharSequence?, max: Int): String {
        if (s == null) return ""
        val b = StringBuilder()
        var space = false
        for (ch in s) {
            val c = if (ch == '\t' || ch == '\n' || ch == '\r' || ch.code < 0x20) ' ' else ch
            if (c == ' ') {
                if (!space && b.isNotEmpty()) b.append(' ')
                space = true
            } else {
                b.append(c); space = false
            }
            if (b.length >= max) break
        }
        return b.toString().trim()
    }

    /** Entscheidung ohne Android-Objekte: soll die Benachrichtigung ins Auto? */
    fun wanted(pkg: String, category: String?, ongoing: Boolean, groupSummary: Boolean, media: Boolean, title: String, text: String): Boolean {
        if (pkg in SKIP_PACKAGES) return false
        if (ongoing || groupSummary || media) return false
        if (category != null && category in SKIP_CATEGORIES) return false
        return title.isNotEmpty() || text.isNotEmpty()
    }

    /** F7: App freigegeben? all = alle Apps, sonst nur die gewaehlten Pakete. */
    fun allowed(pkg: String, all: Boolean, apps: Set<String>): Boolean = all || pkg in apps

    /** Neue Liste nach einer neuen Benachrichtigung: gleicher Schluessel ersetzt den alten Eintrag; null = unveraendert (Wiederholung). */
    fun add(list: List<Note>, n: Note): List<Note>? {
        val old = list.firstOrNull { it.key == n.key }
        if (old != null && old.title == n.title && old.text == n.text) return null
        return (listOf(n) + list.filter { it.key != n.key }).take(MAX_MSG)
    }

    fun notifFile(seq: Long, list: List<Note>, nowMs: Long): String {
        val age = if (list.isEmpty()) 0 else ((nowMs - list[0].postedMs) / 1000).coerceAtLeast(0)
        val b = StringBuilder("n ").append(seq).append(' ').append(age).append('\n')
        for (n in list.take(MAX_MSG)) b.append(n.app).append('\t').append(n.title).append('\t').append(n.text).append('\n')
        return b.toString()
    }

    /** Ausschnitt der Warteschlange: bis 20 Titel, der aktive moeglichst als dritter. */
    fun window(q: List<Track>, active: Long): List<Track> {
        if (q.size <= MAX_QUEUE) return q
        val i = q.indexOfFirst { it.id == active }
        val from = if (i < 0) 0 else (i - 2).coerceIn(0, q.size - MAX_QUEUE)
        return q.subList(from, from + MAX_QUEUE)
    }

    /** Inhalt ohne Sequenznummer (zum Vergleich, ob neu geschrieben werden muss). */
    fun queueBody(app: String, active: Long, q: List<Track>): String {
        val b = StringBuilder().append(active).append('\t').append(app).append('\n')
        for (t in window(q, active)) b.append(t.id).append('\t').append(t.title).append('\t').append(t.artist).append('\n')
        return b.toString()
    }

    fun queueFile(seq: Long, body: String): String = "q $seq $body"

    /** play.txt -> Queue-ID oder null. */
    fun parsePlay(t: String?): Long? {
        val p = t?.trim()?.split(' ', '\t')?.filter { it.isNotEmpty() } ?: return null
        if (p.size < 2) return null
        return p[1].toLongOrNull()?.takeIf { it >= 0 }
    }
}
