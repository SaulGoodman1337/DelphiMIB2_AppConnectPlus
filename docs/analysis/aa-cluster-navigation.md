# Android Auto – Navigation im Kombiinstrument (B2)

Stand 29.11.2026. Aktives [Issue #5](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/issues/5). Ziel: Abbiegepfeile und Entfernung aus tatsächlichen AA-Navigationsdaten über die vorhandene OEM-Navigationsanzeige. Keine Kartenprojektion in diesem Feature (separat #13), keine Änderung der OEM-Navigation, Quellenwahl oder Prioritätslogik. Statische Analyse, kein Target-Patch.

## Receiver
Quelle libautoreceiver.so Ghidra-Dekompilat, identische Firmware wie native-coverage.md. VAs hier Ghidra, ELF-Dynsym um 0x10000 kleiner (bei diesen Funktionen).

| Funktion | Ghidra VA | Befund |
|---|---|---|
| handleNavigationStatus | 0x8fd00 | Callback über this+0x2c, vtable +8 |
| handleNavigationDistanceEvent | 0x8fd1c | Callback vtable +0x10, vier Werte; Presence-Bit 8 und Feld +0x10 != 0 als Guard |
| stop | 0x8fd68 | serialisiert NavigationStatusStop (0x8002), HU->Telefon |
| start | 0x8fe30 | serialisiert NavigationStatusStart (0x8001), HU->Telefon |
| addDiscoveryInfo | 0x8fef8 | NavigationStatusService, ImageOptions bei entsprechendem Profil; kein Nachweis der Registrierung durch AndroidAuto |
| handleNavigationNextTurnEvent | 0x9008c | Manöver-/String-Felder, Präsenzbits; ABI/Feldzuordnung noch offen |
| routeMessage | 0x905f4 | Telefon->HU 0x8003 Status, 0x8004 NextTurnEvent, 0x8005 NextTurnDistance; ParseFromArray, Fehlerpfad |

Die Zahlen gelten für den Navigation-Kanal, nicht für den Medienkanal, der eigene IDs verwendet. Constructor/Callback-Ownership, Protobuf-Feldsemantik, Einheiten, unterstützte Telefonversion und reale Discovery offen. Keine zusätzliche Capability ankündigen, bis der Datenpfad fertig implementiert ist.

## DSI und HMI
Original dsiifc-org_dsi_ifc_androidauto2.javap.txt: Attribut 7 NavigationNextTurnEvent (Listener String + fünf ints), 8 NavigationNextTurnDistance (drei ints). AndroidAutoTarget (MIBHMI/batch-0090.txt, ursprünglicher AppConnect-Export): beide Callbacks nur bedingtes Trace-Logging; nicht im vorhandenen Abonnement [1,6,2]. Typ-/Einheiten-/validFlag-Zuordnung für Navigation noch zu verifizieren. DSI-Konstanten NAVIGATIONTURNSIDE unspecified=0/left=1/right=2 und NAVIGATIONTURNEVENT: unknown=0, depart=1, name_change=2, slight_turn=3, turn=4, sharp_turn=5, u_turn=6, on_ramp=7, off_ramp=8, fork=9, merge=10, roundabout_enter=11, exit=12, enter_and_exit=13, straight=14, ferry_boat=16, ferry_train=17, destination=19. Das sind DSI-Konstanten, keine ungeprüfte direkte Abbildung auf AA-Wire/BAP.

## OEM-Kombiinstrument: BAP-NAVSD-Pfad
Neuer [CI-Export](https://github.com/SaulGoodman1337/mib2patch/actions/runs/46318071936): 770 ausgewählte MIBHMI-Klassen in 26 javap-Batches, alle Exit 0; ZIP-CRC geprüft; SHA256 des CI-ZIP bd9a8dcf58e0ff4705d321674a18cf1111e7bf5e3b3f90a28dd5b86398f231bc. Selektion enthält auch generierte Navigationsklassen, keine vollständige semantische Analyse aller 770 Klassen.

| OEM NAVSD-Klasse | Funktion-ID (dezimal) | Quelle |
|---|---:|---|
| RGStatus | 17 | NavigationService.getNavigationStatus/getRouteGuidanceState |
| DistanceToNextManeuver | 18 | NavigationService.getDistanceToNextManeuver/getRouteGuidanceState/getManeuverDescriptor |
| TurnToInfo | 20 | NavigationService.getTurnToInfo |
| ManeuverDescriptor | 23 | NavigationService.getManeuverDescriptor, prüft RouteGuidanceState |

Evidenz: Navigationsexport MIBHMI/batch-0000.txt (RGStatus, TurnToInfo, ManeuverDescriptor), batch-0030.txt (DistanceToNextManeuver, NavigationService), batch-0060.txt (ASLNavigationBapAPIImpl). ManeuverDescriptor verarbeitet OEM-Manöverobjekte mit direction, mainElement, sideStreets, zLevelGuidance, inkl. OEM-Validierung; nicht mit AA-Enum gleichsetzen. OEM-NavigationService ist ein Consumer-/Listener-Vertrag und kein nachgewiesener externer AA-Publisher. ASLNavigationBapAPIImpl ist Startup-Container. Aktiver Guidance-/Anzeige-Owner, konkrete NavigationService-Implementierung, Datenquellen und Freigabe-Übergänge noch offen. NAVSD-Funktions-IDs sind keine CAN-IDs und keine Aufforderung zum Senden von BAP-Frames.

## Nächste Schritte / Abnahme
1. Receiver-Protobuf-Serializer und Callback-ABI rekonstruieren, DSI-Parameter/Einheiten mit Originaltypen abgleichen.
2. Tatsächlichen OEM-NavigationService-Producer und Source-Arbitration identifizieren. AA-Route nur bei bestätigter aktiver autorisierter Session und freigegebenem OEM-Anzeigeowner präsentieren. Kein künstlicher OEM-Route-Guidance-State, kein direkter BAP-/CAN-Write, kein Verdrängen der nativen Navigation.
3. Isoliertes Modell mit synthetischen Testdaten: links/rechts/geradeaus, unbekannte Manöver, fehlende/negative/ungültige Entfernung, Reihenfolge, Route-Ende, Wechsel zur OEM-Navigation, Disconnect. Unbekannte Manöver nicht raten; alte Daten zuverlässig löschen.
4. Erst mit verifiziertem Receiver- und HMI-Pfad und QNX/J9-Build (#8) Prüfstandstests, korrekte Manöver/Entfernungen mit Telefonanzeige vergleichen; OEM-Prioritäten und Rückkehr zur nativen Navigation testen.

Kein Prototyp/ABI-Patch oder Geräteergebnis in diesem Schritt. Status in-progress, Analyse.

## Dauerhaftes Archiv
[Delphi08xx_Navigation_Bytecode.zip](https://github.com/SaulGoodman1337/mib2patch/blob/27f41bcc0dd27624d24fec75d631e9489178b01b/research/appconnect-analysis/Delphi08xx_Navigation_Bytecode.zip) – verifiziertes Git-Archiv, siehe [Archivindex](ARCHIVE.md).

## Zweite Analyse: Legacy-Wire-Schema und unabhängiger Host-Prototyp

OEM libautoreceiver, Ghidra SerializeWithCachedSizes: Status 0xcad98, NextTurn 0xcace0, Distance 0xcac60. IsInitialized: Funktionsnamen NavigationStatus::IsInitialized, NavigationNextTurnEvent::IsInitialized und NavigationNextTurnDistanceEvent::IsInitialized (ohne ungeprüfte VAs); Required-Mask Status=1, NextTurn=1, Distance=3. Status-Enum-Validator 0xa6148 prüft 0..2; TurnSide NavigationNextTurnEvent_TurnSide_IsValid prüft 1..3; TurnEnum 0xa6204 prüft Bereich 0..19 mit Tabelle; DistanceUnits 0xa62d8 prüft 0..7 mit Tabelle. Keine Behauptung, dass jeder Wert in diesen Bereichen gültig ist. OEM-Distance-Callback erfordert Präsenz von Feld 4 und Wert ungleich 0.

| Legacy Nachricht | Felder, OEM-Serialisierung | Semantik / Grenzen |
|---|---|---|
| 0x8003 Status | 1 enum, required | 0 unavailable, 1 active, 2 inactive (historischer AOSP-Abgleich) |
| 0x8004 NextTurn | 1 string required, 2 enum, 3 enum, 4 bytes, 5/6 int32 | Straße, Seite, Manöver, Bildbytes, Winkel/Nummer als historische Vergleichssemantik. Bild/Winkel/Nummer nicht im Prototyp ausgewertet. |
| 0x8005 Distance | 1/2 int32 required, 3 int32, 4 enum | Meter, Sekunden, lokalisierte Anzeige in milli-units, Einheit. Feld 4 zusätzlich vom OEM-Callback benötigt. |

Historische Referenz: AOSP CarNavigationStatusManager.java, Commit d72b53500006e84b0c69e650878267c693c164a3 (https://android.googlesource.com/platform/packages/services/Car/+/d72b53500006e84b0c69e650878267c693c164a3/car-support-lib/src/android/support/car/navigation/CarNavigationStatusManager.java). Die alte API definiert Side unspecified=3, während Delphi-DSI unspecified=0. Nicht direkt casten. Turn=4, slight=3, sharp=5, straight=14; Seite links=1/rechts=2. Die alten DistanceUnits 1..7 werden unterstützt als Eingabe, nicht als BAP-Ausgabe. AOSP API ist kein Mitschnitt des OEM-Wire und keine Aussage über aktuelle Telefone. Modernes Reverse Engineering (https://github.com/mrmees/open-android-auto/blob/main/docs/channels/nav.md) dokumentiert u.a. 0x8006 mit hierarchischer NavigationNotification und 0x8007 mit neuem Distanzformat; 0x8005 kann in neueren Varianten eine andere Bedeutung haben. Deshalb ausschließlich bestätigtes Legacy-Format im Prototyp; keine dynamische Erkennung allein nach Message-ID. Protokollupgrade separat #37.

### OEM-Lesepfad und Guidance-Arbitration

NavigationASLDataAdapter (Navigationsexport MIBHMI/batch-0030.txt) implementiert NavigationService: liest NavigationStatus/RouteGuidanceState (Properties 733/732), Distanz/Einheit/Balken aus Liste 741, Straßennamen/SignPost aus Liste 744, Manöver via ManeuverDescriptorASLDataPoolIterator (batch-0420, Liste 751). Dies sind **Lesepfade**, keine AA-Integrationsfreigabe. Gemeinsame Listen nicht direkt überschreiben. Die Funktion isGALRouteGuidanceActive liest 2910009; trotz Name wird diese Property in CarPlayModeHandling geschrieben und in generierten CarPlay-IC-Konstanten als ROUTE_GUIDANCE_ACTIVE bezeichnet (AppConnect-Export batch-0090/0210). Nicht mit AndroidAuto verwechseln.

AA RequestHandler.performNavFocusRequestNotification (AppConnect-Export batch-0060): eigener Status 2910005 und AndroidAutoGlobalProperties.isAndroidAutoNavigationActive; vorhandener NavFocus-Ablauf mit OEM-Navigationslistener und ExboxGuidanceListenerImpl. AndroidAutoASLDataAdapter sowie AndroidAutoService/Listener (batch-0180/0120) exponieren den AA-Zielführungsstatus an BAP. ExboxGuidanceListenerImpl (batch-0180) nutzt ExboxGuidanceManager.changeSmartphoneGuidanceStateTo und meldet Exbox-Zustandsänderungen an NavigationListener. Bestehende Arbitration ausdrücklich beibehalten; Status-/Focus-Anforderung allein beweist weder Anzeige-Ownership noch eine vollständige Manöver-Datenquelle. Exbox-Manager und NAVSD-Consumer für AndroidAutoService als nächstes statisch untersuchen. Keine künstliche Guidance-Aktivierung oder direkte Bus-/ASL-Writes.

### Implementierter Host-Prototyp und Tests

`features/aa-cluster-navigation/`: C++98 Legacy-Dekoder/Preview-Modell für bereits demultiplexte synthetische Nachrichten. Nur autorisierte Session und vom Aufrufer bestätigte Source-Ownership; monotone Generation/Sequenz/Zeit, Rücksetzen bei Quellenverlust/Route-Ende/Disconnect, kein erratenes Manöver. Unterstützt links/rechts/geradeaus sowie leichte/scharfe Abbiegung als isolierte Preview-Enums (nicht OEM). Distanzen nur bei gültigem Manöver und gültiger Einheit; keine Bilddekodierung. UTF-8/Varint/Größe/Required-Felder geprüft; unbekannte Felder übersprungen, mehrdeutige Duplikate abgelehnt. 10 Sekunden Freshness seit letztem unterstützten Turn/Distance, 256 KiB Paket und 1024 Bytes Straße sind konservative Testparameter, keine OEM-Limits. Distanz ist mangels expliziter Manöver-ID dem zuletzt geordneten Turn zugeordnet; Annahme mit realen Traces validieren. Unbekannter Status und nicht unterstützte Manöver führen zu leeren Daten. Kein tatsächlicher AA-Transport oder OEM-Write.

[PR #38](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/pull/38) gemergt (15cc1dcb5e13c89b33c98254bf274c03536e0c65). [CI 46319540030](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/actions/runs/46319540030) erfolgreich: C++98 strict warnings, ASan/UBSan, synthetische Tests zu links/rechts/geradeaus, UTF-8, Distanz, unbekanntem Manöver/Status, fehlender Einheit, negativen/überlaufenden Werten, malformed lengths, Duplikaten, Größenlimit, veralteter Generation/Sequenz/Zeit, Freshness, Source-Wechsel und Disconnect. Keine QNX-Kompilierung, keine tatsächlichen Telefon-/Kombiinstrumentdaten, keine OEM-Anbindung. Nächster Schritt: OEM-Producer/Ownership und Receiver-Konstruktor/Registrierung/DSI-ABI nachweisen, dann zielkompatible Integration und Tests. #5 bleibt in-progress.

## Dritte Analyse: OEM-Statuspfad, Varianten und sichere Datenaktualität

### Wire-Semantik jetzt direkt aus OEM-Symbolen bestätigt

Aus der verifizierten originalen `libautoreceiver.so.1` (ELF32 little-endian), `readelf --dyn-syms -W`, demangelte Namen und vier Byte große OBJECT-Werte anhand der jeweiligen Section-VA und des Section-Dateioffsets gelesen. Damit sind die folgenden Werte nicht mehr nur historischer AOSP-Abgleich:

| Klasse | Feldsymbol | Wert |
|---|---|---:|
| NavigationStatus | kStatusFieldNumber | 1 |
| NavigationStatus | UNAVAILABLE / ACTIVE / INACTIVE | 0 / 1 / 2 |
| NavigationNextTurnEvent | kRoadFieldNumber | 1 |
| NavigationNextTurnEvent | kTurnSideFieldNumber | 2 |
| NavigationNextTurnEvent | kEventFieldNumber | 3 |
| NavigationNextTurnEvent | kImageFieldNumber | 4 |
| NavigationNextTurnEvent | kTurnNumberFieldNumber | 5 |
| NavigationNextTurnEvent | kTurnAngleFieldNumber | 6 |
| NavigationNextTurnEvent | LEFT / RIGHT / UNSPECIFIED | 1 / 2 / 3 |
| NavigationNextTurnEvent | SLIGHT_TURN / TURN / SHARP_TURN / U_TURN / STRAIGHT | 3 / 4 / 5 / 6 / 14 |
| NavigationNextTurnDistanceEvent | kDistanceMetersFieldNumber | 1 |
| NavigationNextTurnDistanceEvent | kTimeToTurnSecondsFieldNumber | 2 |
| NavigationNextTurnDistanceEvent | kDisplayDistanceE3FieldNumber | 3 |
| NavigationNextTurnDistanceEvent | kDisplayDistanceUnitFieldNumber | 4 |
| NavigationStatusService | kMinimumIntervalMsFieldNumber / kTypeFieldNumber / kImageOptionsFieldNumber | 1 / 2 / 3 |
| Service | kNavigationStatusServiceFieldNumber | 8 |

Korrektur der früheren unsicheren Feldbeschreibung: Feld 5 ist TurnNumber, Feld 6 TurnAngle. Service-Feld 8 ist eine Protobuf-Feldnummer, keine feste Channel-ID. Keine Aussage zur tatsächlichen Session-Aushandlung. `readelf -Ws` zeigt alle NavigationStatusEndpoint-Handler und die vtable, aber keinen exportierten Constructor oder registerCallbacks dieses Endpoints. AndroidAuto importiert Controller::setNavigationFocus und GalReceiver::registerService, keine NavigationStatusEndpoint-Methoden. Statischer Befund, kein Beweis gegen indirekte Registrierung.

### OEM NAVSD InfoStates: Smartphone-Status bereits vorhanden, keine Manöver

[Guidance-Export CI](https://github.com/SaulGoodman1337/mib2patch/actions/runs/46320064451): 119 ausgewählte MIBHMI-Klassen in 4 javap-Batches mit exit 0. 67 Klassen gegenüber den bisherigen AppConnect-, Media- und Navigationsexporten zusätzlich, 52 Überschneidungen. ZIP-CRC geprüft; SHA256 des CI-ZIP e3b3fac2d315188214195060fac685e9c4f06f66c66c61bf88786076df35cade. [Dauerhaftes Archiv](https://github.com/SaulGoodman1337/mib2patch/blob/9a2752b298a2ca8b6d7fed12b8ac643d435c6008/research/appconnect-analysis/Delphi08xx_Guidance_Bytecode.zip).

- `InfoStates` (Guidance MIBHMI/batch-0000.txt Zeile 4991), Funktions-ID 38 (dezimal), registriert NavigationService-, CarPlayService-, CarLifeService- und AndroidAutoService-Listener. `getCurrentBAPInfoState` (Bytecode 0–39) liefert denselben Statuswert 6, sobald eine der drei Smartphone-Zielführungen aktiv ist. Sonst verwendet es OEM-NavigationStatus/GPS/Demomodus (42–121). Semantik von Wert 6 als Smartphone-Navigation-Aktivstatus folgt aus dem Zweig, keine Aussage über Darstellung auf konkretem Kombiinstrument.
- `AndroidAutoService` bietet ausschließlich Listener-Verwaltung und isAndroidAutoRouteGuidanceActive. `AndroidAutoASLDataAdapter` liest dafür Property 2910005 (AppConnect MIBHMI/batch-0180). Keine Getter für Pfeile, Distanz, Straßenname. Der BAP-Pfad für diese Daten verwendet dagegen NavigationService; RGStatus, ManeuverDescriptor, DistanceToNextManeuver, TurnToInfo wurden statisch bestätigt. Separate Status- und Nutzdatenpfade; keinesfalls Status als Anzeigefreigabe interpretieren.
- `ExboxGuidanceManagerImpl` (Guidance batch-0060.txt Zeile 6094) delegiert Smartphone-Guidance-State an ExboxStateService; getGuidanceState liest Exbox-Guidance-State (nicht Smartphone-State). notifyListener verwendet ThreadSwitchingTarget.enqueue(Runnable); die innere Klasse im batch-0090 ruft Listener asynchron auf. `ExboxGuidanceListenerImpl` (AppConnect batch-0180) reagiert auf aktive Exbox-Guidance durch Rückmeldung an den AA-NavigationListener. `NavigationListener.updateGuidanceActive(true)` (AppConnect batch-0090, Bytecode 40–93) löscht AA-Guidance-Status und meldet OEM-Focus-Verlust, sofern DSI/Verbindung verfügbar. Die vorhandene OEM-Konfliktbehandlung bleibt unverändert. Kein exklusiver Anzeigeowner aus diesen Statusflags ableitbar. ExboxStateServiceImpl noch nicht im gezielten Export.

### Gerätevariante als zusätzliche Voraussetzung

Guidance batch-0060: `NavSDFunctionControlUnit.getBindingFactory` (Zeile 2282, Methode Bytecode 16–103) unterscheidet Arabic, NAR ohne NavigationFeature, China und allgemeine Factory. Speziell `NavSDBindingFactoryNarNoNavi` (Zeile 3228) liefert null für RGStatus, DistanceToNextManeuver, TurnToInfo, ManeuverDescriptor, InfoStates und LaneGuidance. `FunctionListNarNoNavi.usedFunctionList` (batch-0030 Zeile 4878) kennzeichnet dieselben Funktionen als nicht verfügbar. Allgemeine Factory erzeugt die entsprechenden Stages (batch-0060 Zeile 725). Das belegt eine Variante, nicht dass alle nicht-navigationsfähigen Geräte oder das konkrete Fahrzeug diese Variante verwenden. Keine Umschaltung von Feature-Codierung oder Factory, kein Vortäuschen nicht vorhandener Capabilities. Vor Integration prüfen, ob das konkrete Radio/Kombiinstrument bereits OEM-Navigationshinweise darstellt und welche NAVSD-Variante aktiv ist (read-only/passiv).

### Hostmodell: unabhängige Aktualität der Manöver

PR #39, Commit 5841776a209aa01e4b4ad1587bb4f4d6ace97ed6, [CI 46320148219](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/actions/runs/46320148219) erfolgreich (C++98, strict warnings, ASan/UBSan). Vorher konnten fortlaufende Distance-Pakete fresh_at_ verlängern, obwohl kein neues Manöver vorlag. Jetzt unabhängiger turn_at_ und distance_at_; bei abgelaufenem Turn keine Wiederbelebung durch Distance. Ungültige Distanz löscht auch numerische Cache-Werte. Tests für Fristgrenze, erneutes Manöver und fehlende Einheit hinzugefügt. Das 10-s-Limit ist bewusst konservativ im isolierten Preview-Modell, keine OEM-Vorgabe; auch ein gültiges längeres Manöver kann ausgeblendet werden. Vor Produktivintegration anhand echter Update-Frequenz und Manöver-Korrelation ersetzen/validieren. Keine Zielgerätekompilierung oder Geräteanzeige.

### Nächste Schritte

1. OEM-Gerätevariante und vorhandene NAVSD-Funktionen passiv verifizieren. 
2. ExboxStateServiceImpl, tatsächliche OEM-Quellenarbitration und konkrete native DSI-Publisher weiter analysieren; nur legitime, bestätigte Datenquelle mit bestehenden OEM-Freigaben. Kein Fake-NavigationStatus, keine Änderung von Factory oder Status-Prioritäten, keine direkten BAP-Frames.
3. Native Receiver-Registrierung/Callback-ABI und DSI-Serialisierung weiter rekonstruieren, QNX/J9-Build (#8), Prüfstand und Vergleich mit Telefon. Kein neuer Target-Patch. Issue #5 bleibt aktiv, #37 separat.

## Vierte Analyse: Receiver-Callback-ABI und Callback-Eingang im Hostmodell

Stand 30.11.2026. Quelle: [Delphi08xx_AppConnect_Native_Exports.zip](https://github.com/SaulGoodman1337/mib2patch/blob/1573272af840f1a671fcb2d0393bf2ce933e4c68/research/appconnect-analysis/Delphi08xx_AppConnect_Native_Exports.zip) (SHA256 b51ff715eb3f41b93751e836e576bb5b81ed6f79b000c12d80bb89f140e5c82a), Export `appconnect-decomp-shard-3/6cf863df8aecd52d` = `libautoreceiver.so(.1)`, ELF-SHA256 e14aa58d7867955d968d291fd43b941223fb5072ca7184d8885ef40f2323c92d, 6404/6404 Funktionen. Ghidra-Pseudocode, kein Originalquelltext; VAs Ghidra.

### Protobuf-Objektlayout (aus SerializeWithCachedSizes und SharedCtor bestätigt)

| Nachricht | Offset → Feld | Has-Bits | Defaults (SharedCtor) |
|---|---|---|---|
| NavigationStatus (0xcad98) | +0x04 status (1) | +0x0c, Bit 1 | status 0 |
| NavigationNextTurnEvent (0xcace0, Ctor 0xaf5f4) | +0x04 road `string*` (1), +0x08 side (2), +0x0c event (3), +0x10 image `string*` (4), +0x14 turn_number (5), +0x18 turn_angle (6) | +0x20, Bits 1/2/4/8/0x10/0x20 | side 1, event 0, number 0, angle 0, Strings leer |
| NavigationNextTurnDistanceEvent (0xcac60, Ctor 0xaf5c8) | +0x04 meters (1), +0x08 seconds (2), +0x0c display_e3 (3), +0x10 unit (4) | +0x18, Bits 1/2/4/8 | alle 0 |

`NavigationNextTurnEvent::MergePartialFromCodedStream` ruft `TurnSide_IsValid` (1..3) und `NextTurnEnum_IsValid` auf; abgelehnte Enum-Werte werden verworfen, das Has-Bit bleibt gelöscht. Felder 5/6 werden ohne Bereichsprüfung übernommen. Ein UTF-8-Check der Straße ist im Lite-Parser nicht erkennbar. Duplikate werden protobuf-üblich überschrieben (Hostmodell lehnt sie strenger ab).

### Endpoint → Callback (vtable des Callback-Objekts)

Callback-Objekt liegt in `NavigationStatusEndpoint` +0x2c, Referenzzähler eines `shared_ptr` bei +0x28. Beide Destruktoren (0x907fc, 0x908a4) rufen bei letzter Referenz vtable +0x04 (Deleting-Destructor) auf. Endpoint besitzt den Callback also über `shared_ptr`.

| vtable | Aufruf aus | Argumente in Reihenfolge | Bedingung / Normalisierung |
|---:|---|---|---|
| +0x08 | handleNavigationStatus 0x8fd00 | status | nur nach erfolgreichem ParseFromArray (Feld required) |
| +0x0c | handleNavigationNextTurnEvent 0x9008c | `const string&` road, side, event, `const string&` image, turn_angle, turn_number | side = 0 ohne Has-Bit 2; event ohne Has-Bit = Default 0; image als Kopie oder leerer String; angle/number = −1 ohne Has-Bit 0x20/0x10. Achtung: Winkel vor Nummer |
| +0x10 | handleNavigationDistanceEvent 0x8fd1c | meters, seconds, display_e3, unit | nur wenn Has-Bit 8 (unit) gesetzt **und** unit ≠ 0; display_e3 ohne Has-Bit = 0 |

`routeMessage` 0x905f4: 0x8003/0x8004/0x8005 je ParseFromArray; Fehler → slogf und Rückgabe 0xffffff03, kein Callback. `start` 0x8fe30 sendet NavigationStatusStart (0x8001) nur, wenn Endpoint-Byte +4 (Kanal offen) gesetzt ist. `addDiscoveryInfo` 0x8fef8 schreibt Kanal-Byte +0x0c, minimum_interval_ms aus +0x14, type aus +0x24 und nur bei type 1 ImageOptions aus +0x18/+0x1c/+0x20. Konstruktorargumente/Herkunft dieser Werte offen.

Folgerungen:
- Ein Turn-Event mit fehlender oder ungültiger Seite kommt als side 0 an, nicht als UNSPECIFIED 3. Ungültige Manöver-Enums kommen als 0 (UNKNOWN) an. Die Hostmodell-Abbildung behandelt beides als leer; STRAIGHT braucht keine Seite.
- Distanzpakete ohne Einheit oder mit Einheit 0 erreichen den Callback nie. Ein nativer Konsument erhält daher kein Invalidierungssignal; im Hostmodell begrenzt dann nur die Freshness (10 s) die alte Distanz. Der Wire-Pfad des Hostmodells bleibt strenger und invalidiert sofort.
- Bilddaten werden vom OEM pro Turn-Event in einen `std::string` kopiert. Das Hostmodell nimmt sie bewusst nicht an.

### Keine Implementierung des Callback-Interfaces in den Native-Exporten

In allen 38 nativen Exporten kommen `NavigationNextTurn*`/`NavigationStatus*` nur in `libautoreceiver` vor. `AndroidAuto` (0e68680f805bab2e, intern gestrippt) und `AndroidAutoServices` (0d97394d41c30254) enthalten keine benannten Navigations-Symbole; der Interface-Name ist nicht exportiert. Statischer Befund: Es gibt keinen nachgewiesenen nativen Konsumenten, der diese Callbacks in DSIAndroidAuto2 Attribut 7/8 überführt. Kein Beweis gegen indirekte oder ungenannte Implementierung in `AndroidAuto`.

### Hostmodell: Callback-Eingang

`Model::status/turn/distance` nehmen genau die obigen Callback-Werte an (Bild ausgenommen) und teilen Epoch-/Sequenz-/Zeit-Gate, Ownership, Route-Status und Freshness mit `ingest()`. Straßen-UTF-8/Länge wird auch hier geprüft. `test_callback_abi.cpp` vergleicht Wire- und Callback-Pfad für 448 Kombinationen aus vorhandener/fehlender/ungültiger Seite und Manöver und prüft Gate, Einheiten 0/8, negative Werte, fehlende Invalidierung, Ownership-Verlust und Disconnect. Lokal C++98 mit `-Wall -Wextra -Werror -pedantic` und ASan/UBSan bestanden; CI-Workflow um den zweiten Test erweitert. Kein nativer Shim, keine QNX-Kompilierung, keine Telefon- oder Kombiinstrumentdaten, kein OEM-Write.

### QNX-Kompilierprobe (#8)

30.11.2026, Eigentümerrechner, QNX SDP 6.5.0 aus der Eigentümer-ISO, `ntoarmv7-gcc (GCC) 4.4.2` über `tools/qnx_cc.py` (Branch qnx-sdk-toolchain-check, e0da14b), Quelle dieses Branches 5334d5a. **Nur kompiliert und gelinkt, nicht ausgeführt**, kein Gerätekontakt.

| Befehl (in features/aa-cluster-navigation) | Ergebnis | SHA-256 |
|---|---|---|
| `qnx_cc.py --lang cpp-ne -std=c++98 -Wall -Wextra -Werror -pedantic -O2 -c navigation.cpp` | rc 0, keine Warnung | 39886101fd13bd7a77d1e61f62970869722c5a7ce4950ecc840298a29e5cb79f |
| `qnx_cc.py --lang cpp ... -c navigation.cpp` | rc 0, keine Warnung | b7629272a7091f7c6c3afa0fc34a5d7545112116323cd84d3785a4c193c0da50 |
| `qnx_cc.py --lang cpp-ne -std=c++98 -Wall -Wextra -Werror -O2 navigation.cpp test_navigation.cpp` | rc 0 | b66c722227e9d2c16aabbf6a47dfd4fff5516127adfbd5f0b57e9176b80fd4a4 |
| `qnx_cc.py --lang cpp-ne ... navigation.cpp test_callback_abi.cpp` | rc 0 | 94fb4a5b2ffe7f8b080d6b7ce8f481cee08127801ea3e1194d9709eee5f36c12 |

`ntoarm-readelf`: ELF32 ARM, Flags 0x5000000 (Version5 EABI), Tag_CPU_arch v7 / 7-A, Tag_ABI_enum_size int, wchar_t 4, kein Tag_ABI_VFP_args (Basis-AAPCS, softfp wie OEM-ELFs). Binaries: NEEDED libcpp-ne.so.4, libm.so.2, libc.so.3, Interpreter /usr/lib/ldqnx.so.2, kein libstdc++/RPATH. Undefinierte Symbole der cpp-ne-Objektdatei nur Dinkum `_String_base::_Xlen/_Xran`, `operator new/delete`, `__aeabi_uidiv`, `memcpy`, `memmove`, keine EH-Runtime; die `cpp`-Variante zusätzlich die erwarteten `__cxa_*`/`__gxx_personality_v0`. Nur nav_cb_test_qnx trägt Tag_VFP_arch VFPv1, vermutlich aus gelinkten crt/libm-Objekten, nicht aus navigation.o (nicht geprüft). Damit ist das Modell als C++98 ohne Exceptions mit der Zieltoolchain baubar; Laufzeitverhalten auf dem Ziel ist **nicht** getestet.

### Nächste Schritte

1. Nativen Adapter gegen diese vtable bauen, der nur `Model::status/turn/distance` speist. Laut PR #41 (aa-phone-status-instantiation) instanziiert `AndroidAuto` den NavigationStatusEndpoint nie; ein Adapter bräuchte daher einen eigenen Endpoint inkl. Discovery-Ankündigung. Das ist eine Eigentümerentscheidung; vorher Konstruktor/Registrierungsweg belegen. Keine zusätzliche Capability ankündigen, solange kein Konsument fertig ist.
2. Übergang Hostmodell → OEM: weiterhin nur über legitimen NavigationService-/DSI-Producer mit bestehender Arbitration, keine BAP-Frames.
3. Passiv prüfen, welche NAVSD-Variante das Fahrzeug nutzt (siehe dritte Analyse).

## Fünfte Analyse: Anzeige-Seite im HMI

Siehe [aa-cluster-navigation-hmi.md](aa-cluster-navigation-hmi.md): DSI-7/8-Parameter benannt (1:1-Projektion des Receiver-Callbacks ohne Bild/Einheit), NAVSD liest Manöver nur aus den ASL-Listen der OEM-Navigation (`HsmTargetBap` aus DSINavigation). Es gibt keinen Smartphone-Pfad zu Pfeilen/Distanz. Einspeisung nur mit Regel-Ausnahme denkbar; Eigentümerentscheidung offen.
