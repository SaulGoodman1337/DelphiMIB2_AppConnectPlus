# RC8-Config: Android-Auto-Einstellungen aus SD-Config (Prüfstand)

Status: **Prüfstand-Kandidat, nicht am Gerät getestet, kein Release.** Basis ist RC7-Pipeline (vom Owner am 30.11.2026 am Gerät bestätigt: „sehr flüssige Bedienung“). RC8 ändert am Verhalten nichts, solange keine Config da ist.

## Was RC8 macht
Beim ersten Bedarf liest AndroidAuto einmal pro Prozessstart die Datei

1. `/ramdisk/sdmods/aa.cfg` (Kopie, die das SD-Overlay beim Booten anlegt; SD darf danach gezogen werden)
2. sonst `/sdc1/mods/aa/aa.cfg` (für Installation ohne Overlay)

Fehlt die Datei, ein Schlüssel oder ist ein Wert ungültig, gilt der eingebaute RC7-Standard. Vorlage mit allen Schlüsseln: [`aa.cfg`](aa.cfg).

| Schlüssel | Gültig | Standard | Wirkung |
|---|---|---|---|
| `dpi` | 60..480 | 110 | `density` in `addSupportedConfiguration` |
| `credits` | 1..8 | 4 | `setMaxUnackedFrames` |
| `fps` | 30, 60 | 60 | `frameRate` (Lib macht aus 60 → 60 fps, sonst 30 fps) |
| `resolution` | `800x480` | 800x480 | `codecResolution` 1 |
| `make`, `model`, `year`, `vehicle_id` | 1..63 Zeichen | Wert des Radios | Fahrzeug-Kennung |
| `hu_make`, `hu_model`, `hu_sw_build`, `hu_sw_version` | 1..63 Zeichen | Wert des Radios | Head-Unit-Kennung |

720p/1080p werden bewusst ignoriert: Die Lib kennt sie (`codecResolutionToPixels`, Enum 2/3), aber der MCP-Decoder ist im Boot-Image (STDF, `-dw/-dh 1024x480`, 32 MiB) für max. 1024x480 konfiguriert; 720p bräuchte ~38 MiB Decoder-Pool.
Die Kennung wird nach den OEM-Settern gesetzt; die Zertifikate (`setClientCreds`) bleiben unberührt. Eine Entwickler-Kennung (z.B. „Google / Desktop Headunit“) nur am Prüfstand, nie im Fahrzeug.

## Technik (statisch belegt)
- OEM-Stellen: Credits `bl 0x125b88` bei VA 0x124d98 (`mov r1,#4` davor), Video `bl addSupportedConfiguration@plt 0x104e78` bei 0x125010 (r1 Auflösung, r2 FPS, Stack+4 Dichte, Stack+12 10000), Fahrzeug-Kennung `bl 0x120aa4` bei 0x120cc4 (Felder +0x14/+0x30/+0x4c/+0x68), Head-Unit-Kennung `bl 0x120b14` bei 0x120d08 (+0x84/+0xa0/+0xbc/+0xd8). Beide Setter rufen nur `std::string::assign` (0x12231c → 0x1146f0); Feldabstand 0x1c = `sizeof(std::string)`.
- Die vier `bl` werden zu `blx` auf Thumb-2-Hooks ([`cfg.c`](cfg.c)). Die Hooks rufen die OEM-Funktion mit ggf. ersetztem Wert bzw. danach `std::string::assign(const char*)` (0x106bcc, exportiert). Dateizugriff über vorhandene PLT-Einträge `open` 0x1048c0, `read` 0x104b30, `close` 0x104d64. **Keine neuen Importe.**
- Platz: Die Datei bekommt vor dem RW-Segment eine eingeschobene Seite (0x1000 Byte). Das RX-Segment wächst von 0x74bfc auf 0x75000 (1012 Byte Code bei VA 0x174bfc..0x174ff4), RW-Offset 0x74bfc→0x75bfc, DYNAMIC 0x75000→0x76000, Section-Offsets und `e_shoff` +0x1000. **Alle virtuellen Adressen bleiben gleich.** Schlüssel- und Pfadliste (143 Byte) liegen im freien Rest der RC7-Decode-Region (0x126e44). Zustand inkl. 2-KiB-Puffer im genullten RW-Ende 0x176780..0x176fb4 (`p_memsz` 0xb84→0x13b8, gleiche Seite).
- Einmaliges Laden threadsicher per `ldrex/strex` (Compare-and-Swap), Puffer begrenzt (2047 Byte, längere Dateien werden abgeschnitten), UTF-8-BOM, CRLF, Leerzeichen um `=` und `#`-Kommentare werden toleriert.

## Prüfungen (30.11.2026, nur Host, keine Zielausführung)
- `test_cfg_host.c`: Parser und Hooks gegen Mocks, GCC 13 + Clang 18, ASan/UBSan, TSan (3 Läufe): `PASS defaults, full config, fallback/invalid, partial, oversize, concurrent`.
- `emu_rc8.py`: führt die vier gepatchten ARM-Aufrufstellen im **echten RC8-Binary** unter Unicorn (ARMv7) aus, inkl. ARM→Thumb→ARM-Übergängen und der echten OEM-Credits-Funktion, mit gemockten `open/read/close/assign`: `PASS emulated call sites: defaults, full config, /tmp precedence, template`.
- `test_build_rc8.py <OEM>`: 7 Tests OK (Größe, Datei = RC7 + eine Seite, nur erwartete virtuelle Bytes anders, Hooks, falsche Eingabe abgelehnt, Blob reproduzierbar, Emulation).
- Hashes: `cfg.bin` f199fa13…9ebe, `cfg-lists.bin` e9bd0012…2233, `AndroidAuto.RC8-Config` 86af69f1efb2ebb00c4ef10b0ce4b0c49a28024eb4039b9a1ede6cc36303816e (487063 Byte).

## Offen / Risiken
- Nicht am Gerät getestet. Ob der QNX-Lader (`ldqnx.so.2`) die verschobenen Datei-Offsets wie erwartet lädt, ist nur nach ELF-Regeln belegt (Lader arbeitet mit `p_offset`/`p_vaddr`).
- Größere Datei (487063 statt 482967 Byte); `hashes.txt` ist laut Owner irrelevant (keine Firmware-Updates mehr).
- Wirkung anderer Kennungen auf Telefon-Seite (z.B. Fahrmodus-Regeln) nicht geprüft.

## Bauen
```sh
sh build_blob.sh                                   # cfg.bin, cfg-lists.bin, cfg.sym (clang/ld.lld)
python3 build_rc8.py /pfad/OEM/AndroidAuto out/    # out/delphi60fps/ + out/mods/aa/aa.cfg
python3 test_build_rc8.py /pfad/OEM/AndroidAuto
```

## Installation ohne SD-Overlay (Prüfstand, nur durch den Owner)
Inhalt von `out/` ins Wurzelverzeichnis der SD kopieren (Ordner `delphi60fps` und `mods`). `AndroidAuto.backup` liegt bereits bei.
```
ksh /sdc1/delphi60fps/install.sh aa8        # RC8 aktivieren, danach Radio neu starten
ksh /sdc1/delphi60fps/uninstall.sh rc7      # zurück auf RC7-Pipeline
ksh /sdc1/delphi60fps/uninstall.sh aa       # zurück auf OEM
```
Mit SD-Overlay übernimmt das Overlay die Binary und kopiert `mods/aa/aa.cfg` nach `/ramdisk/sdmods/aa.cfg`.
