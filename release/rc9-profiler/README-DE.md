# RC9a-Profiler: RC8-Config + Profiler mit SD-Log (Prüfstand)

> **RC9a (30.11.2026) ersetzt RC9.** Gerätebefund aus RC11 (baut auf RC9 auf): AndroidAuto endete mit Exit 132 = 128 + SIGILL. Ursache laut Phone-Thread: QNX 6.5 startet einen neuen Thread an der rohen Einsprungadresse ohne Interworking. Die Thumb-Thread-Funktionen `render_main` und `prof_main` liefen deshalb als ARM-Code. RC9 wäre beim ersten Videoframe genauso abgestürzt. In RC9a sind beide Funktionen als ARM übersetzt (`__attribute__((target("arm")))`), alles andere ist unverändert. Das angehängte Segment selbst wird geladen, denn `nav.log` wurde aus ihm heraus angelegt. `emu_rc9.py` prüft jetzt, dass Thread-Einsprünge ARM sind.

Status: **Prüfstand-Kandidat, nicht am Gerät getestet (RC9 stürzte über RC11 ab, siehe oben), kein Release.** Funktion wie RC8-Config (RC7-Pipeline + Einstellungen aus `aa.cfg`, am Gerät bestätigt: Credits-Wechsel wirkt), dazu ein abschaltbarer Profiler.

## Profiler
In `aa.cfg`:
```
profile=1
#profile_log=/sdc1/mods/aa/profile.log    # Standard, max. 63 Zeichen
```
Ohne `profile=1` (Standard) läuft nichts: keine Zeitmessung, kein Thread, keine Datei.

Mit `profile=1` öffnet AndroidAuto beim ersten Videoframe die Logdatei (anhängen, wird angelegt) und schreibt pro AA-Start eine Kopfzeile, danach **jede Sekunde eine Zeile**:
```
# aa-profile v1: s n np kB dec=sum/max wait=sum/max ren=sum/max gap=max (us)
12 n=60 np=0 kB=412 dec=301200/7900 wait=20100/2100 ren=250300/5200 gap=21400
```
| Feld | Bedeutung |
|---|---|
| `s` | Sekunden seit Start des Profilers |
| `n` | Frames mit Bild in dieser Sekunde (≈ FPS) |
| `np` | Decoder-Aufrufe ohne Bild oder mit Fehler |
| `kB` | empfangene H.264-Daten in KiB (≈ Bitrate: kB × 8 = kbit/s) |
| `dec` | Summe/Maximum der MCP-Dekodierzeit (`VP_Decode`) in µs; Mittelwert = Summe / n |
| `wait` | Wartezeit des Decoders auf den Render-Thread (Pipeline voll) |
| `ren` | Kopieren + `screen_post_window` im Render-Thread |
| `gap` | größter Abstand zwischen zwei ankommenden Datenpaketen (Telefon/USB/Credits) |

Zeiten aus `clock_gettime(CLOCK_MONOTONIC)`, µs = ns·⌈2³²/1000⌉ >> 32 (ohne Divisionshilfe). Decode- und Render-Thread zählen nur hoch; ein eigener Logger-Thread wacht per `delay(1000)` auf, bildet die Differenzen und schreibt mit `write()`. Langsame SD-Zugriffe bremsen das Dekodieren dadurch nicht. Kleine Ungenauigkeit: Ein Maximum kann beim Zurücksetzen zwischen zwei Sekunden verloren gehen.

## Technik
- Gesamter RC9-Code (Pipeline als Thumb-2, Config, Profiler; 2,5 KB) liegt in einem **neuen R+X-PT_LOAD bei VA 0x200000**, ans Dateiende angehängt (Offset 0x76000). Dafür wird der Programm-Header PT_NOTE umgewidmet. Er trug nur die QNX-Stack-Notiz `QNT_STACK` mit Größe 0 (= Standard) und 4 KiB Vorbelegung; ohne Notiz gelten die Lader-Standards.
- Alle bestehenden Bytes behalten ihre Datei-Offsets, PT_LOADs bleiben nach Adresse sortiert. Keine neuen Importe: `clock_gettime` 0x1048b4, `write` 0x104d04, `snprintf` 0x104af4, `delay` 0x104adc, `open` 0x1048c0 sind vorhandene PLT-Einträge.
- Die OEM-Decode-Funktion 0x126b88..0x126edb wird mit UDF gefüllt (unerreichbar). Umgebogen (bl → blx Thumb): Decode-Aufrufer 0x1252dc, Flush 0x12567c/0x126f20, Uninit 0x1267b0/0x126f30, Config-Hooks 0x124d98/0x125010/0x120cc4/0x120d08.
- Zustand im genullten RW-Ende: `pipe` 0x176740, `prof` 0x176778, `cfg_state` 0x176850..0x176f8c (`p_memsz` 0xb38→0x1390). Config-Puffer jetzt 1791 Byte.
- Unterschied zu RC8: RC8 schob eine Dateiseite ein (am Gerät bewährt), RC9 hängt stattdessen ein Segment an (neu, ungetestet).

## Prüfungen (30.11.2026, nur Host)
- `test_rc9_host.c` (cfg.c + pipeline.c gegen Mocks): GCC 13, Clang 18, ASan/UBSan, TSan. Profiler aus: 0 Uhr-Aufrufe, keine Datei. Profiler an: Kopfzeile, Zeilen im Format, Summen ≥ Maxima, alle Decodes erfasst. Zwei-Slot-Invariante und beide Fallbacks wie RC7.
- `emu_rc9.py`: führt im **echten RC9-Binary** unter Unicorn den Decode-Aufrufer (3 Frames, Slots wechseln, Render-Reihenfolge), den Flush-Hook, die Config-Hooks und den Profiler-Thread bis zur ersten Logzeile aus; `emu_rc8.py` läuft ebenfalls unverändert gegen RC9.
- `test_build_rc9.py <OEM>`: 6 Tests OK (Layout, nur erwartete Bytes, Header/Aufrufe, falsche Eingabe, Blob reproduzierbar, Emulation).

## Offen / Risiken
- Ob der QNX-Lader das angehängte Segment lädt und ob das Entfernen der Stack-Notiz etwas ändert, zeigt erst der Gerätetest. Startet AA nicht, über das Overlay auf RC8 zurückschalten.
- Messwerte sind Prozess-Sicht: `dec` enthält die Wartezeit auf den MCP-Coprozessor, nicht dessen reine Rechenzeit.

## Bauen
```sh
sh build_blob.sh                                   # aa.bin, aa.sym (clang/ld.lld)
python3 build_rc9.py /pfad/OEM/AndroidAuto out/    # out/AndroidAuto.RC9a-Profiler, out/mods/aa/aa.cfg
python3 test_build_rc9.py /pfad/OEM/AndroidAuto
```
