package de.mib2mods.aafahrzeug.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/**
 * Sammelstelle aller Live-Werte (Radio, Handy, OBD). Jede Quelle schreibt ihre
 * Schluessel hinein; Dashboard und Werte-Seiten lesen nur hier. Ein Wert gilt
 * nach [STALE_MS] ohne Aktualisierung als veraltet.
 */
object DataHub {
    const val STALE_MS = 10_000L
    private val _values = MutableStateFlow<Map<String, Sample>>(emptyMap())
    val values: StateFlow<Map<String, Sample>> = _values

    fun put(key: String, text: String) = putAll(mapOf(key to text))

    fun put(key: String, value: Double, text: String) {
        val now = System.currentTimeMillis()
        _values.update { it + (key to Sample(value, text, now)) }
    }

    fun putAll(m: Map<String, String>) {
        if (m.isEmpty()) return
        val now = System.currentTimeMillis()
        _values.update { old ->
            val n = HashMap(old)
            for ((k, v) in m) n[k] = Sample(if (v == "--") null else RadioValues.number(v), v, now)
            n
        }
    }

    fun putRadio(m: Map<String, String>) = putAll(m)

    fun remove(prefix: String) = _values.update { o -> o.filterKeys { !it.startsWith(prefix) } }

    /** Aktueller Wert oder null, wenn nicht vorhanden oder veraltet. */
    fun get(key: String): Sample? {
        val s = _values.value[key] ?: return null
        return if (System.currentTimeMillis() - s.ts > STALE_MS) null else s
    }
}
