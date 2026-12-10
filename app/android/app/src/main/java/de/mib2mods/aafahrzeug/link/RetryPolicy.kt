package de.mib2mods.aafahrzeug.link

import java.util.Base64

/**
 * Welche Tunnel-Anfragen nach einer toten Verbindung sofort wiederholt werden duerfen (ab 1.0.52).
 * Nur solche, die zweimal ausgefuehrt nichts veraendern: "?" (Statusfrage an den Hook) und
 * RadioFiles-Anfragen INFO (1), READ (2), LIST (7). Nicht: "get" (holt Antworten aus der Warteschlange
 * des Hooks; eine verlorene Antwort waere weg), WRITE/OPENW/CLOSE/REMOVE/MKDIR (WRITE mit gleichem
 * Offset wuerde als "falscher Offset" scheitern), "key=value"-Nachrichten.
 * Reines Kotlin (JVM-Test PureLogicTest.retryPolicy).
 */
object RetryPolicy {
    fun idempotent(payload: String): Boolean {
        if (payload == "?") return true
        if (!payload.startsWith("b:")) return false
        val op = try { Base64.getDecoder().decode(payload.substring(2)).firstOrNull()?.toInt()?.and(255) } catch (_: IllegalArgumentException) { null }
        return op == 1 || op == 2 || op == 7
    }
}
