# Auswertung der Fahrt vom 2026-12-02 (Karte mit RC37-AA6S)

Logs: `logs/fahrt-20261202/` (alle Dateien der Karte aus `mods/log`, ohne die
Persistenz-Datenbanken `pers-*`; die enthalten Kopplungsschlüssel und
Kontaktverweise und liegen nur in `/mnt/project-files/sd-write/logs-fahrt-20261202/`).
`aacar.log` ist gepackt (`aacar.log.gz`).

Auf der Karte lief RC37-AA6S. RC38 (GPS-Rate, Vorhalt, Navi-Taste) und neuer
waren bei dieser Fahrt noch nicht aktiv.

## 1. Zeitleiste

| Start | Dauer | Bemerkung |
|---|---|---|
| b1 07:50:05 | kurz | |
| b2 "2015-02-01 07:00:13" | etwa 10,5 min | Uhr des Radios noch nicht gestellt; Abbruch 07:09:58 |
| b3 08:02:10 | kurz | |
| b4 08:07:54 bis 08:21:24 | 13,5 min | Abbruch 08:20:25, AndroidAuto-Neustart 08:20:52, danach Radio-Neustart |
| b5 08:22:15 bis 09:09:50 | 47,5 min | sauber, Ende 09:07:54 normal |

`aatrace.log`, `gps.log`, `nav.log` hängen je AndroidAuto-Prozess an: Lauf 1 = b2,
Lauf 2 = b4, Lauf 3 = neu gestarteter Prozess 53928011 in b4, Lauf 4 = b5.

## 2. Abbrüche 07:09:58 und 08:20:25

**Nachtrag (Daniel, 2026-12-02 11:27):** Das waren keine Abbrüche, sondern zwei
geplante Zwischenstopps. Das passt zu den Logs: Die Gegenseite trennt Bluetooth
und WLAN gleichzeitig, ohne ByeBye, und das Radio läuft danach nur noch kurz
(b2 endet nach dem Stopp, b4 endet 08:21:24, b5 startet 08:22:15 beim
Weiterfahren). Der Radio-Neustart gegen 08:21:30 ist damit sehr wahrscheinlich
das normale Aus und Ein beim Stopp und kein Absturz. Ein Log des aa-proxy ist
dafür nicht mehr nötig. Echt offen bleibt nur der Folgefehler: AndroidAuto
beendet sich 08:20:52 beim Wiederverbinden während des Stopps (Schreibfehler,
"-X134"). Wahrscheinliche Deutung: Der Dongle hatte beim Stopp keinen stabilen
Strom mehr, der neue Verbindungsversuch lief ins Leere. Für die Fahrt folgenlos,
weil das Radio ohnehin neu startete; SIGABRT-Logger kommt trotzdem in RC43.

Befund in beiden Fällen gleich:

- Im Mitschnitt (`aatrace.log`) kommt bis zuletzt Ping-Antwort (Steuerkanal
  Typ 0xb/0xc). Es gibt kein ByeBye (Typ 0xf), weder vom Handy noch vom Radio.
  Das Protokoll hat die Verbindung also nicht beendet.
- `b2-slog.log`/`b4-slog.log`: "Writer thread exiting", "Reader thread shutting
  down on request", und innerhalb von 0 bis 1 s meldet das Funkmodul des Radios
  selbst dreimal "UG: remote disconnect" und "WIFI OFF IND".
- Das heißt: Die Gegenseite hat alle Funkverbindungen gleichzeitig getrennt
  (Bluetooth zum Radio und die Strecke zum Dongle). Die Ursache liegt bei
  Handy, Dongle oder Bluetooth, nicht in unserem Code im AndroidAuto-Programm.
  Näher eingrenzen lässt sich das nur mit dem Log des aa-proxy aus derselben
  Minute.
- "Thread 8 went out of scope while running!" ist eine Abbau-Meldung der
  Bibliothek und steht auch beim normalen Ende 09:07:54. Kein Fehlerzeichen.

Folgefehler 08:20:47 bis 08:21:30:

- 08:20:47 neuer Verbindungsversuch im selben Prozess, im Mitschnitt nur der
  Beginn (B bei 768.046), dann nichts.
- 08:20:52 "Encounted fatal error on write" (Dongle noch nicht bereit; derselbe
  Fehler steht folgenlos beim Start 08:22:27). Danach endet der
  AndroidAuto-Prozess, procman startet ihn als PID 53928011 mit "-X134" neu.
  134 passt zu SIGABRT (128+6), ist aber eine Annahme.
- `crash.log` enthält nur Kopfzeilen: Der Handler aus RC22 fängt SIGSEGV, SIGBUS,
  SIGILL, SIGFPE, aber nicht SIGABRT. Offen: SIGABRT in `crash.c` aufnehmen (RC43).
- Ein Speicherabbild kann auf der Karte in `mods/log` liegen (dumper), wurde
  nicht hochgeladen.
- Etwa 08:21:30 startet das ganze Radio neu (b5 ab 08:22:15). Ursache steht
  nicht in den Logs.

Nebenbefunde: `bt.log` zeigt in jeder Sitzung "already_paired=0" und Kopplung
über AA (passt zum bekannten Kopplungsverlust, BACKLOG). `wlanign.log`
scheitert bei jedem Start mit "Server fault on msg pass".

## 3. GPS

- Das Handy abonniert die Sensoren 1 (Ort, Periode 0), 8, 10, 13, 21. Tempo (3)
  und Gyro (20) abonniert es nicht.
- Das Radio liefert genau einen Fix je Sekunde: 2688 Aufrufe von
  `reportLocationData` in 2733 s, alle gesendet (tx=1), Genauigkeit 1 bis 2 m.
- Bei 100 km/h sind das 28 m zwischen zwei Positionen; Google Maps glättet
  dazwischen und läuft dadurch sichtbar nach. Das erklärt das Nachhängen.
- Abhilfe ist RC38: eigener Sendetakt `gps_rate` (2 bis 10 Hz, Standard 5),
  Zwischenpositionen aus Tempo, Kurs und Drehrate, Vorhalt `gps_lead` (300 ms).
  Auf dem Gerät noch nicht gefahren.

## 4. Navigation, Kreisel, Pfeil

- Unter 6.x schickt das Handy nur 0x8006 (NavigationState) und 0x8007
  (aktueller Schritt), keine alten Abbiege-Nachrichten. Status wechselt 1/2.
- Kreisel: Typ 34 (ROUNDABOUT_ENTER_AND_EXIT_CCW) mit exit=3 und ohne Winkel.
  Damit ist die Annahme zu Fehler 2 bestätigt. Der Ersatz (Ausfahrt mal 90 Grad)
  ist im Jar von n7xiz0 (39b44b8) enthalten, bei dieser Fahrt noch nicht aktiv.
- Gesehene Manövertypen: 4, 7, 8, 11, 24, 34, 39 und einmal 45 (Lauf 4,
  447,8 s, Auffahrt auf die A45). 45 liegt über dem bekannten Enum (bis 42).
  Die HMI-Erweiterung muss unbekannte Typen als Geradeaus-Pfeil mit Text
  behandeln (an den Jar-Thread gemeldet).
- `menu.log` 08:24:32: Pfeilrichtung im GEM-Menü umgestellt (dir_cw=0), danach
  richtig. dir_cw=0 bleibt Standard.

## 5. Mitschnitt der Kanäle

| Kanal | Befund |
|---|---|
| Video 1, Medien-Audio 5, Ansagen 6, Sensoren 7, Navi 9, Medienstatus 11 | aktiv |
| Radio 12 | Handy öffnet den Kanal, sendet nichts; unsere Senderliste 0x8019 bleibt unbeantwortet |
| Medien vom Auto 13 | Handy öffnet den Kanal, sendet nichts |
| 0x8011 auf dem Videokanal | 729 Byte, in jeder Sitzung gleich: Farbpalette des Handys (Material You), 32 Einträge Name und ARGB (16 hell, 16 dunkel: surface, primary, outline, text-primary ...). Gedacht für die eigene Oberfläche des Radios; ändert nichts am projizierten Bild. Mit reply=1 bleibt die Verbindung stabil. |
| Akkustand, Telefonie-Audio | keine Nachricht |
| Steuerkanal | nur Audiofokus (0x12/0x13), Navifokus (0xd/0xe), Ping |

## 6. Video

b5: Median 30 Bilder/s (p10 29), Dekodierzeit etwa 7 ms je Bild, höchstens 8 ms,
copy=4 ohne Absturz. Frühere Läufe 10 bis 13 Bilder/s bei fast stehender Karte
(das Handy schickt dann weniger Bilder).

## 7. MFA / aacar

- Werte plausibel (Öl, Wasser, Getriebe, Spannung, Außentemperatur).
- "Handy --": Das Handy hat keinen Akkustand geschickt.
- Auffällig: Die Zähler "phone asked: fav/calls/missed/dialed/received" wachsen
  um etwa 50 je Minute (rund 1770 Listenabfragen in 38 min). Laut Jar-Thread ist
  das kein Bluetooth-Verkehr: Der Zähler misst, wie oft die BAP-Funktionen des
  Radios den PhoneService-Wrapper lesen (lokaler Datapool; ans Kombi gehen über
  CAN nur Änderungen). Mit den Funkabbrüchen hat das nichts zu tun. Trotzdem
  gedrosselt in Jar c5e5c4a (phone_in=calls, phone_ms=3000). Auf der Karte muss
  in aacar.cfg phone_in=calls stehen.
- `updateDynamicVehicleInfoHighFrequent` etwa 600 mal je Minute; keine
  Ausnahmen in `hmi-ext.log`.

## 8. Folgen

1. Karte bekommt gesamttest RC42 (647dd8a): enthält RC38 (GPS), Kreisel-Ersatz,
   dir_cw=0.
2. RC43: SIGABRT im Absturz-Handler.
3. Jar-Thread: Manövertyp 45 wird als Geradeaus mit Straßentext gezeigt (Host-Test), Listenabfrage gedrosselt (c5e5c4a).
4. Abbrüche: waren geplante Stopps (Nachtrag in Abschnitt 2), kein aa-proxy-Log nötig.
5. Radio v1 und Medien vom Auto: Handy nutzt die Kanäle nicht; bleibt als
   Schalter, kein weiterer Aufwand, bis ein Handy-Update etwas sendet.

## 9. Nachtrag: Prozessende 08:20:52 (Stand 2026-12-02 mittags)

- "-X<n>" ist ein Argument von VWs AndroidAuto (getopt "g:l:t:e:N:v:c:X:yD:",
  Text "parseCommandLineArgs - last exit code %s"): Der Starter gibt dem neuen
  Prozess den letzten Exit-Status mit. 134 = 128 + 6 = SIGABRT. `exit()` wird im
  Programm nur mit 0 aufgerufen (0x140270, 0x1402c4), `abort()` an rund 190
  Stellen (PLT 0x104ef0), dazu die Bibliothek.
- "Encounted fatal error on write" allein ist harmlos: Dieselbe Zeile steht bei
  jedem Start (08:22:27), der Prozess läuft weiter und verbindet danach normal.
- In b2 gab es nach dem ersten Stopp (07:10:23) einen neuen Verbindungsaufbau im
  selben Prozess ohne Absturz (watch.log: PID bleibt 778315).
- Der Abbruch trat also einmal auf, bei fehlgeschlagenem Aufbau in einem
  Prozess, der schon eine Sitzung hatte. Die Stelle ist aus den Logs nicht
  bestimmbar. Ein gezielter Fix ohne Stelle wäre geraten und wird nicht gebaut.
- Gebaut: SIGABRT im Absturz-Logger (`release/rc42-aa6l/crash.c`, cr_sigs um 6
  erweitert, Test emu_rc22 angepasst: 21 Prüfungen, emu_rc42: 50). Beim nächsten
  Auftreten stehen Register, Stapel und Rücksprungadressen in crash.log.
- Zusätzlich lief `dumper -m -d /sdc1/mods/log`: Auf der Karte kann ein
  Speicherabbild von 08:20:52 liegen (mods/log/AndroidAuto.core). Beim nächsten
  Einstecken der Karte sichern.
- Folgen für die Fahrt: keine. Der Starter hat AndroidAuto nach 5 s neu
  gestartet, 08:21:15 stand die Verbindung wieder.
