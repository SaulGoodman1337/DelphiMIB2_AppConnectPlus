package de.mib2mods.aafahrzeug.data

import android.content.Context
import de.mib2mods.aafahrzeug.RadioFiles
import de.mib2mods.aafahrzeug.core.AppLog
import de.mib2mods.aafahrzeug.data.SdModel.Effect
import de.mib2mods.aafahrzeug.data.SdModel.Kind
import de.mib2mods.aafahrzeug.data.SdModel.Setting
import de.mib2mods.aafahrzeug.data.SdModel.Store
import de.mib2mods.aafahrzeug.link.DongleLink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.FileNotFoundException
import java.util.Locale

/**
 * Lesen und Schreiben der SD-Einstellungen über die bestehende Verbindung zum Radio (RadioFiles:
 * Dongle-Tunnel oder WLAN direkt, aaappd v3). Keine neue Radio-Funktion nötig.
 *
 * Erfolgsanzeige (Daniel 10.12. 00:07 "Anzeige wenn ein Wert erfolgreich geschrieben wurde"):
 * jeder Schreibvorgang liest die Datei bzw. den Schalterordner danach neu von der Karte. Nur wenn der
 * zurückgelesene Wert dem gewünschten entspricht, gilt er als "✓ gespeichert und geprüft"; sonst "✗ …".
 * Gleiche Texte und Farben wie WriteCheck (Fahrzeug/Sound), aber synchron: Schreiben + Rücklesen.
 *
 * aa.cfg: zusätzlich wird die bereinigte RAM-Kopie /ramdisk/sdmods/aa.cfg (die AndroidAuto beim Start
 * liest) mit demselben Wert nachgezogen, wie es das GEM-Menü tut (cfg_ram). Damit wirkt ein Wert auch,
 * wenn AA ohne Radio-Neustart neu startet (GEM "Änderungen anwenden").
 */
object SdSettings {
    enum class Phase { PENDING, OK, FAIL }
    data class Write(val phase: Phase, val text: String, val at: Long = System.currentTimeMillis())

    data class State(
        val loading: Boolean = false,
        val loadedAt: Long = 0,
        val error: String? = null,
        /** Dateiinhalt je cfg; Eintrag mit null = Datei fehlt auf der Karte; kein Eintrag = nicht gelesen. */
        val texts: Map<Store, String?> = emptyMap(),
        /** Namen im Schalterordner (wie auf der Karte); null = nicht gelesen. */
        val switches: List<String>? = null,
        /** Inhalt von Schaltern mit Inhalt (AA_PROTO). */
        val contents: Map<String, String> = emptyMap(),
        /** AndroidAuto.RC<n>-* auf der Karte, absteigend nach Nummer. */
        val variants: List<String> = emptyList(),
        /** Werte, die erst nach einem Neustart wirken, wurden geändert. */
        val rebootNeeded: Boolean = false,
    ) {
        val loaded get() = loadedAt > 0
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state
    private val _writes = MutableStateFlow<Map<String, Write>>(emptyMap())
    val writes: StateFlow<Map<String, Write>> = _writes

    private fun files(c: Context): RadioFiles = DongleLink.get(c).files()

    private fun swOn(list: List<String>?, name: String): Boolean? =
        list?.any { it.equals(name, ignoreCase = true) }

    // ---------- Lesen ----------

    fun load(c: Context) {
        if (_state.value.loading) return
        _state.value = _state.value.copy(loading = true, error = null)
        scope.launch {
            lock.withLock {
                try {
                    val f = files(c)
                    val texts = HashMap<Store, String?>()
                    for (s in Store.values()) {
                        if (s == Store.SWITCH) continue
                        texts[s] = try { f.readText(s.path) } catch (_: FileNotFoundException) { null }
                    }
                    val sw = try { f.list(Store.SWITCH.path) } catch (_: FileNotFoundException) { emptyList() }
                    val contents = HashMap<String, String>()
                    for (s in SdModel.ALL.filter { it.content }) {
                        if (swOn(sw, s.key) == true) contents[s.key] = try { f.readText(s.path).trim() } catch (_: Exception) { "" }
                    }
                    val vars = try {
                        f.list("mods/bin/aa").filter { it.startsWith("AndroidAuto.RC") }.map { it.removePrefix("AndroidAuto.") }
                            .sortedByDescending { variantNumber(it) }
                    } catch (_: Exception) { emptyList() }
                    _state.value = _state.value.copy(loading = false, loadedAt = System.currentTimeMillis(), error = null,
                        texts = texts, switches = sw, contents = contents, variants = vars)
                } catch (e: Exception) {
                    _state.value = _state.value.copy(loading = false, error = e.message ?: e.toString())
                }
            }
        }
    }

    /** Aktueller Wert: null = unbekannt (nicht gelesen, Datei fehlt), "" = nicht gesetzt (Standard). */
    fun value(s: Setting, st: State = _state.value): String? {
        if (s.store == Store.SWITCH) {
            val on = swOn(st.switches, s.key) ?: return null
            return when {
                s.kind == Kind.Once -> onceState(s, st)
                s.content -> if (on) st.contents[s.key] ?: "" else ""
                s.invert -> if (on) "0" else "1"
                else -> if (on) "1" else "0"
            }
        }
        if (!st.texts.containsKey(s.store)) return null
        val t = st.texts[s.store] ?: return null
        if (s.kind is Kind.Preset) return SdModel.identOf(SdCfg.get(t, "hu_model") ?: "")
        return SdCfg.get(t, s.key) ?: ""
    }

    /** Datei der Einstellung fehlt auf der Karte (Komponente nicht im Paket). */
    fun missing(s: Setting, st: State = _state.value) = s.store != Store.SWITCH && st.texts.containsKey(s.store) && st.texts[s.store] == null

    /** Einmal-Schalter: "an" (wartet auf Start), "erledigt", "fehlgeschlagen", "" (nichts). */
    private fun onceState(s: Setting, st: State): String {
        val l = st.switches ?: return ""
        fun has(n: String) = l.any { it.equals(n, ignoreCase = true) }
        return when {
            has(s.key) -> "wartet auf Neustart"
            has(s.key + ".failed") -> "fehlgeschlagen"
            has(s.key + ".done") -> "erledigt"
            else -> ""
        }
    }

    fun variantNumber(v: String): Int = Regex("^RC(\\d+)").find(v)?.groupValues?.get(1)?.toIntOrNull() ?: 0

    /** Variante, die beim nächsten Start geladen wird (höchster AA_RC<n> mit Datei), null = unbekannt. */
    fun cardVariant(st: State = _state.value): String? {
        val sw = st.switches ?: return null
        val nums = sw.mapNotNull { Regex("^AA_RC(\\d+)$", RegexOption.IGNORE_CASE).find(it)?.groupValues?.get(1)?.toIntOrNull() }
        return nums.sortedDescending().firstNotNullOfOrNull { n -> st.variants.firstOrNull { variantNumber(it) == n } } ?: "RC7-Pipeline (Standard)"
    }

    // ---------- Schreiben ----------

    private fun mark(id: String, w: Write?) {
        _writes.value = _writes.value.toMutableMap().also { if (w == null) it.remove(id) else it[id] = w }
        if (w != null && w.phase != Phase.PENDING) scope.launch {
            delay(8000)
            if (_writes.value[id] === w) mark(id, null)
        }
    }

    /** Wert setzen ("" = Zeile auskommentieren bzw. Schalter aus). Schreibt, liest zurück, meldet ✓/✗. */
    fun write(c: Context, s: Setting, v: String) {
        if (_writes.value[s.id]?.phase == Phase.PENDING) return
        mark(s.id, Write(Phase.PENDING, "wird gespeichert …"))
        scope.launch {
            val r = try {
                lock.withLock { doWrite(c, s, v) }
            } catch (e: Exception) {
                Write(Phase.FAIL, "✗ " + (e.message ?: "Fehler"))
            }
            mark(s.id, r)
            AppLog.log("SD-Einstellung ${s.store.title} ${s.key}=$v: ${r.text}")
        }
    }

    private fun doWrite(c: Context, s: Setting, v: String): Write {
        val f = files(c)
        if (s.store == Store.SWITCH) return writeSwitch(f, s, v)
        val path = s.store.path
        val old = try { f.readText(path) } catch (_: FileNotFoundException) { return Write(Phase.FAIL, "✗ ${s.store.title} fehlt auf der Karte") }
        val changes: Map<String, String> = when (val k = s.kind) {
            is Kind.Preset -> k.options.firstOrNull { it.first.value == v }?.second ?: return Write(Phase.FAIL, "✗ unbekannte Auswahl")
            else -> mapOf(s.key to v)
        }
        if (s.kind !is Kind.Preset && v.isNotEmpty()) SdModel.validate(s, v)?.let { return Write(Phase.FAIL, "✗ $it") }
        val neu = SdCfg.setAll(old, changes)
        if (neu == old) return Write(Phase.OK, "✓ war schon so")
        try { f.write("$path.bak", old.toByteArray(Charsets.UTF_8)) } catch (_: Exception) { }
        f.write(path, neu.toByteArray(Charsets.UTF_8))
        val back = f.readText(path)
        val bad = changes.filter { (k, want) -> (SdCfg.get(back, k) ?: "") != want }
        _state.value = _state.value.copy(texts = _state.value.texts + (s.store to back),
            rebootNeeded = _state.value.rebootNeeded || s.effect in REBOOTS)
        if (bad.isNotEmpty()) return Write(Phase.FAIL, "✗ nicht übernommen (Karte: ${bad.keys.joinToString { "$it=" + (SdCfg.get(back, it) ?: "–") }})")
        var extra = ""
        if (s.store == Store.AA) extra = patchRam(f, changes)
        return Write(Phase.OK, "✓ gespeichert und geprüft$extra")
    }

    /** RAM-Kopie für AndroidAuto nachziehen (wie menu.sh cfg_ram). Rückgabe: Zusatz für die Meldung. */
    private fun patchRam(f: RadioFiles, changes: Map<String, String>): String = try {
        val ram = f.readText(RAM_AA)
        val neu = SdCfg.setAll(ram, changes)
        if (neu != ram) f.write(RAM_AA, neu.toByteArray(Charsets.UTF_8))
        ""
    } catch (_: FileNotFoundException) {
        ""   // AA lief ohne RAM-Kopie (Starter aus): liest beim Start die Karte
    } catch (e: Exception) {
        " (RAM-Kopie nicht aktualisiert: ${e.message})"
    }

    private fun writeSwitch(f: RadioFiles, s: Setting, v: String): Write {
        val p = s.path
        val wantOn = when {
            s.kind == Kind.Once -> v.isNotEmpty() && v != "0"
            s.content -> v.isNotEmpty()
            s.invert -> v == "0"
            else -> v == "1"
        }
        if (s.kind == Kind.Once && wantOn) {
            // alte Ergebnis-Markierungen weg, damit der Status stimmt (wie menu.sh sw_clean)
            for (x in listOf(".done", ".failed", ".skipped")) try { f.remove(p + x) } catch (_: Exception) { }
        }
        if (wantOn) f.write(p, (if (s.content) "$v\n" else "").toByteArray(Charsets.US_ASCII))
        else {
            // auf FAT kann der Name in anderer Schreibweise liegen
            val real = (_state.value.switches ?: emptyList()).firstOrNull { it.equals(s.key, ignoreCase = true) } ?: s.key
            f.remove("${Store.SWITCH.path}/$real")
        }
        val list = f.list(Store.SWITCH.path)
        val isOn = swOn(list, s.key) == true
        var contentOk = true
        val contents = _state.value.contents.toMutableMap()
        if (s.content && wantOn) {
            val back = try { f.readText(p).trim() } catch (_: Exception) { "" }
            contents[s.key] = back
            contentOk = back == v
        }
        _state.value = _state.value.copy(switches = list, contents = contents,
            rebootNeeded = _state.value.rebootNeeded || s.effect in REBOOTS)
        return if (isOn == wantOn && contentOk) Write(Phase.OK, "✓ gespeichert und geprüft")
        else Write(Phase.FAIL, "✗ nicht übernommen (Schalter ist ${if (isOn) "an" else "aus"})")
    }

    /** Variante wählen: AA_RC<n> anlegen, alle anderen AA_RC* entfernen; prüft per Ordnerliste. */
    fun setVariant(c: Context, variant: String) {
        val id = "variant"
        mark(id, Write(Phase.PENDING, "wird gespeichert …"))
        scope.launch {
            val r = try {
                lock.withLock {
                    val f = files(c)
                    val n = variantNumber(variant)
                    val want = "AA_RC$n"
                    f.write("${Store.SWITCH.path}/$want", ByteArray(0))
                    for (x in f.list(Store.SWITCH.path)) {
                        if (Regex("^AA_RC\\d+$", RegexOption.IGNORE_CASE).matches(x) && !x.equals(want, ignoreCase = true)) f.remove("${Store.SWITCH.path}/$x")
                    }
                    val list = f.list(Store.SWITCH.path)
                    _state.value = _state.value.copy(switches = list, rebootNeeded = true)
                    if (cardVariant(_state.value) == variant) Write(Phase.OK, "✓ $variant gewählt und geprüft")
                    else Write(Phase.FAIL, "✗ Karte meldet ${cardVariant(_state.value)}")
                }
            } catch (e: Exception) {
                Write(Phase.FAIL, "✗ " + (e.message ?: "Fehler"))
            }
            mark(id, r)
            AppLog.log("SD-Variante $variant: ${r.text}")
        }
    }

    /** Ganze cfg-Datei schreiben (Experten-Editor), Rücklesen vergleicht den kompletten Text. */
    fun writeRaw(c: Context, store: Store, text: String) {
        val id = "raw.${store.name}"
        mark(id, Write(Phase.PENDING, "wird gespeichert …"))
        scope.launch {
            val r = try {
                lock.withLock {
                    val f = files(c)
                    val norm = if (text.endsWith("\n")) text else text + "\n"
                    try { f.write("${store.path}.bak", f.read(store.path, null)) } catch (_: Exception) { }
                    f.write(store.path, norm.toByteArray(Charsets.UTF_8))
                    val back = f.readText(store.path)
                    _state.value = _state.value.copy(texts = _state.value.texts + (store to back),
                        rebootNeeded = _state.value.rebootNeeded || store.effect in REBOOTS)
                    if (back == norm) Write(Phase.OK, "✓ ${store.title} gespeichert und geprüft (${back.length} Zeichen, alte Fassung .bak)")
                    else Write(Phase.FAIL, "✗ Karte enthält ${back.length} statt ${norm.length} Zeichen")
                }
            } catch (e: Exception) {
                Write(Phase.FAIL, "✗ " + (e.message ?: "Fehler"))
            }
            mark(id, r)
            AppLog.log("SD-Datei ${store.title} roh gespeichert: ${r.text}")
        }
    }

    private val KNOWN_SUFFIX = Regex("\\.(done|failed|skipped|off|old)$", RegexOption.IGNORE_CASE)

    /**
     * Schalterdateien, die kein Eintrag im Katalog kennt (Reste alter Pakete wie THERM_LOG, NET_TEST,
     * BT_WIDEBAND, ENABLE_AAAPP). AA_RC<n> und Ergebnis-Markierungen bekannter Schalter zählen nicht dazu.
     */
    fun unknownSwitches(st: State = _state.value): List<String> {
        val known = SdModel.ALL.filter { it.store == Store.SWITCH }.map { it.key.uppercase(Locale.ROOT) }.toSet()
        return (st.switches ?: emptyList()).filter { n ->
            val base = n.replace(KNOWN_SUFFIX, "").replace(KNOWN_SUFFIX, "").uppercase(Locale.ROOT)
            base !in known && !Regex("^AA_RC\\d+$").matches(base)
        }.sorted()
    }

    /** Eine Schalterdatei löschen (Aufräumen), mit Prüfung per Ordnerliste. */
    fun removeSwitchFile(c: Context, name: String) {
        val id = "rm.$name"
        mark(id, Write(Phase.PENDING, "wird gelöscht …"))
        scope.launch {
            val r = try {
                lock.withLock {
                    val f = files(c)
                    f.remove("${Store.SWITCH.path}/$name")
                    val list = f.list(Store.SWITCH.path)
                    _state.value = _state.value.copy(switches = list)
                    if (list.none { it == name }) Write(Phase.OK, "✓ $name gelöscht") else Write(Phase.FAIL, "✗ $name liegt noch")
                }
            } catch (e: Exception) {
                Write(Phase.FAIL, "✗ " + (e.message ?: "Fehler"))
            }
            mark(id, r)
        }
    }

    /** Radio neu starten (aareboot über /ramdisk/sdmods/hmi_reboot.req). */
    fun reboot(c: Context, done: (Boolean, String) -> Unit) {
        scope.launch {
            val ok = try { files(c).reboot("SD-Einstellungen") } catch (e: Exception) { false }
            if (ok) _state.value = _state.value.copy(rebootNeeded = false)
            done(ok, if (ok) "Radio startet neu." else "Neustart nicht angenommen (HMI-Erweiterung mit aareboot nötig).")
        }
    }

    /** Suchtreffer über Titel, Schlüssel und Beschreibung. */
    fun matches(s: Setting, q: String): Boolean {
        if (q.isBlank()) return true
        val n = q.trim().lowercase(Locale.GERMAN)
        return s.label.lowercase(Locale.GERMAN).contains(n) || s.key.lowercase(Locale.ROOT).contains(n) || s.desc.lowercase(Locale.GERMAN).contains(n)
    }

    private const val RAM_AA = "ram/aa.cfg"
    private val REBOOTS = setOf(Effect.AA, Effect.REBOOT, Effect.ONCE, Effect.CP)
}
