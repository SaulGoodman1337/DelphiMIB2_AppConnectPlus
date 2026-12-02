# Tempolimit als Verkehrszeichen-Schild in der MFA: Befund (02.12.2026)

Wunsch (Daniel, 02.12. 19:09): Das Tempolimit `{limit}` (Kamera, App und Navi-Karte) soll in der MFA
als rundes Schild erscheinen, wie bei der Verkehrszeichenerkennung (VZE), statt als Text.

**Ergebnis: Das Radio kann dieses Schild nicht auslösen.** Das liegt nicht an einer Sperre, die man
umgehen könnte. Es gibt in diesem Radio keinen Datenweg, über den ein Schild zum Kombi gelangt.

## 1. Woher das Schild im Kombi kommt

Das VZE-Schild in der MFA zeichnet das Kombi selbst. Die Daten dafür kommen als CAN-Botschaften
vom VZE-Steuergerät, das ist die Frontkamera an der Scheibe. Bei Fahrzeugen mit Werksnavi bekommt
die Kamera vom Radio zusätzlich prädiktive Streckendaten (PSD). Daraus berechnet sie zusammen mit
dem Kamerabild ihre Fusion. Das Ergebnis schickt die Kamera, nicht das Radio, ans Kombi.

## 2. Was das Radio ans Kombi senden kann (aus MIBHMI.jar, H29.319.115)

Das Radio redet mit dem Kombi ausschließlich über BAP. In diesem Stand gibt es vier BAP-Geräte,
die Pakete `de/vw/mib/bap/mqbab2/generated/*`:

| BAP-Gerät | Inhalt |
|---|---|
| audiosd | Audio-Seite (Sender, Titel) |
| navsd | Navi-Seite |
| sdssd | Sprachbedienung |
| telephone, telephone2 | Telefon-Menü |

NavSD-Funktionen in diesem Stand: RG_Status, ManeuverDescriptor, TurnToInfo,
DistanceToNextManeuver, DistanceToDestination, TimeToDestination, LaneGuidance, CompassInfo,
CurrentPositionInfo, InfoStates, ExitView, TMCinfo, MapScale und weitere. **Keine dieser Funktionen
hat ein Feld für ein Tempolimit oder ein Verkehrszeichen.** Eine Suche nach
`speed|limit|sign|vz` in allen generierten BAP-Serialisierern findet nur `SignalQuality` (Telefon).

## 3. Die DSI-Schnittstelle zur Kamera ist nur lesend

`org.dsi.ifc.cardriverassistance.DSICarDriverAssistance` hat für VZE nur Attribute, die aus dem
Auto kommen: `ATTR_TSDSIGN1..5`, `TSDSignInfo`, `TSDViewOptions`. Die Setter
`setTSDSystemOnOff`, `setTSDRoadSignFilter`, `setTSDSpeedWarningThreshold`,
`setTSDTrailerSpeedLimit`, `setTSDSpeedWarningAcoustics` und `setTsdSetFactoryDefault` ändern nur
Einstellungen der Kamera. Es gibt keinen Setter, der ein Schild setzt. Der Weg ist Kamera → Radio,
nicht umgekehrt. `VZEHandling` und `VZAHandling` im Radio zeigen die Kamera-Schilder im Radio-Display
und auf der Karte an.

`org.dsi.ifc.trafficregulation.DSITrafficRegulation` liefert die Schilder der Navi-Karte. Sie
landen ebenfalls nur im Radio. Auf diesem Gerät kommt dort `updateCurrentTrafficSign` mit
lauter Nullen an (aacar.log, 21 Meldungen), weil keine Navi-Kartendaten installiert sind.

## 4. Daniels Auto hat kein aktives VZE

In allen vorhandenen aacar.log-Dateien kommt von DSICarDriverAssistance nur MKE
(`updateMKEViewOptions`, `updateMKESystemOnOff`), aber **nie** `updateTSD*`. Die
VZE-Funktion meldet sich also im Fahrzeug nicht. Entweder ist keine Kamera mit VZE verbaut, oder
VZE ist nicht codiert. Damit gibt es auch keinen Sender, dessen Schild das Kombi zeichnen könnte.

## 5. Warum ein Fälschen der CAN-Botschaft ausscheidet

Das Radio hängt am Infotainment-CAN, und zwar über den IOC-Prozessor (V850). Java und DSI haben
keinen Zugriff auf rohe CAN-Botschaften. Eine eigene VZE-Botschaft zu senden, würde einen Umbau der
IOC-Firmware erfordern. Außerdem leitet das Gateway VZE-Botschaften nur vom Extended-CAN der Kamera
weiter, nicht vom Infotainment-CAN. Das wäre ein Eingriff in sicherheitsrelevante Fahrzeugkommunikation
und ist nicht reversibel testbar. Deshalb wird das nicht gebaut.

## 6. Was geht (Alternativen)

- Das Tempolimit als Text gibt es schon: in der Werteliste im Telefonmenü (`Limit {limit}`), auf
  der Audio-Seite (`show`) und auf der Telefon-Startseite (`phone_net`/`phone_dev`).
- Möglich wäre: das Tempolimit während einer AA-Zielführung auf der Navi-Seite mitzuschicken.
  Dafür würde aanav es an die Straßenzeile anhängen (`TurnToInfo`, zum Beispiel
  „Ramsloh · 70“). Das bleibt Text, ist aber auf der Seite sichtbar, die beim Fahren ohnehin offen ist.
- Ein echtes Schild ginge nur mit einer nachgerüsteten und codierten VZE-Kamera. Mit Navi-Kartendaten
  im Radio würde diese dann auch die Fusion nutzen.
