package de.mib2mods.aafahrzeug.data

/**
 * Handy-Tab "Radio" (Daniel 10.12. 00:04 "Radio Tab: Favoriten bearbeiten, Senderliste, Sender ändern, Slider für
 * Frequenz"). Werte kommen aus ram/aaapp/radio.txt (HMI-Komponente aaradio v4, Schluessel rad.*), Befehle gehen als
 * "rad <befehl>" ueber aaapp v7 (cmd.txt) ans Radio:
 *   tune <kHz> | play | pause | pset <band> <platz> <kHz> | pdel <band> <platz> | pname <band> <platz> <name> |
 *   pmove <band> <von> <nach>
 * Band 1 = UKW (FM), 0 = MW (AM); Speicherplaetze zaehlen ab 0 (angezeigt ab 1).
 * radio.txt: rad.ok, rad.play (1 = VW-Quelle ist der Tuner), rad.khz, rad.band, rad.name, rad.ln + rad.l.<n> =
 * "<kHz> <Name>" (Senderliste UKW dann MW), rad.pn.<band> = Anzahl Plaetze, rad.p.<band>.<platz> = "<kHz> <Name>"
 * oder "-" (leer). Reines Kotlin (JVM-Test PureLogicTest.radio).
 */
object RadioModel {
    /** true, solange der Radio-Tab offen ist: dann liest LinkManager auch radio.txt. */
    @Volatile var active = false

    const val FM = 1
    const val AM = 0
    const val FM_LO = 87_500
    const val FM_HI = 108_000
    const val AM_LO = 531
    const val AM_HI = 1_602
    /** Rasterweite Schieberegler (UKW 100 kHz, MW 9 kHz) und Feinschritt der −/+-Tasten (UKW 50 kHz). */
    fun sliderStep(band: Int) = if (band == FM) 100 else 9
    fun fineStep(band: Int) = if (band == FM) 50 else 9
    fun lo(band: Int) = if (band == FM) FM_LO else AM_LO
    fun hi(band: Int) = if (band == FM) FM_HI else AM_HI

    data class Station(val khz: Int, val name: String)
    data class Preset(val band: Int, val idx: Int, val khz: Int, val name: String) {
        val empty get() = khz == 0
    }

    /** 1 UKW, 0 MW, -1 keins (wie aaradio.Component.band; MW-Bereich des Tuners 144..30000). */
    fun band(khz: Int) = when (khz) {
        in FM_LO..FM_HI -> FM
        in 144..30_000 -> AM
        else -> -1
    }

    /** "<kHz> <Name>" -> Station, "-" oder Unsinn -> null. */
    fun station(text: String?): Station? {
        val t = text?.trim() ?: return null
        if (t.isEmpty() || t == "-") return null
        val sp = t.indexOf(' ')
        val k = (if (sp < 0) t else t.substring(0, sp)).toIntOrNull() ?: return null
        if (band(k) < 0) return null
        return Station(k, if (sp < 0) "" else t.substring(sp + 1).trim())
    }

    /** Senderliste aus radio.txt ([get] = Text zu einem Schluessel). */
    fun list(get: (String) -> String?): List<Station> {
        val n = get("rad.ln")?.trim()?.toIntOrNull() ?: return emptyList()
        return (0 until n.coerceAtMost(200)).mapNotNull { station(get("rad.l.$it")) }
    }

    fun presets(band: Int, get: (String) -> String?): List<Preset> {
        val n = get("rad.pn.$band")?.trim()?.toIntOrNull() ?: return emptyList()
        return (0 until n.coerceAtMost(60)).map { i ->
            val s = station(get("rad.p.$band.$i"))
            Preset(band, i, s?.khz ?: 0, s?.name ?: "")
        }
    }

    /** 98400 -> "98,4", 98450 -> "98,45"; MW in kHz. */
    fun freqText(khz: Int): String = when (band(khz)) {
        FM -> {
            val mhz = khz / 1000
            var r = khz % 1000
            if (r == 0) "$mhz,0" else {
                val s = StringBuilder().append(mhz).append(',')
                s.append(r / 100); r %= 100
                if (r != 0) { s.append(r / 10); if (r % 10 != 0) s.append(r % 10) }
                s.toString()
            }
        }
        AM -> "$khz"
        else -> "--"
    }

    fun unit(khz: Int) = if (band(khz) == AM) "kHz" else "MHz"
    fun bandName(band: Int) = if (band == AM) "MW" else "UKW"

    /** Schieberegler-Wert auf das Raster ziehen und begrenzen. */
    fun snap(band: Int, v: Float): Int {
        val st = sliderStep(band)
        val lo = lo(band)
        val k = lo + Math.round((v - lo) / st) * st
        return k.coerceIn(lo, hi(band))
    }

    /** Naechster/vorheriger Sender der Liste im selben Band (zyklisch), null wenn keiner. */
    fun neighbour(list: List<Station>, cur: Int, dir: Int): Station? {
        val b = band(cur).let { if (it < 0) FM else it }
        val l = list.filter { band(it.khz) == b }.distinctBy { it.khz }.sortedBy { it.khz }
        if (l.isEmpty()) return null
        return if (dir > 0) l.firstOrNull { it.khz > cur } ?: l.first()
        else l.lastOrNull { it.khz < cur } ?: l.last()
    }

    /** Erster freier Speicherplatz, -1 wenn alle belegt. */
    fun firstFree(p: List<Preset>) = p.firstOrNull { it.empty }?.idx ?: -1

    /** Speicherplatz mit dieser Frequenz oder -1. */
    fun presetOf(p: List<Preset>, khz: Int) = p.firstOrNull { !it.empty && it.khz == khz }?.idx ?: -1

    /** Wie aaradio.App.moveOrder: neuer Platz i bekommt den alten Platz o[i]. */
    fun moveOrder(n: Int, from: Int, to: Int): IntArray {
        val o = IntArray(n)
        var k = 0
        for (i in 0 until n) {
            if (i == to) o[i] = from
            else { if (k == from) k++; o[i] = k++ }
        }
        return o
    }

    /** Frequenzen der Plaetze als eine Zahl (Ist-/Zielwert fuer die Rueckmeldung der Reihenfolge). */
    fun orderHash(khz: List<Int>) = khz.joinToString(",").hashCode()
    /**
     * Name als Zahl fuer die Rueckmeldung. Gleiche Bereinigung wie aaradio (Steuerzeichen -> Blank, 40 Zeichen, trim);
     * "=" wird schon hier zum Blank, weil radio.txt es so zeigt (key=value).
     */
    fun nameHash(name: String) = clean(name).hashCode()
    fun clean(name: String) = name.map { if (it < ' ' || it == '\u007f' || it == '=') ' ' else it }.joinToString("").take(40).trim()

    fun cmdTune(khz: Int) = "rad tune $khz"
    fun cmdSet(band: Int, idx: Int, khz: Int) = "rad pset $band $idx $khz"
    fun cmdDel(band: Int, idx: Int) = "rad pdel $band $idx"
    fun cmdName(band: Int, idx: Int, name: String) = "rad pname $band $idx ${clean(name).replace('\n', ' ')}"
    fun cmdMove(band: Int, from: Int, to: Int) = "rad pmove $band $from $to"
}
