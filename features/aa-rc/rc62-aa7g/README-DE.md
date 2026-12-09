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
