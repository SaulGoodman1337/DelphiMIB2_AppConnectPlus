# aakompakt: Kompaktanzeige über der AA-Wetterkachel

Status: **Stufe 1 gebaut, Host-Tests grün, am Radio ungetestet.** Ausführliche Begründung und Befunde:
`docs/analysis/aa-kompaktanzeige-wetterkachel.md` im Repo Mib2DelphiAppconnect60fpsmod.

## Was es tut

Android Auto zeigt in der geteilten Coolwalk-Ansicht kleine Kacheln (z. B. Wetter). Eine Handy-App kann keine
dieser Kacheln belegen. Deshalb zeichnet das Radio selbst: Der native Dienst `mods/bin/aakompakt/aakompakt`
legt ein eigenes screen-Fenster (RGBA8888, Z-Order 255) an die Stelle der Wetterkachel und zeigt darin
Fahrzeugwerte (Standard: Öl, Getriebe, Batterie, Außen) im Stil einer AA-Karte.

## Datenwege

| Was | Quelle |
|---|---|
| Werte | `/ramdisk/sdmods/aaapp/values.txt` (HMI-Komponente aaapp, jede Sekunde, `v.<name>=<wert>`, `--` = kein Wert); Rückfall `/ramdisk/sdmods/aa_car` (`temp_c10`, `range_km`, `rpm`) |
| Sichtbarkeit | `/ramdisk/sdmods/aa_vis` (`vis=0|1`, `z=`, `t_ms=`) aus AndroidAuto ab **RC48-AA6S**: Hook am OEM-Handler `FUN_00112e18`, den die HMI zum Ein-/Ausblenden des AA-Fensters ruft. Lesestand ohne `t_ms` = halb geschrieben, wird verworfen |
| GEM-Test | `/ramdisk/aakompakt/force` (`<sekunden> [cal]`) |
| Bildschirmfoto | `/ramdisk/aakompakt/capture` → `mods/log/aakompakt-bild-N.bmp` (screen_read_display) |
| Neu laden | `/ramdisk/aakompakt/reload` (das Skript legt sie nach jedem `set` an, FAT-mtime hat nur 2 s Raster) |

Ohne `aa_vis` (AndroidAuto älter als RC48) bleibt das Fenster unsichtbar, außer im GEM-Test.

## Warum das Fenster über dem AA-Bild liegt

`graphics.conf` (jacinto6): gfx = Pipeline 4 mit Hardware-ZOrder 3, video1..3 = Pipeline 1..3 mit ZOrder 2..0.
Fenster ohne eigene Pipeline werden in die gfx-Ebene komponiert. Das OEM-AA-Fenster ist NV12 mit einer
Pipeline aus seiner Konfiguration. Liegt es auf einer Video-Pipeline, ist gfx darüber; liegt es in gfx,
entscheidet die Z-Order (wir 255). rvcdyn Stufe 1 hat gezeigt: ein iv-Fenster mit z=255 liegt sichtbar über
dem Kamerabild.

## Dateien

```
mods/bin/aakompakt/aakompakt      QNX-Binary (ARM, -marm), nur libc.so.3, libscreen per dlopen
mods/bin/aakompakt/aakompakt.sh   Steuerung (start/down/show/cal/stop/foto/preset/move/size/felder/set/get/status)
mods/config/aakompakt.cfg         Lage, Felder, Farben, gate, mode
boot-snippet.sh                   Zeile für mods/boot.sh (nach rvcdyn)
menu-aakompakt.patch              GEM: 3 Seiten unter "AA Module" (Kompaktanzeige, Lage, Werte), je <= 10 Einträge
src/aakompakt.c, src/font.h       Quelle; font.h aus tools/gen_font.py (Inter, SIL OFL 1.1)
test/host_test.sh                 Skript-Test (Attrappen für pidin/slay)
test/native_test.sh               Hauptschleife gegen libscreen-Attrappe (test/mock_screen.c)
```

## Bedienung im GEM (AA Module)

- **AA Kompaktanzeige (Wetterkachel)**: Anzeige 60 s zeigen, Rahmen + Koordinaten 120 s, Bildschirmfoto in 10 s,
  an/aus, Status.
- **AA Kompaktanzeige Lage**: Vorlagen unten links (Standard) / unten rechts / rechts oben / rechts unten,
  10-px-Schritte, größer/kleiner. Änderungen wirken sofort, auch während der Rahmen sichtbar ist.
- **AA Kompaktanzeige Werte**: Feldsätze a (Öl, Getriebe, Batterie, Außen), b (Öl, Außen, Verbrauch,
  Reichweite), c (Öl, Batterie groß), d (6 Werte).

Die Startlage ist eine Schätzung für 800x480. Genau einstellen: "Bildschirmfoto in 10 s" tippen, zu AA
wechseln, Foto aus `mods/log` schicken, dann setzen wir x/y/w/h passend.

## Log

`mods/log/aakompakt.log`: Start, Fenster (Größe, stride, zorder, sens), jede Änderung von aa_vis und der
Sichtbarkeit, cfg-Neuladen, Ergebnis des Bildschirmfotos (Anzahl nicht schwarzer Stichproben: fast schwarz =
AA liegt auf einer Video-Pipeline, die die Komposition nicht enthält).

## AP-Schutz

Schreibt nur `/ramdisk/aakompakt`, `mods/config/aakompakt.cfg`, `mods/log/aakompakt*`. Keine OEM-Datei, kein
Pfad der Schutzliste. Kein Window-Manager-Kontext (den belegt die HMI, sloginfo "flags 0x9"); das
Bildschirmfoto versucht einen normalen Kontext und danach einen Display-Manager-Kontext (Flag 8), nur auf Anforderung.

## Bauen und testen

```
python3 tools/gen_font.py > src/font.h      # nur bei Schriftänderung
./build.sh                                   # QNX-Toolchain (memory: qnx650-linux-arm-subset.tgz)
bash test/host_test.sh && bash test/native_test.sh
cc -DHOST_TEST -o /tmp/aak src/aakompakt.c && /tmp/aak <cfg> /tmp/log /tmp/karte.bmp [cal]   # Vorschau
```

## Offen

1. Radiotest: Ist das Fenster über dem AA-Bild sichtbar (GEM "Anzeige 60 s zeigen")? Falls nicht: `mode=1`
   (OEM-iv) oder `pipeline`/`zorder` variieren.
2. Lage der Kachel genau messen (Bildschirmfoto bzw. Handyfoto).
3. Coolwalk ändert das Layout (Vollbild-Karte, App-Liste, Tastatur): Stufe 1 deckt dann trotzdem die
   eingestellte Stelle ab. Stufe 2: Kachel automatisch erkennen (aus dem Bildschirmfoto, falls AA in der
   Komposition liegt, sonst über Pixelproben im AndroidAuto-Blob am dekodierten Bild).
