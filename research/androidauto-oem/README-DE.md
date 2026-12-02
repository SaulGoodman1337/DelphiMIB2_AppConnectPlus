# AndroidAuto – Delphi 08xx: statischer Binary-Atlas

Stand 29.11.2026. Untersuchte Quelle: hochgeladenes Originalbackup AndroidAuto, 482967 Bytes, SHA-256 `797264def1eb4bc96d3b8adcb63d54c3344d50889f760a23e69b2bc574cb81e0`. Keine Ausführung des OEM-Programms, keine Geräteänderung. Keine OEM-Sicherheitsmechanismen verändern. RC1 funktionierte laut Eigentümer ohne gemeldeten AP-Protection-/EMB-Wechsel im bisherigen Test; keine allgemeine Sicherheitsgarantie. RC3-Test läuft laut Eigentümer, Ergebnis offen.

## Inhalt und Grenzen

| Datei | Inhalt |
|---|---|
| 01-disassembly.asm | LLVM-ARM-Disassembly sämtlicher ausführbarer Sektionen (.init, .plt, .text, .fini) |
| 02-elf-inventory.txt | readelf -aW: Header, Sections, Segmente, Relocations, dynamische Symbole, Attribute |
| 03-dynamic-symbols.txt | demangelte dynamische Symbole |
| 04-strings.txt | GNU strings, ASCII-Fundstellen ab 5 Zeichen mit Datei-Offsets |
| 05-section-hex.txt | Hexdump der dateibasierten Sektionen |
| 06-symbols.tsv | Symbolinventar mit Namen, VA, Größe und Typ |
| 07-direct-calls.tsv | direkte BL/BLX-Aufrufe aus linearer Disassembly mit Zieladresse und verfügbarem Namen |
| 08-function-candidates.tsv | heuristische Funktionseinstiege aus Prologen, direkten Aufrufzielen und vorhandenen Symbolen |
| 09-source-path-hints.txt | originale Pfadstrings zu Quellmodulen |
| 10-patch-atlas.md | priorisierte Forschungsbereiche, bestätigte Parameter und Grenzen |

Die Datei ist ELF32 ARM little endian EABI5, stripped, QNX-Interpreter /usr/lib/ldqnx.so.2. Entry 0x105230. .text: VA 0x105230, Dateioffset 0x5230, Länge 0x62b08. 25 Section-Header, 6 Program-Header. 347 dynamische Symboltabelleneinträge (inkl. Nullsymbol), 234 UND-Einträge, 55 definierte FUNC-Symbole, 13 NEEDED-Bibliotheken. Die rohe LLVM-Ausgabe enthält 101680 wortweise erkannte Ausgabezeilen, davon 1274 `<unknown>`; Literalpools werden zum Teil als Instruktionen interpretiert. Indirekte Aufrufe, Tailcalls, Sprungtabellen und exakte Funktionsgrenzen fehlen im heuristischen Index; Symbolnamen sind teils PLT-Importe. Kein vollständiger Callgraph. `readelf -aW` meldet eine zu kurze QNX-Note; der übrige ELF-Bericht wurde erzeugt. Kein Decompiler in der Arbeitsumgebung vorhanden; keine automatische C/C++-Dekompilierung, kein rekonstruierter Originalquelltext. Für vollständige semantische Analyse sind Ghidra (ARM little endian), Bibliotheken, manuelle Typrekonstruktion und weitere Validierung erforderlich.

## Reproduktion

```sh
sha256sum AndroidAuto
llvm-objdump -d --triple=armv7-none-eabi --demangle AndroidAuto > disassembly.asm
readelf -aW AndroidAuto > elf.txt
readelf --dyn-syms -W AndroidAuto | c++filt > symbols.txt
strings -a -t x -n 5 AndroidAuto > strings.txt
llvm-objdump -s AndroidAuto > sections.txt
```
