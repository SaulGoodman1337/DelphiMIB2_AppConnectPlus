package de.mib2mods.aafahrzeug.data

/**
 * Alle Einstellungen der SD-Karte als Katalog (Daniel 10.12.2026: "Anständiges Setting-Tab für das
 * SD-Image"). Reines Kotlin, JVM-Test PureLogicTest.sdModel.
 *
 * Quellen, gegen die jeder Eintrag geprüft ist (Stand ACP main 10.12.):
 *  - aa.cfg: Schlüsselliste und Wertebereiche aus features/aa-rc/rc64-aa7i/cfg.c (keys[], value()).
 *  - aacar/aanav/aakeys/aatouch/aasound/aanotif/aasetup/aawlan/aaapp.cfg: Config-Klassen der
 *    HMI-Erweiterung (features/aa-hmi-ext/src/<komponente>), alle lesen ihre cfg alle 10 s neu.
 *  - rvcdyn.cfg: features/rvcdyn/src/rvcdyn.c cfg_load (liest nur beim Start des Dienstes).
 *  - cp.cfg: CarPlay-Starter (mods/bin/cp), liest beim Start von CarPlay.
 *  - Schalter: sd-karte/mods/boot.sh, delphi.sh, HMI aahmi.Log.disabled (HMI_OFF_*), aaradio.
 * Ausführliche Doku: RE-Repo docs/projektstand/sd-einstellungen.md.
 */
object SdModel {
    /** Wann ein geänderter Wert wirkt. */
    enum class Effect(val label: String) {
        HMI10("wirkt nach ≤ 10 s"),
        AA("ab nächstem AA-Start (Radio-Neustart)"),
        CP("ab nächstem CarPlay-Start"),
        REBOOT("nach Radio-Neustart"),
        ONCE("einmalig beim nächsten Radiostart"),
        NOW("sofort"),
    }

    /** Datei auf der Karte. SWITCH = Ordner mit Schalterdateien. */
    enum class Store(val path: String, val effect: Effect, val title: String) {
        AA("mods/config/aa.cfg", Effect.AA, "aa.cfg"),
        AACAR("mods/config/aacar.cfg", Effect.HMI10, "aacar.cfg"),
        AANAV("mods/config/aanav.cfg", Effect.HMI10, "aanav.cfg"),
        AAKEYS("mods/config/aakeys.cfg", Effect.HMI10, "aakeys.cfg"),
        AATOUCH("mods/config/aatouch.cfg", Effect.HMI10, "aatouch.cfg"),
        AASOUND("mods/config/aasound.cfg", Effect.HMI10, "aasound.cfg"),
        AANOTIF("mods/config/aanotif.cfg", Effect.HMI10, "aanotif.cfg"),
        AASETUP("mods/config/aasetup.cfg", Effect.HMI10, "aasetup.cfg"),
        AAWLAN("mods/config/aawlan.cfg", Effect.HMI10, "aawlan.cfg"),
        AAAPP("mods/config/aaapp.cfg", Effect.HMI10, "aaapp.cfg"),
        RVCDYN("mods/config/rvcdyn.cfg", Effect.REBOOT, "rvcdyn.cfg"),
        CP("mods/config/cp.cfg", Effect.CP, "cp.cfg"),
        SWITCH("mods/config/schalter", Effect.REBOOT, "Schalter"),
    }

    data class Opt(val value: String, val label: String)

    sealed class Kind {
        /** 0/1-Wert; bei Schaltern: Datei vorhanden = an ([Setting.invert]: vorhanden = aus). */
        data class Toggle(val on: String = "1", val off: String = "0") : Kind()
        data class Choice(val options: List<Opt>) : Kind()
        data class Number(val min: Int, val max: Int, val unit: String = "", val presets: List<Int> = emptyList()) : Kind()
        data class Text(val maxLen: Int) : Kind()
        /** Mehrere Schlüssel auf einmal (Kennung): Option -> Werte ("" = auskommentieren). */
        data class Preset(val options: List<Pair<Opt, Map<String, String>>>) : Kind()
        /** Einmal-Schalter (INSTALL_*): anlegen = beim nächsten Start ausführen, danach .done/.failed. */
        object Once : Kind()
    }

    data class Setting(
        val id: String,
        val store: Store,
        val key: String,
        val label: String,
        val desc: String,
        val kind: Kind,
        /** Eingebauter Standard, wenn die Zeile fehlt ("" = Verhalten des Radios). */
        val def: String = "",
        val effect: Effect = store.effect,
        /** Reiner Logger: nur im Dev-Paket an, der Stabil-Bau schaltet ihn aus. */
        val dev: Boolean = false,
        /** Schalter mit umgekehrter Bedeutung (HMI_OFF_*: Datei vorhanden = Komponente aus). */
        val invert: Boolean = false,
        /** Schalter mit Inhalt (AA_PROTO: Datei mit "62"); Wert = Inhalt, "" = Datei fehlt. */
        val content: Boolean = false,
    ) {
        val path: String get() = if (store == Store.SWITCH) "${store.path}/$key" else store.path
    }

    data class Group(val id: String, val title: String, val subtitle: String, val icon: String, val items: List<Setting>)

    // ---------- Bausteine ----------
    private fun opts(vararg p: Pair<String, String>) = p.map { Opt(it.first, it.second) }
    private fun onOff() = Kind.Toggle()
    private fun aa(key: String, label: String, desc: String, kind: Kind, def: String = "", dev: Boolean = false) =
        Setting("aa.$key", Store.AA, key, label, desc, kind, def, dev = dev)
    private fun sw(key: String, label: String, desc: String, effect: Effect = Effect.REBOOT, dev: Boolean = false, invert: Boolean = false) =
        Setting("sw.$key", Store.SWITCH, key, label, desc, Kind.Toggle(), effect = effect, dev = dev, invert = invert)
    private fun once(key: String, label: String, desc: String) =
        Setting("once.$key", Store.SWITCH, key, label, desc, Kind.Once, effect = Effect.ONCE)
    private fun hmi(store: Store, key: String, label: String, desc: String, kind: Kind, def: String = "", dev: Boolean = false) =
        Setting("${store.name.lowercase()}.$key", store, key, label, desc, kind, def, dev = dev)
    private fun comp(c: String, label: String, desc: String) =
        Setting("comp.$c", Store.SWITCH, "HMI_OFF_$c.Component", label, desc, Kind.Toggle(), effect = Effect.REBOOT, invert = true)

    const val GOOGLE = "google"
    const val RADIO = "radio"

    val GROUPS: List<Group> = listOf(
        Group("aa", "Android Auto", "Variante, Protokoll, Kennung", "aa", listOf(
            sw("ENABLE_AA", "Android-Auto-Mods an",
                "Lädt beim Start die AA-Variante von der Karte (höchster Schalter AA_RC<n>, zu dem eine Datei mods/bin/aa/AndroidAuto.RC<n>-* liegt). Aus = Original-Android-Auto des Radios, alle aa.cfg-Werte wirkungslos."),
            Setting("sw.AA_PROTO", Store.SWITCH, "AA_PROTO", "AA-Protokoll",
                "Gepatchte libautoreceiver im RAM (Starter v8, /extbin bleibt unverändert). 6.2 schaltet beim Handy die AA-6.x-Funktionen frei (Touch, Layout, Material You, Radio-Dienst …). Ohne Schalter: OEM-Protokoll 1.3.",
                Kind.Choice(opts("" to "OEM 1.3", "62" to "6.2")), content = true),
            Setting("aa.ident", Store.AA, "hu_model", "Kennung gegenüber dem Handy",
                "Google Desktop Head Unit ist nötig, damit private/selbst installierte AA-Apps (z. B. AppConnect+ Dashboard) erscheinen. Radio = Volkswagen / Delphi wie ab Werk.",
                Kind.Preset(listOf(
                    Opt(GOOGLE, "Google DHU") to mapOf("make" to "Google", "model" to "Desktop Head Unit", "hu_make" to "Google", "hu_model" to "Desktop Head Unit"),
                    Opt(RADIO, "Radio (VW/Delphi)") to mapOf("make" to "", "model" to "", "hu_make" to "", "hu_model" to ""),
                ))),
            aa("car_name", "Name des Autos in AA", "display_name in der Dienstliste, höchstens 32 Zeichen.", Kind.Text(32)),
            sw("AA_NO_RESTART", "Laufendes AA beim Start nicht neu starten", "boot.sh lässt ein schon laufendes AndroidAuto in Ruhe; die Kartenvariante greift erst beim nächsten AA-Start."),
            sw("AA_FORCE_RESTART", "Laufendes AA immer neu starten", "Auch während einer Telefonsitzung (sonst wartet boot.sh, bis das Handy getrennt ist; mitten in der Sitzung bleibt sonst ein schwarzes Bild)."),
        )),
        Group("bild", "Bild und Leistung", "aa.cfg: Auflösung, Puffer, Prioritäten", "video", listOf(
            aa("dpi", "Dichte (dpi)", "Wie groß das Handy Elemente zeichnet. Kleiner = mehr Platz auf der Karte. Radio 160, üblich hier 120.", Kind.Number(60, 480, "dpi", listOf(100, 110, 120, 130, 140, 160)), "160"),
            aa("fps", "Bildrate", "60 braucht den 60-fps-Patch (alle RC-Varianten).", Kind.Choice(opts("30" to "30 fps", "60" to "60 fps")), "30"),
            aa("credits", "Credits", "Unbestätigte Videobilder, die das Handy vorausschicken darf (1..8). Mehr = flüssiger bei Funkaussetzern, weniger = geringere Latenz.", Kind.Number(1, 8, "", listOf(1, 2, 4, 8)), "4"),
            aa("copy", "Bildkopie", "Weg vom Decoder ins AA-Fenster. 3 NEON ist am Radio bestätigt stabil; 4 Zero-Copy gibt den Decoder-Puffer direkt weiter (früher Absturz bei Zielführung in Fahrt, crash.log).",
                Kind.Choice(opts("0" to "0 Original", "1" to "1 32-Byte", "2" to "2 64-Byte", "3" to "3 NEON", "4" to "4 Zero-Copy")), "0"),
            aa("vsync", "Auf Bildwechsel warten (vsync)", "Aus = Bild sofort zeigen (weniger Verzögerung, selten Bildrisse).", Kind.Toggle(), "1"),
            aa("buffers", "Bildpuffer", "2 wie Radio, 3 = Dreifachpuffer (flüssiger).", Kind.Choice(opts("2" to "2", "3" to "3")), "2"),
            aa("prio", "Priorität Render-Thread", "QNX-Priorität 10..30 des Bildthreads (OEM niedriger). 21 ist erprobt.", Kind.Number(10, 30, "", listOf(15, 21, 25))),
            aa("rxprio", "Priorität USB-Empfang", "Feste Priorität (SCHED_RR) des Empfangs-Threads, der Handy-Ton an den DSP gibt. Über prio legen, z. B. 22. Fehlt = aus.", Kind.Number(10, 40, "", listOf(20, 22, 25))),
            aa("cpu", "Kern-Aufteilung", "AA-Threads (Video, Ton, Empfang) auf einen Kern, HMI und Touch auf den anderen. Kontrolle: cpupin.log, crash.log '# cpu'.",
                Kind.Choice(opts("0" to "aus (VW)", "1" to "AA Kern 2", "2" to "AA Kern 1")), "0"),
            aa("vkeep", "Video im VW-Menü weiterlaufen", "Sekunden, die das Handy weiterstreamt, während ein VW-Menü vorne ist. Rückkehr zu AA ist dann sofort da statt ~0,4 s Neuaufbau. 0 = aus.", Kind.Number(0, 3600, "s", listOf(0, 60, 300, 900)), "0"),
            aa("vim", "Video während der Fahrt", "Ersetzt nur die Werte ans Handy (VW, Kombi, HMI sehen echte Werte). 2 = Fahrstatus frei, Gang P, Tempo/Gyro 0; GPS bleibt echt. Am Dongle video_in_motion AUS lassen.",
                Kind.Choice(opts("0" to "aus", "1" to "Fahrstatus", "2" to "+ Tempo 0", "3" to "+ GPS-Tempo 0")), "0"),
            sw("MCP_FAST", "Schneller Decoder (mcpfast)", "Decoder-Firmware mit EDMA-Fertigbit statt 2× Task_sleep(2); gemessen 6,7 → 3,5 ms je Bild. Wird früh beim Start flüchtig auf den IPU2 geladen. Log mcp.log."),
        )),
        Group("ton", "Ton", "aa.cfg: Navi-Ansagen, Systemton, Medien", "audio", listOf(
            aa("guidduck", "Musik bei Navi-Ansage leiser statt Pause", "Das Radio meldet dem Handy während einer Ansage nur 'kurz leiser' (CAN_DUCK); Spotify läuft leiser weiter. media.log 'G on'.", onOff(), "0"),
            aa("guid48", "Navi-Ansagen in 48 kHz", "Statt 16 kHz; braucht Protokoll 6.2.", onOff(), "0"),
            aa("sysaudio", "Eigener Systemton-Kanal", "Systemtöne des Handys (16 kHz) werden im Radio in laufende AA-Musik/Ansage gemischt. Aus = Handy mischt selbst. sysaudio.log.", onOff(), "0"),
            aa("vr_media", "Radio spielt bei Sprachbedienung weiter", "CAN_PLAY_NATIVE_MEDIA_DURING_VR in der Dienstliste.", onOff(), "0"),
            aa("media", "Medien-Infos vom Handy", "Titel, Interpret, Album und Cover für Kombi und HMI-Erweiterung (aamedia) nach /ramdisk/sdmods/media/. Wird für den AA-Titel im Kombi gebraucht.", onOff(), "0"),
        )),
        Group("dienste", "Dienste ans Handy", "aa.cfg: Radio, Fahrzeugwerte, App-Link", "services", listOf(
            aa("radio", "Radio in Android Auto", "Meldet den VW-Tuner als Radio-Dienst. 3 = Radio-API v2 (UKW, MW, Favoriten = VW-Speicher), 4 = wie 3, die Pfeile stimmen die Frequenz durch. Senderliste mods/config/radio.txt.",
                Kind.Choice(opts("0" to "aus", "1" to "nur loggen", "2" to "v1", "3" to "v2", "4" to "v2 + Frequenz")), "0"),
            aa("car", "Fahrzeugwerte ans Handy", "Feststellbremse, Reichweite, Außentemperatur, Licht aus der HMI-Erweiterung (aacar feed=1). Braucht gps=1. carsens.log.", onOff(), "0"),
            aa("fuel", "Kraftstoff (für Maps)", "Kraftstoffart in der Sensor-Liste.", Kind.Choice(opts("1" to "Benzin", "3" to "Diesel", "7" to "Autogas", "8" to "Erdgas", "10" to "Strom"))),
            aa("compass", "Kompass ans Handy", "Kurs aus dem GPS, nur in Fahrt. Braucht gps=1.", onOff(), "0"),
            aa("call_avail", "Telefonie übers Auto melden", "Sagt dem Handy, dass Telefonieren über das Auto geht.", onOff(), "0"),
            aa("link", "App-Link (AppConnect+)", "Nachrichten der App über den Steuerkanal annehmen (Tunnel über den Dongle). Ohne link geht nur WLAN direkt. aalink.log.", onOff(), "0"),
            aa("ping_to", "Ping-Timeout fürs Handy", "Länger = toleranter bei Funkaussetzern des Dongles.", Kind.Number(1000, 30000, "ms", listOf(5000, 8000, 15000))),
            aa("bye", "Akkustand + sauber trennen", "Handy-Akku nach /ramdisk/sdmods/aa_battery, beim Ausschalten ByeBye POWER_DOWN.", onOff(), "0"),
            aa("sdu", "Sensor-Dienst nachmelden (Test)", "Nach dem Verbindungsaufbau per ServiceDiscoveryUpdate. Bei Verbindungsabbrüchen ausschalten.", onOff(), "0"),
            aa("huui", "Design-Anfrage des Handys", "Videokanal 0x8011, die das VW-Programm nicht kennt: 1 mitschreiben, 2 zusätzlich leer bestätigen (aa6.log 'H').",
                Kind.Choice(opts("0" to "aus", "1" to "loggen", "2" to "bestätigen")), "0"),
            aa("cmedia", "Dienst 'Medien vom Auto'", "Meldet car_local_media beim Handy an und schreibt mit, was kommt (cmedia.log). Antwortet nicht, reine Beobachtung. Nur Dev, der Stabil-Bau schaltet ihn aus.", onOff(), "0", dev = true),
        )),
        Group("gps", "GPS und Karte", "aa.cfg: Position, Koppelnavigation", "gps", listOf(
            aa("gps", "Auto-Position (gps)", "Grundlage für gps_rate, gps_lead, compass, car und dr. Schreibt zusätzlich gps.log.", onOff(), "0"),
            aa("gps_rate", "Positionen pro Sekunde", "Zwischen zwei Radio-Meldungen wird mit Tempo und Kurs weitergerechnet (nur über 5 km/h). 0/1 = nur was das Radio liefert.", Kind.Number(0, 10, "/s", listOf(1, 2, 5, 10)), "0"),
            aa("gps_lead", "Position vorausrechnen", "Gleicht die Laufzeit bis zur Karte aus. Hinkt die Karte nach: größer; schießt sie beim Bremsen vor: kleiner.", Kind.Number(0, 2000, "ms", listOf(0, 300, 500, 800, 1200)), "0"),
            aa("dr", "Koppelnavigation", "Lenkwinkel und Tempo ans Handy (Tunnel, Parkhaus). 2 = Lenkwinkel gespiegelt.", Kind.Choice(opts("0" to "aus", "1" to "an", "2" to "gespiegelt")), "0"),
            aa("nav_back", "Karte bei Rückkehr zu AA holen", "Schickt einmal die Navi-Taste, wenn das Radio den Bildschirm an AA zurückgibt.", Kind.Choice(opts("0" to "aus", "1" to "bei Zielführung", "2" to "immer")), "0"),
        )),
        Group("touch", "Touch und Layout in AA", "aa.cfg: AA-6.x-Funktionen (Protokoll 6.2)", "touch", listOf(
            aa("touch", "Hängende Berührung abbrechen", "Wenn AA den Bildschirm verliert (VW-Popup, Rückfahrkamera): 1 CANCEL, 2 Loslassen.", Kind.Choice(opts("0" to "aus", "1" to "CANCEL", "2" to "Loslassen")), "0"),
            aa("touch_to", "Touch-Wächter", "Zusätzlich abbrechen, wenn ein Finger liegt und so lange kein Ereignis kam (300..10000 ms).", Kind.Number(300, 10000, "ms", listOf(2000, 4000))),
            aa("ui", "Layout ans Handy", "Sichere Fläche, Theme, ausgeblendete Elemente.", onOff(), "0"),
            aa("ui_upd", "Layout im Betrieb senden", "UpdateUiConfigRequest 0x8009; Antwort in aa6.log.", onOff(), "0"),
            aa("ui_t", "Rand oben", "Pixel (0..240), z. B. für eine VW-Leiste.", Kind.Number(0, 240, "px", listOf(0, 20, 40))),
            aa("ui_theme", "Theme", "", Kind.Choice(opts("0" to "automatisch", "1" to "hell", "2" to "dunkel"))),
            aa("ui_hide", "Statusleiste ausblenden", "Summe aus 1 Uhr, 2 Akku, 4 Empfang.", Kind.Choice(opts("0" to "alles zeigen", "1" to "Uhr aus", "3" to "Uhr+Akku aus", "7" to "alles aus"))),
            aa("myou", "Material-You-Farben", "", Kind.Choice(opts("0" to "aus", "2" to "Version 2", "3" to "Version 3"))),
        )),
        Group("verbindung", "App, WLAN und Bluetooth", "Schalter und aaapp/aawlan", "wifi", listOf(
            sw("WLAN_DIREKT", "WLAN direkt zur App", "aaappd v3 auf dem WLAN-Stack: die App spricht ohne Dongle-Tunnel mit dem Radio (Ports 7313/7315, Beacon 7314). wlan.log."),
            sw("WLAN_AUTO", "WLAN automatisch aushandeln", "Das Radio verbindet sich mit dem Hotspot der App (Zugangsdaten über den Tunnel, HMI aawlan). wlanap.log.", effect = Effect.HMI10),
            hmi(Store.AAWLAN, "role", "WLAN-Rolle auf Client umstellen", "Steht das Radio-WLAN auf Hotspot (AP), stellt aawlan es für WLAN_AUTO auf Client um. Aus = Rolle bleibt.", onOff(), "1"),
            sw("WLAN_NO_IGNITION", "WLAN/BT ohne Zündung", "Hält Klemme S in den PhoneServer-Daten (nur RAM). wlanign.log."),
            sw("BT_PERSIST", "Bluetooth-Kopplung sichern", "PersShell -f 3 min nach Start, nach AA/BT-Ereignissen und alle 10 min; gegen verlorene Kopplungen. btpers.log."),
            hmi(Store.AAAPP, "on", "AppConnect+-Anbindung (aaapp)", "Werte für die App (values.txt) und Befehle der App. Aus = Komponente ruht.", onOff(), "1"),
            hmi(Store.AAAPP, "rdk", "Reifendruck speichern aus der App", "Erlaubt den Befehl 'Reifendruck SET'.", onOff(), "1"),
            sw("ENABLE_SSH", "SSH (Dropbear)", "WLAN sofort, USB-Ethernet sobald eine Adresse da ist. ssh.log."),
        )),
        Group("kombi", "Kombi und MFA (aacar)", "Fahrzeugwerte, Telefonmenü, Lenkwinkel", "cluster", listOf(
            hmi(Store.AACAR, "show", "Fahrzeugwerte in der MFA", "Auf der Audio-Seite: immer oder abwechselnd mit dem normalen Audiotext.", Kind.Choice(opts("0" to "aus", "1" to "immer", "2" to "abwechselnd")), "0"),
            hmi(Store.AACAR, "alt_on", "Abwechselnd: Sekunden mit Werten", "", Kind.Number(1, 60, "s", listOf(4, 8, 12)), "8"),
            hmi(Store.AACAR, "alt_off", "Abwechselnd: Sekunden Audiotext", "", Kind.Number(1, 60, "s", listOf(2, 4, 8)), "4"),
            hmi(Store.AACAR, "rotate", "Sekunden je Seite", "Wenn mehrere Seiten (page1..page4) definiert sind.", Kind.Number(1, 60, "s", listOf(4, 6, 10)), "6"),
            hmi(Store.AACAR, "page1", "Seite 1 (MFA)", "Bis zu 4 Zeilen, getrennt durch |, Platzhalter wie {oil} {cool} {gbx} {volt} {out} {limit} {aabatt}.", Kind.Text(200)),
            hmi(Store.AACAR, "phone", "Werteliste im Kombi-Telefonmenü", "Statt der Favoriten (während eines Anrufs wieder die echten).", onOff(), "0"),
            hmi(Store.AACAR, "list1", "Telefonmenü-Liste", "Einträge getrennt durch |; '@msg' Nachrichten, '@queue' Playlist, '>N Name' öffnet listN.", Kind.Text(400)),
            hmi(Store.AACAR, "phone_ms", "Mindestabstand Listen-Update", "0 = höchstens 1× pro Sekunde bei Änderung.", Kind.Number(0, 60000, "ms", listOf(0, 1000, 3000))),
            hmi(Store.AACAR, "phone_home", "Zurück zur Hauptliste nach", "Sekunden nach der letzten Auswahl (0 = nie).", Kind.Number(0, 3600, "s", listOf(0, 60, 120))),
            hmi(Store.AACAR, "phone_in", "Liste im Kombi-Menü \"Anrufe\"", "Welche Anrufliste das Kombi für die Werteliste abfragt (aacar.log zeigt \"phone asked\").", Kind.Choice(opts("calls" to "Anrufe", "missed" to "verpasst", "dialed" to "gewählt", "received" to "angenommen")), "calls"),
            hmi(Store.AACAR, "phone_icon", "Symbol vor den Listeneinträgen", "", Kind.Choice(opts("0" to "keins", "1" to "verpasst (rot)", "2" to "angenommen", "3" to "gewählt")), "0"),
            hmi(Store.AACAR, "phone_net", "Telefon-Startseite: Zeile 1", "Statt Netzbetreiber; Platzhalter wie in den Seiten, leer = normal.", Kind.Text(60)),
            hmi(Store.AACAR, "phone_dev", "Telefon-Startseite: Zeile 2", "Statt Handyname; leer = normal.", Kind.Text(60)),
            hmi(Store.AACAR, "feed", "Fahrzeugwerte für AA bereitstellen", "Schreibt /ramdisk/sdmods/aa_car jede Sekunde (für aa.cfg car=1).", onOff(), "1"),
            hmi(Store.AACAR, "rvc", "Lenkwinkel für Rückfahrlinien", "Alle 40 ms bei Änderung nach /ramdisk/sdmods/rvc (für rvcdyn).", onOff(), "0"),
            hmi(Store.AACAR, "test", "MFA-Testbild", "Lineal zum Messen der Breite oder Zeichentest.", Kind.Choice(opts("0" to "aus", "1" to "Lineal", "2" to "Zeichen")), "0"),
        )),
        Group("navi", "Kombi-Navigation (aanav)", "AA-Pfeile im Kombi", "nav", listOf(
            hmi(Store.AANAV, "dir_cw", "Pfeilrichtung spiegeln", "Bestätigt richtig: aus (02.12.).", onOff(), "0"),
            hmi(Store.AANAV, "dir_offset", "Pfeilwinkel-Versatz", "Grad, die auf jeden Abbiegewinkel addiert werden (0 = keiner).", Kind.Number(-180, 180, "°", listOf(0, 90, -90)), "0"),
            hmi(Store.AANAV, "rht", "Rechtsverkehr", "", onOff(), "1"),
            hmi(Store.AANAV, "bargraph", "Entfernungsbalken", "", onOff()),
            hmi(Store.AANAV, "bargraph_m", "Balken ab", "", Kind.Number(50, 2000, "m", listOf(200, 300, 500))),
            hmi(Store.AANAV, "force_rg", "Zielführung aktiv melden", "Ohne Navi-Kartendaten zeigt das Kombi sonst einen Kompass.", onOff()),
            hmi(Store.AANAV, "force_info", "Navi-Info erzwingen", "", onOff()),
            hmi(Store.AANAV, "dest", "Entfernung/Restzeit zum Ziel", "", onOff()),
            hmi(Store.AANAV, "leave", "Navi-Seite nach Zielende verlassen", "", onOff()),
            hmi(Store.AANAV, "leave_ms", "Verlassen nach", "", Kind.Number(500, 10000, "ms", listOf(1000, 2000, 5000)), "2000"),
            hmi(Store.AANAV, "resend", "Pfeil regelmäßig neu senden", "", onOff()),
            hmi(Store.AANAV, "resend_ms", "Neu senden alle", "", Kind.Number(500, 30000, "ms", listOf(2000, 3000, 5000))),
            hmi(Store.AANAV, "predict", "Entfernung herunterzählen", "Zwischen den AA-Meldungen mit GPS-Tempo.", onOff()),
            hmi(Store.AANAV, "predict_lead_ms", "Vorlauf", "", Kind.Number(0, 5000, "ms", listOf(0, 500, 1000))),
            hmi(Store.AANAV, "rb_guess", "Kreisverkehr: Richtung raten", "Aus = neutrales Symbol + Ausfahrtnummer.", onOff()),
            hmi(Store.AANAV, "rb_text", "Kreisverkehr: Ausfahrt als Text", "", onOff()),
            hmi(Store.AANAV, "test", "Pfeiltest", "1 dreht alle 4 s um 45°, 2 zeigt alle Symbole.", Kind.Choice(opts("0" to "aus", "1" to "drehen", "2" to "alle Symbole")), "0"),
        )),
        Group("tasten", "Tasten und Touch (aakeys, aatouch)", "Umbelegung, Klickton, ABT", "keys", listOf(
            hmi(Store.AAKEYS, "remap", "Tasten-Umbelegung", "Regeln x:<Taste> = Aktion in aakeys.cfg (MEDIA, PHONE, RADIO, CAR, SOUND, Lenkrad). Aus = nur Logger.", onOff()),
            hmi(Store.AAKEYS, "long", "Lang drücken = VW-Funktion", "Langer Druck auf eine umbelegte Taste löst die Original-Funktion aus.", onOff()),
            hmi(Store.AAKEYS, "voice_delay", "Verzögerung Sprachtaste", "", Kind.Number(0, 2000, "ms", listOf(200, 400, 800))),
            hmi(Store.AATOUCH, "beep", "Klickton bei Berührung in AA", "VW-Touchton bei jeder Berührung in Android Auto.", onOff()),
            hmi(Store.AATOUCH, "beep_tone", "Klickton-Art", "", Kind.Number(0, 20, "", listOf(1, 4))),
            hmi(Store.AATOUCH, "beep_ms", "Klickton-Sperre", "Mindestabstand zweier Töne.", Kind.Number(0, 1000, "ms", listOf(50, 80, 150))),
            hmi(Store.AATOUCH, "abt", "ABT-Anpassung bei AA", "Touch-Auswertung (ABT) während AA schneller: Drag- und Klickzeiten unten.", onOff()),
            hmi(Store.AATOUCH, "drag_pct", "Drag-Schritt", "", Kind.Choice(opts("100" to "100 %", "50" to "50 %", "25" to "25 %"))),
            hmi(Store.AATOUCH, "mclick_pct", "Mehrfachklick-Zeit", "", Kind.Choice(opts("100" to "100 %", "50" to "50 %", "25" to "25 %"))),
            hmi(Store.AATOUCH, "click_pct", "Klick-Zeit", "", Kind.Choice(opts("100" to "100 %", "50" to "50 %", "25" to "25 %"))),
        )),
        Group("notif", "Benachrichtigungen und AA-Apps", "aanotif, aasound, aasetup", "notif", listOf(
            hmi(Store.AANOTIF, "on", "Benachrichtigungen in der MFA", "Nachrichten und Playlist aus AppConnect+.", onOff()),
            hmi(Store.AANOTIF, "popup", "Als Popup zeigen", "", onOff()),
            hmi(Store.AANOTIF, "popup_s", "Popup-Dauer", "", Kind.Choice(opts("4" to "4 s", "8" to "8 s", "15" to "15 s"))),
            hmi(Store.AANOTIF, "lines", "Zeilen", "", Kind.Number(1, 8, "", listOf(2, 3, 4))),
            hmi(Store.AANOTIF, "width", "Zeilenumbruch", "0 = automatisch.", Kind.Choice(opts("0" to "auto", "20" to "20", "24" to "24", "30" to "30"))),
            hmi(Store.AANOTIF, "app", "App-Name zeigen", "", onOff()),
            hmi(Store.AANOTIF, "max_age_s", "Höchstalter", "Ältere Meldungen werden nicht mehr gezeigt.", Kind.Number(10, 3600, "s", listOf(60, 120, 300))),
            hmi(Store.AASOUND, "on", "Sound-Menü für die App", "aasound liefert die VW-Soundwerte an AppConnect+.", onOff()),
            hmi(Store.AASOUND, "set", "Sound aus der App ändern", "", onOff()),
            hmi(Store.AASETUP, "on", "Fahrzeug-Einstellungen für die App", "aasetup liefert das VW-Fahrzeugmenü an AppConnect+.", onOff()),
            hmi(Store.AASETUP, "set", "Fahrzeug-Einstellungen aus der App ändern", "", onOff()),
        )),
        Group("rvc", "Rückfahrkamera-Linien (rvcdyn)", "Dynamische Linien über dem Kamerabild", "camera", listOf(
            hmi(Store.RVCDYN, "enable", "Dynamische Linien", "Dienst beim Radiostart, sichtbar sobald die HMI den Rückwärtsgang meldet.", onOff(), "1"),
            hmi(Store.RVCDYN, "sign", "Lenkrichtung", "-1 richtig laut Testfahrt 04.12.", Kind.Choice(opts("1" to "normal", "-1" to "gespiegelt"))),
            hmi(Store.RVCDYN, "smooth_ms", "Glättung", "Zeitkonstante; 0 = Linien springen.", Kind.Number(0, 2000, "ms", listOf(0, 100, 150, 250))),
            hmi(Store.RVCDYN, "ratio", "Lenkübersetzung", "Lenkrad:Rad, ca. 15.", Kind.Number(5, 30, "", listOf(14, 15, 16))),
            hmi(Store.RVCDYN, "line_w", "Linienbreite", "", Kind.Number(1, 20, "px", listOf(3, 5, 8))),
            hmi(Store.RVCDYN, "ticks", "Querstriche", "", onOff()),
            hmi(Store.RVCDYN, "color", "Farbe (AARRGGBB)", "Hex, z. B. E6FFD200 = gelb.", Kind.Text(8)),
            hmi(Store.RVCDYN, "wheelbase", "Radstand (m)", "Golf 7: 2.637.", Kind.Text(8)),
            hmi(Store.RVCDYN, "overhang", "Hinterachse bis Stoßfänger (m)", "", Kind.Text(8)),
            hmi(Store.RVCDYN, "path_len", "Gezeichnete Spurlänge (m)", "", Kind.Text(8)),
            hmi(Store.RVCDYN, "cal", "Kalibrierpunkte (px)", "links_nah x,y, links_fern x,y, rechts_nah x,y, rechts_fern x,y der eingebrannten grünen Linien (800×480).", Kind.Text(60)),
            hmi(Store.RVCDYN, "half_w", "Halbe Breite der grünen Linien (m)", "", Kind.Text(8)),
            hmi(Store.RVCDYN, "y_near", "Abstand nahe Linie (m)", "Hinter dem Stoßfänger.", Kind.Text(8)),
            hmi(Store.RVCDYN, "y_far", "Abstand ferne Linie (m)", "", Kind.Text(8)),
        )),
        Group("cp", "CarPlay", "cp.cfg und Schalter", "carplay", listOf(
            sw("ENABLE_CP", "CarPlay-Mods", "Lädt beim CarPlay-Start die Dateien aus mods/bin/cp (braucht den CarPlay-Starter).", effect = Effect.CP),
            hmi(Store.CP, "fps", "Bildrate", "60 nutzt CarPlay.CP60.", Kind.Choice(opts("30" to "30 fps", "60" to "60 fps")), "30"),
            hmi(Store.CP, "video", "CP1-Bildweg", "Alle folgenden Werte wirken nur mit CP1.", onOff()),
            hmi(Store.CP, "vsync", "Auf Bildwechsel warten", "Bei CarPlay blockiert vsync=1 jedes Bild bis 16,7 ms den Empfang.", onOff(), "1"),
            hmi(Store.CP, "buffers", "Bildpuffer", "", Kind.Choice(opts("2" to "2", "3" to "3")), "2"),
            hmi(Store.CP, "copy", "Bildkopie", "", Kind.Choice(opts("0" to "memcpy", "3" to "NEON"))),
            hmi(Store.CP, "prio", "Priorität Bild-Thread", "10..40 (Radio 13).", Kind.Number(10, 40, "", listOf(13, 21))),
            hmi(Store.CP, "rxprio", "Audio/Zeitabgleich anheben", "Mit prio über 13 immer an.", onOff()),
        )),
        Group("hmi", "HMI-Erweiterung", "Komponenten einzeln an/aus, Aktualisierung", "extension", listOf(
            comp("aamedia", "aamedia: AA-Titel im Kombi", "Titel/Interpret der AA-Wiedergabe in der MFA."),
            comp("aanav", "aanav: AA-Pfeile im Kombi", ""),
            comp("aacar", "aacar: Fahrzeugwerte, MFA, Telefonmenü", ""),
            comp("aakeys", "aakeys: Tasten-Umbelegung", ""),
            comp("aatouch", "aatouch: Touch/Klickton", ""),
            comp("aaradio", "aaradio: VW-Tuner für AA-Radio", ""),
            comp("aasound", "aasound: Sound für die App", ""),
            comp("aasetup", "aasetup: Fahrzeugmenü für die App", ""),
            comp("aanotif", "aanotif: Benachrichtigungen", ""),
            comp("aawlan", "aawlan: WLAN-Aushandlung", ""),
            comp("aaapp", "aaapp: Anbindung AppConnect+", "Aus = App bekommt keine Fahrzeugwerte und kann nichts schalten."),
            comp("aareboot", "aareboot: Neustart aus der App", "Aus = 'Radio neu starten' in der App geht nicht mehr."),
            sw("AARADIO_NO_RECLAIM", "Tuner nach AA-Start nicht zurückholen", "aaradio holt sonst den VW-Tuner zurück, wenn AA ihn beim Sitzungsstart genommen hat.", effect = Effect.NOW),
            sw("HMI_NO_AUTOUPDATE", "Keine automatische HMI-Aktualisierung", "Sonst installiert boot.sh das Karten-Jar neu, wenn es vom installierten abweicht."),
            sw("AUTO_REBOOT", "Nach HMI-Installation automatisch neu starten", "Einmal, mit Schleifenschutz (reboot.log)."),
        )),
        Group("install", "Einmalige Installationen", "Laufen beim nächsten Radiostart, danach .done/.failed", "install", listOf(
            once("INSTALL_HMI_EXT", "HMI-Erweiterung installieren", "Ändert zwei Nicht-AP-Dateien im VW-HMI (Sicherung in jar/oem). Danach noch ein Neustart."),
            once("UNINSTALL_HMI_EXT", "HMI-Erweiterung entfernen", "OEM-Dateien zurück."),
            once("INSTALL_STARTER", "AA-Starter installieren/aktualisieren", "Starter v8 in /extbin (lädt AA von der Karte, AA_PROTO im RAM)."),
            once("INSTALL_CP_STARTER", "CarPlay-Starter installieren", ""),
            once("UNINSTALL_CP_STARTER", "CarPlay-Starter entfernen", "OEM-CarPlay zurück."),
            once("INSTALL_MENU", "GEM-Menü AA-Mods einrichten", "Link in /extbin/apps/GEM und GEM_PROD."),
            once("UNINSTALL_MENU", "GEM-Menü entfernen", ""),
        )),
        Group("logs", "Protokolle (nur Dev)", "Logger; der Stabil-Bau schaltet alle aus", "logs", listOf(
            sw("DIAG", "Diagnose-Logger", "Start-Schnappschuss, sloginfo alle 5 s, Monitor alle 10 s (b<N>-*, sysinfo.log).", dev = true),
            sw("WATCH", "AA-Wächter", "Alle 30 s neue AA-Fehler, PID-Wechsel, Cores, Speicher (watch.log).", dev = true),
            sw("DUMPER", "Core-Dumps", "Abgestürzte Programme nach mods/log.", dev = true),
            sw("MCP_LOG", "Decoder-Log", "MCPUtility -log -get (mcplog.log).", dev = true),
            sw("GST_PROBE", "GStreamer-Probe", "240 s nach dem Start einmal messen (gst.log).", dev = true),
            aa("profile", "Profil (profile.log)", "Jede Sekunde Bilder, Zeiten, H.264-Strom.", onOff(), "0", dev = true),
            aa("navtrace", "Navi-Trace (nav.log)", "Achtung: aanav (Pfeile im Kombi) braucht navtrace=1.", Kind.Choice(opts("0" to "aus", "1" to "an", "2" to "ohne Start")), "0", dev = true),
            aa("phonetrace", "Telefon-Trace (phone.log)", "Nur Status, Dauer, Längen; keine Nummern.", onOff(), "0", dev = true),
            aa("bt", "Bluetooth/Kanäle (bt.log)", "", onOff(), "0", dev = true),
            aa("trace", "Protokoll-Mitschnitt (aatrace.log)", "Jede Nachricht jedes Kanals (gekürzt).", onOff(), "0", dev = true),
            aa("jitter", "Ruckel-Messung (jitter.log)", "Je Bild Zeitstempel und Ankunft, 2–3 KB/s.", onOff(), "0", dev = true),
            aa("tlat", "Touch-Rundlauf (tlat.log)", "", onOff(), "0", dev = true),
            aa("plat", "Ping-Laufzeit (plat.log)", "Radio ↔ Handy ohne Rendern.", onOff(), "0", dev = true),
            aa("logbuf", "Logs über RAM-Puffer", "128 KB Ring + eigener Schreib-Thread; eine langsame Karte bremst Ton und Bild nicht. Kein Logger, bleibt im Stabil-Bau an.", onOff(), "0"),
            hmi(Store.AACAR, "log", "aacar.log", "Rohwerte bei Änderung.", onOff(), dev = true),
            hmi(Store.AACAR, "log_ms", "aacar.log: Mindestabstand", "", Kind.Number(0, 600000, "ms", listOf(1000, 10000, 60000)), dev = true),
            hmi(Store.AAKEYS, "log", "aakeys.log", "", onOff(), dev = true),
            hmi(Store.AATOUCH, "log", "aatouch.log", "", onOff(), dev = true),
            hmi(Store.AANOTIF, "log", "aanotif (hmi-ext.log)", "2 = ausführlich.", Kind.Choice(opts("0" to "aus", "1" to "an", "2" to "ausführlich")), dev = true),
            hmi(Store.AASOUND, "log", "aasound (hmi-ext.log)", "", onOff(), dev = true),
            hmi(Store.AASETUP, "log", "aasetup (hmi-ext.log)", "", onOff(), dev = true),
            hmi(Store.AAAPP, "log", "aaapp (hmi-ext.log)", "", onOff(), dev = true),
            hmi(Store.CP, "profile", "CarPlay-Profil (cp-profile.log)", "", onOff(), dev = true),
        )),
    )

    val ALL: List<Setting> get() = GROUPS.flatMap { it.items }

    fun byId(id: String): Setting? = ALL.firstOrNull { it.id == id }

    /** Anzeigetext eines Werts ("" = Standard). */
    fun label(s: Setting, v: String?): String {
        if (v == null) return "unbekannt"
        val k = s.kind
        val eff = v.ifEmpty { s.def }
        return when (k) {
            is Kind.Toggle -> if (eff.isEmpty()) "Standard" else if (eff == k.on) "an" else "aus"
            is Kind.Choice -> k.options.firstOrNull { it.value == eff }?.label ?: eff.ifEmpty { "Standard" }
            is Kind.Number -> if (eff.isEmpty()) "Standard" else eff + (if (k.unit.isNotEmpty()) " " + k.unit else "")
            is Kind.Text -> v.ifEmpty { "(leer)" }
            is Kind.Preset -> k.options.firstOrNull { it.first.value == v }?.first?.label ?: "eigene"
            Kind.Once -> v
        }
    }

    /** Eingabe prüfen; null = gültig, sonst Grund. */
    fun validate(s: Setting, v: String): String? = when (val k = s.kind) {
        is Kind.Number -> {
            val n = v.toIntOrNull()
            if (n == null) "keine Zahl" else if (n < k.min || n > k.max) "erlaubt ${k.min}..${k.max}" else null
        }
        is Kind.Text -> if (v.length > k.maxLen) "höchstens ${k.maxLen} Zeichen" else if (v.contains('\n') || v.contains('#')) "kein Zeilenumbruch und kein #" else null
        is Kind.Choice -> if (k.options.any { it.value == v }) null else "ungültige Auswahl"
        is Kind.Toggle -> if (v == k.on || v == k.off) null else "nur ${k.on}/${k.off}"
        else -> null
    }

    /** Kennung aus aa.cfg-Werten (hu_model). */
    fun identOf(huModel: String?): String? = when {
        huModel == null -> null
        huModel == "Desktop Head Unit" -> GOOGLE
        huModel.isEmpty() -> RADIO
        else -> "eigene"
    }
}
