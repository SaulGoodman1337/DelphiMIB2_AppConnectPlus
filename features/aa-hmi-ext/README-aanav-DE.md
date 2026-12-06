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
  - Die letzte Zeile ist höchstens 10 min alt. Das Telefon schickt nur bei Änderungen, beim Stehen oft nur alle 10 bis 60 s (Gerätelog vom 30.11.).
  - Die VW-Navigation führt keine Route (`ASLNavigationGuidanceAPI.getGuidanceState() == 0`). Fehler zählen als „VW führt“.
- Übernimmt die VW-Navigation, hört `aanav` sofort auf und fasst nichts mehr an.
- Endet die AA-Führung, setzt `aanav` die Listen leer und 732 auf 0. Gründe für ein Ende: `S 2`, 10 min Stille, AA-Neustart (neuer Kopf im Log) oder Kanal zu.
- Abschalten: Datei `<Karte>/mods/config/schalter/HMI_OFF_aanav.Component` anlegen.

## Kompass statt Pfeil: RG_Status-Filter

Gerätebefund (RC25, 2026-11-30): `probe show: rg732=1 nav733=1 md=13/64`. aanav schreibt richtig, aber
NAVSD `RGStatus` (Funktion 17) sendet `RG_NOT_ACTIVE`, solange der Nav-Betriebszustand für BAP
(Datenpunkt 733, aus `NavStartupTarget.setNavOperationStateForBap`) nicht 0 ist. Ohne Navi-Kartendaten
bleibt er 1, das Kombi bleibt dann beim Kompass. `InfoStates` (38) meldet dabei 1 („keine
Navigationsdaten“) bzw. 6 („Navigation im Handy“, wenn AA eine Route führt).

`Probe` hängt sich deshalb mit einem durchreichenden Kontext in den Sendeweg dieser NAVSD-Funktionen.
Solange aanav das Kombi hält und die VW-Navigation ruht, geht `RG_Status` als 1 (`force_rg`) und
`InfoStates` als 0 (`force_info`) raus. Kein Datenpunkt wird geschrieben, sonst bleibt alles unverändert.
Bei Freigabe rechnet NAVSD 17 und 38 neu, dann gehen wieder die VW-Werte raus. Mit `probe=1` loggt
der Filter die gesendeten Werte als Felder (`navsd f17 -> rg_Status=1 (forced from 0)`).

## Ziel-Entfernung und Restzeit (AA 1.7)

0x8007 enthält neben der Manöver-Entfernung auch Ziel-Entfernung (m) und Restzeit (s). `dest=1` schreibt
sie über `updateBapDistanceToDestination(m, 255)` (255 = Meter, NAVSD rechnet in km/mi um; mit 0 zeigte das Kombi 6973 m als „697 m“) (Liste 749) und `updateBapTimeToDestination2(h, min, 0)`
(Restzeit + ETA aus Radiouhr, Liste 750). NAVSD DistanceToDestination (21) und TimeToDestination (22)
prüfen nur 732. Beim Losfahren schickt das Telefon 0 m bis zum ersten Manöver, dann bleibt die
Manöver-Entfernung leer (Gerätelog 30.11. 19:30, stehend).

GEM: `menu/menu-aanav-v2.patch` ergänzt die Seite „AA Kombi-Pfeile“ um force_rg, dest und bargraph.

## Nachsenden (resend, Standard an)

Daniel meldete am 02.12., dass der Abbiegepfeil in der MFA in manchen Situationen fehlt. Bisher hat aanav
nur bei einer Änderung geschrieben: neues Manöver, andere Entfernung, anderer Straßenname. Ging ein
Update auf dem Weg ins Kombi verloren, oder hat die VW-Software die ASL-Listen zwischendurch selbst
überschrieben, blieb die Anzeige leer, bis das nächste Manöver kam.

Mit `resend=1` (Standard) schreibt aanav, solange es das Kombi hält, alle `resend_ms` Millisekunden
(Standard 3000, erlaubt 1000 bis 60000) alles erneut, auch ohne Änderung:

- Datenpool 732 RouteGuidanceState := 1,
- ManeuverDescriptor (Listen 751 und 838), TurnToInfo (744), DistanceToNextManeuver (741),
  bei AA 1.7 auch DistanceToDestination (749) und TimeToDestination,
- und alle NAVSD-Funktionen, an denen der Probe-Tap hängt (17, 18, 20, 21, 22, 23, 38, 39), rechnen
  über `process(-1)` ihren Status neu und senden ihn erneut über BAP an das Kombi. Das ist derselbe
  Weg, den die Funktionen beim Start gehen. RG_Status und InfoStates laufen dabei weiter durch den
  force_rg/force_info-Filter.

Die Arbitration bleibt unverändert: Führt die VW-Navigation, wird nichts nachgesendet. Im
hmi-ext.log steht beim ersten Nachsenden einmal `aanav: resend every ms 3000`. Die navsd-Zeilen des
Probe loggen nur Änderungen, das Nachsenden füllt das Log also nicht.

GEM: `menu/menu-aanav-resend.patch` (Seite „AA Kombi-Pfeile Anzeige“ mit leave und resend).

## Fahrt 03.12.: Nachlauf und falsche Kreisverkehr-Ausfahrt

Auswertung: nav.log, gps.log, hmi-ext.log der Fahrt 03.12. (Variante RC45, Jar a17ef5f).

**Nachlauf.** Das Radio selbst verzögert kaum. Zwischen dem Eintreffen einer AA-Meldung in nav.log
und dem Schreiben ins Kombi liegen bei allen acht Manöverwechseln gleichbleibend 13,0 bis 13,2 s
Uhrversatz der beiden Logs. Das ist der Startversatz der Logs, die Verarbeitung dauert also unter
1 s (aanav fragt alle 250 ms ab). Der Nachlauf kommt von AA. Beispiel Rechtsabbiegen: Laut GPS
dreht der Kurs bei 725,9 bis 727,9 s von 140° auf 197°, AA meldet bei 726,9 und 728,7 s noch „20 m“
und erst bei 730,0 s „0 m“. AA liegt also 2 bis 3 s hinter der echten Position und meldet die
Entfernung nur alle 1 bis 2 s in 10-m-Schritten. Nach dem Kreisverkehr (verlassen bei etwa 704 s)
kam das nächste Manöver erst bei 711 s.

Gegenmaßnahme `predict=1` (Standard): Zwischen zwei AA-Meldungen zieht aanav von der zuletzt
gemeldeten Entfernung die gefahrene Strecke ab. Die Strecke ist GPS-Tempo aus gps.log mal
(Alter der Meldung + `predict_lead_ms`, Standard 1000 ms), höchstens 6 s. Das Ergebnis wird unter
1 km auf 10 m abgerundet, darüber auf 100 m, und fällt nie unter 0. Jede neue AA-Meldung startet die
Rechnung neu. Die DSI-Geschwindigkeit ist auf diesem Auto nicht zugänglich, deshalb kommt das Tempo
aus dem GPS-Log (Wert gilt 3 s). Ohne GPS-Log oder im Stand bleibt die AA-Entfernung unverändert.
Hinweis: Das Kombi bekommt die Entfernung über die NAVSD-Formatierung (cnvDistance2KilometersExt).
In probe sieht man darum Stufen von 20 m unter 1 km.

**Falsche Ausfahrt.** AA schickte für den Kreisverkehr Typ 34 mit Ausfahrt 2 und **ohne Winkel**
(nav.log 457,8 s). Die alte Schätzung „Ausfahrt × 90°“ machte daraus geradeaus. Laut GPS fuhr der
Wagen aber mit Kurs 244° ein und mit Kurs 142° heraus, also nach links (−100°). Die 2. Ausfahrt war
in diesem Kreisverkehr die linke. Die Ausfahrtnummer allein sagt nichts über die Richtung, das hängt
von der Zahl und Lage der Arme ab. Neu mit `rb_guess=0` (Standard): Ohne Winkel zeigt das Kombi das
neutrale Kreisverkehr-Symbol (mainElement 29 PREPARE_ROUNDABOUT, kein Pfeil), und `rb_text=1`
setzt die Nummer vor den Straßennamen, also „2. Ausf. 54 Volmestraße“. Kommt ein Winkel, wird wie
bisher die echte Richtung gezeigt. `rb_guess=1` stellt die alte Schätzung wieder her.

GEM: `menu/menu-aanav-predict-rb.patch` (Seite „AA Kombi-Pfeile Anzeige“).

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

**Offen:** Die Kodierung von `direction` ist im HMI nicht dokumentiert. Angenommen ist: ein Byte pro Vollkreis, 0 = geradeaus, im Uhrzeigersinn. Prüfen lässt sich das mit `test=1` in `mods/config/aanav.cfg`: Der Pfeil dreht sich dann alle 4 s um 45 Grad, im Kombi steht „Test dir=…“. Sind links und rechts vertauscht, `dir_cw=0` setzen. Mit `test=2` laufen alle Symbole nacheinander durch.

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
