# RC11/RC12/RC13-PhoneTrace: RC10-NavTrace + Telefonstatus-Trace (Prüfstand)

> **RC13 = RC12 + Registrierungs-Fix + Logverzeichnis (30.11.2026).** RC12 läuft am Gerät stabil, aber `nav.log` und `phone.log` meldeten `E vtable mismatch, not registered` (lib=78100000). Ursache: AndroidAuto importiert `ProtocolEndpointBase::onChannelOpened`/`onChannelClosed` über PLT-Einträge mit st_value ≠ 0 (kanonische Adresse 0x104914 / 0x104bc0). Der dynamische Linker löst deshalb die vtable-Relocations der Bibliothek auf diese AndroidAuto-Adressen auf und nicht auf den Bibliothekscode. Die Prüfung akzeptiert jetzt beide Adressen derselben Funktion. Die Emulation bildet das Linker-Verhalten nach (`canonical_plt`), RC12 wäre dort durchgefallen. Außerdem liegen alle Logs jetzt im Logverzeichnis: `/sdc1/mods/log/profile.log`, `nav.log` und `phone.log`. Datei: `AndroidAuto.RC13-PhoneTrace`.

> **RC12 = RC11 + Thread-Fix (30.11.2026).** RC11 stürzte am Gerät beim Verbinden ab: Exit-Code 132 = 128 + SIGILL, und `nav.log` wurde angelegt, blieb aber leer. Das heißt, unser Code lief bis `open()`, dann starb der neue Logger-Thread sofort. Ursache nach dieser Lesart: QNX startet einen Thread an der rohen Einsprungadresse im ARM-Zustand. Die Thumb-Einsprünge (Bit 0 gesetzt) von `nav_main`, `phone_main`, `prof_main` und `render_main` wurden dadurch als ARM-Code ausgeführt, was SIGILL ergibt. Das betrifft schon RC9: Dessen Render-Thread ist seit RC9 Thumb, bei RC7 war er ARM. RC12 kompiliert genau diese vier Thread-Funktionen als ARM (`THREAD_ENTRY` in `cfg.c`), alles andere bleibt Thumb-2. Datei: `AndroidAuto.RC12-PhoneTrace`. Bestätigung per SSH: `pidin -p AndroidAuto mem` zeigt, ob 0x200000 gemappt ist, und `sloginfo` zeigt die Absturzadresse.

Status: **Prüfstand-Kandidat, nicht am Gerät getestet, kein Release.** Mit `phonetrace=0` (Standard) verhält sich RC11 genau wie RC10-NavTrace, und mit `navtrace=0` außerdem wie RC9-Profiler. Neu ist ein abschaltbarer Telefonstatus-Trace für Issue #10.

## Was der Trace macht
Mit `phonetrace=1` in `aa.cfg` meldet AndroidAuto dem Telefon zusätzlich den PhoneStatus-Dienst an. Dieser Dienst hat keine Parameter, der OEM-Code kündigt ihn leer an. Schickt das Telefon Telefonstatus, landet pro Nachricht eine Zeile im Log. **Nur Struktur, keine Inhalte:** Telefonnummern, Kontaktnamen und Bilder werden nie geschrieben, nur ihre Länge. Nichts geht ans Radio-Menü, an DSI, an Bluetooth/HFP oder zurück ans Telefon.

```
phonetrace=1                              # 0 = aus (Standard), 1 = an
#phonetrace_log=/sdc1/mods/log/phone.log   # Standard, max. 63 Zeichen
```

Beispiel-Log:
```
# aa-phone v1: s.ms kind fields (RC11 phone trace; lengths only, sig_raw unvalidated)
0.001 B lib=7a000000 gal=8123450
0.002 R id=10 ok=1
14.220 O ch=10
31.507 P n=1 sig_raw=0x00000003 [st=4 dur=0 num=13 id=12 typ=6 img=0]
38.912 P n=1 sig_raw=0x00000003 [st=1 dur=5 num=13 id=12 typ=6 img=0]
```
| Zeile | Bedeutung |
|---|---|
| `B` | Trace gestartet: Ladeadresse libautoreceiver, GalReceiver |
| `R` | Dienst registriert, Service-ID: erste freie ab 9. Mit `navtrace` an hat Nav die 9, Phone die 10 |
| `E` | vtable passt nicht zur erwarteten Bibliothek: **nichts registriert**, AA läuft normal |
| `O` / `C` | Telefon öffnet / schließt den PhoneStatus-Kanal |
| `P` | Telefonstatus: `n` Anzahl Anrufe (exakt), bis 3 beschrieben. `st` 1 IN_CALL, 2 ON_HOLD, 3 INACTIVE, 4 INCOMING, 5 CONFERENCED, 6 MUTED (0 = außerhalb). `dur` Sekunden. `num`/`id`/`typ`/`img` = Länge von Nummer, Name, Nummerntyp, Vorschaubild (max. 99999 angezeigt). `sig_raw` Signalstärke roh |
| `X` | so viele Zeilen gingen verloren (Puffer voll oder gerade belegt) |

`sig_raw` ist **unvalidiert**: Lässt das Telefon das Feld weg, übergibt der OEM-Code uninitialisierten Stack (Assembly 0x82088–0x82094). Ein Wert, der sich von Nachricht zu Nachricht sprunghaft ändert, heißt also nicht „Signal schwankt“.

Fragen, die der Trace beantworten soll: Öffnet das aktuelle Telefon den Kanal überhaupt (`O`)? Kommen `P`-Zeilen bei eingehendem, aktivem, gehaltenem Anruf? Wird die Signalstärke mitgeschickt?

## Technik
- Wie der Nav-Trace (RC10): ein Objekt der OEM-Klasse `PhoneStatusEndpoint` (0x1c Byte über `operator new`), vtable-Kopie mit umhülltem Kanal offen/zu, eigenes statisches Callback-Objekt, statischer Refcount. Registriert in `nav_gal_start` (Hook 0x11eb94) **nach** dem Nav-Dienst. Prüft vorher fünf vtable-Einträge der Bibliothek.
- Callback (`features/aa-phone-status/trace/phone_trace.c`, unverändert eingebunden): läuft im Empfangs-Thread, formatiert eine Zeile ohne snprintf in den Ringpuffer (Try-Lock, nie warten) und gibt dann frei, was der OEM-Code für den Callback angelegt und **selbst nie freigibt**: die String-Puffer mit `operator delete` (PLT 0x104a40) und das Record-Array mit `operator delete[]` (0x104908), nach Prüfung des Cookies `{0x78, n}`. Ohne das Freigeben würde AndroidAuto mit jeder Nachricht mehr Speicher belegen.
- Eigener Logger-Thread (200 ms, `write()`), eigener Ringpuffer (zweite `nav_state`-Instanz). Langsame SD-Zugriffe bremsen den Empfang nicht.
- Änderungen an den RC10-Quellen: `cfg.c` mit 2 neuen Schlüsseln (`struct cfg` 0x744 → 0x74c), `nav.c` nur ein zusätzlicher Aufruf `phone_gal()` in `nav_gal_start`. RW-Ende: `cfg_state` 0x176850, `nav` 0x176f9c, `phone` 0x176fa0; RW `p_memsz` → 0x13a8, gleiche Seite. Code-Segment 0x200000, 6355 Byte (Limit 0x3000).
- Keine neuen Importe. Zusätzlich zu RC10 genutzt: `operator delete` 0x104a40, `operator delete[]` 0x104908.

## Prüfungen (30.11.2026, nur Host)
- `emu_rc11.py`: echtes RC11-Binary plus echte `libautoreceiver.so.1` (relokiert) unter Unicorn, 38 Prüfungen. Aus/ungültig erzeugt keinen Zustand. Bei Nav und Phone zusammen bekommt Phone ID 10. Geprüft werden eigener Log-Pfad, Endpoint-Felder, vtable-Kopie und Kanal offen/zu über echten OEM-Code. Dann läuft das **echte `handlePhoneStatus`** in unseren Callback: exakte Logzeilen, keine Nummer/kein Name im Log, alle Allokationen genau einmal mit dem passenden Operator freigegeben. Außerdem: fehlendes Signal, keine Doppelregistrierung, kaputte vtable.
- `emu_rc10.py` (Nav, 32 Prüfungen, nur Adresse des Nav-Zustands angepasst), `emu_rc9.py` und `emu_rc8.py` aus RC9 laufen gegen RC11.
- `test_rc9_host.c` mit der RC11-`cfg.c` (ASan/UBSan) bestanden.
- `test_build_rc11.py <RC9> <libautoreceiver.so.1>`: 6 Tests OK.
- `features/aa-phone-status/trace/emu_phone.py`: Callback allein gegen das echte `handlePhoneStatus`, 5 Fälle.

## Offen / Risiken
- Wie bei RC9/RC10 zeigt erst der Gerätetest, ob das angehängte Segment geladen wird.
- Ob das Telefon den Dienst annimmt und Daten schickt, ist genau die offene Frage. Stört er die Verbindung, `phonetrace=0` setzen.
- Bluetooth-Telefonie und OEM-Anrufanzeige bleiben unberührt. Der Trace liest nur mit.

## Bauen
```sh
sh build_blob.sh                                                 # aa.bin, aa.sym
python3 build_rc11.py /pfad/AndroidAuto.RC9-Profiler out/        # out/AndroidAuto.RC11-PhoneTrace, out/mods/aa/aa.cfg
python3 test_build_rc11.py /pfad/AndroidAuto.RC9-Profiler /pfad/libautoreceiver.so.1
```
Eingabe ist RC9-Profiler wie bei RC10 (RC10 ersetzt das RC9-Segment ebenfalls). `cfg.c`, `pipeline.c`, `nav.c`, `rc9.sym`, `rc10.sym`, `emu_rc10.py` stammen aus `release/rc10-navtrace` (Commit 162c0cc).
