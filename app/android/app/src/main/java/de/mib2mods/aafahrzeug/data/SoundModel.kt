package de.mib2mods.aafahrzeug.data

/**
 * Sound-Menue des Radios (VW Golf 7, Dynaudio) fuer die AA-Seite "Sound".
 * Werte kommen aus ram/aaapp/sound.txt (HMI-Komponente aasound, Schluessel snd.*),
 * Befehle gehen als "snd <schluessel> <wert>" ueber aaapp (cmd.txt) ans Radio,
 * das daraus dieselben HMI-Events macht wie das VW-Menue.
 * Reines Kotlin (JVM-Test PureLogicTest.sound).
 */
object SoundModel {
    /** true, solange eine Sound-Seite offen ist: dann liest LinkManager auch sound.txt. */
    @Volatile var active = false

    /** Ein Schieberegler des VW-Menues: Schluessel in sound.txt = Befehlsname. */
    data class Slider(val key: String, val label: String, val min: Int, val max: Int)

    /** Lautstaerke-Einstellungen (VW: Volume settings). AUX ist eine Auswahl, kein Regler. */
    val VOLUMES = listOf(
        Slider("ta", "Verkehrsfunk-Ansagen", 0, 30),
        Slider("nav", "Navigationsansagen", 0, 30),
        Slider("sds", "Sprachsteuerung", 0, 30),
        Slider("onvol", "Max. Einschaltlautstärke", 0, 30),
        Slider("gala", "Geschwindigkeitsabh. Lautstärke (GALA)", 0, 5),
    )

    /** Klangcharakter individuell (VW: Subwoofer, Bass, Mid, Treble). */
    val TONES = listOf(
        Slider("sub", "Subwoofer", -9, 9),
        Slider("bass", "Bass", -9, 9),
        Slider("mid", "Mitten", -9, 9),
        Slider("treble", "Höhen", -9, 9),
    )

    val BALANCE = Slider("bal", "Balance (links/rechts)", -9, 9)
    val FADER = Slider("fad", "Fader (vorn/hinten)", -9, 9)

    /** Dynaudio-Klangcharakter, Index = snd.char / Befehl "char <i>". */
    val CHARACTERS = listOf("Authentic", "Soft", "Dynamic", "Speech")

    /** Dynaudio-Klangfokus, Index = snd.focus / Befehl "focus <i>". */
    val FOCUS = listOf("Fahrer", "Beifahrer", "Alle", "Hinten")

    val AUX = listOf("Leise", "Mittel", "Laut")

    /** Kurzbeschreibung der Dynaudio-Presets (Anzeige, eigene Worte; der genaue Frequenzgang ist VW-intern). */
    val CHARACTER_TEXT = listOf("Neutral, wie aufgenommen", "Weich, Höhen zurück", "Kräftig, Bass und Höhen", "Sprache klar, Mitten vorn")

    /**
     * Symbolischer Frequenzgang je Preset fuer die Bilder (Sub, Bass, Mitten, Hoehen, je -9..9).
     * Nur zur Darstellung, keine Messung.
     */
    fun characterCurve(i: Int): IntArray = when (i) {
        1 -> intArrayOf(1, 2, 0, -4)
        2 -> intArrayOf(5, 4, -1, 4)
        3 -> intArrayOf(-4, -3, 5, 1)
        else -> intArrayOf(0, 0, 0, 0)
    }

    /** Hoerposition je Klangfokus-Preset als (Balance, Fader) fuer das Bild; Fader + = vorn. */
    fun focusPoint(i: Int): Pair<Int, Int> = when (i) {
        0 -> -6 to 5
        1 -> 6 to 5
        3 -> 0 to -6
        else -> 0 to 0
    }

    /**
     * Anfrage der HMI-Komponente aakeys (SOUND-Taste, v4.2) aus ram/aaapp/open.txt: "<ms> <seite>".
     * Rueckgabe Seitenname ("sound") oder null bei leer/ungueltig.
     */
    /**
     * Tasten-Anfrage (open.txt "<ms> <seite>") jung genug, um sie beim Verbinden noch auszufuehren:
     * hoechstens 15 s alt laut Radio-Uhr ([radioMs] aus values.txt "ms=", aaapp v8), 5 s Toleranz nach vorn.
     */
    fun openFresh(reqMs: Long, radioMs: Long): Boolean = radioMs - reqMs in -5_000..15_000

    fun parseOpen(text: String?): String? {
        val p = text?.trim()?.split(Regex("\\s+")) ?: return null
        if (p.size < 2 || p[0].toLongOrNull() == null) return null
        val page = p[1].lowercase()
        return if (page.matches(Regex("[a-z]{1,16}"))) page else null
    }

    /** Bereich aus "snd.<key>.r" = "<min> <max>", sonst der feste Standard. */
    fun range(s: Slider, raw: String?): IntRange {
        val p = raw?.trim()?.split(Regex("\\s+"))
        val a = p?.getOrNull(0)?.toIntOrNull()
        val b = p?.getOrNull(1)?.toIntOrNull()
        return if (a != null && b != null && b > a) a..b else s.min..s.max
    }

    /** Neuer Wert nach einem Schritt, auf den Bereich begrenzt; null = keine Aenderung. */
    fun step(cur: Int?, delta: Int, r: IntRange): Int? {
        val base = cur ?: return null
        val n = (base + delta).coerceIn(r.first, r.last)
        return if (n == base) null else n
    }

    /** Befehlstext fuer aaapp. */
    fun cmd(key: String, vararg v: Int) = buildString {
        append("snd ").append(key)
        for (x in v) append(' ').append(x)
    }

    /** Anzeige eines Tonwerts mit Vorzeichen wie im VW-Menue ("+2", "0", "-3"). */
    fun signed(v: Int?) = when {
        v == null -> "--"
        v > 0 -> "+$v"
        else -> v.toString()
    }
}
