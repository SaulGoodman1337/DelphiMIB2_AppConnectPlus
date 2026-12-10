package de.mib2mods.aafahrzeug.link

/**
 * Alle Pfade auf der SD-Karte des Radios an einer Stelle. Pfade sind relativ
 * zur Kartenwurzel, "ram/<rel>" steht fuer /ramdisk/sdmods/<rel> (RC43
 * link_bin).
 *
 * Kartenlayout (privat/docs/sd-karte-struktur.md, 2026-12-03): Einstellungen unter
 * mods/config/, Schalter unter mods/config/schalter/, Programme unter
 * mods/bin/, Logs bleiben mods/log/. Aeltere Karten haben die cfg-Dateien
 * verstreut unter mods/ und die Schalter direkt in mods/. Die App erkennt
 * beim Verbinden, welches Layout die Karte hat ([layoutV2] = mods/config/aa.cfg
 * vorhanden), und nutzt die passenden Pfade.
 */
object RadioPaths {
    @Volatile var layoutV2 = true

    const val PROBE_V2 = "mods/config/aa.cfg"

    const val logDir = "mods/log"
    val configs: List<String>
        get() = if (layoutV2) listOf("mods/config/aa.cfg", "mods/config/aacar.cfg", "mods/config/aanav.cfg", "mods/config/aakeys.cfg", "mods/config/cp.cfg", "mods/config/radio.txt")
        else listOf("mods/aa/aa.cfg", "mods/aacar.cfg", "mods/aanav.cfg", "mods/aakeys.cfg", "mods/cp/cp.cfg", "mods/aa/radio.txt")
    /** Ordner mit den Schalterdateien (leere Dateien, Namen in GROSSBUCHSTABEN). */
    val switchDir get() = if (layoutV2) "mods/config/schalter" else "mods"
    const val flashLog = "mods/log/flash.log"

    const val VERSION = "VERSION.txt"
    const val CHANGELOG = "CHANGELOG.txt"
    /** Fahrzeugwerte der HMI-Komponente aaapp (jede Sekunde, key=value). */
    const val VALUES = "ram/aaapp/values.txt"
    /** Fahrzeugwerte von aacar feed=1 (AndroidAuto RC40+). */
    const val AA_CAR = "ram/aa_car"
    /** Handy-Akku, vom Radio aus dem AA-Strom (RC31+ bye=1). */
    const val AA_BATTERY = "ram/aa_battery"
    /** Sound-Menue des Radios (HMI-Komponente aasound, nur solange die Sound-Seite offen ist). */
    const val SOUND = "ram/aaapp/sound.txt"
    /** VW-Fahrzeugmenue (HMI-Komponente aasetup, nur solange eine Einstellungsseite offen ist). */
    const val SETUP = "ram/aaapp/setup.txt"
    /** Radio-Tab (HMI-Komponente aaradio v4: Sender, Senderliste, Speicherplaetze; nur solange der Radio-Tab offen ist). */
    const val RADIO = "ram/aaapp/radio.txt"
    /**
     * Seite der App in AA oeffnen (aakeys v4.2, SOUND-Taste): "<ms> <seite>". Die App liest die Datei
     * jede Sekunde, solange der Tunnel steht, und loescht sie nach dem Oeffnen.
     */
    const val OPEN = "ram/aaapp/open.txt"
    /** Ordner der App-Dateien (ein LIST pro Sekunde statt READs auf fehlende Dateien). */
    const val AAAPP_DIR = "ram/aaapp"
    /** Befehle an die HMI-Komponente aaapp (z. B. rdk_set), Antwort in res.txt. */
    const val CMD = "ram/aaapp/cmd.txt"
    const val RES = "ram/aaapp/res.txt"
    /**
     * WLAN-Adressen des Radios von aaappd v3 (alle 5 s): "ip=<a>[,<b>] rport=7315 ...".
     * Nur vorhanden, wenn auf der Karte mods/config/schalter/WLAN_DIREKT an ist.
     */
    const val WLAN = "ram/aaapp/wlan.txt"
}
