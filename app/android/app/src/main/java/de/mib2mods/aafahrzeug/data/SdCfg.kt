package de.mib2mods.aafahrzeug.data

/**
 * Lesen und Ändern einer cfg-Datei der SD-Karte als Text, mit denselben Regeln wie das GEM-Menü
 * (menu.sh cfg_get/cfg_edit), damit App und GEM die Datei gleich behandeln. Reines Kotlin
 * (JVM-Test PureLogicTest.sdCfg).
 *
 *  - get: erster aktiver Eintrag "schluessel=wert" (führende Leerzeichen erlaubt, Leerzeichen um "="
 *    egal). Ein Kommentar " #…" hinter dem Wert wird abgeschnitten (so lesen ihn auch die
 *    HMI-Komponenten; in aa.cfg stehen keine Kommentare hinter Werten).
 *  - set mit Wert: der erste aktive Eintrag wird ersetzt, weitere aktive desselben Schlüssels
 *    auskommentiert. Fehlt er, wird das erste auskommentierte Beispiel "#schluessel=" aktiviert,
 *    sonst wird die Zeile angehängt. Windows-Zeilenenden bleiben erhalten.
 *  - set mit "": alle aktiven Einträge werden auskommentiert (eingebauter Standard gilt).
 */
object SdCfg {
    private fun crlf(text: String) = text.contains("\r\n")

    private fun keyOf(line: String): String? {
        val t = line.trimStart()
        if (t.startsWith("#")) return null
        val eq = t.indexOf('=')
        if (eq <= 0) return null
        val k = t.substring(0, eq).trim()
        return if (k.isEmpty() || k.contains(' ') || k.contains('\t')) null else k
    }

    private fun commentedKeyOf(line: String): String? {
        val t = line.trimStart()
        if (!t.startsWith("#")) return null
        return keyOf(t.trimStart('#'))
    }

    private fun valueOf(line: String): String {
        val t = line.trimStart()
        var v = t.substring(t.indexOf('=') + 1).trim()
        val h = Regex("\\s#").find(v)?.range?.first
        if (h != null) v = v.substring(0, h).trim()
        return v
    }

    private fun lines(text: String) = text.replace("\r\n", "\n").split("\n")

    /** Wert oder null, wenn der Schlüssel nicht aktiv gesetzt ist. */
    fun get(text: String?, key: String): String? {
        if (text == null) return null
        for (l in lines(text)) if (keyOf(l) == key) return valueOf(l)
        return null
    }

    fun set(text: String, key: String, value: String): String {
        require(!value.contains('\n') && !value.contains('\r')) { "Zeilenumbruch im Wert" }
        val src = lines(text).toMutableList()
        val nl = if (crlf(text)) "\r\n" else "\n"
        var done = false
        val active = src.indices.filter { keyOf(src[it]) == key }
        for (i in active) {
            if (value.isNotEmpty() && !done) { src[i] = "$key=$value"; done = true }
            else src[i] = "#" + src[i].trimStart()
        }
        if (value.isNotEmpty() && !done) {
            val c = src.indices.firstOrNull { commentedKeyOf(src[it]) == key }
            if (c != null) { src[c] = "$key=$value"; done = true }
        }
        if (value.isNotEmpty() && !done) {
            // vor abschliessenden Leerzeilen anhaengen
            var at = src.size
            while (at > 0 && src[at - 1].isBlank()) at--
            src.add(at, "$key=$value")
        }
        var out = src.joinToString(nl)
        if (!out.endsWith(nl)) out += nl
        return out
    }

    /** Mehrere Schlüssel nacheinander (Kennung). */
    fun setAll(text: String, changes: Map<String, String>): String {
        var t = text
        for ((k, v) in changes) t = set(t, k, v)
        return t
    }

    /** Alle aktiven Schlüssel (für die Anzeige "weitere Werte"). */
    fun keys(text: String?): List<String> = if (text == null) emptyList() else lines(text).mapNotNull { keyOf(it) }.distinct()
}
