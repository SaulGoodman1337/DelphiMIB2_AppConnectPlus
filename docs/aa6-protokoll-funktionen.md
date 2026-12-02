# Android Auto Protokoll 6.x: alle Funktionen und was davon auf dem MIB2 Delphi sinnvoll ist

Stand 2026-12-02. Quelle der Feldnamen: `aa6-protos/aa-proxy-rs-protos.proto` und
`aa6-protos/FIELDS.md` (Projektdateien), dazu die Gerätelogs vom 2026-12-01
(RC33 bis RC35, Pixel 8 Pro über aa-proxy, Handy meldet Version 6.1).

Legende Status:

- **läuft** = auf dem Gerät bestätigt
- **gebaut** = im RC enthalten, vom Handy angenommen, Wirkung noch nicht sichtbar oder nicht geprüft
- **offen** = noch nicht gebaut
- **geht nicht** = scheitert an Hardware oder am Handy

Wichtig zum Verständnis: Die VW-Bibliothek spricht Protokoll 1.3. Eine höhere
Versionsnummer schaltet nichts frei. Jede Funktion muss als eigenes Modul in
das AndroidAuto-Programm gebaut werden (`release/rcNN-*`).

## 1. Dienste in der Dienstliste (Service, Felder 2 bis 16)

| Feld | Dienst | Was es ist | Status | Bewertung für dieses Radio |
|---|---|---|---|---|
| 2 | sensor_source_service | Fahrzeugdaten ans Handy | läuft (VW: Ort, Tempo, Gang, Nacht, Fahrstatus, Gyro, GPS-Satelliten) | Erweiterbar, siehe Abschnitt 4 |
| 3 | media_sink_service | Video und Audio vom Handy | läuft (Video 800x480 H.264 60 fps, Medien 48 kHz Stereo, Ansagen 48 kHz seit RC31) | Siehe Abschnitt 2 und 3 |
| 4 | input_source_service | Touch und Tasten | läuft, Touch-Abbruch seit RC31 | Drehregler und Lenkradtasten erweiterbar (Abschnitt 5) |
| 5 | media_source_service | Mikrofon | läuft (16 kHz Mono) | Mehr bietet das Protokoll nicht |
| 6 | bluetooth_service | BT-Kopplung über AA | läuft, Logger RC29 | fertig |
| 7 | radio_service | Autoradio in AA bedienen | gebaut (RC32/RC34), Handy öffnet den Kanal, schickt nichts | Handy spricht vermutlich Radio v2 (0x801A bis 0x8023), Aufbau unbekannt. Braucht Mitschnitt |
| 8 | navigation_status_service | Abbiegehinweise ans Kombi | läuft (RC21/RC30, Pfeile im MFA) | fertig |
| 9 | media_playback_service | Titel, Cover, Position | läuft (RC20) | fertig |
| 10 | phone_status_service | Anrufstatus, Signal | läuft (RC11) | fertig |
| 11 | media_browser_service | Medienliste des Handys im Kombi blättern | offen | Sinnvoll: Playlist im MFA mit Lenkradtasten. Mittlerer Aufwand |
| 12 | vendor_extension_service | Herstellerkanal (VW exlap) | läuft (OEM) | nichts zu tun |
| 13 | generic_notification_service | Handy-Benachrichtigungen ans Auto | offen | Sinnvoll: WhatsApp/SMS-Hinweis als Text im MFA. Mittlerer Aufwand |
| 14 | wifi_projection_service | Kabelloses AA | geht nicht | BT-Modul bietet kein RFCOMM, erledigt über aa-proxy |
| 16 | car_local_media_service | USB/SD-Medien des Autos in AA | gebaut (RC33/RC34), Kanal offen, Handy schickt nichts | Keine Nachricht öffentlich bekannt. Braucht Mitschnitt |

## 2. Video und Oberfläche

| Funktion | Status | Bewertung |
|---|---|---|
| Auflösung bis 4K, Hochformat | geht nicht | Panel hat 800x480 |
| H.265, VP9, AV1 | geht nicht | Hardware-Decoder kann nur H.264 und MPEG-4 |
| 60 fps | läuft | fertig |
| UiConfig: Ränder, content_insets, Theme hell/dunkel (Feld 11) | gebaut (RC31), vom Handy angenommen | Wirkung nur sichtbar mit Rand ungleich 0 oder festem Theme |
| UpdateUiConfigRequest 0x8009 (Layout im Betrieb ändern) | offen | Kleiner Aufwand, nützt nur zusammen mit Rändern |
| session_configuration: Uhr, Signal, Akku ausblenden | gebaut (ui_hide) | Geschmackssache |
| Material You / neues Design | gebaut (myou), keine sichtbare Änderung | Das Design zeichnet das Handy selbst. Das Handy schickt dazu 0x8011 (731 Bytes), siehe unten |
| UpdateHuUiConfigRequest 0x8011 / Response 0x8012 | RC35 schreibt mit und bestätigt leer | Inhalt unbekannt. Erst der Mitschnitt zeigt, was das Handy vom Radio will |
| MediaOptions 0x8014, MediaStats 0x8013 | offen | Nur Statistik, kein Nutzen |
| Integrated Overlay 0x800D bis 0x8010 | offen | Für Radios, die eigene Bedienelemente über AA legen. Hier kein Nutzen |
| CriticalUiNotification 0x8015 | offen | Unbekannter Nutzen, wird mitgeschrieben |
| Zweites Display (Kombi als Video, display_type CLUSTER) | geht nicht | Analoges Kombi ohne Videoeingang |
| VideoFocus, initial_content_keycode | läuft (OEM) | fertig |

## 3. Audio

| Funktion | Status | Bewertung |
|---|---|---|
| Medien-Ton 48 kHz, 16 Bit, Stereo, PCM | läuft (OEM) | Das ist das Maximum des Protokolls. Unkomprimiert, mehr Qualität gibt es nicht |
| AAC-LC statt PCM | offen | Wäre verlustbehaftet, also schlechter. Nur für kabellos gedacht |
| Navi-Ansagen 48 kHz statt 16 kHz | gebaut (RC31), vom Handy angenommen | Hörbar klarere Ansagen und Assistent |
| System-Töne als eigener Kanal (AUDIO_STREAM_SYSTEM_AUDIO) | offen | Sinnvoll: Tastentöne und Hinweise mischen sich dann sauber, statt die Musik zu unterbrechen. Mittlerer Aufwand, braucht einen zweiten VW-Audioweg |
| Telefon-Ton über AA (AUDIO_STREAM_TELEPHONY) | zurückgestellt | Telefonie läuft über Bluetooth |
| Mikrofon 16 kHz Mono | läuft | Maximum des Protokolls |
| AudioUnderflowNotification 0x800B | offen | Nur Diagnose, kommt ins Logging |
| CAN_PLAY_NATIVE_MEDIA_DURING_VR | offen | Sinnvoll: Radio läuft leise weiter, während der Assistent zuhört. Ein Bit in session_configuration, kleiner Aufwand |

Antwort auf "lässt sich die allgemeine Audioqualität anheben": Auf der
Protokollseite nein, Musik kommt schon mit 48 kHz, 16 Bit Stereo unkomprimiert
an. Was noch bleibt, liegt hinter AA im VW-Audioweg (Klangeinstellungen,
Lautstärkeanpassung, Verstärker) und beim Handy (Streaming-Qualität der App).

## 4. Sensoren (Auto ans Handy)

VW meldet heute: Ort (1), Tempo (3), Gang (8), Nachtmodus (10), Fahrstatus (13),
Gyro (20), GPS-Satelliten (21).

| Sensor | Nutzen in AA | Bewertung |
|---|---|---|
| Kompass (2) | Kartenausrichtung im Stand | Sinnvoll, Wert liegt im Auto vor |
| Drehzahl (4), Kilometerstand (5) | kaum genutzt | gering |
| Tank (6) mit Reichweite | Maps warnt bei wenig Reichweite, Tankstellen-Vorschlag | Sinnvoll, Werte liegen per aacar vor |
| Feststellbremse (7) | Tastatur im Stand freigeben | Sinnvoll: volle Tastatur, wenn die Handbremse angezogen ist |
| Umgebung (11): Außentemperatur, Luftdruck | Anzeige in AA-Statusleiste, Glättehinweis | Sinnvoll, kleiner Aufwand |
| Klima (12), Türen (16), Licht (17), Reifendruck (18) | von Apps kaum genutzt | gering |
| Dead Reckoning (14), Beschleunigung (19) | genauere Position im Tunnel | Sinnvoll, Raddrehzahl und Lenkwinkel liegen vor. Größerer Aufwand |
| Mautkarte (22), Energiemodell (23), Anhänger (24) | E-Auto und Maut | kein Nutzen hier |
| Kraftstoffart und Ladestecker (Felder 3, 4) | Maps zeigt passende Tankstellen | Sinnvoll, zwei feste Werte |

Nachtrag 2026-12-02 (RC38): Das Handy abonniert vom Auto nur Ort (1), Gang (8),
Nachtmodus (10), Fahrstatus (13) und Satelliten (21), nicht Tempo und Gyro. Es
nutzt die Auto-Position (etwa 1 Meldung pro Sekunde), deshalb hinkt die Karte
nach. RC38 sendet mit `gps_rate` Zwischenpositionen (2 bis 10 pro Sekunde) und rechnet
mit `gps_lead` voraus, `phone_gps` blendet die
Auto-Position zum Vergleich aus (`release/rc38-aa6g/README-DE.md`).

## 5. Eingabe

| Funktion | Status | Bewertung |
|---|---|---|
| Multitouch, Touch-Abbruch (CANCEL) | läuft (RC31) | fertig |
| Tasten (keycodes_supported), KeyBinding | läuft (OEM) | Lenkradtasten erweiterbar über aakeys |
| Drehregler als Fokus-Steuerung (rotary) | läuft (OEM-Tasten) | fertig |
| Touchpad | geht nicht | keine Hardware |
| InputFeedback 0x8004 (Handy meldet Klick-Rückmeldung) | offen | Sinnvoll: Tastenton oder kurzer Piep bei Auswahl. Kleiner Aufwand |

## 6. Steuerkanal

| Nachricht | Status | Bewertung |
|---|---|---|
| Ping-Konfiguration (ConnectionConfiguration) | offen | Sinnvoll für aa-proxy: längere Timeouts gegen Abbrüche bei schwachem WLAN. Kleiner Aufwand |
| ByeBye mit Grund POWER_DOWN (7) | gebaut (RC31/RC33) | Sauberes Trennen bei Zündung aus |
| BatteryStatusNotification (23) | gebaut, Handy hat bisher nichts geschickt | Akkustand im MFA, sobald das Handy sendet |
| VoiceSessionNotification (17) | läuft (OEM) | fertig |
| CallAvailabilityStatus (24) | offen | Auto sagt dem Handy, ob Telefonie über das Auto geht. Kleiner Aufwand, Nutzen unklar |
| CarConnectedDevices (20/21), UserSwitch (22/25) | offen | Handy-Wechsel aus AA heraus. Mit aa-proxy kein Nutzen |
| ServiceDiscoveryUpdate (26) | offen | Dienste im Betrieb nachmelden. Nützlich für Radio/Medien, sobald deren Aufbau bekannt ist |
| display_name (Feld 14) | offen | Name des Autos in AA, zum Beispiel "Golf". Ein Feld, kleiner Aufwand |
| HeadUnitInfo (Feld 17) | läuft (Kennung "Desktop Head Unit" für private Apps) | fertig |
| driver_position | läuft (OEM) | fertig |

## 7. Vorschlag für die nächsten Schritte

Nach Nutzen und Aufwand sortiert:

1. Vollständiger Protokoll-Mitschnitt (RC36, `trace=1`), damit Radio v2,
   Medien vom Auto und die Design-Anfrage 0x8011 in einem Test geklärt sind.
2. Feststellbremse, Tankstand mit Reichweite, Außentemperatur, Kraftstoffart
   als Sensoren.
3. Radio läuft weiter während Sprachbedienung (CAN_PLAY_NATIVE_MEDIA_DURING_VR)
   und Name des Autos (display_name).
4. Ping-Zeiten für aa-proxy.
5. Benachrichtigungen im MFA (generic_notification_service).
6. Playlist im MFA (media_browser_service).
7. System-Töne als eigener Audiokanal.
