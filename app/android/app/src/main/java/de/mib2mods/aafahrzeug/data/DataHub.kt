package de.mib2mods.aafahrzeug.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.util.concurrent.Executors

/**
 * Sammelstelle aller Live-Werte (Radio, Handy, OBD). Jede Quelle schreibt ihre
 * Schluessel hinein; Dashboard und Werte-Seiten lesen nur hier. Ein Messwert gilt
 * nach [STALE_MS] ohne Aktualisierung als veraltet.
 *
 * Ab 1.0.52 (Daniel 10.12.: "Werte beim Verbinden cachen, im Intervall im Hintergrund aktuell halten"):
 * Einstellungen des Radios ([CACHED]: snd.* Sound, cs.* Fahrzeug, rad.* Radio) sind Zustaende, keine
 * Messwerte. Sie veralten nicht, sondern bleiben bis zum naechsten Lesen gueltig und werden in
 * files/radio_cache.txt gespeichert, damit die Seiten Sound/Fahrzeug/Radio sofort (auch nach einem
 * App-Neustart und ohne Verbindung) den letzten bekannten Stand zeigen. Ob ein Wert gerade frisch vom
 * Radio kommt, sagt [fresh]. Messwerte (v.*, car.*, phone.*, obd.* …) bleiben bei 10 s.
 */
object DataHub {
    const val STALE_MS = 10_000L
    /** Praefixe der Einstellungen, die nicht veralten und gespeichert werden. */
    val CACHED = listOf("snd.", "cs.", "rad.")
    private val _values = MutableStateFlow<Map<String, Sample>>(emptyMap())
    val values: StateFlow<Map<String, Sample>> = _values

    fun cached(key: String) = CACHED.any { key.startsWith(it) }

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
        if (m.keys.any { cached(it) }) saveSoon()
    }

    fun putRadio(m: Map<String, String>) = putAll(m)

    /**
     * Kompletter Inhalt einer Einstellungsdatei (sound.txt -> "snd.", setup.txt -> "cs.", radio.txt -> "rad."):
     * Schluessel mit diesem Praefix, die nicht mehr in der Datei stehen, fliegen raus (z. B. ein Menuepunkt,
     * den das Radio nicht mehr meldet). Nur fuer vollstaendig gelesene Dateien benutzen.
     */
    fun replacePrefix(prefix: String, m: Map<String, String>) {
        val now = System.currentTimeMillis()
        _values.update { old ->
            val n = HashMap<String, Sample>(old.size + m.size)
            for ((k, s) in old) if (!k.startsWith(prefix)) n[k] = s
            for ((k, v) in m) if (k.startsWith(prefix)) n[k] = Sample(if (v == "--") null else RadioValues.number(v), v, now)
            n
        }
        saveSoon()
    }

    fun remove(prefix: String) = _values.update { o -> o.filterKeys { !it.startsWith(prefix) } }

    /** Aktueller Wert oder null, wenn nicht vorhanden oder (nur Messwerte) veraltet. Einstellungen: letzter bekannter Stand. */
    fun get(key: String): Sample? {
        val s = _values.value[key] ?: return null
        return if (!cached(key) && System.currentTimeMillis() - s.ts > STALE_MS) null else s
    }

    /** Wert nur, wenn er in den letzten [STALE_MS] vom Radio kam (auch fuer Einstellungen). */
    fun fresh(key: String): Sample? {
        val s = _values.value[key] ?: return null
        return if (System.currentTimeMillis() - s.ts > STALE_MS) null else s
    }

    /** Zeitpunkt des letzten Lesens eines Schluessels (0 = nie). */
    fun ts(key: String): Long = _values.value[key]?.ts ?: 0L

    /* ---------- Speicher fuer die Einstellungen (files/radio_cache.txt) ---------- */

    @Volatile private var file: File? = null
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "datahub-cache").apply { isDaemon = true } }
    @Volatile private var dirty = false

    /** Beim App-Start: letzten Stand laden (Zeile "schluessel<TAB>zeit<TAB>text"). */
    fun loadCache(f: File) {
        file = f
        val m = try { CacheFile.parse(if (f.exists()) f.readText() else "") } catch (_: Exception) { emptyMap() }
        if (m.isEmpty()) return
        _values.update { old ->
            val n = HashMap(old)
            for ((k, p) in m) if (cached(k) && k !in n) n[k] = Sample(if (p.second == "--") null else RadioValues.number(p.second), p.second, p.first)
            n
        }
    }

    /** Hoechstens alle 5 s schreiben (sound.txt/setup.txt kommen bei offener Seite alle 2 s). */
    private fun saveSoon() {
        if (file == null || dirty) return
        dirty = true
        io.execute {
            try { Thread.sleep(5000) } catch (_: InterruptedException) { }
            dirty = false
            val f = file ?: return@execute
            try {
                val snap = _values.value.filterKeys { cached(it) }.mapValues { it.value.ts to it.value.text }
                val tmp = File(f.parentFile, f.name + ".tmp")
                tmp.writeText(CacheFile.format(snap))
                tmp.renameTo(f)
            } catch (_: Exception) { }
        }
    }
}

/** Format von files/radio_cache.txt, reines Kotlin (JVM-Test PureLogicTest.cacheFile). */
object CacheFile {
    fun format(m: Map<String, Pair<Long, String>>): String = buildString {
        for ((k, p) in m.toSortedMap()) {
            if (k.contains('\t') || k.contains('\n')) continue
            append(k).append('\t').append(p.first).append('\t').append(p.second.replace('\n', ' ').replace('\t', ' ')).append('\n')
        }
    }

    fun parse(s: String): Map<String, Pair<Long, String>> {
        val m = LinkedHashMap<String, Pair<Long, String>>()
        for (l in s.lineSequence()) {
            val a = l.split('\t', limit = 3)
            if (a.size < 3 || a[0].isEmpty()) continue
            val t = a[1].toLongOrNull() ?: continue
            m[a[0]] = t to a[2]
        }
        return m
    }
}
