# Tempolimit in der MFA (Befund 01.12.2026, H29.319.115 / MST2_EU_VW_P0879D)

Wunsch: das aktuelle Tempolimit aus Android Auto im Kombi (Pre-Facelift-Analogkombi
mit MFA) anzeigen. Vermutung: die MFA kann das, wenn die Verkehrszeichenerkennung
(VZE) per Codierung freigeschaltet wird.

## 1. Android Auto liefert kein Tempolimit

- Protokoll 1.3: Navigation nur über NavigationNextTurnEvent / NextTurnDistanceEvent
  (Straße, Abbiegeseite, Ereignis, Winkel, Distanz, Zeit). Kein Tempolimit-Feld.
- Protokoll 1.7: 728 Paare 0x8006/0x8007 aus acht nav.log-Uploads (echte Fahrten,
  Google Maps) feldweise ausgewertet. Vorkommende Felder:
  0x8006 `1 step{1 maneuver,2 road,3 lane,4 cue}`, `2 destination{1 address}`;
  0x8007 `1 step_distance{1 distance{1 m,2 display,3 unit},2 time}`,
  `2 destination_distance{1 distance,2 eta,3 time_s}`. Kein weiteres Feld, also auch
  kein Tempolimit. Google Maps zeigt das Limit nur im Videobild.
- Einziger theoretischer AA-Weg wäre Bilderkennung im Videostrom (zu teuer, nicht verfolgt).

## 2. Das Radio schickt keine Verkehrszeichen an das Kombi

- BAP-Kanäle Radio -> Kombi: audiosd, navsd, sdssd, telephone(2). Die NAVSD-Funktionsliste
  (NavSDConstants, 46 Funktionen: RGStatus, ManeuverDescriptor, LaneGuidance, TMCinfo,
  CompassInfo, ...) enthält keine Verkehrszeichen-/Tempolimit-Funktion.
- VZE im MIB (`asl.internal.navigation.guidance.vza`) läuft umgekehrt: Kamera -> Auto ->
  Radio. `DSICarDriverAssistance.updateTSDSign1..3` (TSDSignFct, signDynamicValue = km/h)
  werden nur auf dem Radio-Bildschirm angezeigt (VZEHandling -> Navi-Karte).
- VZA (Verkehrszeichen aus Navi-Kartendaten): native Navigation ->
  `DSITrafficRegulation.updateCurrentTrafficSign(TrafficSignInformation)` -> HsmTargetVZA
  -> ebenfalls nur Radio-Bildschirm. HsmTargetVZA abonniert das unabhängig von Codierung.
  Umschaltung VZA/VZE über ASL_CAR_TRAFFIC_SIGN (Codierung).
- Im Kombi kommt das VZE-Schild auf MQB von der Frontkamera (Sign Recognition im
  Kamera-Steuergerät, CAN). Ohne Kamera hat das Kombi keine Quelle; das Radio sendet
  dafür nichts.

Folgerung zur Codier-Vermutung: VZE im Kombi (17) und Radio (5F) freizuschalten bringt
nur etwas, wenn eine Frontkamera mit Verkehrszeichenerkennung verbaut ist (dann ist
es eine reine Codierung, unabhängig von AA). Ohne Kamera zeigt das Kombi nichts
(Kombi-Codierung ohne Kamera erzeugt eher einen Fehler/Hinweis). Nicht am Auto geprüft.

## 3. Umgesetzter Weg: aacar-Platzhalter {limit}

Die Werksnavigation läuft auch während AA im Hintergrund (Position) und liefert VZA aus
den Kartendaten an die Java-HMI. aacar hört das passiv mit (gleicher Mechanismus wie die
Fahrzeugwerte, DSIProxy.addListenerInterceptor, kein Abo, nichts wird gesendet) und
zeigt es über die bestehenden MFA-Wege (Telefonliste / Audio-Seite):

- neue Taps: DSITrafficRegulationListener, DSICarDriverAssistanceListener
- `{limit}` = Kamera (VZE, falls vorhanden), sonst Navi-Kartendaten (VZA);
  `{limnav}`, `{limcam}` einzeln; "frei" nach Aufhebungsschild (Typ 119/120)
- VZA: zuerst `highestPrioritySpeedLimit.speedLimit` (speedUnit 0 metrisch), sonst
  Schildtyp TRAFFICSIGNTYPE_SPEED_LIMIT_VARIABLE_n (2..28, 122, 30..55, 125, 126)
- Standardliste: `list1=Limit {limit}|...` oben
- aacar.log zeigt die Rohdaten (`TrafficRegulation updateCurrentTrafficSign v=1 ...`)

Grenzen: Limit stammt aus den (alten) Kartendaten der Werksnavi, nicht von Google Maps;
ob die native Navi VZA auch ohne aktive Zielführung bzw. ohne Navi-Einstellung
"Verkehrszeichen anzeigen" liefert, zeigt erst aacar.log. Ungetestet am Gerät, nur Host-Test.

AP-Schutz: nur TestInterface-Jar (HMI-ext), keine AP-Datei, kein Bootschritt, keine
Registerzugriffe.

## 4. Kamera-Weg und DCAN (Nachtrag 01.12.2026, Auto hat keine Frontkamera)

Signalkette auf MQB (öffentliche opendbc vw_mqb.dbc + MIB-Befund oben):
Werksnavi -> PSD_04/05/06 (CAN 0x462-0x464, "prädiktive Streckendaten", enthalten
Streckensegmente samt Tempolimits) -> Frontkamera fusioniert PSD mit Bilderkennung ->
VZE-Botschaft der Kamera (Extended-CAN) -> Gateway -> Kombi-CAN -> Kombi zeichnet das
Schild (nur mit VZE-Codierung). Das Layout der VZE-Botschaft ist nicht öffentlich
(nicht in opendbc); man bräuchte einen Mitschnitt aus einem Auto mit Kamera.

Warum nicht vom Radio aus:
- CAN gehört dem VIP; ein QNX-Zugriff auf DCAN ist unbestätigt und riskant (#61,
  VIP_QNX_DCAN_FEASIBILITY.md). Registerzugriffe beim Boot haben am 01.12. das Radio
  aufgehängt, darum gesperrt.
- Selbst mit Sendezugriff läge das Radio am Infotainment-CAN. Das Gateway leitet nach
  Quellbus weiter; eine Kamera-Botschaft vom Infotainment-CAN käme vermutlich nicht beim
  Kombi an (Annahme, Routing-Tabelle des Gateways nicht geprüft).
- Ein Kombi mit VZE-Codierung ohne Kamera erwartet die Kamera (Ausfall-/Kommunikations-
  fehler wahrscheinlich, nicht geprüft).

Möglicher Weg außerhalb des Radios: ein externes CAN-Modul (z. B. ESP32/STM32 mit
Transceiver) am Extended- oder Kombi-CAN, das die VZE-Botschaft der Kamera nachbildet.
Der Wert käme aus PSD vom selben Bus oder per WLAN vom Radio (aaappd-Brücke).
Voraussetzungen: VZE-Layout (Mitschnitt), Kombi-Codierung, Verhalten von Gateway und
Kombi ohne echte Kamera. Nicht begonnen.

## 5. Online-Recherche: Tempolimit aus AA (01.12.2026)

- open-android-auto (mrmees, Reverse Engineering der Gearhead-APK 16.x/17.x, 2155 dekodierte
  .proto, Nav-Kanal-Doku docs/channels/nav.md) und AARE (prototux, Nachbau der Telefonseite,
  inkl. PR #225 "newer protocol fields"): kein Feld mit speed/limit in irgendeiner
  Nav- oder Sensor-Botschaft. Nav-Kanal Telefon -> HU: 0x8003 State, 0x8004/0x8005 Turn,
  0x8006 NavigationNotification, 0x8007 NextTurnDistance, 0x8008 VehicleEnergyForecast
  (EV). "Speed" kommt nur in Richtung HU -> Telefon vor (Sensor CAR_SPEED, GPS).
- Deckt sich mit unseren 728 Mitschnitten: AA überträgt das Tempolimit nicht.
- Cluster-Display von AA (display_type CLUSTER) ist ein zweiter Videostream, keine Daten;
  für die textbasierte MFA nicht nutzbar.
- Videobild auswerten (Schild unten links in Google Maps erkennen): theoretisch möglich
  (Ausschnitt ~1x/s aus dem dekodierten Bild, Ziffern-Vorlagenvergleich), aber Zugriff auf
  den IVA-HD-Ausgabepuffer im AndroidAuto-Prozess nötig, Lage ändert sich mit dem Layout,
  nur sichtbar wenn Maps vorne ist. Hoher Aufwand, Eingriff in den Videopfad. Nicht empfohlen.
- Telefonseite: Google Maps bietet keine API und keine Benachrichtigung mit Tempolimit.
  Realistisch wäre eine eigene Quelle auf dem Handy: OpenStreetMap maxspeed (offline oder
  Overpass) per GPS, über die vorhandene AA-Fahrzeug-App/aaappd-WLAN-Brücke ans Radio,
  dort als weiterer {limit}-Lieferant. Nicht gebaut.

Quellen: github.com/mrmees/open-android-auto (docs/channels/nav.md),
github.com/prototux/AARE (PR #225), source.android.com/docs/automotive/displays/cluster_api
