# AA-Cluster-Navigation (#5): Anzeige-Seite im HMI

Stand 30.11.2026. Eigentümerentscheidung vom selben Tag: vor einem nativen Adapter zuerst die Empfänger- bzw. Anzeige-Seite klären. Rein statische Analyse vorhandener javap-Exporte. Keine Code-, Firmware- oder Geräteänderung. Ergänzt [aa-cluster-navigation.md](aa-cluster-navigation.md).

Quellen, alle aus dem Eigentümer-Firmwarestand MST2_EU_VW_P0876D:
- AppConnect-/HMI-Export [Delphi08xx_HMI_Bytecode.zip](https://github.com/SaulGoodman1337/mib2patch/blob/5782dd839fd6455bc0439b484e3ea1cf11aa56c9/research/appconnect-analysis/Delphi08xx_HMI_Bytecode.zip), Download-SHA256 e54eaf1d694d5de456a21105339317d2e05ae18d95ce1f49834bebef68c4262a
- Navigationsexport [Delphi08xx_Navigation_Bytecode.zip](https://github.com/SaulGoodman1337/mib2patch/blob/27f41bcc0dd27624d24fec75d631e9489178b01b/research/appconnect-analysis/Delphi08xx_Navigation_Bytecode.zip), SHA256 da021a33399f32b8f3115156b523dca988a9d500461856b8efc529563be87ba8
- Guidance-Export [Delphi08xx_Guidance_Bytecode.zip](https://github.com/SaulGoodman1337/mib2patch/blob/9a2752b298a2ca8b6d7fed12b8ac643d435c6008/research/appconnect-analysis/Delphi08xx_Guidance_Bytecode.zip), SHA256 46eb570d3edb594aaeab1efa99ad59c0df722c4fed65640629d2238c4fe288c4

Zeilenangaben beziehen sich auf die jeweilige `batch-*.txt` im Archiv.

## 1. DSIAndroidAuto2 Attribut 7/8: Parameter jetzt benannt

`delphi.dsi.androidauto2.DSIAndroidAuto2ListenerImpl` (HMI `delphi/batch-0090.txt` Zeile 765) dekodiert die Response-IDs `RES_UPDATENAVIGATIONNEXTTURNDISTANCE3_ID = 18` und `RES_UPDATENAVIGATIONNEXTTURNEVENT6_ID = 19`. Die inneren Iterator-Klassen `$10` und `$11` (`delphi/batch-0120.txt` ab Zeile 139) tragen die Feldnamen:

| DSI-Methode | Parameter in Reihenfolge |
|---|---|
| `updateNavigationNextTurnEvent(String,int,int,int,int,int)` | road, turnSide, event, turnAngle, turnNumber, validFlag |
| `updateNavigationNextTurnDistance(int,int,int)` | distanceMeters, timeSeconds, validFlag |

Abgleich mit dem rekonstruierten Receiver-Callback (vtable +0x0c / +0x10, siehe Hauptdokument): Die Reihenfolge `road, side, event, angle, number` stimmt 1:1 mit dem nativen Callback überein, auch die ungewöhnliche Reihenfolge Winkel vor Nummer. DSI lässt nur `image` weg. Bei der Distanz lässt DSI `display_e3` und `unit` weg. Daraus folgt: DSI 7/8 ist mit hoher Wahrscheinlichkeit als direkte Projektion dieses Callbacks entworfen. Ein Beweis ist das nicht, denn der native DSI-Producer ist weiterhin nicht gefunden, und `AndroidAuto` ist intern gestrippt.

`AndroidAutoTarget` (HMI `MIBHMI/batch-0090.txt` Zeile 7056) abonniert per `setNotification(DSI_ANDROIDAUTO2_ATTR, …)` weiterhin nur die bereits dokumentierten Attribute. Die Callbacks `dsiAndroidAuto2UpdateNavigationNextTurnEvent/Distance` (Zeile 8269/8280) schreiben nur Trace-Logs. **Kein Java-Consumer verarbeitet heute AA-Manöverdaten.**

## 2. Wohin NAVSD seine Manöverdaten holt

`APIFactory.getNavigationService()` (Guidance `MIBHMI/batch-0000.txt` um Zeile 289) erzeugt **immer** einen `NavigationASLDataAdapter`-Singleton. Anders als bei CarPlay (`CarPlayASLDataAdapter` oder `CarPlayDummyService`) gibt es keine Variante und keinen Dummy. In allen drei Exporten ist `NavigationASLDataAdapter` die einzige Implementierung von `NavigationService`.

`NavigationASLDataAdapter` (Navigation `MIBHMI/batch-0030.txt` Zeile 7400) liest ausschließlich ASL-Datenpool und ASL-Listen:

| Getter | Quelle |
|---|---|
| getNavigationStatus / getRouteGuidanceState | Datapool-Integer 733 / 732 |
| getDistanceToNextManeuverDistance / …Unit / …Bargraph… | ASL-Liste 741, Zeile 0, Spalten 0/1/… |
| getTurnToInfoStreet / …SignPost | ASL-Liste 744, Zeile 0, Spalten 0/1 |
| getManeuverDescriptor | `ManeuverDescriptorASLDataPoolIterator` (Liste 751) |

## 3. Einziger gefundener Writer: OEM-Navigations-ASL

`de.vw.mib.asl.internal.navigation.bap.HsmTargetBap` (Navigation `MIBHMI/batch-0000.txt` Zeile 3651) ist der einzige gefundene Schreiber dieser Werte. Er ist Listener von `org.dsi.ifc.navigation.DSINavigation`, also des nativen OEM-Navigationssystems, sowie von DSITmc, DSIAdbList und DSICarKombi.

| DSI-Eingang (OEM-Navigation) | Typ / Felder | Weitergabe |
|---|---|---|
| `dsiNavigationUpdateBapManeuverDescriptor` (4369) | `BapManeuverDescriptor{mainElement, direction, zLevelGuidance, byte[] sideStreets}[]` | nur wenn `INavigationDP.isWpmActive()` false ist. `updateManeuverDescriptor` schreibt per `GenericASLList`. Ein leeres Array wird zu einem Default-Descriptor (0,0,0,[]) |
| `dsiNavigationUpdateDistanceToNextManeuver` (4518) | `DistanceToNextManeuver{showDistance, distance, showBargraph, bargraph}` | `ASLNavBAPAPI.updateBapDistanceToNextManeuver(IIZI)` |
| `dsiNavigationUpdateBapTurnToInfo` (4574) | `BapTurnToInfo{turnToInfo, signPost}[]` | `ASLNavBAPAPI.updateBapTurnToInfo(…)` |
| `registerObservers` (3742) | – | berechnet Datapool 732 (RouteGuidanceState) |

Alle Aufrufe von `ASLNavBAPAPI.update*` in den drei Exporten stammen aus `HsmTargetBap`. Die Implementierung `de.vw.mib.asl.internal.navbap.api.impl.ASLNavBAPAPIImpl` existiert laut Klassenliste im ROM (`MIBHMI/class-list.txt`), ist aber **noch nicht exportiert**. Das gilt ebenso für das Interface `ASLNavBAPAPI` selbst. Das MIBHMI-ROM enthält 1814 Klassen unter `de.vw.mib.asl.internal.navigation`. Ob dieser Code auf dem konkreten Gerät läuft, hängt von Variante und Codierung ab und ist nicht belegt.

## 4. Gesamtbild

```
OEM:  natives Navi ─DSINavigation→ HsmTargetBap ─ASL-Listen 741/744/751, DP 732/733→ NavigationASLDataAdapter → NAVSD (BAP) → Kombi
AA:   Telefon → libautoreceiver-Endpoint (nicht instanziiert) → ? → DSIAndroidAuto2 7/8 → AndroidAutoTarget (nur Trace)
AA-Status: 2910005 → AndroidAutoService → NAVSD InfoStates = 6 (nur „Smartphone-Navigation aktiv“, keine Manöver)
```

Es gibt keinen OEM-Pfad, auf dem Smartphone-Manöver in NAVSD gelangen. Die Typen auf der BAP-Seite (`BapManeuverDescriptor` mit mainElement/direction/sideStreets) sind OEM-Navigationssemantik. Die AA-Legacy-Daten (Seite, Event, Winkel, Nummer) haben keine belegte Abbildung darauf.

## 5. Mögliche Einspeisepunkte (nur Bewertung, nichts umgesetzt)

| Option | Wirkung | Bewertung gegen Projektregeln |
|---|---|---|
| A. Eigenes ASL-Target konsumiert DSIAndroidAuto2 7/8 und schreibt die Listen 741/744/751 über `ASLNavBAPAPI` | einzige Stelle, die das Kombi heute ohne BAP-Frames erreicht | verletzt die Regel „gemeinsame Listen nicht direkt überschreiben“. Ginge nur mit ausdrücklicher Ausnahme durch den Eigentümer und harter Arbitration: nur bei AA-Guidance aktiv (2910005), OEM-RouteGuidanceState inaktiv und ohne WPM. Rückfall auf OEM-Defaults bei jedem Verlust |
| B. Daten als DSINavigation-Server einspeisen | HsmTargetBap würde AA-Daten als OEM-Navigation behandeln | täuscht eine OEM-Navigation vor und setzt indirekt RouteGuidanceState. **Ausgeschlossen** |
| C. Status quo | Kombi zeigt nur den Smartphone-Navigationsstatus (InfoStates 6) | regelkonform, aber ohne Pfeile und Entfernung |

Keine Option ist heute umsetzbar, ohne eine Regel zu verletzen oder auszuweiten. Für A fehlen außerdem: die Semantik von `ASLNavBAPAPIImpl`, die Werte von `mainElement`/`direction` in `ManeuverDescriptor` (NAVSD-Stage) und die Frage, ob `HsmTargetBap` auf diesem Gerät überhaupt läuft.

## 6. Offene Punkte / nächste Schritte

1. **Eigentümerauskunft 30.11.2026:** Das Radio hat eine werkseitige Navigation, und das Kombiinstrument zeigt deren Abbiegepfeile bereits an. Damit ist die NAVSD-Manöverkette auf diesem Fahrzeug grundsätzlich aktiv, und `HsmTargetBap` ist sehr wahrscheinlich in Betrieb. Das ist eine Eigentümerangabe, kein Trace. Konsequenz für Option A: Die OEM-Navigation ist ein konkurrierender Schreiber derselben Listen, eine Arbitration wäre also zwingend.
2. Gezielter javap-Export (CI wie bisher, read-only): `ASLNavBAPAPIImpl`, `ASLNavBAPAPI`, `ManeuverDescriptorASLDataPoolIterator`, die NAVSD-Stage `ManeuverDescriptor` mit Konstanten sowie `INavigationDP.isWpmActive`-Implementierung.
3. Erst danach Grundsatzentscheidung zu Option A (Regel-Ausnahme ja/nein). Bis dahin keine Implementierung, kein Hook, kein nativer Adapter.

## 7. Eigentümerentscheidung und Arbitrationsentwurf

30.11.2026: Der Eigentümer genehmigt Option A ausdrücklich als Ausnahme von der Regel „gemeinsame Listen nicht direkt überschreiben“, und zwar nur mit strenger Arbitration. Zusatzangabe des Eigentümers: Die VW-Navigation wird nie benutzt, höchstens als Fallback, wenn AA oder CarPlay ausfallen. Beide laufen nie gleichzeitig. Die Ausnahme gilt nur für die NAVSD-Manöverlisten 741/744/751. Für alles andere gelten die Regeln unverändert, insbesondere: keine BAP-/CAN-Frames, kein Vortäuschen einer OEM-Navigation (Option B bleibt ausgeschlossen) und keine Änderung an Schutzmechanismen.

Umsetzung zunächst nur als Hostmodell in `features/aa-cluster-navigation/arbiter/` (`ClusterArbiter`, `ClusterSink`, Test `ClusterArbiterTest`, 44 Prüfungen, im CI-Workflow):
- Übernahme nur, wenn alle Bedingungen gelten: Session autorisiert, AA-Guidance aktiv (2910005), OEM-RouteGuidanceState inaktiv (732; unbekannte Werte muss der Aufrufer als aktiv melden), OEM-WPM inaktiv und eine frische Preview mit Manöver vorhanden. Jeder Eingang startet als unbekannt, und unbekannt blockiert.
- Übernahme erst nach 1 s stabiler Bedingungen. Bei Flattern startet der Timer neu.
- Jede Verletzung gibt sofort frei und ruft genau einmal `restore()` auf. Danach wird nicht mehr geschrieben. Session-Ende und neue Session geben ebenfalls frei. Fremde Epochen und rückläufige Zeit werden ignoriert.
- Unveränderte Daten werden nicht erneut geschrieben.
- Die OEM-Navigation bleibt das Sicherheitsnetz: Sobald sie aktiv ist, gewinnt sie, auch beim Fallback.

Noch offen vor einer Zielbindung: die Bindung von `ClusterSink` an `ASLNavBAPAPIImpl` bzw. die ASL-Listen und die Abbildung der Preview-Pfeile auf `ManeuverDescriptor` (mainElement/direction). Ebenso offen ist der `restore()`-Inhalt, also die OEM-Defaults aus `fillBapDefaults`. Dafür wird der gezielte read-only Export aus Abschnitt 6 benötigt.

## 8. Gezielter Export: OEM-Schreibpfad und NAVSD-Bedingungen

30.11.2026, mit Freigabe des Eigentümers lokal erzeugt: `EXTBIN_APPS.bin` (SHA256 4241058e…346c, LFS) → `vwjxe.ifs` (4ced7bd1…066b) → `MIBHMI.jxe` (8a5bd5fb…f152, identisch mit dem CI-Hash) → `jxe2jar` (luka-dev, Commit 367e99be, wie im CI) → 19.403 Klassen, deckungsgleich mit `class-list.txt`. Danach `javap -p -c -s -constants` nur für die unten genannten Klassen. Das Archiv ist nicht veröffentlicht. Es wurde kein OEM-Code ausgeführt, nur konvertiert und disassembliert.

### Schreibpfade der OEM-Navigation

| Ziel | Schreiber | Spalten / Semantik |
|---|---|---|
| Liste 741 DistanceToNextManeuver | `ASLNavBAPAPIImpl.updateBapDistanceToNextManeuver(distance, unit, bargraphOnOff, bargraph)` → `NavigationBapDistanceToNextManeuverCollector` | HsmTargetBap übergibt `distance` unverändert, `unit` **immer 0**, `showBargraph` und `bargraph*100/255`. `showDistance` aus DSI wird ignoriert |
| Liste 744 TurnToInfo | `ASLNavBAPAPIImpl.updateBapTurnToInfo(street, signPost)` | Straße und Wegweiser |
| Liste 751 und 838 ManeuverDescriptor | direkt `HsmTargetBap.updateManeuverDescriptor` per `updateMultiLineList`, **nicht** über ASLNavBAPAPI | Spalte 0 mainElement, 1 direction, 2 zLevelGuidance, 3 sideStreets (String). Ein leeres Array wird zu (0,0,0,""), also `MAIN_ELEMENT_NO_SYMBOL` |
| Datapool 732 RouteGuidanceState | nur `HsmTargetBap` (`registerObservers`/`initLocalVariables`) | Bytecode-Suche nach `sipush 732` im gesamten MIBHMI: kein weiterer Schreiber |
| WPM | `ASLNavigationDP.isWpmActive()` liefert das Feld `wpmActive` | – |

`fillBapDefaults` schreibt nur einen leeren Collector in Liste 838.

### NAVSD-Konsumenten (mqbab2)

- `ManeuverDescriptor` (Funktions-ID 23): `computeManeuverDescriptorStatus` füllt die Manöver **nur, wenn `getRouteGuidanceState()` (732) ≠ 0 ist**. Sonst geht ein leerer Status raus. `mapToBAPMainElement` bildet 32→15 (EXIT_RIGHT) und 33→16 (EXIT_LEFT) ab, alle anderen Werte unverändert. Für bestimmte mainElements werden zLevel und sideStreets gelöscht. BAP-Konstanten von `Maneuver_1`: z. B. 0 NO_SYMBOL, 11 FOLLOW_STREET, 13 TURN, 15/16 EXIT_RIGHT/LEFT, 21/22 ROUNDABOUT_TRS_RIGHT/LEFT, 25 UTURN, 28 PREPARE_TURN. `direction` ist ein roher int **ohne Konstanten oder Prüfung im HMI**. Seine Semantik (Winkelkodierung) ist nicht belegt.
- `DistanceToNextManeuver`: Die Distanz wird nur gezeigt, wenn der erste ManeuverDescriptor-Eintrag gültig ist. Sonst gilt distance −1/unit 255. Die Einheit kommt aus `SystemService.getCurrentDistanceUnit()` und wird über `FixFormat.cnvDistance2KilometersExt` bzw. `…Miles` umgerechnet. Die Eingabe ist also eine Distanz in Metern. Das passt zu AA-`meters`.
- Folgende NAVSD-Funktionen enthalten ebenfalls die Konstante 732 und hängen damit vermutlich am RouteGuidanceState: `RGStatus`, `RGActDeact`, `RepeatLastNavAnnouncement`, `DestinationInfo`, `DistanceToDestination`, `TimeToDestination` und `LaneGuidance`. Das ist bisher nur ein Treffer der Konstante, die Semantik ist nicht geprüft.

### Folge für Option A

Die genehmigte Ausnahme (nur Listen 741/744/751) **reicht nicht**. Solange die OEM-Navigation inaktiv ist (732 = 0), was die Arbitration gerade verlangt, sendet NAVSD absichtlich einen leeren ManeuverDescriptor, und ohne gültigen Descriptor auch keine Distanz. Pfeile erschienen im Kombi nur, wenn zusätzlich 732 ≠ 0 gesetzt würde. Das hieße, den Routenführungszustand der OEM-Navigation vorzutäuschen. Damit wären auch `RGStatus`, `RGActDeact` (Start/Stopp der Zielführung aus dem Kombi), `RepeatLastNavAnnouncement` und die Ziel-/Zeitfunktionen betroffen. Ohne neue Eigentümerentscheidung wird nichts davon umgesetzt.

Konkretisiert für den Sink, falls es weitergeht: `restore()` schreibt (0,0,0,"") in 751/838, leere TurnToInfo und eine Distanz ohne Bargraph. Die Distanz geht in Metern mit unit 0 hinein. Die Abbildung der AA-Pfeile auf mainElement/direction ist offen, solange die direction-Kodierung nicht belegt ist.

## 9. Nebenwirkungen eines gesetzten RouteGuidanceState 732 (nur lesend analysiert)

Gleicher lokaler Export wie in Abschnitt 8.

- **Werte:** `HsmTargetBap` schreibt 732 nur ereignisgetrieben: 2 bei Routenberechnung (CalculationState 1), 1/0 abhängig vom Guidance-Ereignis (Zweige bei Bytecode 835–884), 0 in `initLocalVariables` (Reset). Es gibt kein periodisches Überschreiben, aber jedes OEM-Guidance-Ereignis und jeder Reset überschreibt einen fremden Wert sofort.
- **RGStatus (17):** Ist `getNavigationStatus()` (733) ≠ 0, gilt `rg_Status = (732 ≠ 0) ? 1 : 0`. Ein gesetztes 732 meldet dem Kombi also „Zielführung aktiv“. Genau das ist der beabsichtigte Effekt, er betrifft aber alle NAVSD-Clients.
- **RGActDeact:** `stopRouteGuidance()` ruft bei aktivem 732 `NavigationService.stopRouteGuidance()` auf, also einen **Befehl an die OEM-Navigation**. Start-Anfragen aus dem Kombi (`startRouteGuidance` aus Letzte Ziele, Favoriten, Adressbuch) starten eine **echte OEM-Zielführung**. Diese würde dann über HsmTargetBap 732 übernehmen, und die Arbitration müsste sofort freigeben.
- **RepeatLastNavAnnouncement:** Bei passendem 732 und ausreichender Navi-Lautstärke ruft das Kombi `NavigationService.repeatLastNavAnnouncement()` an der OEM-Navigation auf. Bei inaktiver OEM-Navi bliebe das vermutlich wirkungslos. Belegt ist das nicht.
- **ManeuverDescriptor / DistanceToNextManeuver / LaneGuidance / Ziel- und Zeitfunktionen:** hängen ebenfalls an 732. Ziel, Restzeit und Restentfernung würden mit leeren oder alten OEM-Werten erscheinen, solange niemand sie füllt.

Bewertung: Ein AA-gesetztes 732 = 1 würde die Pfeile freischalten. Es würde aber Kombi-Bedienungen (Zielführung stoppen/starten, Ansage wiederholen) an die inaktive OEM-Navigation weiterleiten und Ziel-/Zeitanzeigen leer zeigen. Für eine Umsetzung bräuchte es mindestens: 732 nur auf 1, nie auf 2. Sofortige Freigabe bei jedem OEM-Schreibvorgang auf 732. Restore auf 0 nur, wenn der Wert noch von uns stammt. Und entweder akzeptierte Nebenwirkungen bei RGActDeact/RepeatLastNavAnnouncement oder deren gezielte Behandlung. Das wäre ein weiterer Eingriff in OEM-Logik. Entscheidung beim Eigentümer.

## 10. Zweite Eigentümerentscheidung: 732 und Zielwerte

30.11.2026, Entscheidungskarte: Der Eigentümer erweitert die Ausnahme. Im AA-Modus darf das Modul zusätzlich Datapool 732 auf 1 setzen, und Restzeit/-entfernung zum Ziel sollen gefüllt werden, sofern AA sie liefert. Weiterhin ausgeschlossen bleiben ein DSINavigation-Server (Option B), BAP-/CAN-Frames und Änderungen an Schutzmechanismen.

Hostmodell angepasst (`ClusterArbiter`/`ClusterSink`, 60 Prüfungen):
- Bei der Übernahme gibt es genau einen Aufruf `guidanceActive()`, also 732 := 1. Der Wert 2 (Berechnung) wird nie geschrieben.
- `routeGuidanceState(value)` erhält jeden beobachteten 732-Wert. Ohne Übernahme blockiert jeder Wert ≠ 0. Mit Übernahme gilt 1 als Echo des eigenen Schreibens. Jeder andere Wert ist ein OEM-Schreibvorgang: Das Modul gibt sofort frei, und `restore(false)` lässt 732 unangetastet, damit der OEM-Wert bleibt.
- Normale Freigabe (AA-Guidance endet, Disconnect, Autorisierung, WPM, kein Manöver) ruft `restore(true)` auf und setzt 732 auf 0 zurück.
- `destination(valid, meters, seconds)` wird nur im Besitz geschrieben, mit Änderungserkennung. Fehlende Zielwerte sind keine Übernahmebedingung. Bei der Übernahme ohne Daten wird der leere Zustand geschrieben.
- Restrisiko: Schreibt die OEM-Navigation während der Übernahme exakt den Wert 1, ist das vom Echo nicht zu unterscheiden. Laut Bytecode schreibt HsmTargetBap vor einer aktiven Führung normalerweise erst 2 (Berechnung). Nach Eigentümerangabe laufen OEM- und AA-Navigation nie gleichzeitig.

**Zielwerte aus AA:** Das bestätigte Legacy-Protokoll (0x8003–0x8005) enthält **keine** Zielentfernung und keine Ankunftszeit, nur Meter/Sekunden bis zum nächsten Manöver. Laut modernem Reverse Engineering (open-android-auto, siehe Hauptdokument) gibt es Zielwerte erst in neueren Nachrichten (0x8006/0x8007). Diese setzen das Protokoll-Upgrade #37 voraus. Bis dahin bleibt `destination` leer. Ebenfalls offen ist, ob aktuelle Telefone gegenüber diesem Legacy-Receiver überhaupt noch 0x8004/0x8005 senden. Das lässt sich erst mit einem Trace am Prüfstand belegen.

Weiter offen vor einer Zielbindung: die Kodierung von `direction`, die Abbildung der AA-Pfeile auf `mainElement`, die Behandlung von RGActDeact/RepeatLastNavAnnouncement und die native Seite (eigener Endpoint, DSI-Producer für 7/8).
