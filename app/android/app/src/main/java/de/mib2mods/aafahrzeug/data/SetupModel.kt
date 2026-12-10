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

    enum class Kind { TOGGLE, CHOICE, VALUE, ACTION, STEP }

    /**
     * Ein Menuepunkt. [key] = Schluessel in setup.txt und Befehlsname im Radio (aasetup KEY).
     * CHOICE: [options] Index = Wert. VALUE: [min]..[max] in [step]-Schritten, Einheit [unit].
     * ACTION: Befehl ohne Wert, mit Rueckfrage [confirm].
     * STEP: Radio-Uhr/Datum: Wert nur anzeigen, −/+ schicken "-1"/"1" (das Radio zaehlt selbst weiter).
     * CHOICE-Optionen mit leerem Text gibt es nicht (Zeitquelle: Wert 1 nimmt das Radio nicht an).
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
    private fun st(key: String, label: String) = Item(key, label, Kind.STEP, min = -1, max = 1)

    /** Zeitzonen wie ASLSystemSetter.TIME_ZONE (Index 0..34). */
    val ZONES = listOf("UTC−12", "UTC−11", "UTC−10", "UTC−9:30", "UTC−9", "UTC−8", "UTC−7", "UTC−6", "UTC−5", "UTC−4:30",
        "UTC−4", "UTC−3:30", "UTC−3", "UTC−2", "UTC−1", "UTC (GMT)", "UTC+1 (MEZ)", "UTC+2 (MESZ/OEZ)", "UTC+3", "UTC+4",
        "UTC+4:30", "UTC+5", "UTC+5:30", "UTC+5:45", "UTC+6", "UTC+7", "UTC+8", "UTC+9", "UTC+9:30", "UTC+10",
        "UTC+10:30", "UTC+11", "UTC+11:30", "UTC+12", "UTC+13")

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
        // ab 1.0.49 (Daniel 09.12.): Radio-SETUP-Teile, Uhrzeit/Datum, Einheiten, Resets
        Group("disp", "Anzeige (Radio)", listOf(
            ch("disp.bright", "Helligkeit", "Sehr hell", "Hell", "Mittel", "Dunkel", "Sehr dunkel"),
            ch("disp.daynight", "Tag-/Nachtmodus", "Tag", "Nacht", "Automatisch"),
            t("disp.prox", "Annäherungssensor"),
            t("disp.clock", "Uhr im Standby anzeigen"),
        )),
        Group("time", "Uhrzeit und Datum", listOf(
            st("time.h", "Stunde"),
            st("time.m", "Minute"),
            st("date.d", "Tag"),
            st("date.mo", "Monat"),
            st("date.y", "Jahr"),
            ch("time.src", "Zeitquelle", "Manuell", "", "GPS"),
            Item("time.zone", "Zeitzone", Kind.CHOICE, ZONES, 0, ZONES.size - 1),
            t("time.dst", "Sommerzeit"),
            t("time.autodst", "Sommerzeit automatisch"),
            ch("time.fmt", "Uhrzeitformat", "12 h", "24 h"),
            ch("date.fmt", "Datumsformat", "TT.MM.JJJJ", "JJJJ-MM-TT", "MM/TT/JJJJ"),
        )),
        Group("unit", "Einheiten", listOf(
            ch("unit.dist", "Entfernung", "km", "Meilen"),
            ch("unit.speed", "Geschwindigkeit", "km/h", "mph"),
            ch("unit.temp", "Temperatur", "°C", "°F"),
            ch("unit.vol", "Volumen", "Liter", "Gallonen (US)", "Gallonen (UK)"),
            ch("unit.cons", "Verbrauch", "l/100 km", "km/l", "mpg (US)", "mpg (UK)"),
            ch("unit.press", "Reifendruck", "kPa", "bar", "psi"),
        )),
        Group("reset", "Service und Werkseinstellungen", listOf(
            a("reset.oil", "Ölwechsel-Service zurücksetzen", "Ölwechsel-Intervall im Kombi zurücksetzen? Nur nach einem echten Ölwechsel."),
            a("reset.factory", "Fahrzeug-Werkseinstellungen", "Alle Fahrzeug-Einstellungen (Licht, Spiegel, Öffnen, MFA, Einparkhilfe …) auf Werkszustand setzen?"),
        )),
    )

    /**
     * Sichtbare Punkte einer Gruppe (ab 1.0.52): Kennt die App einen Stand vom Radio ([known]), fallen Punkte
     * weg, die das Radio nicht meldet (im Auto nicht verbaut/codiert), ausser [showAll]. Ohne Stand (noch nie
     * verbunden) bleibt alles sichtbar (gesperrt), damit die Seite nicht leer ist.
     */
    fun visible(items: List<Item>, known: Boolean, showAll: Boolean, exists: (String) -> Boolean): List<Item> =
        if (!known || showAll) items else items.filter { exists(it.key) }

    /** Gruppen des Radio-SETUP-Menues (Ziel der SETUP-Taste). */
    val RADIO_GROUPS = setOf("disp", "time", "unit")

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
        it.kind == Kind.CHOICE -> it.options.getOrNull(v)?.ifEmpty { null } ?: v.toString()
        it.kind == Kind.STEP && (it.key == "time.h" || it.key == "time.m" || it.key == "date.d" || it.key == "date.mo") -> v.toString().padStart(2, '0')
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
