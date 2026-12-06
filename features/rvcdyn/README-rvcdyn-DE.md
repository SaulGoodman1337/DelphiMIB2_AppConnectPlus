# rvcdyn – dynamische Rückfahrlinien

**Befund (03.12.2026):** Die grünen/roten Hilfslinien der Low-Kamera sind im Videobild der Kamera eingebrannt (kein
Kamera-Steuergerät 6C, `/ifs2/RearViewCam` und die HMI zeichnen keine Linien). Sie lassen sich nicht verbiegen. rvcdyn
legt deshalb **zusätzlich** gelbe Fahrspurlinien über das Bild, die dem Lenkwinkel folgen. Vollständige Analyse:
`docs/analysis/rueckfahrkamera-dynamische-linien.md` im privaten Repo.

## Stufe 1 (dieses Paket)

Nur OEM-Werkzeug und vorberechnete Bilder, kein eigenes Binary:

- `mods/bin/rvcdyn/rvcdyn.sh` – Testskript (GEM: AA Module → „Rueckfahrkamera Linien (Test)“).
- `mods/bin/rvcdyn/png/` – 37 PNG 800×480 mit Alphakanal: `var1..6.png` (Sichtbarkeitsprobe, große Nummer) und
  `s_m450 … s_p450.png` (Lenkradwinkel −450° … +450°, Schritt 30°). Erzeugt mit `tools/gen_png.py`.
- `mods/config/rvcdyn.cfg` – `variant`, `sign`, `scale`, `delay`, `live_sec`.
- Anzeige über `/extbin/apps/bin/iv` (OEM-Bildbetrachter, Kopie als `/ramdisk/rvcdyn/rvcview`), Fenster mit
  Z-Order 255, Hintergrund transparent, **Selbstabschaltung nach 3–6 s** (`-qat`).
- Lenkwinkel aus `/ramdisk/sdmods/aa_car` (`steer_deg10`, schreibt die HMI-Komponente aacar einmal pro Sekunde aus
  `DynamicVehicleInfoHighFrequent.wheelAngle`).
- Log: `/ramdisk/rvcdyn/rvcdyn.log`, gesammelt nach `mods/log/rvcdyn.log` (nach der Probe und am Ende).

Sichtbarkeitsprobe, Varianten (je 6 s):

| Nr. | iv-Argumente | Idee |
|---|---|---|
| 1 | `-z=255` | normales Fenster ganz oben |
| 2 | `-z=255 -layer=1` | WFD-Pipeline/Layer 1 |
| 3 | `-z=255 -layer=2` | Layer 2 |
| 4 | `-z=255 -wname=DPY_OPS` | Name der OPS-Ebene, die im Kamerakontext aktiv sein könnte |
| 5 | `-z=255 -wname=DPY_HMI2` | zweite HMI-Ebene |
| 6 | `-z=255 -layer=3` | Layer 3 |

## Test im Auto

1. Motor an, stehen, Fuß auf der Bremse.
2. GEM → AA-Mods → AA Module → Rueckfahrkamera Linien (Test) → „Test starten“.
3. Innerhalb von 20 s den Rückwärtsgang einlegen. Die Kamera erscheint.
4. Nummern 1–6 nacheinander beobachten: **Welche Nummern sind zu sehen? Liegen die gelben Linien bei geradem Lenkrad
   ungefähr auf den grünen?**
5. Danach 60 s Live-Test: Lenkrad langsam von Anschlag zu Anschlag drehen. Biegen die gelben Linien mit? In die
   richtige Richtung? Wie träge?
6. Zusätzlich hilfreich: Foto des Kamerabilds mit Maßband auf dem Boden (0,5 m, 1 m, 2 m, 3 m hinter dem
   Stoßfänger) für die Kalibrierung.

Bekannte Grenzen von Stufe 1: Umschaltung höchstens 1× pro Sekunde (Lenkwinkel-Datei 1 Hz, `sleep` ganzzahlig),
kurzes Flackern beim Fensterwechsel möglich, Kalibrierung aus dem Foto vom 03.12. geschätzt (Annahmen in
`tools/gen_png.py`). Das iv-Fenster liegt über dem ganzen Display; Tippen auf das X der Kamera kann während des Tests
ins Leere gehen.

## Stufe 2: nativer Dienst (gebaut 03.12.2026 abends)

Ergebnis Stufe 1 (Daniel, 03.12.): Varianten 1–5 sichtbar, Lenken ±490° ok, aber ruckelig (1 Hz Datei, Schleife
1,15 s, iv-Neustart je Bild, 30°-Stufen). Stufe 2 behebt das:

- `mods/bin/rvcdyn/rvcdyn` (Quelle `src/rvcdyn.c`, Bau `build.sh`, ntoarmv7-gcc 4.4.2 `-marm`, ca. 16 KB):
  ein Prozess, ein screen-Fenster (RGBA8888, Z-Order 255, wie iv Variante 1), zwei Puffer. Linien werden
  **stufenlos** mit Kantenglättung direkt in den Puffer gezeichnet, nur wenn sich der Lenkwinkel ändert.
  libscreen per `dlopen` (kein Link gegen VW-Bibliotheken). Property-Nummern aus OEM-AndroidAuto/iv belegt.
- Fenster nur über dem Linienbereich (`win_x=0 win_y=170 win_w=740 win_h=262`): das X der Kamera oben rechts und
  das Einstell-Symbol unten rechts liegen außerhalb und bleiben bedienbar (Stufe 1 deckte das ganze Display ab).
- Fenstername `DPY_PUBLIC_SPLASHSCREEN_TOPMOST` (`win_name`), keine Z-Order: screen-cda ordnet Fenster über den
  Namen einer Ebene zu, OEM-iv hängt bei `-z=255` `_TOPMOST` an den Namen und setzt selbst keine Z-Order. Mit dem
  Namen „rvcdyn“ (Karte ae25e525) war das Fenster trotz VISIBLE=1 unter dem Kamerabild (Log 03.12. 22:33).
- Kein VISIBLE/ZORDER: screen-cda erlaubt diese Properties nur dem Fenstermanager (slog „win_perm: unauthorized set
  property … pname 51/54“). Das Fenster wird beim Einblenden angelegt und beim Ausblenden zerstört; ohne `vis`
  existiert kein Fenster.
- Eingabe alle 40 ms: `/ramdisk/sdmods/rvc` (`steer_deg10=`, `vis=`), sonst `aa_car` (1 Hz). Die schnelle
  Datei schreibt aacar mit `rvc=1` (beim HMI-Thread angefragt).
- Sichtbar nur bei `vis=1` (HMI meldet Kameraansicht, kommt mit aacar) oder per GEM „Linien 90 s anzeigen“
  (`/ramdisk/rvcdyn/force`). Sonst Fenster unsichtbar, 5 Abfragen/s, keine Zeichenarbeit.
- Kennlinie linear `ratio=15` (aus Anschlag ±490° und 10,9 m Wendekreis), Kalibrierung `cal=` in `rvcdyn.cfg`.
- Start in `boot.sh` (`boot-snippet.sh`), Standard `enable=1`; GEM-Seite neu: `menu-rvcdyn-stufe2.patch`.
- Log: `mods/log/rvcdyn-native.log` (nur Zustandswechsel und alle 5 s bei sichtbarem Overlay).

Host-Tests: `bash test/native_test.sh` (echte Hauptschleife gegen libscreen-Attrappe: unsichtbar ohne vis,
genau ein Bild je Lenkwinkeländerung, force läuft ab, sauberes Ende) und `bash test/host_test.sh` (Stufe-1-Skript).

## Sicherheit / AP-Protection

Liest nur; schreibt nur `/ramdisk/rvcdyn` und `mods/log/rvcdyn.log` bzw. `mods/config/rvcdyn.cfg`. Kein Pfad der
AP-Liste wird berührt, `/ifs2` nur gelesen. Die OEM-Kamera (RearViewCam, CarServices, HMI-Ansicht) bleibt unverändert;
fällt das Skript aus, verschwindet das Overlay spätestens nach 6 s von selbst.

## Host-Test

`bash test/host_test.sh` (Radio-Pfade umgebogen, iv/pidin als Attrappen): Varianten-Argumente, Lenkwinkel →
Bild (inkl. Begrenzung ±450°), set/get, Log auf der Karte.
