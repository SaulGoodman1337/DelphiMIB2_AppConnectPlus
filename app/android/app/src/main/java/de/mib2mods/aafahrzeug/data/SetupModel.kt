package de.mib2mods.aafahrzeug.data

/**
 * VW-Fahrzeugmenue (CAR -> Einstellungen) des Radios fuer die AA-App "Fahrzeug-Einstellungen".
 * Werte kommen aus ram/aaapp/setup.txt (HMI-Komponente aasetup, Schluessel cs.*), Befehle gehen als
 * "car <schluessel> [wert]" ueber aaapp (cmd.txt) ans Radio, das daraus dieselben HMI-Events macht
 * wie das VW-Fahrzeugmenue. Das Radio schreibt nur Punkte, die im Auto verbaut/codiert sind
 * (ASLCarContainer.functionExistent), dazu cs.<key>.a = gerade verfuegbar.
 * Reines Kotlin (JVM-Test PureLogicTest.setup).
 */
object SetupModel {
    /** true, solange eine Einstellungsseite offen ist: dann liest LinkManager auch setup.txt. */
    @Volatile var active = false

    enum class Kind { TOGGLE, CHOICE, VALUE, ACTION }

    /**
     * Ein Menuepunkt. [key] = Schluessel in setup.txt und Befehlsname im Radio (aasetup KEY).
     * CHOICE: [options] Index = Wert. VALUE: [min]..[max] in [step]-Schritten, Einheit [unit].
     * ACTION: Befehl ohne Wert, mit Rueckfrage [confirm].
     */
    data class Item(
        val key: String, val label: String, val kind: Kind,
        val options: List<String> = emptyList(), val min: Int = 0, val max: Int = 1, val step: Int = 1,
        val unit: String = "", val confirm: String = "",
    )

    data class Group(val id: String, val title: String, val items: List<Item>)

    private fun t(key: String, label: String) = Item(key, label, Kind.TOGGLE)
    private fun ch(key: String, label: String, vararg o: String) = Item(key, label, Kind.CHOICE, o.toList(), 0, o.size - 1)
    private fun v(key: String, label: String, min: Int, max: Int, step: Int, unit: String) = Item(key, label, Kind.VALUE, min = min, max = max, step = step, unit = unit)
    private fun a(key: String, label: String, confirm: String) = Item(key, label, Kind.ACTION, confirm = confirm)

    /** Reihenfolge und Namen wie im VW-Menue (Golf 7, MIB2). */
    val GROUPS = listOf(
        Group("light", "Licht", listOf(
            ch("light.sens", "Einschaltzeitpunkt Fahrlicht", "Früh", "Mittel", "Spät"),
            t("light.rain", "Automatisches Fahrlicht bei Regen"),
            t("light.drl", "Tagfahrlicht"),
            t("light.afs", "Dynamisches Kurvenlicht"),
            t("light.mdf", "Fernlichtregulierung (Light Assist)"),
            t("light.blink", "Komfortblinken"),
            t("light.tourist", "Reiselicht (Linksverkehr)"),
            v("light.instr", "Instrumenten-/Schalterbeleuchtung", 0, 100, 10, "%"),
            v("light.foot", "Fußraumbeleuchtung", 0, 100, 10, "%"),
            v("light.chome", "Coming Home", 0, 30, 5, "s"),
            v("light.lhome", "Leaving Home", 0, 30, 5, "s"),
        )),
        Group("sight", "Spiegel und Wischer", listOf(
            t("sight.sync", "Synchronverstellung"),
            t("sight.lower", "Absenken beim Rückwärtsfahren"),
            t("sight.fold", "Anklappen beim Parken"),
            t("sight.heat", "Spiegelheizung automatisch"),
            t("sight.dim", "Abblenden automatisch"),
            t("sight.rain", "Automatisches Wischen bei Regen"),
            t("sight.rear", "Heckscheibenwischer beim Rückwärtsgang"),
        )),
        Group("oc", "Öffnen und Schließen", listOf(
            ch("oc.comfort", "Komfortöffnung (Fenster)", "Alle Fenster", "Fahrerfenster", "Aus"),
            ch("oc.unlock", "Zentralverriegelung entriegeln", "Alle Türen", "Einzeltür", "Fahrzeugseite"),
            t("oc.autolock", "Automatisch verriegeln"),
            t("oc.autounlock", "Automatisch entriegeln"),
            t("oc.rain", "Regenschließen"),
            t("oc.winclose", "Fenster schließen beim Verriegeln"),
            t("oc.interior", "Innenraumüberwachung"),
        )),
        Group("pdc", "Einparkhilfe", listOf(
            t("pdc.auto", "Automatisch aktivieren"),
            v("pdc.volf", "Lautstärke vorn", 1, 9, 1, ""),
            v("pdc.freqf", "Klang vorn", 1, 9, 1, ""),
            v("pdc.volr", "Lautstärke hinten", 1, 9, 1, ""),
            v("pdc.freqr", "Klang hinten", 1, 9, 1, ""),
        )),
        Group("as", "Fahrerassistenz", listOf(
            ch("as.autohold", "Auto Hold", "Immer an", "Aus", "Letzter Zustand"),
        )),
        Group("mfa", "Multifunktionsanzeige", listOf(
            t("mfa.cons", "Aktueller Verbrauch"),
            t("mfa.avg", "Durchschnittsverbrauch"),
            t("mfa.refuel", "Nachtankmenge"),
            t("mfa.eco", "Komfortverbraucher"),
            t("mfa.tips", "Eco-Tipps"),
            t("mfa.time", "Fahrzeit"),
            t("mfa.dist", "Fahrstrecke"),
            t("mfa.speed", "Durchschnittsgeschwindigkeit"),
            t("mfa.digital", "Digitale Geschwindigkeit"),
            t("mfa.warn", "Geschwindigkeitswarnung"),
            t("mfa.oil", "Öltemperatur"),
            t("mfa.tow", "Stützlast"),
            t("mfa.cool", "Kühlmitteltemperatur"),
            t("mfa.sign", "Verkehrszeichen"),
            a("bc.reset1", "Zurücksetzen: Seit Start", "Werte \"Seit Start\" im Kombi auf 0 setzen?"),
            a("bc.reset2", "Zurücksetzen: Langzeit", "Werte \"Langzeit\" im Kombi auf 0 setzen?"),
        )),
    )

    fun item(key: String): Item? = GROUPS.firstNotNullOfOrNull { g -> g.items.firstOrNull { it.key == key } }

    /** Befehlstext fuer aaapp. */
    fun cmd(key: String, v: Int? = null) = if (v == null) "car $key" else "car $key $v"

    /** Naechster Wert eines Reglers in Schrittweite, null = am Rand / unbekannt. */
    fun step(it: Item, cur: Int?, dir: Int): Int? {
        val base = cur ?: return null
        val n = ((base / it.step) * it.step + dir * it.step).coerceIn(it.min, it.max)
        return if (n == base) null else n
    }

    /** Anzeige eines Werts. */
    fun text(it: Item, v: Int?): String = when {
        v == null -> "--"
        it.kind == Kind.TOGGLE -> if (v == 1) "an" else "aus"
        it.kind == Kind.CHOICE -> it.options.getOrNull(v) ?: v.toString()
        it.unit.isEmpty() -> v.toString()
        else -> "$v ${it.unit}"
    }

    /**
     * Serviceintervall aus "cs.sia"/"cs.oil" = "<zeitstatus> <tage> <wegstatus> <weg> <einheit>"
     * (DSICarKombi SIATIMESTATUS/SIADISTANCESTATUS: 2 = Service in, 3 = Service seit).
     */
    fun service(raw: String?): String? {
        val p = raw?.trim()?.split(Regex("\\s+"))?.mapNotNull { it.toIntOrNull() } ?: return null
        if (p.size < 5) return null
        val parts = ArrayList<String>()
        when (p[0]) { 2 -> parts += "in ${p[1]} Tagen"; 3 -> parts += "seit ${p[1]} Tagen überfällig" }
        val unit = if (p[4] == 1) "mi" else "km"
        when (p[2]) { 2 -> parts += "in ${p[3]} $unit"; 3 -> parts += "seit ${p[3]} $unit überfällig" }
        return if (parts.isEmpty()) "noch nicht berechnet" else parts.joinToString(" oder ")
    }
}
