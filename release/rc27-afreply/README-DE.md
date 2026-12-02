# RC27-AFReply – Fokus-Anfrage des Handys sofort beantworten

Status: Prüfstand (Emulator: emu_rc27 10, emu_rc26 12, emu_rc25 12, emu_rc24 16, emu_rc23 6, emu_rc22 21, emu_rc21 17, emu_rc20 44, emu_rc19 PASS, lib v6 und v7), **nicht am Radio getestet**.

Befund im OEM-Code: Der VW-Audiomanager gibt AA den Fokus über Server::setAudioFocusToPhone (0x11976c).
Existiert die AA-Sitzung zu dem Zeitpunkt noch nicht (server+0xdc) oder ist sie noch nicht gestartet
(sink+0xf4), verwirft AA die Meldung stillschweigend („No android auto sink exists!“ bzw.
„Android Auto sink is not available!“, nur im VW-Trace). Fragt das Handy danach den Fokus an, hält VW AA
schon für aktiv und antwortet womöglich nicht mehr. Das Handy bekommt keinen Fokus und stoppt.

RC27 = RC26-AFocus plus:
- **`A vw=.. unsol=.. ready=..`** im media.log für jede Fokus-Meldung von VW. ready=0 heißt, AA hat sie
  verworfen. Die Anfrage des Handys steht als `A req=.. vw=.. ready=.. drop=..`.
- **`afocus=2`:** Eine Fokus-Anfrage des Handys (Gain-Arten 1..3) wird sofort mit dem zuletzt von VW
  gemeldeten Gain beantwortet (`A reply=..`), sobald die Sitzung steht. Keine Antwort auf Freigaben und
  nicht, wenn VW zuletzt einen Verlust gemeldet hat. `afocus=1` wie RC26 (Verlust als vorübergehend), `3` = beides.

Bauen: `sh build_blob.sh`, dann `python3 build_rc27.py AndroidAuto.RC19-ZeroCopy <Ordner>`.

---

# RC26-AFocus – Musik stoppt nach dem Verbinden nicht mehr von selbst

Status: Prüfstand (Emulator: emu_rc26 12, emu_rc25 12, emu_rc24 16, emu_rc23 6, emu_rc22 21, emu_rc21 17, emu_rc20 44, emu_rc19 PASS, lib v6 und v7), **nicht am Radio getestet**.

RC26 = RC25-RxPrio plus:
- **Audio-Fokus-Log:** Jede Fokus-Meldung, die AA ans Handy schickt (`A focus=.. unsol=.. sent=..`),
  und jede Fokus-Anfrage des Handys (`A req=..`, 1 Gain, 2 kurz, 3 Ducking, 4 Freigabe) steht im media.log
  (bei media=1) und im Ereignisring des crash.log. Fokus-Werte: 1 Gain, 2 Gain kurz, 3 Verlust,
  4 Verlust/Ducking, 5 Verlust kurz.
- **`afocus=1` (aa.cfg, Standard aus):** Ein Verlust (3) wird als „Verlust kurz“ (5) gemeldet. Android-Apps
  pausieren bei 3 endgültig, bei 5 nur und spielen beim nächsten Gain von selbst weiter. Ziel: Nach dem
  Verbinden, nach Radio oder Durchsagen spielt die Musik weiter, statt dass man mehrmals Play drücken muss.
  Umgesetzt über den Aufruf Controller::setAudioFocus (0x120dfc) und den vtable-Eintrag
  audioFocusRequestCallback (0x175f28).

Bauen: `sh build_blob.sh`, dann `python3 build_rc26.py AndroidAuto.RC19-ZeroCopy <Ordner>`.

---

# RC25-RxPrio – feste Priorität für den Audio-/USB-Empfang

Status: Prüfstand (Emulator: emu_rc25 12, emu_rc24 16, emu_rc23 6, emu_rc22 21, emu_rc21 17, emu_rc20 44, emu_rc19 PASS, lib v6 und v7), **nicht am Radio getestet**.

RC25 = RC24-FocusFix plus:
- **`rxprio=10..40` (aa.cfg, Standard aus):** Das Handy-Audio geht aus dem Bibliotheks-Thread an den DSP,
  der auch den USB-Empfang verteilt (AudioSink::handleDataAvailable -> Callback). Der lief bisher mit
  der geerbten Standardpriorität, also unter dem Render-Thread (prio=21). Mit rxprio bekommt jeder
  Thread, der zum ersten Mal Audio liefert, einmalig eine feste SCHED_RR-Priorität (z. B. 22).
  Umgesetzt über die beiden vtable-Einträge „Daten verfügbar“ der Medien- und Ansage-Callbacks
  (0x175d7c, 0x175de4), danach läuft die OEM-Funktion mit unveränderten Argumenten.
  pthread_setschedparam kommt aus der vom Absturz-Logger geprüften libc (0x202f0, Code-Wörter geprüft).
  Ergebnis pro Thread in mods/log/crash.log: `# rxprio tid=.. old=Policy/Prio new=.. rc=..`.

Bauen: `sh build_blob.sh`, dann `python3 build_rc25.py AndroidAuto.RC19-ZeroCopy <Ordner>`.

---

# RC24-FocusFix – kein Absturz mehr beim Wechsel ins Radiomenü mit Zero-Copy

Status: Prüfstand (Emulator: emu_rc24 16, emu_rc23 6, emu_rc22 21, emu_rc21 17, emu_rc20 44, emu_rc19 PASS, lib v6 und v7), **nicht am Radio getestet**.

RC24 = RC23-CfgHeap plus:
- **Fix für den memset-Absturz (copy=4):** Verliert AA den Bildschirm (Radiomenü, Standby,
  Durchsagen), läuft die VW-Video-Abbaufunktion 0x126edc. Ihr letzter Schritt 0x11d124 schwärzt
  den Bildpuffer des Fensters per memset (Rücksprung 0x11d240) und gibt dann Fenster und Kontext frei.
  Bei Zero-Copy sind die Fensterpuffer zu dem Zeitpunkt aber schon die freigegebenen Decoder-Puffer:
  SIGSEGV in memset (ip libc 0x5c280), reproduzierbar beim Wechsel ins Radiomenü, copy=3 stürzt nicht ab.
  RC24 lenkt den Aufruf bei 0x127040 auf `video_blank` um: nach einem Zero-Copy-Abbau (zc step=9)
  wird nur noch das Aufräumen 0x11cfb8 ausgeführt, ohne memset und ohne Post. Sonst unverändert.
  Im Ereignisring steht dazu eine Zeile `B` (w, h, übersprungen, Fenster).

Bauen: `sh build_blob.sh`, dann `python3 build_rc24.py AndroidAuto.RC19-ZeroCopy <Ordner>`.

---

# RC23-CfgHeap – aa.cfg ohne Lesegrenze, Medienkanal abgesichert

Status: Prüfstand (Emulator: emu_rc23 6, emu_rc22 21, emu_rc21 17, emu_rc20 44 mit lib v6 und v7, emu_rc19 PASS), **nicht am Radio getestet**.

RC23 = RC22-CrashLog plus:
- **aa.cfg bis 16 KB:** Die Datei wird in einen Heap-Puffer gelesen statt in den festen
  1,7-KB-Puffer im Datenbereich. Schlüssel am Dateiende wirken jetzt auch bei langen,
  kommentierten Dateien. Kann der Speicher nicht angelegt werden, gilt der alte Puffer.
- **Medienkanal (Kanal 11):** `media_route` vom Titel/Cover-Thread (media-route.patch, 081d2ce).
  0x8001/0x8003 gehen an die Bibliothek, vor jeder 0x8003 steht eine Zeile `P type=8003 len=…`,
  andere Typen werden als `U … hex=…` geloggt und quittiert. Gegenstück zu `nav_route`
  für Protokoll 1.7. Dazu entfällt die t[264]-Kopie im Medien-Writer.
- Absturz-Logger aus RC22 unverändert (crash.log).

Bauen: `sh build_blob.sh`, dann `python3 build_rc23.py AndroidAuto.RC19-ZeroCopy <Ordner>`.

---

# RC22-CrashLog – Absturz-Logger für den memset-Absturz

Status: Prüfstand (Emulator: emu_rc22 21, emu_rc21 17, emu_rc20 34, emu_rc19 PASS), **nicht am Radio getestet**.
Nur zur Diagnose, nicht für den Alltag (dafür RC17-stable).

RC22 = RC21-NavRoute plus `crash.c`. Sonst unverändert.

## Was es macht
- **Ereignis-Ring im RAM:** Der Videopfad schreibt jedes Ereignis mit Zeit (µs) und Thread
  in einen Ring der letzten 512 Einträge. Erfasst werden Decode, Zero-Copy-Setup/Post/Teardown,
  Flush, Uninit, Fensterpuffer und Kopieren. Dazu kommen die Nav-Weiche und der Sitzungsstart.
  Im Normalbetrieb wird nichts auf die Karte geschrieben.
- **Absturz-Handler:** fängt SIGSEGV, SIGBUS, SIGILL und SIGFPE ab, über libc `sigaction`.
  libc wird über den memset-GOT-Eintrag gefunden und gegen die Geräte-libc
  (sha 76ff9b07…) geprüft, sonst bleibt der Handler aus (`armed=-1..-5`).
  Beim Absturz schreibt er nach `<Karte>/mods/log/crash.log`:
  - Signal, Code, Fehleradresse und ip
  - alle Register (r0–r15, cpsr), dazu `lr-libc`. memset ist eine Blattfunktion,
    lr ist dort also der Aufrufer.
  - siginfo und ucontext roh, 64 Stack-Wörter und alle Codezeiger in den nächsten 2 KiB
    Stack (Backtrace-Kandidaten)
  - Videoobjekt (Eingang/Ausgabepuffer/Größen), Zero-Copy-Zustand, ob die Fehleradresse
    in INPUT/OUT1/OUT2 liegt
  - den ganzen Ereignis-Ring, älteste zuerst, Ende `#END`
  Danach setzt er die Standardaktion zurück. AA stirbt wie bisher, procman startet es neu.
- Beim Start steht in crash.log eine Zeile `# aa-crash v1 armed=1 libc=1000000 …`.

## Test
Zum Nachstellen `copy=4` (der Absturz kam bisher nur damit), Logger aus, Navi in Fahrt
bis zum Absturz. Danach `mods/log/crash.log` (und boot.log) schicken.

## Bauen
`sh build_blob.sh`, dann `python3 build_rc22.py AndroidAuto.RC19-ZeroCopy <Ordner>`.
Test: `python3 emu_rc22.py AndroidAuto.RC22-CrashLog libautoreceiver.so.1 libc.so.3`.

---

# RC21-NavRoute – Kanal-9-Fix und Navi-Daten unter Protokoll 1.7

Status: Prüfstand (Emulator, 17 + 34 + RC19-Checks grün), **nicht am Radio getestet**.

RC21 = RC20-Media plus eine Weiche im Nav-Trace-Endpoint (`nav.c`, `nav_route`).
Alles andere bleibt wie RC20 (Zero-Copy, Latenzwerte, Medien, Telefon-Trace).

## Warum
Am 30.11. stürzte AA mit `AA_PROTO` (1.7) beim Navigieren ab und hing danach in
einer Schleife, weil das Handy die Navigation bei jeder Verbindung fortsetzt.
Unmittelbar vor dem Absturz (SIGSEGV in libc `memset`) stand im Systemlog
"Sending unexpected message on channel 9". Kanal 9 ist der Nav-Trace-Endpoint.
Die OEM-Bibliothek kennt dort nur die Nachrichten 0x8003 (Status), 0x8004
(Abbiegung) und 0x8005 (Entfernung). Telefone mit 1.7 schicken weitere Typen.

## Was RC21 macht
- 0x8003 bis 0x8005 gehen unverändert an die Bibliothek (Abbiegepfeile wie bisher).
- Jeder andere Typ wird **nicht** an die Bibliothek gegeben, sondern als Zeile
  `U type=<hex> len=<Bytes> hex=<bis 96 Byte Rohdaten>` in `<Karte>/mods/log/nav.log`
  geschrieben und mit "verarbeitet" beantwortet. Damit läuft die Bibliothek nicht
  mehr in den Pfad "unexpected message".
- Nichts geht an Kombi, DSI, BAP oder zurück ans Handy.

Gehört dazu: `libautoreceiver.so.1` v7 (Protokoll-Thread, `mods/aa/lib`), die beim
Fehlerpfad selbst nichts mehr sendet. Beides zusammen schließt den Pfad doppelt.

## Einschalten
`navtrace=1` in `mods/aa/aa.cfg` (in dieser aa.cfg schon gesetzt). Für die
Datensammlung `AA_PROTO` auf der Karte lassen. Ohne `navtrace` gibt es Kanal 9
nicht, dann sammelt RC21 auch nichts.

## Wenn es trotzdem abstürzt
Dann liegt der memset-Absturz nicht im unexpected-Pfad. Notfall: `navtrace=0`
oder `AA_PROTO` löschen.

## Bauen
`sh build_blob.sh` (aa.bin sha 8c22a45f…2929), dann
`python3 build_rc21.py AndroidAuto.RC19-ZeroCopy <neuer Ordner>`.
Test: `python3 emu_rc21.py AndroidAuto.RC21-NavRoute libautoreceiver.so.1`.

---

# RC20-Media – Titel, Interpret, Album und Cover vom Handy (Issues #4/#9)

Status: Prüfstand (Emulator), **nicht am Radio getestet**.

RC20 = RC19-ZeroCopy plus Medien-Endpoint. Alles von RC19 bleibt gleich
(copy, vsync, buffers, prio, profile, navtrace, phonetrace).

## Was es macht
Das Original-AndroidAuto meldet dem Handy keinen Mediendienst, deshalb schickt
das Handy keine Titelinfos. RC20 legt (wie die Navi-/Telefon-Traces) ein Objekt
der vorhandenen OEM-Klasse `MediaPlaybackStatusEndpoint` aus libautoreceiver
an und meldet es beim Verbindungsaufbau an. Das Handy schickt dann:
- Metadaten (bei Titelwechsel): Titel, Interpret, Album, Playlist, Dauer (s), Bewertung, Coverbild (JPEG/PNG-Bytes)
- Status (etwa jede Sekunde): gestoppt/spielt/pausiert, Position (s), Quell-App, Shuffle/Repeat

Nichts davon geht an DSI, BAP, Kombi oder zurück ans Handy. RC20 schreibt nur Dateien:

| Datei | Inhalt |
|---|---|
| `/ramdisk/sdmods/media/now.txt` | `seq=`, `conn=`, `state=` (0 keine Daten, 1 gestoppt, 2 spielt, 3 pausiert), `pos=`, `dur=`, `shuffle=`, `repeat=`, `repeat_one=`, `rating=`, `title=`, `artist=`, `album=`, `playlist=`, `app=`, `cover=`, `coverlen=`, `covergen=`, `end=` |
| `/ramdisk/sdmods/media/cover0`, `cover1` | Coverbild im Originalformat, abwechselnd; `cover=` nennt das gültige |
| `<Karte>/mods/log/media.log` | eine Zeile pro Titelwechsel (`M ...`) und Statuswechsel (`S ...`) |

`now.txt` ist gültig, wenn `seq` und `end` gleich sind (AndroidAuto hat kein
`rename`, Leser müssen sonst kurz warten und neu lesen). Beim Trennen der
Verbindung werden alle Felder geleert (`conn=0`), damit nie ein alter Titel
stehen bleibt. Text max. 255 Byte pro Feld, Steuerzeichen werden Leerzeichen,
Cover max. 512 KiB.

## Einschalten
`mods/aa/aa.cfg`: `media=1` (Standard im Paket), `media=0` = exakt RC19.
Optional `media_log=` (Name in mods/log oder absoluter Pfad).

## Test am Radio
1. AA verbinden, Musik in Spotify/YouTube Music o. ä. starten, Titel wechseln.
2. `mods/log/media.log` ansehen: `R id=.. ok=1`, `O ch=..`, dann `M ... title=...`.
3. Per SSH: `cat /ramdisk/sdmods/media/now.txt`, `ls -l /ramdisk/sdmods/media/`.
Kommt kein `O ch=`, hat das Handy den Kanal nicht geöffnet.

## Technik
- Hook wie RC10+: `bl GalReceiver::start` bei 0x11eb94 → `nav_gal_start` → `media_gal`, erste freie Service-ID ab 9.
- libautoreceiver (SHA-256 e14aa58d…c92d): vtable 0x1170d8, Objekt 0x1c Byte (+0x14 Refcount*, +0x18 Callback*).
  Callback +0xc Metadaten `{song +0, album +0x1c, artist +0x38, art +0x54, playlist +0x70, dur +0x8c, rating +0x90}`,
  Callback +8 Status `{state +0, source +4, seconds +0x20, shuffle +0x24, repeat +0x25, repeat_one +0x26}`
  (aus handleMediaPlaybackMetadata 0x7d734, handleMediaPlaybackStatus 0x7de0c, Serialize 0xbbed8).
- Zustandszeiger bei 0x176ff8 (freier Rest der RC19-zc-Struktur, innerhalb p_memsz). Code-Segment 0x200000 jetzt 0x4a4c Byte.
- Callbacks laufen im Receiver-Thread und kopieren nur (Lock max. ~20 ms, sonst verworfen und geloggt); Dateien schreibt ein eigener Thread alle 200 ms.

## Bauen / Prüfen
```
sh build_blob.sh .                     # aa.bin + aa.sym (clang -marm)
python3 build_rc20.py AndroidAuto.RC19-ZeroCopy out/
python3 emu_rc20.py out/AndroidAuto.RC20-Media libautoreceiver.so.1   # 34 Checks
python3 emu_rc19.py out/AndroidAuto.RC20-Media                         # RC19-Pipeline-Regression (testdata aus rc19)
```
