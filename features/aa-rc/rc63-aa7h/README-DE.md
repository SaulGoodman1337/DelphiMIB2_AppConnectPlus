# RC63-AA7H: Koppelnavigation (Dead Reckoning) ans Handy – Test-RC für Wunschliste 12

Basis RC62-AA7G (alles andere unverändert). Auftrag Daniel 09.12.2026 (Frage F4, Antwort b: „als Test-RC bauen“).
Status: **gebaut, Emulator geprüft (emu_rc63 18 neu; Regression mit Lib v62 grün: emu_radio 597, emu_rc41 165,
emu_gps 69, emu_rc43 86, emu_rc50 62, emu_rc42 50, emu_rc54 49, emu_rc59 37, emu_rc61 28, emu_rc57 18, emu_rc60 17,
emu_rc49 16, emu_rc56 16, emu_rc26 12, emu_rc27 10, emu_rc51 8), nicht am Radio.**
AndroidAuto.RC63-AA7H sha256 `5faae7c996a5e52a066e66c309d3a3bcd6273379278d1ee6b1197ebdccc833d6` (567784 B),
aa.bin sha256 `a86c893c5e486e069dacf844e8be724e88a96f9ca8f0250362193a26d2977759` (84456 B, Grenze 0x18000).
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
Braucht `car=1`, `gps=1`, `gps_rate>=2`. BUF_SIZE 1452 → 1448 für den Schlüssel. GEM: „AA 6.x GPS und Karte“.

## Log

carsens.log alle 5 s: `s.ms D n=<gesendet> skip=<übersprungen> sub=<1 Abo, 0 kein Abo, -1 unbekannt> steer_e1=<wert|-> wheel_e3=<mm/s> mode=<1|2>`.

## Test am Radio

1. Fahren mit AA + Maps-Navigation, danach gps.log nach `P type=14` und carsens.log nach `D`-Zeilen durchsuchen.
2. Lenkwinkel-Vorzeichen: Bei Linkskurve muss `steer_e1` positiv sein (sonst `dr=2`).
3. Tunnel/Parkhaus: Positionspfeil in Maps beobachten (läuft er weiter, in die richtige Richtung?).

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
