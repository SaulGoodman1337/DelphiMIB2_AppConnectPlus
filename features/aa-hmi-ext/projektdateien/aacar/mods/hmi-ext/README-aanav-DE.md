# aanav: Android-Auto-Abbiegepfeile im Kombi (Issue #5)

Status: **Prüfstand-Kandidat, nicht am Gerät getestet.** Teil des gemeinsamen HMI-Bundles `AAHmiExt` (ID 77). `aahmi.Activator` startet `aanav.Component` 5 s nach dem HMI-Start in einem eigenen Thread mit niedriger Priorität.

## Datenweg
- AndroidAuto (RC10+ mit `navtrace=1`) schreibt jede Navigationsnachricht des Telefons nach `<Karte>/mods/log/nav.log`. Es ist **keine** neue native Schnittstelle nötig.
- `aanav` liest das Ende dieser Datei alle 250 ms (`Guidance`).
  - Protokoll 1.3: Zeilen `S`, `T` und `D`.
  - Protokoll 1.7 (RC21+): `U type=8006/8007` (Protobuf).
- `Mapper` übersetzt das AA-Manöver in `mainElement` und `direction` des BAP-ManeuverDescriptor.
- `Sink` schreibt dieselben ASL-Listen wie die VW-Navigation:
  - 751/838 ManeuverDescriptor
  - 744 TurnToInfo (Straße)
  - 741 Distanz in Metern, Einheit 0 wie bei VW, Annäherungsbalken unter 300 m
  - Datenpunkt 732 RouteGuidanceState := 1. Das ist die Freigabe des Eigentümers vom 30.11.2026, nie 2.

## Arbitration (streng)
- Geschrieben wird nur, wenn alle drei Bedingungen gelten:
  - Das Telefon meldet Navigation aktiv (`S 1`).
  - In den letzten 6 s kam eine Zeile.
  - Die VW-Navigation führt keine Route (`ASLNavigationGuidanceAPI.getGuidanceState() == 0`). Fehler zählen als „VW führt“.
- Übernimmt die VW-Navigation, hört `aanav` sofort auf und fasst nichts mehr an.
- Endet die AA-Führung, setzt `aanav` die Listen leer und 732 auf 0. Gründe für ein Ende: `S 2`, 6 s Stille, AA-Neustart (neuer Kopf im Log) oder Kanal zu.
- Abschalten: Datei `<Karte>/mods/HMI_OFF_aanav.Component` anlegen.

## Abbildung (Annahmen markiert)
| AA 1.3 (Ereignis) | Kombi |
|---|---|
| 1 Losfahren, 2 Namenswechsel, 14 geradeaus, 0 unbekannt | FOLLOW_STREET (11) |
| 3/4/5 leicht/normal/scharf abbiegen | TURN (13), 45/90/135 Grad zur Seite |
| 6 Wenden | UTURN (25) |
| 7 Auffahrt | TURN, 45 Grad |
| 8 Ausfahrt | EXIT_RIGHT/LEFT (15/16) |
| 9 Gabelung, 10 Einfädeln | FORK_2 (19) bzw. CHANGE_LANE (12), 30 Grad |
| 11 Kreisel Einfahrt | PREPARE_ROUNDABOUT (29) |
| 12 Kreisel Ausfahrt, 13 Kreisel komplett | EXIT_ROUNDABOUT_TRS_RIGHT (26) bzw. ROUNDABOUT_TRS_RIGHT (21), Ausfahrtrichtung aus dem Winkel |
| 19 Ziel | NEAR_DESTINATION (4), unter 30 m ARRIVED (3) |

Die 1.7-Typen folgen der Nummerierung `androidx.car.app Maneuver.TYPE_*`. Belegt ist bisher nur Typ 1 (Losfahren). Ab Typ 30 (Kreisel, Ziel) ist die Zuordnung angenommen.

**Offen:** Die Kodierung von `direction` ist im HMI nicht dokumentiert. Angenommen ist: ein Byte pro Vollkreis, 0 = geradeaus, im Uhrzeigersinn. Prüfen lässt sich das mit `test=1` in `mods/aanav.cfg`: Der Pfeil dreht sich dann alle 4 s um 45 Grad, im Kombi steht „Test dir=…“. Sind links und rechts vertauscht, `dir_cw=0` setzen. Mit `test=2` laufen alle Symbole nacheinander durch.

## Log
`<Karte>/mods/log/hmi-ext.log`, Zeilen `aanav …`: Start, „cluster on“, jedes neue Manöver mit `main`, `dir`, Distanz und Straße, „released“ bzw. „OEM navigation active“.

## Prüfungen (Host)
`sh test/aanav/run.sh`:
- `HostTest`: Parser und Abbildung gegen die echten Gerätelogs vom 30.11. (1.3 und 1.7), 56 Prüfungen.
- `ComponentTest`: Lese-Schleife, Arbitration und ASL-Schreibvorgänge gegen Stub-Klassen. Geprüft werden:
  - Alte Logzeilen werden nicht angezeigt.
  - 732/751/838/744/741 werden geschrieben.
  - Es wird nur geschrieben, was sich geändert hat.
  - VW-Navigation aktiv: kein Schreibzugriff.
  - Übernahme danach, Freigabe bei Stille und bei `S 2`.
