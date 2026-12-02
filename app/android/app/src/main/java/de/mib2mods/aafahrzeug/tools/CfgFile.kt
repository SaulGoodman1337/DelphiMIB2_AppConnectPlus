package de.mib2mods.aafahrzeug.tools

/**
 * cfg-Datei des Radios (schluessel=wert, # Kommentar) fuer den Editor
 * zerlegen und unveraendert wieder zusammensetzen (reines Kotlin, Host-Test).
 * Zu jedem Eintrag gehoert der Kommentarblock direkt darueber als Hilfetext.
 * Auskommentierte Werte ("#copy=4") werden nicht als Eintrag gefuehrt.
 */
class CfgFile(text: String) {
    data class Entry(val line: Int, val key: String, val value: String, val help: String) {
        /** Wert ist 0/1: in der App als Schalter. */
        val bool get() = value == "0" || value == "1"
    }

    val lines: MutableList<String> = text.replace("\r\n", "\n").split("\n").toMutableList()
    val entries: List<Entry>

    init {
        val out = ArrayList<Entry>()
        val help = ArrayList<String>()
        for ((i, raw) in lines.withIndex()) {
            val l = raw.trim()
            when {
                l.startsWith("#") -> {
                    val t = l.trimStart('#').trim()
                    if (t.isNotEmpty() && !t.all { it == '=' || it == '-' }) help += t
                }
                l.isEmpty() -> help.clear()
                l.contains('=') -> {
                    val e = l.indexOf('=')
                    val k = l.substring(0, e).trim()
                    var v = l.substring(e + 1)
                    val hash = v.indexOf(" #")
                    if (hash >= 0) v = v.substring(0, hash)
                    if (k.isNotEmpty() && !k.contains(' ')) out += Entry(i, k, v.trim(), help.takeLast(12).joinToString("\n"))
                    help.clear()
                }
                else -> help.clear()
            }
        }
        entries = out
    }

    /** Neuer Text mit geaenderten Werten (key -> value); Kommentare bleiben. */
    fun with(changes: Map<String, String>): String {
        val l = lines.toMutableList()
        for (e in entries) {
            val nv = changes[e.key] ?: continue
            if (nv == e.value) continue
            val raw = l[e.line]
            val eq = raw.indexOf('=')
            val tail = raw.substring(eq + 1).let { t -> val h = t.indexOf(" #"); if (h >= 0) t.substring(h) else "" }
            l[e.line] = raw.substring(0, eq + 1) + nv + tail
        }
        return l.joinToString("\n")
    }
}
