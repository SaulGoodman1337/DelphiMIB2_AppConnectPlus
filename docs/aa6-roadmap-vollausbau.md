# Roadmap: volles AA-6.x-Feature-Set auf dem MIB2 Delphi

Stand 2026-12-02. Anlass: Daniel will das volle Feature-Set und fragt, ob man
die VW-Bibliothek dafür anpassen kann. Ergänzt `docs/aa6-protokoll-funktionen.md`
(Liste aller Funktionen) um den Bauplan. Reihenfolge = Reihenfolge der Umsetzung.

## 1. Kurzantwort

Ja. Die Bibliothek muss dafür nicht ersetzt werden, und das meiste steckt schon
in ihr. Geprüft an `libautoreceiver.so.1` (Variante v62, exportierte Symbole):

| In der Bibliothek vorhanden | Von VWs AndroidAuto genutzt |
|---|---|
| `SensorSource::report*` für 22 Sensoren (Compass, ParkingBrake, Fuel, Environment, DeadReckoning, Accelerometer, Rpm, Odometer, Hvac, Door, Light, TirePressure, Passenger, Diagnostics ...) | nur Location, Speed, Gear, NightMode, DrivingStatus, Gyroscope, GpsSatellite |
| `AudioSink` als allgemeine Klasse (Stream-Typ ist ein Parameter) | zwei Instanzen: Medien und Ansagen |
| `MediaBrowserEndpoint` / `MediaBrowserService` | nicht angelegt |
| `NotificationEndpoint` / `GenericNotificationService` | nicht angelegt |
| `RadioEndpoint` / `RadioService` (33 Methoden, Radio v1) | nicht angelegt (RC32/RC34 legen ihn an) |
| `InputSource::handleInputFeedback`, `reportKey`, `reportRelative`, `reportAbsolute` | Touch und Tasten |
| `Controller::setAudioFocus`, `setNavigationFocus`, `sendByeByeRequest` | ja |

Die Grenze ist also nicht die Bibliothek (Protokoll 1.3 plus Versions-Patch),
sondern dass VWs Programm die Teile nicht anlegt und nicht füttert. Genau das
macht unser Code im AndroidAuto-Programm (ARM-Blob ab 0x200000):

1. **Dienstliste umschreiben** (`six_sdr`): neue Felder und Dienste melden.
2. **Eigene Endpunkte anmelden** (Diensttabelle GalReceiver+0x100, ids ab 9):
   so laufen radio (RC32) und cmedia (RC33).
3. **vtable-Kopien** auf vorhandenen Endpunkten (routeMessage): Nachrichten, die
   1.3 nicht kennt, selbst annehmen (RC35 0x8011, RC36 Trace).
4. **Direkt senden** über `MessageRouter::queueOutgoing` bzw. die
   `report*`-Funktionen der Bibliothek (RC38 GPS, Navi-Taste).
5. **Fahrzeugdaten** kommen aus der HMI-Erweiterung (Java, DSI) über eine Datei
   in /ramdisk, weil das AndroidAuto-Programm selbst keinen DSI-Zugang hat.

Der AP-Schutz steht dem nicht im Weg: AndroidAuto, die Bibliothek im RAM, der
Starter und die HMI-Erweiterung liegen außerhalb der elf geprüften Dateien.

## 2. Stufen

### Stufe 1: nur Dienstliste und Steuerkanal (klein, RC39)

| Punkt | Bau | Offen |
|---|---|---|
| ui_hide (Uhr, Signal, Akku) | schon gebaut, im Paket einschalten | Geschmack, bleibt Schalter |
| Ränder/Theme sichtbar (13) | schon gebaut, Menü | nur mit Wert ungleich 0 sichtbar |
| UpdateUiConfigRequest 0x8009 | Nachricht auf dem Videokanal senden, wenn im Menü ein ui-Wert geändert wird | Antwort des Handys unbekannt, Trace |
| CallAvailabilityStatus (24) | eine Steuernachricht nach dem Verbindungsaufbau | Wirkung unbekannt |
| ServiceDiscoveryUpdate (26) | Steuernachricht mit einem Service; Baustein für Radio/Medien | Handy-Verhalten unbekannt |
| Diagnose (AudioUnderflow 0x800B, MediaStats 0x8013, CriticalUi 0x8015) | werden vom Trace schon mitgeschrieben, dazu Klartext-Zeilen | nur Logging |

### Stufe 2: Sensoren (klein bis mittel, RC39/RC40)

Bau je Sensor gleich: Typ in die Dienstliste (SensorSourceService Feld 1),
Wert aus der HMI-Erweiterung (aacar, Datei /ramdisk/sdmods/aa_car), eigener
Takt im Blob ruft `SensorSource::report*`. Der GPS-Thread aus RC38 ist die
Vorlage.

| Sensor | Quelle im Auto | Bemerkung |
|---|---|---|
| Feststellbremse (7) | DSI CarKombi/Fahrwerk | gibt die volle Tastatur im Stand frei |
| Tank und Reichweite (6) | DSI (aacar hat die Werte) | |
| Außentemperatur (11) | DSI | |
| Kompass (2) | Kurs aus dem GPS-Fix (liegt im Blob schon vor) | ohne HMI-Teil baubar |
| Tempo (3), Gyro (20) | meldet VW, das Handy abonniert sie nicht | nichts zu tun |
| Dead Reckoning (14), Beschleunigung (19) | Raddrehzahl, Lenkwinkel über DSI/CAN | größerer Aufwand, erst nach GPS-Test RC38 |
| Drehzahl, Kilometer, Türen, Licht, Reifendruck, Klima | DSI | einfach, Nutzen in Apps gering, kommen im Paket mit |

Abhängigkeit: Der Java-Teil muss auf Branch czywk7 gebaut werden (ein Jar).

### Stufe 3: neue Kanäle mit vorhandenem Bibliothekscode (mittel, RC40 bis RC42)

| Dienst | Bau | Ausgabe |
|---|---|---|
| generic_notification_service (13) | `NotificationEndpoint` anlegen und anmelden wie radio.c, Text nach /ramdisk | MFA-Text über hmi-ext |
| media_browser_service (11) | `MediaBrowserEndpoint` anlegen, Liste nach /ramdisk, Auswahl zurück | MFA-Liste, Lenkradtasten über hmi-ext |
| InputFeedback 0x8004 | `handleInputFeedback` abgreifen | Piep über vorhandenen Ton-Weg (siehe Stufe 4) |
| Akkustand (23) | gebaut | MFA (aabatt) |
| Radio in AA (18), Medien vom Auto (19), Design 0x8011 (15) | Kanäle stehen, Handy schweigt bzw. fragt | hängen am Trace der Fahrt vom 2026-12-02 |

### Stufe 4: Audio (groß, RC43+)

Protokollseite ist einfach: eine dritte und vierte `AudioSink`-Instanz
(SYSTEM_AUDIO, TELEPHONY) anlegen und in der Dienstliste melden. Schwer ist
der Weg zum Lautsprecher:

- VWs AndroidAuto öffnet für Medien und Ansagen je eine Verbindung zum
  Audio-Management (DSP-Routing, Lautstärke, Absenkung). Eine weitere Quelle
  kennt das Audio-Management nicht, und `/extbin/apps/bin/AudioManager` darf
  wegen des AP-Schutzes nicht angelegt oder ersetzt werden.
- Weg A (zuerst): Systemtöne im Blob in den Ansage-Strom mischen (beide
  48 kHz/16 kHz PCM, Umrechnung im Blob). Kein neuer VW-Audioweg nötig. Grenze:
  hörbar nur, wenn der Ansagekanal offen ist oder für den Ton kurz geöffnet wird.
- Weg B: eigenes io-audio-Gerät öffnen. Welche PCM-Geräte frei sind, muss am
  Gerät ausgelesen werden (Logger in RC39: Liste /dev/snd nach SD).
- TELEPHONY über AA: Kanal anbieten ist baubar. Ob das Pixel ihn nutzt, wenn
  Bluetooth-HFP verbunden ist, entscheidet das Handy. Schalter, Standard an im
  Testpaket, Ergebnis im Trace.
- CAN_PLAY_NATIVE_MEDIA_DURING_VR ist in RC37 gebaut.

### Stufe 5: aa-proxy

Daniel schickt einen Konfig-Export seines aa-proxy. Daraus übernehmen, was der
Proxy heute an der Dienstliste und an Nachrichten ändert, damit der Proxy auf
reines Durchreichen (passthrough) gestellt werden kann. Offen bis der Export da ist.

## 3. Hart unmöglich

| Funktion | Grund |
|---|---|
| Auflösung über 800x480, Hochformat | Panel hat 800x480 |
| H.265, VP9, AV1 | Hardware-Decoder (IVA-HD) kann nur H.264 und MPEG-4; Software auf zwei A15 zu langsam (vbench-Thread) |
| Kombi als zweites Display | analoges Kombi ohne Videoeingang; es bleiben Text und Pfeile über BAP |
| Touchpad | keine Hardware |
| Kabelloses AA direkt am Radio | BT-Modul bietet kein RFCOMM, Stack liegt in der Modul-Firmware (PR #71); gelöst über aa-proxy |
| Was das Handy selbst zeichnet oder entscheidet (Material-You-Optik, ob es Auto-Telefonie nutzt, ob es Radio v1 spricht) | liegt in der Android-Auto-App; wir können nur anbieten und richtig antworten |
| Änderungen an den elf AP-geschützten Dateien, neuer AudioManager | AP-Schutz, Notbetrieb des Radios |

## 4. Reihenfolge

1. RC38 auf die Karte (GPS-Rate, Vorhalt, Navi-Taste), Logs der Fahrt auswerten
   (Trace entscheidet über Radio v2, Medien vom Auto, 0x8011).
2. RC39: Stufe 1 komplett, Kompass, Audio-Geräte-Logger.
3. RC40: Sensoren aus der HMI-Erweiterung (Feststellbremse, Tank, Temperatur,
   Rest), zusammen mit dem Jar von czywk7.
4. RC41/RC42: Benachrichtigungen, Playlist, InputFeedback.
5. RC43+: Systemtöne (Weg A), Telefonie-Kanal.
6. aa-proxy-Übernahme, sobald der Export da ist.

Jeder Schritt: Schalter in aa.cfg und im AA-Mods-Menü, im Testpaket an, eigener
Logger auf die SD-Karte, Doku in `release/rcNN-*/README-DE.md`.
