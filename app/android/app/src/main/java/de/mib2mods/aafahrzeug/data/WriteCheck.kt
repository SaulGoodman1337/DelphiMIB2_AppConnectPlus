package de.mib2mods.aafahrzeug.data

import java.util.concurrent.ConcurrentHashMap

/**
 * Rueckmeldung pro Einstellung (Daniel 10.12. 00:07: "Anzeige wenn ein Wert erfolgreich geschrieben wurde"):
 * 1. [start] beim Absenden: "wird gesetzt …".
 * 2. [sent] mit der Antwort des Radios (aaapp/res.txt): "ERR …" -> sofort Fehler; "OK" heisst nur, dass das
 *    HMI-Event zugestellt wurde (triggerObserver hat einen Empfaenger gefunden).
 * 3. Erfolg erst, wenn der zurueckgelesene Ist-Wert aus sound.txt/setup.txt (Datapool des Radios, den das
 *    Steuergeraet ueber DSI bestaetigt) dem Wunsch entspricht. Ohne Zielwert (Aktion, −/+-Schritt) genuegt
 *    das OK bzw. eine Aenderung des Ist-Werts gegenueber vorher.
 * 4. Nach [TIMEOUT_MS] ohne passenden Ist-Wert: Fehler "nicht übernommen (Ist: x)".
 * Ergebnis bleibt [HOLD_MS] sichtbar. Reines Kotlin, Uhr injizierbar (JVM-Test PureLogicTest.writeCheck).
 */
class WriteCheck(private val actual: (String) -> Int?, private val now: () -> Long = System::currentTimeMillis) {
    companion object {
        const val TIMEOUT_MS = 8_000L
        const val HOLD_MS = 6_000L
    }

    enum class Phase { PENDING, OK, FAIL }

    data class Status(val phase: Phase, val text: String)

    private class Entry(val want: Int?, val before: Int?, val t0: Long) {
        @Volatile var answered = false
        @Volatile var done: Status? = null
        @Volatile var doneAt = 0L
    }

    private val map = ConcurrentHashMap<String, Entry>()

    /** Absenden von [key] mit Zielwert [want] (null = Aktion oder Schritt: Erfolg = OK bzw. Ist-Wert aendert sich). */
    fun start(key: String, want: Int?, step: Boolean = false) {
        map[key] = Entry(want, if (step) actual(key) else null, now())
    }

    /** Antwort des Radios auf den Befehl fuer [key]. */
    fun sent(key: String, result: String) {
        val e = map[key] ?: return
        e.answered = true
        if (!result.startsWith("OK")) finish(e, Status(Phase.FAIL, "✗ " + result.removePrefix("ERR").trim().ifEmpty { "Fehler" }))
        else if (result.startsWith("OK unver")) finish(e, Status(Phase.OK, "✓ war schon so"))
    }

    private fun finish(e: Entry, s: Status) {
        if (e.done == null) { e.done = s; e.doneAt = now() }
    }

    /** Aktueller Stand fuer [key] oder null (nichts gesendet bzw. Ergebnis schon ausgeblendet). */
    fun status(key: String): Status? {
        val e = map[key] ?: return null
        val t = now()
        e.done?.let { s ->
            if (t - e.doneAt > HOLD_MS) { map.remove(key, e); return null }
            return s
        }
        val cur = actual(key)
        when {
            e.want != null && cur == e.want && e.answered -> finish(e, Status(Phase.OK, "✓ übernommen"))
            e.want == null && e.before != null && cur != null && cur != e.before && e.answered -> finish(e, Status(Phase.OK, "✓ übernommen"))
            e.want == null && e.before == null && e.answered -> finish(e, Status(Phase.OK, "✓ vom Radio ausgeführt"))
            t - e.t0 > TIMEOUT_MS -> finish(e, Status(Phase.FAIL,
                if (!e.answered) "✗ keine Antwort vom Radio" else "✗ nicht übernommen (Ist: ${cur ?: "unbekannt"})"))
        }
        return e.done ?: Status(Phase.PENDING, "wird gesetzt …")
    }

    /** Fuer Neuzeichnen (AA-Screens vergleichen einen Schluessel). */
    fun signature(): String = map.keys.sorted().joinToString { it + (status(it)?.text ?: "") }
}
