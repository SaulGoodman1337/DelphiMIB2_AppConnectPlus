package de.mib2mods.aafahrzeug.dash

import de.mib2mods.aafahrzeug.core.Prefs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

enum class GaugeStyle(val label: String) { RING("Ring"), NEEDLE("Zeiger"), BAR("Balken"), DIGITAL("Digital + Verlauf") }

/** Ein Instrument: Wert, Darstellung, optional eigene Skala. */
data class GaugeCfg(val key: String, val style: GaugeStyle, val min: Double? = null, val max: Double? = null)

data class DashPage(val name: String, val gauges: List<GaugeCfg>)

/**
 * Dashboard-Konfiguration (Seiten mit 1 bis 6 Instrumenten), gespeichert als
 * JSON in den App-Einstellungen. Handy-App und AA-Dashboard lesen denselben
 * Stand; Aenderungen am Handy erscheinen sofort im Auto.
 */
object DashConfig {
    const val MAX_GAUGES = 6

    // DEFAULT muss vor _pages stehen: Kotlin initialisiert Objekt-Eigenschaften
    // in Textreihenfolge, load() braucht DEFAULT (sonst null -> Absturz 1.0.0).
    val DEFAULT = listOf(
        DashPage("Temperaturen", listOf(GaugeCfg("v.oil", GaugeStyle.RING), GaugeCfg("v.cool", GaugeStyle.RING), GaugeCfg("v.gbx", GaugeStyle.RING))),
        DashPage("Fahrt", listOf(GaugeCfg("gps.speed", GaugeStyle.NEEDLE), GaugeCfg("obd.rpm", GaugeStyle.NEEDLE),
            GaugeCfg("v.volt", GaugeStyle.DIGITAL), GaugeCfg("limit", GaugeStyle.DIGITAL))),
        DashPage("Motor (OBD)", listOf(GaugeCfg("obd.map", GaugeStyle.RING), GaugeCfg("obd.load", GaugeStyle.BAR),
            GaugeCfg("obd.coolant", GaugeStyle.DIGITAL), GaugeCfg("obd.iat", GaugeStyle.DIGITAL))),
    )

    private val _pages = MutableStateFlow(load())
    val pages: StateFlow<List<DashPage>> = _pages

    private fun load(): List<DashPage> = try {
        val t = Prefs.dashConfig
        if (t.isBlank()) DEFAULT else parse(t).ifEmpty { DEFAULT }
    } catch (e: Exception) {
        DEFAULT
    }

    fun parse(t: String): List<DashPage> {
        val a = JSONArray(t)
        return (0 until a.length()).map { i ->
            val p = a.getJSONObject(i)
            val g = p.getJSONArray("g")
            DashPage(p.optString("n", "Seite ${i + 1}"), (0 until g.length()).map { k ->
                val o = g.getJSONObject(k)
                GaugeCfg(o.getString("k"), runCatching { GaugeStyle.valueOf(o.optString("s", "RING")) }.getOrDefault(GaugeStyle.RING),
                    if (o.has("min")) o.getDouble("min") else null, if (o.has("max")) o.getDouble("max") else null)
            }.take(MAX_GAUGES))
        }
    }

    fun json(pages: List<DashPage>): String = JSONArray().apply {
        for (p in pages) put(JSONObject().put("n", p.name).put("g", JSONArray().apply {
            for (g in p.gauges) put(JSONObject().put("k", g.key).put("s", g.style.name).apply {
                g.min?.let { put("min", it) }
                g.max?.let { put("max", it) }
            })
        }))
    }.toString()

    fun save(pages: List<DashPage>) {
        Prefs.dashConfig = json(pages)
        _pages.value = pages
    }

    fun reset() = save(DEFAULT)
}
