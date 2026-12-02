# SD-Image für die Navi-Testfahrt am 2026-12-02

Datei: `mib2-sd-image-gesamttest-fahrt-20261202.zip` (Projektdateien `sd-overlay/`), 23152906 Bytes
sha256: `a01b628421cd29d3f6f4a25118913210b82e152346814bca93bc1235f034b60b`

## Inhalt

Stand wie gesamttest 198ea72 (Overlay-Branch `claude/project-thread-w0nksa`):

- RC36-AA6T als Standard (`AA_RC36`, Binary sha 0e99f45f), aa.cfg mit trace=1, huui=2, radio=2, cmedia=1, copy=4, AA_PROTO=62
- Menü mit huui- und trace-Eintrag (menu.sh 11e82215)
- HMI-Jar fa61a1cd (aaradio, aabatt), BT_PERSIST mit Diagnose, alle Logger an
- Liste aller Dateien mit Prüfsummen: `SHA256SUMS-inhalt.txt`

## Unterschied zum gesamttest

Der Schalter `mods/RUN_VBENCH` fehlt. Der Software-Decoder-Benchmark belegt 90 s nach dem Radiostart etwa 5 Minuten lang die CPU voll, Android Auto ist in der Zeit nicht nutzbar. Für eine Navi-Fahrt ist das störend. Der Ordner `mods/vbench` ist weiter enthalten; zum Nachholen eine leere Datei `mods/RUN_VBENCH` anlegen und das Radio im Stand starten.

## Prüfungen

- Alle Prüfsummen aus SHA256SUMS.txt stimmen, ZIP-Test ohne Fehler.
- AP-Regel: kein Skript schreibt in eine der 11 geschützten Dateien (Suche über alle .sh und den Starter, nur Kommentare als Treffer).
- FAT: keine Namen, die sich nur in Groß- und Kleinschreibung unterscheiden.
- RC35 und RC36 sind nur im Emulator geprüft, RC34 ist auf dem Gerät gefahren.

## Was die Fahrt liefern soll

`mods/log/aatrace.log` (alle Protokollnachrichten), `aa6.log` (Design-Anfrage, H-Zeilen), `radio.log`, `cmedia.log`, `nav.log`, `crash.log`, `btpers.log`.

# Zweite Fahrt-ZIP vom selben Tag (mit RC37)

Datei: `mib2-sd-image-gesamttest-fahrt2-20261202.zip`, 23328095 Bytes
sha256: `f7a782a7ac2f82e70d86ad8d6af275da1af24e323636547820e001df3cf165bc`

Basis ist der gesamttest von 07:06 (mit hmilat-Fix 7a6911a, `HMI_LAT` = `45 90`). Unterschiede:

- RC37-AA6S als Standard (`AA_RC37`), aa.cfg zusaetzlich vr_media=1, car_name=Golf, ping_to=8000 (fuel auskommentiert)
- Menue mit Seite "AA 6.x Auto-Angaben (RC37)"
- Schalter `mods/RUN_VBENCH` entfernt
- Dateiliste: `SHA256SUMS-inhalt-fahrt2.txt`

Pruefungen wie oben: Pruefsummen, ZIP-Test, AP-Regel, FAT. RC35 bis RC37 nur im Emulator geprueft.

# Dritte Fahrt-ZIP (wie fahrt2, mit Diesel)

Datei: `mib2-sd-image-gesamttest-fahrt3-20261202.zip`, 23328110 Bytes
sha256: `a5a8afb6766b355b624aef6ffaf95229053e9b50372b2bf2e60614fe021f047f`

Einziger Unterschied zu fahrt2: aa.cfg `fuel=3` (Diesel) ist aktiv. Dateiliste: `SHA256SUMS-inhalt-fahrt3.txt`. Gleiche Pruefungen.
