# RC64-AA7I: Laufzeit Radio ↔ Handy per Protokoll-Ping (plat=) – Mess-RC

Basis RC63-AA7H (alles andere unverändert). Auftrag Daniel 09.12.2026 („gesamte AA-Kette auf Latenz durchleuchten,
danach bauen“). Befund und Messplan: RE-Repo `docs/android-auto/latenz-gesamtkette.md`.
Status: **gebaut, Emulator geprüft (emu_rc64 23 neu; Regression mit Lib v62 grün: emu_radio 597, emu_rc41 165,
emu_gps 69, emu_rc43 86, emu_rc50 62, emu_rc42 50, emu_rc54 49, emu_rc59 37, emu_rc63 35, emu_rc61 28, emu_rc57 18,
emu_rc60 17, emu_rc49 16, emu_rc56 16, emu_rc26 12, emu_rc27 10, emu_rc51 8), nicht am Radio.**
AndroidAuto.RC64-AA7I sha256 `8e2d0c7c61c8f868667884fe0a75e06dccd328b6d562ecce48e1db9accb0730e` (571820 B, Stand SD-77; vorher `5794c44e…` in SD-76),
aa.bin: sha256 siehe BLOB_SHA in build_rc64.py (88340 B, Grenze 0x18000).
Keine neue Aufrufstelle, keine neue Bibliotheksadresse, keine Änderung an OEM-Bytes gegenüber RC63 außer dem Blob.

## Nachtrag SD-77 (10.12.2026): Nachweis-Logging für Koppelnavigation und Systemton

Anlass: Fahrt 10.12. 09:06 (SD-76). carsens.log: `D n=0 skip=… sub=0 steer_e1=-` in jeder Sitzung, gps.log ohne
`P type=14` → das Handy hat Sensortyp 14 nie abonniert, also nie Koppelnavigation verlangt. sysaudio.log: `R id=13 ok=1`
und `O setup session=1` pro Sitzung → das Handy hat den Systemton-Kanal angenommen und eingerichtet, aber nie gestartet
(kein `O start`, keine Daten). Damit es künftig eindeutig ist:

- `car_dr` liest den Lenkwinkel jetzt bei jedem Takt, auch ohne Abo; die D-Zeile zeigt echte `steer_e1`/`wheel_e3`
  und neu `nospd=` (übersprungen, weil kein OEM-Tempobericht jünger als 2 s). `skip - nospd` = nicht abonniert.
- sysaudio: die `S`-Zeile kommt alle 10 s auch ohne Systemton-Daten (aus dem Medien-/Ansage-Pfad), `frames=0` ist
  also sichtbar; höchstens eine Zeile pro 10 s (Compare-and-Swap auf den Zeitstempel).
- Kein neuer aa.cfg-Schlüssel, keine neue RC-Nummer. emu_rc63 38 Checks (3 neu), Regression grün.

## Was gemessen wird

`tlat.log` (RC60) misst Touch → erstes Bild und kann Transport und Handy (Zeichnen, Encoder) nicht trennen.
`plat=1` misst den Transport allein: PingRequest (Steuerkanal, Typ 0x000b, Feld 1 = Zeitstempel) vom Radio,
PingResponse (0x000c) mit demselben Zeitstempel vom Handy.

- Zeitstempel: Varint mit 35 Bit, untere 32 Bit = `now_us()`, Bits 32–34 = Art. Art ≠ 0 kennzeichnet unsere
  Antworten (der OEM sendet selbst keinen PingRequest, die Ersatz-Pings des Dongle-Links tragen 0).
- Art 1: hinter jedem Touch-DOWN (`six_touch`, nach dem echten `reportTouch`, höchstens alle 200 ms, nur wenn in
  der letzten Sekunde ein Bild kam und `[router+0x4fc]` (ChannelManager, RC62) gesetzt ist).
- Art 2: nach jedem PingRequest des Handys (`six_route`, Typ 11: erst die Bibliothek, dann unser Ping).
- Antwort: `six_route` Typ 12 mit Art 1/2 wird ausgewertet und nicht an die Bibliothek gegeben.
- `plat.log`: `P <µs> k=<1|2> rtt=<µs> vgap=<µs seit dem letzten Bild beim Senden>`; alle 10 s
  `S <µs> t=<n>/<Summe>/<max> p=<n>/<Summe>/<max> lost=<n>` (t = Art 1, p = Art 2).
- Auswertung: RE-Repo `docs/werkzeuge-re/latenz/kette_eval.py <Log-Ordner>`.

cfg: Schlüssel `plat` (0/1), `BUF_SIZE` 1440 → 1432, Zustandszeiger `plat` direkt nach `buf` (Offsets aller älteren
Felder unverändert: `tlat` 0x6c4, `six` 0x6f4; `plat` 0x6bc). aa.cfg 16332 B (Lesegrenze 16384).
GEM: „Ping-Laufzeit Radio-Handy plat“ neben jitter/tlat, „plat.log anzeigen“.
AP-Schutz: berührt nur AndroidAuto (Starter-Weg) und SD-Dateien, keinen der 11 geprüften Pfade.

---

Stand RC63 (unverändert übernommen):

# RC63-AA7H: Koppelnavigation (Wunschliste 12) und eigener Systemton-Kanal (Wunschliste 5) – Test-RC

Basis RC62-AA7G (alles andere unverändert). Auftrag Daniel 09.12.2026 (Frage F4, Antwort b: „als Test-RC bauen“).
Status: **gebaut, Emulator geprüft (emu_rc63 35 neu; Regression mit Lib v62 grün: emu_radio 597, emu_rc41 165,
emu_gps 69, emu_rc43 86, emu_rc50 62, emu_rc42 50, emu_rc54 49, emu_rc59 37, emu_rc61 28, emu_rc57 18, emu_rc60 17,
emu_rc49 16, emu_rc56 16, emu_rc26 12, emu_rc27 10, emu_rc51 8), nicht am Radio.**
AndroidAuto.RC63-AA7H sha256 `accb4b7aba3f2712bef72d29a226745b9764886ea99f50e65f13b5d266375530` (570200 B),
aa.bin: sha256 siehe BLOB_SHA in build_rc63.py (Grenze 0x18000).
Keine neue Aufrufstelle, keine Änderung an OEM-Bytes gegenüber RC62 außer dem Blob.

## Protokoll und Bibliothek

- Sensortyp 14 = `SENSOR_TYPE_DEAD_RECKONING`, Nachricht `DeadReckoningData { 1 steering_angle_e1, 2 repeated wheel_speed_e3 }`.
- libautoreceiver v62: `SensorSource::reportDeadReckoningData(bool, int, const int*, int)` bei **0x87c74**
  (`_ZN12SensorSource23reportDeadReckoningDataEbiPKii`, Prolog `e92d47f0 e24ddfae` = `push {r4-r10,lr}; sub sp,#0x2b8`,
  wird vor der Nutzung geprüft). Argumente: r1 has_steering, r2 Lenkwinkel e1, r3 Zeiger auf die Radtempos, [sp] Anzahl.
  Die Funktion sendet nur, wenn das Handy Typ 14 abonniert hat: Abo-Slot `SensorSource+0x90/+0x94`
  (= +0x28 + 8·(14−1), −1/−1 = kein Abo; gleiche Tabelle wie in gps.c).
- VWs AndroidAuto ruft die Funktion nie auf und bietet Typ 14 im SDR nicht an (Import-Tabelle: nur Location, Speed,
  Gear, NightMode, DrivingStatus, Gyroscope, GpsSatellite).

## Umsetzung

- `six.c six_svc`: mit `car=1` und `dr>=1` wird Typ 14 an den SensorSourceService des SDR angehängt (Liste jetzt
  VW + 6, 7, 11, 14, 17).
- `car.c car_gal`: Prolog-Prüfung, `fns`-Bit 16 in der B-Zeile von carsens.log.
- `car.c car_dr`, aufgerufen von `gps_tick` **innerhalb des live/busy-Gates** (RC44-Regel: kein Lib-report* aus eigenem
  Thread ohne Abbau-Sperre; `gps_quiesce` wartet auf das Gate, danach kein Aufruf mehr). Takt = `gps_rate`
  (Standard 5/s, 200 ms). Objekt = `g->sself` (SensorSource des letzten OEM-Tempoberichts, höchstens 2 s alt).
- Lenkwinkel: `/ramdisk/sdmods/rvc` Zeile `steer_deg10=` (HMI-Erweiterung aacar `rvc=1`, alle 40 ms bei Änderung,
  Quelle DSI `DynamicVehicleInfoHighFrequent.wheelAngle` × 10). Das ist der **Lenkradwinkel** in 0,1 Grad und geht
  unverändert als `steering_angle_e1`. Werte über ±900,0 Grad werden verworfen (letzter Wert bleibt). Ohne Datei
  `has_steering=0`. Vorzeichen: AA erwartet laut Android-Sensorbeschreibung gegen den Uhrzeigersinn positiv, das
  VW-Vorzeichen ist nicht belegt (Rückfahrlinien brauchten sign=-1) → `dr=2` spiegelt.
- Räder: das Radio hat keine Raddrehzahlen (`espWheelVelocity*` ViewOption-Status 0, Werte 0.0, Log 09.12.).
  Alle vier `wheel_speed_e3` bekommen das Fahrzeugtempo des OEM-Tempoberichts (`g->vspd`, mm/s = m/s·1000),
  nur solange dieser Bericht jünger als 2 s ist. Einheit m/s·1000 ist aus der Protokoll-Benennung `_e3` und dem
  Tempo-Sensor abgeleitet, **nicht am Handy verifiziert**.
- Folge: Das Handy bekommt Gierrate nur indirekt (Lenkwinkel + Tempo), keine Raddifferenz. Ob Google Maps das
  im Tunnel nutzt, zeigt erst der Test (gps.log `P type=14 period=..` = Handy hat abonniert).

## aa.cfg

`dr=` 0 aus (verhält sich wie RC62), 1 an (Standard im Dev-Paket), 2 an mit gespiegeltem Vorzeichen.
Braucht `car=1`, `gps=1`, `gps_rate>=2`. BUF_SIZE 1452 → 1440 für dr, sysaudio und den Zeiger auf den sysaudio-Zustand. GEM: „AA 6.x GPS und Karte“.

## Log

carsens.log alle 5 s: `s.ms D n=<gesendet> skip=<übersprungen> sub=<1 Abo, 0 kein Abo, -1 unbekannt> steer_e1=<wert|-> wheel_e3=<mm/s> mode=<1|2>`.

## sysaudio=: eigener Systemton-Kanal (F5, Antwort c)

Ohne SYSTEM_AUDIO-Sink mischt das Handy Klicks, Hinweis- und Assistant-Töne selbst in den Medienstrom.
RC63 meldet einen dritten AudioSink an:

- Aufbau mit dem OEM-eigenen Konstruktor **0x1217e8** (`AudioSink` 76 Byte = MediaSinkBase 0x1215d8 + vptr AudioSink,
  wie ihn VWs Ansage-Sink 0x12196c benutzt), danach die Felder wie im OEM-Init 0x1283d4:
  `+0x14 = 1` (MediaCodecType PCM, OEM 0x125b3c), `+0x1c = 4` (max. unbestätigte Frames, OEM 0x1280a4),
  `+0x48 = 2` (AudioStreamType SYSTEM_AUDIO, OEM 0x1280c4; Ansage 1, Medien 3),
  `+0x30/+0x34` shared_ptr<IAudioSinkCallbacks> `{int *refcount, callbacks *}` (Layout aus OEM 0x1281e4/0x12817c,
  Refcount bleibt immer > 0), `addSupportedConfiguration(16000, 16, 1)` über PLT 0x104b54,
  `GalReceiver::registerService` über PLT 0x104df4 (Dienst-ID ab 9, nächste freie, `MessageRouter::registerService`
  liest die ID aus `+0xc`). Die Bibliothek trägt den Dienst selbst ins SDR ein (`AudioSink::addDiscoveryInfo`).
- Callback-Tabelle (aus lib `AudioSink::handle*` 0x6dc34..0x6dcfc): +0x0c dataAvailable(session, ts, shared_ptr*, data,
  len), +0x10 codecConfig, +0x14 setup (0 = ok, dann sendet die lib die Config), +0x18 playbackStart, +0x1c playbackStop.
  Jeder Frame wird sofort mit `MediaSinkBase::ackFrames(sink, session, 1)` (PLT 0x1048cc) bestätigt.
- Weg zum Lautsprecher: ein dritter VW-Audioweg existiert nicht, `/extbin/apps/bin/AudioManager` darf wegen des
  AP-Schutzes nicht angelegt werden. Deshalb Ring (16 kHz mono, 1 s) und Mischen **in place** vor den OEM-Callbacks:
  `rx_media_data` (vtable 0x175d7c → 0x1276fc, 48 kHz Stereo, lineare Umrechnung 16k → 48k) bzw., wenn seit 300 ms
  keine Medien liefen, `rx_guid_data` (0x175de4 → 0x128b84, 16 kHz oder mit guid48 48 kHz mono). Sättigende Summe.
- Systemton, während weder AA-Musik noch Ansage läuft (z. B. nur UKW): wird verworfen (`drop=`), aber bestätigt.
  Ringinhalt älter als 500 ms wird weggeworfen, Rückstau höchstens 200 ms, damit nie ein alter Ton verspätet kommt.
- Log `sysaudio.log`: `R id= ok=`, `O setup|start|stop session=`, alle 10 s `S frames bytes drop mixm mixg starts`.
- AP-Schutz: keine Datei außer dem AndroidAuto-Blob betroffen; keine der 11 geprüften Dateien.
- Offen am Radio: ob das Pixel den Kanal nutzt (`O setup`/`start` in sysaudio.log) und ob die Lautstärke passt.

## Test am Radio

1. Fahren mit AA + Maps-Navigation, danach gps.log nach `P type=14` und carsens.log nach `D`-Zeilen durchsuchen.
2. Lenkwinkel-Vorzeichen: Bei Linkskurve muss `steer_e1` positiv sein (sonst `dr=2`).
3. Tunnel/Parkhaus: Positionspfeil in Maps beobachten (läuft er weiter, in die richtige Richtung?).
4. Systemtöne: mit laufender AA-Musik etwas antippen, das klickt (Tastatur), und eine Nachricht ankommen lassen; danach
   sysaudio.log prüfen. Bei Problemen `sysaudio=0` im GEM unter „AA 6.x Auto-Angaben“.

---

Vorgänger-Doku (RC62-AA7G):

# RC62-AA7G: Radio sendet nach dem Sitzungsende nichts mehr (Absturz-Fix)

Basis RC61-AA7F (vkeep, alles andere unverändert). Status: **gebaut, Emulator geprüft (emu_radio 597 inkl. 9 neu,
emu_rc61 28, emu_rc60 17, emu_rc59 37, emu_rc41 165 u. a. mit Lib v62 grün), nicht am Radio.**
AndroidAuto.RC62-AA7G sha256 `2911ec09ab0ffca3b0e9fda66113ef3033a1f1a061fc36e7c5395921737edb67` (566860 B),
aa.bin sha256 `a8fcbdf5ebd588573f272cd5a9771dcc5d1c495a73d213d49a413be494a902b1` (83532 B). Keine neuen aa.cfg-Schlüssel.

## Befund (Logs 09.12.2026 08:09, Karte SD-68, RC61)

`crash.log`: `SIGSEGV code=2 ip=0101f5d4 addr=00000808`, `lr=7817fc6c`. libc liegt bei 0x01000000 (Kopfzeile
`libc=1000000`), ip = libc+0x1f5d4 (pthread_mutex_lock). libautoreceiver liegt bei 0x78100000 (radio.log `B lib=`):

| Rahmen | Lib-Adresse | Funktion |
|---|---|---|
| lr | 0x7fc6c | `Mutex::lock` |
| bt | 0x7fc84 | `Autolock::Autolock(Mutex*)` |
| bt | 0x73ca0 | `ChannelManager::queueOutgoing(int,bool,void*,unsigned,bool)` mit `this = 0` → Mutex `this+0x808` |
| bt | 0x7f5f8 | `MessageRouter::queueOutgoing(u8,void*,u32)` lädt `[router+0x4fc]` |

`MessageRouter::shutdown` (0x7f464) setzt `+0x4fc` auf 0. Der Stack enthält noch die radio.log-Zeile
`V vw playing=1 khz=104700 -> muted=0 cur=104700`. Ablauf laut aa6.log/radio.log derselben Sitzung: 320,0 s
`V ... why=D` (Sitzung zu Ende), 345,3 s VW-Senderwechsel auf 104,7 MHz → `radio_main` (eigener Thread, 500 ms)
schickt 0x801B, weil `ep->open` nach einem Abbau nicht zurückgesetzt wird (onChannelClosed läuft dabei nicht) →
Absturz, procman startet AndroidAuto neu (watch.log 08:01:36 neue PID).

## Änderung (radio.c)

- `radio_cm()`: liest `[router+0x4fc]` einmal selbst, prüft die PLT-Stub-Worte 0x6c0a8/0x6c0b0 der Lib und dass der
  Endpunkt zum zuletzt registrierten GalReceiver gehört (`ep->router == r->gal`). MessageRouter liegt bei
  GalReceiver+0, ChannelManager bei GalReceiver+0x500 (GalReceiver::init 0x77080: `ChannelManager::init(gal+0x500, gal)`,
  `MessageRouter::init(gal, gal+0x500)`); `GalReceiver::shutdown` (0x7703c) ruft `ChannelManager::shutdown(gal+0x500)`.
- `radio_send()`: ruft `ChannelManager::queueOutgoing(cm, ch, 0, buf, len)` über den Lib-PLT-Stub 0x6c0a8
  (GOT 0x11b64c → 0x73d90), genau den Aufruf, den `MessageRouter::queueOutgoing` macht; GOT-Hooks von six.c
  sehen ihn weiter. Ohne ChannelManager wird nichts gesendet, einmal pro Sitzung `D type=.. not sent: session ended`.
- `radio_main()`: überspringt die VW-Zustandsabfrage, solange kein ChannelManager da ist.
- `radio_opened()`: `down = 0` für die neue Sitzung.

Restfenster: zwischen dem Lesen von +0x4fc und dem Lock im ChannelManager kann `shutdown` laufen; der
ChannelManager ist ein eingebettetes Mitglied des GalReceiver und wird von `shutdown` nicht freigegeben, nur ausgehängt;
der Zugriff trifft also gültigen Speicher, solange der GalReceiver lebt.

Test: `python3 emu_radio.py <AndroidAuto.RC62-AA7G> libautoreceiver.so.1.v62 aa.sym` (Abschnitt „RC62“).
