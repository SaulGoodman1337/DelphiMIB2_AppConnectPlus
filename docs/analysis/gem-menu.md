# GEM als Auswahlmenue fuer AA-Varianten und aa.cfg (30.11.2026)

Firmware MST2_EU_VW_P0879D, Quelle `EXTBIN_APPS.bin` (mib2patch, gzip + GNU-tar).

## Befunde

- **GEM-Ordner**: `runHMI.sh` setzt `-Dde.audi.gem.path.esdfiles=/extbin/apps/GEM`, mit `/tmp/production` `/extbin/apps/GEM_PROD`. **Am Radio (30.11.2026) laedt das GEM GEM_PROD** (Hauptseite "MIB_STD2_VW_ESD_reduced_V07", Punkte analogtuner, debugging, engineering, debugging mlp, irc, navigation), obwohl boot.sh `/tmp/developer` sieht. Der Link liegt deshalb in beiden Ordnern.
  auf Produktionsgeraeten (`/tmp/production`) `/extbin/apps/GEM_PROD`.
  Daniels Radio ist ein Entwicklergeraet, also `/extbin/apps/GEM` (59 OEM-Dateien).
- **Neu einlesen bei jedem Oeffnen**: `ScreenController.onEnter()` startet jedes Mal
  den Thread `GEM-ParserThread` (`ESDFileParser.start`). Neue oder geaenderte
  `.esd`-Dateien wirken also ohne Radio-Neustart.
- **Dateiauswahl**: alle Namen mit Endung `.esd` (ohne Gross/Klein), sortiert mit
  `Arrays.sort` (ASCII: Grossbuchstaben vor Kleinbuchstaben).
- **Fehlerverhalten**: Eine `IOException` beim Lesen (z. B. Link ins Leere) beendet
  das Einlesen ab dieser Datei; die schon gelesenen Seiten bleiben. Deshalb heisst
  die Datei `zz_AA-Mods.esd` (sortiert hinter alle OEM-Dateien). Getestet mit dem
  echten Parser aus `GEM.jar` auf dem PC: Link ins Leere -> alle OEM-Seiten da.
- **Seitenname**: `screen "<Name>" "<Eltern>"`, beliebige Zeichen (die Pruefung
  `isScreenNameValid` liefert immer true), Verknuepfung ohne Gross/Klein.
  Mehrere Seiten pro Datei moeglich, Unterseiten erscheinen in der Elternseite.
- **Skripte**: Element `script`, `value sys 1 <key> "<pfad> [args]"`
  (`SystemAccessor.storeString`, Namespace 1):
  - `0x0100`: Skript ohne Parameter (OEM nutzt nur das), `0x0101` ebenso,
  - `0x0102`: Leerzeichen-getrennte Parameter an das Skript,
  - `0x0200`: ohne Rueckmeldung, `0x0300`: Rohbefehl (gesperrt).
  Das Skript wird direkt ausgefuehrt (braucht x-Recht und `#!`), Ausgabe geht in die
  GEM-Konsole (`ConsoleScreen`, Puffer 192 Zeilen). Fehlt die Datei, zeigt GEM
  "Script not found".
- **AP-Schutz**: Im GEM-Ordner sind nur `OnlineCoreServices.esd` und
  `OnlineServices.esd` in der CRC-Kette (siehe PR #47). Eine zusaetzliche Datei
  aendert den Wert nicht.

## Umsetzung (`release/sd-overlay/menu`, frueher release/sd-menu)

- `/extbin/apps/GEM/zz_AA-Mods.esd` ist ein Link auf
  `/ramdisk/sdmods/menu/zz_AA-Mods.esd` (einmalig per `INSTALL_MENU`).
- `boot.sh` kopiert `mods/menu/menu.sh` in den RAM und erzeugt die Seite bei jedem
  Start neu (`menu.sh gen`): alle Varianten der Karte, aktuelle Werte, "<- aktiv".
- Jede Auswahl ruft `menu.sh <befehl>` auf, schreibt die Karte (aa.cfg mit
  Sicherung, Schalter AA_RCn/ENABLE_AA/AA_PROTO), aktualisiert die RAM-Kopien und
  erzeugt die Seite neu. "Aenderungen anwenden" startet AA neu, bei verbundenem
  Telefon erst nach dem Abziehen.
- Gepruefte Seite: 0 Parserfehler mit allen 59 OEM-Dateien (PC-Lauf von `GEM.jar`).

## Offen (am Radio pruefen)

- Oeffnet das GEM mit langem Druck auf MENU (sonst 5F-Anpassung Entwicklermodus)?
- Laeuft das GEM-Skript mit Rechten fuer `slay` und Schreiben auf die Karte?
- Folgt `File.list`/`FileReader` auf dem Radio dem Link nach `/ramdisk`?
