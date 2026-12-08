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
