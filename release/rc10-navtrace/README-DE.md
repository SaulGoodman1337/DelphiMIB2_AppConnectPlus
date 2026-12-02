# RC10-NavTrace: RC9-Profiler + Navigations-Trace (Prüfstand)

Status: **Prüfstand-Kandidat, nicht am Gerät getestet, kein Release.** Mit `navtrace=0` (Standard) verhält sich RC10 genau wie RC9-Profiler: gleiche Pipeline, gleiche Config, gleicher Profiler. Neu ist ein abschaltbarer Navigations-Trace für Issue #5.

## Korrektur 30.11.2026 (Gerätetest)
Der erste RC10-Stand (sha a0267481…1575) stürzte am Gerät mit Exit-Code 132 (SIGILL) ab, sobald ein Thread startete: QNX startet neue Threads an der rohen Einsprungadresse im ARM-Zustand, Thumb-Einsprünge laufen dann als ARM. Das betrifft schon RC9 (Render- und Profiler-Thread). Jetzt sind alle Thread-Funktionen (`render_main`, `prof_main`, `nav_main`) als ARM kompiliert (`THREAD_ENTRY`). Neuer Stand: sha 3f595d92…27ec. Im Basis-Image läuft stattdessen RC12 aus dem Phone-Status-Thread (RC10 + Telefon-Trace, gleicher Fix).

## Korrektur 2 (Gerätelog RC12, 30.11.2026)
Am Gerät meldete der Trace `E vtable mismatch`. Ursache: AndroidAuto importiert `ProtocolEndpointBase::onChannelOpened/onChannelClosed` und nimmt ihre Adresse, deshalb bindet der Lader diese vtable-Slots der Bibliothek an die PLT-Einträge von AndroidAuto (0x104914 / 0x104bc0) statt an die Bibliotheksadresse. Die Prüfung akzeptiert jetzt beide Formen und ruft den Originalwert aus dem Slot auf. Die Emulation bildet das Lader-Verhalten jetzt nach. Neuer Stand: sha cc2726ee…f7c4.

## Was der Trace macht
Mit `navtrace=1` in `aa.cfg` meldet AndroidAuto dem Telefon zusätzlich den Navigationsdienst (NavigationStatusService, Typ ENUM, also ohne Bilder, Mindestabstand 500 ms). Öffnet das Telefon den Kanal, schickt RC10 die Startnachricht (0x8001), und alles, was das Telefon an Navigationsdaten schickt, landet als Textzeile im Log. **Nichts geht ins Kombi**: kein DSI-, BAP-, CAN- oder Datapool-Zugriff.

```
navtrace=1                            # 0 = aus (Standard), 1 = an, 2 = an ohne Startnachricht
#navtrace_log=/sdc1/mods/aa/nav.log   # Standard, max. 63 Zeichen
```

Beispiel-Log (eine Zeile pro Ereignis, Zeit in s.ms seit Start des Trace):
```
# aa-nav v1: s.ms kind fields (RC10 nav trace)
0.001 B mode=1 lib=7a000000 gal=8123450
0.002 R id=9 ok=1
14.220 O ch=9
14.401 N start sent
15.032 S 1
15.090 T side=2 ev=4 ang=-1 num=-1 img=0 rlen=9 road=48617570747374722e
15.091 D m=250 s=12 e3=250000 u=1
```
| Zeile | Bedeutung |
|---|---|
| `B` | Trace gestartet: Modus, Ladeadresse libautoreceiver, GalReceiver |
| `R` | Dienst registriert, Service-ID (erste freie ab 9, AA belegt 1 bis 8) |
| `E` | vtable passt nicht zur erwarteten Bibliothek: **nichts registriert**, AA läuft normal |
| `O` / `C` | Telefon öffnet / schließt den Navigationskanal |
| `N` | Startnachricht 0x8001 gesendet (nur `navtrace=1`) |
| `S` | Navigationsstatus (0 nicht verfügbar, 1 aktiv, 2 inaktiv) |
| `T` | nächstes Manöver: Seite (0 fehlt, 1 links, 2 rechts, 3 keine), Ereignis 0..19, Winkel und Ausfahrtnummer (−1 = fehlt), Bildlänge, Straßenlänge und Straße als UTF-8-Hex (max. 64 Byte) |
| `D` | Distanz: Meter, Sekunden, Anzeigewert ×1000, Einheit. Pakete ohne Einheit erreicht der OEM-Code nie |
| `X` | so viele Zeilen gingen verloren (Puffer voll oder gerade belegt) |

Die Straße steht als Hex im Log, damit keine Steuerzeichen hineinkommen. Umwandeln: `python3 -c "print(bytes.fromhex('4861…').decode())"`.

Fragen, die der Trace beantworten soll: Schickt das aktuelle Telefon überhaupt noch 0x8003/0x8004/0x8005? Braucht es die Startnachricht (Vergleich `navtrace=1` gegen `2`)? Welche Werte kommen für Seite, Ereignis und Einheit?

## Technik
- Der echte OEM-Endpoint `NavigationStatusEndpoint` aus `libautoreceiver` wird angelegt (0x30 Byte über `operator new`) und mit einem eigenen statischen Callback-Objekt verbunden. Parsing, Service Discovery und Kanalverwaltung macht der OEM-Code.
- Bibliotheksbasis aus dem GOT-Slot 0x176520 (`R_ARM_GLOB_DAT` vtable BluetoothEndpoint, wird beim Laden aufgelöst). Vor der Registrierung prüft RC10 vier vtable-Einträge der Bibliothek, sonst `E` und keine Registrierung.
- Hook: ARM `bl GalReceiver::start` bei 0x11eb94 → `blx nav_gal_start`. Zu diesem Zeitpunkt sind alle AA-Dienste registriert, das Telefon ist noch nicht verbunden.
- Kopie der OEM-vtable mit zwei umhüllten Einträgen (Kanal offen/zu, rufen die OEM-Funktion auf und loggen). Die Startnachricht schickt der Logger-Thread (≤ 200 ms nach dem Öffnen), nicht der Empfangs-Thread.
- Callbacks laufen im Empfangs-Thread und schreiben nur in einen Ringpuffer (64 Zeilen, Try-Lock, nie warten). Ein eigener Logger-Thread schreibt alle 200 ms mit `write()`. Langsame SD-Zugriffe bremsen den Empfang nicht.
- Der Referenzzähler des `shared_ptr` ist statisch (0x10000000). Ihn fasst nur der Endpoint-Destruktor an, der nie läuft.
- RW-Ende: `cfg_state` 0x176850 (+8 Byte für die neuen Schlüssel, 0x744), `nav` 0x176f94; RW `p_memsz` 0x1390 → 0x139c, gleiche Seite. Code-Segment 0x200000, 4719 Byte.
- Keine neuen Importe. Belegt: `operator new` 0x10513c, `registerService` 0x104df4, `GalReceiver::start` 0x104aac, dazu die PLT-Einträge von RC9.

## Prüfungen (30.11.2026, nur Host)
- `emu_rc10.py`: echtes RC10-Binary plus echte `libautoreceiver.so.1` (relokiert) unter Unicorn. Aus: nur `GalReceiver::start`, kein Speicher, keine Datei. An: Logdatei, Thread, Registrierung mit erster freier ID, Endpoint-Felder, vtable-Kopie, Kanal öffnen/schließen über den echten OEM-Code, alle drei Callbacks mit kurzer und langer Straße, Logger-Thread mit Startnachricht, Log-Inhalt. Modus 2 ohne Startnachricht, kaputte vtable, ungültiger Wert. 33 Prüfungen, inklusive: Thread-Einsprünge sind ARM-Code.
- `emu_rc9.py` und `emu_rc8.py` aus RC9 laufen unverändert gegen RC10 (Pipeline, Config-Hooks, Profiler).
- `test_rc9_host.c` mit der RC10-`cfg.c` (ASan/UBSan) bestanden.
- `test_build_rc10.py <RC9> <libautoreceiver.so.1>`: 6 Tests OK (Layout, nur erwartete Bytes, Aufrufe, falsche Eingabe, Blob reproduzierbar, Emulation).

## Offen / Risiken
- Wie bei RC9 zeigt erst der Gerätetest, ob das angehängte Segment geladen wird.
- Ob das Telefon den zusätzlichen Dienst annimmt und Daten schickt, ist genau die offene Frage. Stört der Dienst die Verbindung, `navtrace=0` setzen.
- Die Typwerte (1 Bild, 2 Enum) folgen dem AOSP-Abgleich. Der OEM-Validator lässt 1..2 zu.

## Bauen
```sh
sh build_blob.sh                                              # aa.bin, aa.sym
python3 build_rc10.py /pfad/AndroidAuto.RC9-Profiler out/     # out/AndroidAuto.RC10-NavTrace, out/mods/aa/aa.cfg
python3 test_build_rc10.py /pfad/AndroidAuto.RC9-Profiler /pfad/libautoreceiver.so.1
```
`cfg.c` und `pipeline.c` stammen aus `release/rc9-profiler` (Branch `claude/project-thread-2fj3kr`); `cfg.c` hat nur die zwei neuen Schlüssel. `rc9.sym` ist die Symboltabelle von RC9 und dient zur Prüfung der alten Aufrufziele.
