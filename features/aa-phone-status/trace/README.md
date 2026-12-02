# PhoneStatus-Trace (#10) – Callback für den OEM-PhoneStatusEndpoint

Stand 30.11.2026. **Kein Build für das Gerät, noch nicht in RC9 eingebunden.** Die Registrierung im AndroidAuto-Prozess (Hook vor der Service Discovery, Tabelle `{cfg-Schlüssel, Größe, init}`, Lib-Basis, statischer Refcount-Block, Ringpuffer und SD-Logger) baut der Nav-Trace (#5) gemeinsam für beide Features. Dieser Ordner liefert nur den phone-spezifischen Teil.

## Was der Code tut
- `phone_ep_init(ep, lib_base, refblock)`: füllt die endpoint-spezifischen Felder eines 0x1c-Byte-Objekts der OEM-Klasse `PhoneStatusEndpoint`. +0 vtable = Lib-Basis + 0x1171d8 + 8, +0x14 Refcount-Block, +0x18 unser statisches Callback-Objekt. Die Basisfelder +4..+0x10 setzt der gemeinsame Code (Layout aus dem inline `ProtocolEndpointBase`-Konstruktor in AndroidAuto, 0x1208fc). `addDiscoveryInfo` (0x81604) liest nur die Service-ID +0xc und kündigt einen leeren `PhoneStatusService` an, es gibt also keine weiteren Parameter.
- Callback (vtable-Slot +8): Er schreibt pro Nachricht eine Zeile ins Trace-Log und gibt danach alles frei, was `handlePhoneStatus` angelegt und selbst nie freigibt: die Heap-Puffer der vier Strings pro Record mit `operator delete` (AndroidAuto-PLT 0x104a40) und das Record-Array mit `operator delete[]` (0x104908, Cookie `{0x78, n}` wird vorher geprüft). Ohne das Freigeben liefe der Prozess pro Nachricht voller.
- Senden ans Telefon gibt es nicht (kein 0x8002/`reportAction`).

## Log-Format (`phone.log`, Schlüssel `phonetrace=1`)
```
12.345 P n=2 sig_raw=0x00000003 [st=1 dur=65 num=18 id=23 typ=6 img=1000] [st=4 dur=0 num=3 id=0 typ=0 img=0]
```
`n` Anzahl Calls (exakt), höchstens 3 werden beschrieben, Längen über 99999 werden als 99999 ausgegeben (Zeile bleibt unter 256 Byte). `st` PhoneStatus::State (1 IN_CALL, 2 ON_HOLD, 3 INACTIVE, 4 INCOMING, 5 CONFERENCED, 6 MUTED, 0 = außerhalb), `dur` Sekunden. `num`/`id`/`typ`/`img` sind **nur Längen** von Nummer, Name, Nummerntyp und Vorschaubild. Inhalte werden nie geschrieben. `sig_raw` ist roh und **unvalidiert**: Fehlt das Feld, übergibt der OEM-Code uninitialisierten Stack (per Assembly belegt). Der Trace soll zeigen, ob und wie das Telefon PhoneStatus überhaupt schickt. Die Skala wird erst danach bewertet.

## Prüfung (nur Host)
`python3 emu_phone.py /pfad/libautoreceiver.so.1` (braucht clang, ld.lld, `pip install unicorn`) baut `phone_trace.c` als Thumb-2 und führt das **echte OEM-`handlePhoneStatus`** unter Unicorn aus, das unseren Callback aufruft. Abgedeckt sind 5 Fälle: zwei Calls mit Heap- und Inline-Strings und 1000-Byte-Bild, fehlendes Signal (Stack-Muster wird roh geloggt), keine Calls, 6 Calls und Extremwerte (100-KB-Bilder, Maximalwerte, Zeilenlänge). Geprüft wird die exakte Logzeile, dass die synthetische Nummer bzw. der Name nicht im Log steht, und dass jede OEM-Allokation genau einmal mit dem passenden Operator freigegeben wird. Gegenprobe: Ohne `delete[]` meldet der Test das Leck, ein falsches Record-Offset ändert die Zeile.

## Offen
Einbindung in den gemeinsamen Trace-Build (Service-ID, Tabelleneintrag, Logdatei) nach Fertigstellung des Nav-Trace. Gerätetest nur durch den Eigentümer. Ob ein aktuelles Telefon PhoneStatus ohne weitere Ankündigungsparameter sendet, zeigt erst das Log.
