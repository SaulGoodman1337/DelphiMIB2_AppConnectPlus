# RC7 – Zwei-Puffer-Pipeline (Kandidat, Issue #27)

**Nur isolierter Prüfstand. Nicht am Gerät getestet. Keine Freigabe.** Basis ist RC3-4Credits (60 FPS, 110 DPI, vier Frame-Credits, OEM-Kennung), also der zuletzt vom Eigentümer als funktionierend gemeldete Stand.

## Was geändert ist
- Die OEM-Decodefunktion `0x126b88` (ohne Optimierung gebaut, 852 Bytes) ist durch eine kompakte Neufassung ersetzt (`pipeline.c`, 700 Bytes, Rest mit `udf` gefüllt).
- Decode bleibt synchron über den OEM-Pfad `VP_Decode`. Neu: Ausgabe 1 und Ausgabe 2 wechseln sich ab, ein Render-Thread kopiert und postet das fertige Bild, während der nächste Frame schon in den anderen Puffer dekodiert.
- Vor Flush (`0x126864`) und Proxy-Uninit (`0x13e47c`) wartet ein Hook, bis der Render-Thread fertig ist (4 umgeleitete `bl`).
- RW-Segment: `p_memsz` 0xb38 → 0xb84 für 56 Bytes Zustand in derselben Speicherseite wie `.bss`.
- Keine neuen Importe, keine Dateigrößenänderung, keine Änderung an Hashlisten, Signaturen oder Schutzmechanismen.
- Fallback: fehlt Ausgabe 2 oder schlägt Thread-Setup fehl, verhält sich die Funktion wie OEM (ein Puffer, Render im Videothread).
- Die Diagnoseausgaben der OEM-Funktion (Logger) entfallen.

## Risiken
- Rendern läuft jetzt in einem eigenen Thread. Dass libscreen-Aufrufe aus diesem Thread unproblematisch sind, ist nicht belegt.
- Der Nutzen ist nicht gemessen. Spart pro Frame bestenfalls die Kopierzeit, solange Frames schneller ankommen als Decode+Kopie.
- Statische Analyse und Hosttests ersetzen keinen Gerätetest.

## Installation (nur Prüfstand)
Ordner `delphi60fps` aus dem Builder-Ausgang auf die SD übernehmen. Vorhandene `AndroidAuto.backup` (exakte OEM-Datei) muss im Ordner liegen. Vorher am PC Live-Binary, Backup und Kandidat gegen `manifest.json` prüfen.

- Installieren: `ksh /sdc1/delphi60fps/install.sh aa7`
- Zurück zu RC3-4Credits: `ksh /sdc1/delphi60fps/uninstall.sh rc3`
- Zurück zu OEM: `ksh /sdc1/delphi60fps/uninstall.sh aa`

Kein automatischer Neustart. Danach Radio manuell neu starten wie bei RC3.

## Prüfen beim Test
AA verbinden, Bild flüssig und ohne Tearing/Flackern; Trennen/Neuverbinden mehrmals; Wechsel AA ↔ OEM-Menü, Rückfahrkamera, Anruf. Bei Hänger oder schwarzem Bild sofort `uninstall.sh rc3`.

## Bauen
```sh
./build_blob.sh                  # optional, erzeugt pipeline.bin aus pipeline.c (clang 18)
python3 build_rc7.py /pfad/AndroidAuto /pfad/ausgabe
python3 test_build_rc7.py /pfad/AndroidAuto
```

## Belege (30.11.2026)
- Kandidat `AndroidAuto.RC7-Pipeline` SHA-256 `320cee024f5dbc22032afc006eec4e0e45d9b6ca49ae8631916e66cfb757f997`, 482.967 Bytes, 774 Bytes Unterschied zu RC3-4Credits (nur Funktionsbereich, 4 `bl`, `p_memsz`).
- `pipeline.bin` SHA-256 `72a2d218…9420`, reproduzierbar mit clang 18.1.3 (`test_build_rc7.py` prüft das).
- Einziger Aufrufer der alten Funktion ist `0x1252dc`; keine weiteren Sprünge oder Literalverweise in den ersetzten Bereich.
- QNX-SDK-Header (SDP 6.5.0): `sem_t` = `struct _sync { int; unsigned; }` 8 Bytes (16 reserviert), `pthread_t` 4 Bytes, `sem_init(sem_t*, int, unsigned)`, `pthread_create` wie verwendet. `PROT_NOCACHE` = 0x800, also sind die Ausgabepuffer (prot 0xb00) ungecacht.
- Hosttest `test_pipeline_host.c` (gcc -std=gnu99 -pthread): GCC, ASan/UBSan, TSan (3 Läufe, 0 Warnungen), Clang grün. Prüft: Decoder schreibt nie in den gerade gerenderten Slot, Reihenfolge ohne Auslassung, Flush/Uninit nur bei leerem Render-Thread, Fallbacks.
