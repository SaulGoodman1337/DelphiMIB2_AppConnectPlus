# aacar: Fahrzeugwerte in der MFA

Status: **Prüfstand (Host-Test gegen die echten OEM-Klassen), nicht am Radio getestet.**
Teil des gemeinsamen HMI-Bundles `AAHmiExt` (ID 77). `aahmi.Activator` startet `aacar.Component` 5 s nach dem HMI-Start in einem eigenen Thread mit niedriger Priorität.

Ziel: mehrere Fahrzeugwerte gleichzeitig auf einer Seite in der MFA des analogen Kombis anzeigen, wie es die FISCON-Box macht, aber aus dem Radio heraus und ohne eigene CAN-Botschaften.

## Datenquelle (Befund H29.319.115)
Das VW-HMI bekommt Fahrzeugwerte über DSI-Dienste. `aacar` hängt sich mit `DSIProxy.addListenerInterceptor` an drei Listener-Typen:

| Listener | Werte (Auszug) |
|---|---|
| `DSICarVehicleStatesListener` | `DynamicVehicleInfoHighFrequent`: Drehzahl, Ladedruck relativ (Byte) und absolut (float), Leistung, Drehmoment, Quer-/Längsbeschleunigung, Gierrate, Bremsdruck, Lenkwinkel, Gaspedal, Schaltblitz. `DynamicVehicleInfoMidFrequent`: Getriebeöltemperatur, Gang, empfohlener Gang, Kupplung, Batteriespannung, Reifendrücke (4), Lichtzustände. `SemiStaticVehicleData`: max. Ladedruck, max. Leistung/Drehmoment, Hubraum, Turbo/Sauger. Dazu die ViewOptions (was das Fahrzeug überhaupt liefert). |
| `DSICarKombiListener` | Bordcomputer: `updateBCOilTemperatureValue`, `updateBCCoolantTemperature`, `updateBCOutsideTemperature` (`CarBCTemperature`, state 1 = gültig), Verbrauch, Reichweite, Tankinhalt. |
| `DSIGeneralVehicleStatesListener` | allgemeine Fahrzeugzustände (zur Erkundung). |

Ladedruck ist damit ein **echter Messwert** (`relChargingAirPressure`, `absChargingAirPressure`). Ihn nutzt die OEM-Sport-Anzeige (`ASLTargetSportHmi`). Die Sport-Anzeige abonniert die schnellen Daten (`setNotification` auf die Attribute 14/17) aber nur, solange sie selbst aktiv ist. Ob das Fahrzeug sie überhaupt schickt, hängt von Gateway und Codierung ab.

## Rein passiv
- Der Interceptor sitzt in der OEM-Liste `DSISkeletonTarget.listenerInterceptors` (Copy-on-write, threadsicher). Die OEM ruft `before()` für jede Benachrichtigung, die an den OEM-Listener geht. Ungültige Werte filtert die OEM vorher selbst heraus (`validUpdate`).
- `aacar` merkt sich nur den Wert und gibt immer `true` zurück. Die OEM-Zustellung bleibt also unverändert. Es gibt keine I/O und keine Allokation auf dem OEM-Pfad.
- Es wird **nichts abonniert und nichts ans Fahrzeug geschickt**. `aacar` sieht nur, was die OEM selbst angefordert hat. Die schnellen Sport-Daten sind deshalb vermutlich nur dann im Log, wenn die Sport-Anzeige offen ist (falls vorhanden). Ein eigenes Abo wäre ein späterer Schritt.
- Methodennamen löst die OEM-Tabelle `Utils.getRuntimeListenerMethodName` auf.

## Logger
`<Karte>/mods/log/aacar.log`. Jede Zeile hat den Aufbau `<Unix-Zeit> <Listener> <Methode> v=<Gültigkeit> <Wert als OEM-toString>`.
- Ein Wert wird nur geschrieben, wenn er sich ändert, höchstens alle `log_ms` Millisekunden.
- Jede Minute kommt eine Zeile `rate/min`, die zeigt, wie oft jede Benachrichtigung kam.
- Bei 4 MB stoppt das Log.

## Anzeige
- Weg: `aamedia.ClusterHook`, BAP AudioSD Funktion 21 `CurrentStationInfo`. Sie hat 4 Textfelder, `BAPString` behält davon höchstens 70 Bytes. Bei `show=1` ersetzt die Seite den Audiotext bei **jeder** Quelle. Bei `show=2` wechselt sie sich mit dem normalen Audiotext ab.
- Wie viele Zeilen und Zeichen die MFA wirklich zeigt, ist offen. `test=1` zeigt ein Lineal, `test=2` einen Zeichentest mit Umlauten und Gradzeichen.
- Neu berechnet wird höchstens einmal pro Sekunde, und nur, wenn sich der Text ändert. Dafür ruft `aamedia.Component.kick()` auf dem BAP-Thread `CurrentStationInfo.process(-1)` auf.
- Konfiguration: `mods/aacar.cfg` (Vorlage mit allen Platzhaltern im Paket). Abschalten: `mods/HMI_OFF_aacar.Component`.

## AP-Schutz
Gleicher Weg wie die übrige HMI-Erweiterung. Geändert werden nur `TestInterface-H29.319.115.jar` und `bundles.properties`, beide stehen nicht auf der AP-Prüfliste.

## Befund Testfahrt (GTD, 30.11.2026, ca. 12 min, aacar.log)
Der Tap lief ohne Fehler, die HMI zeigte keine Auffälligkeiten. Was ankommt, auch ohne geöffnete Sport-Anzeige:

| Wert | Ergebnis |
|---|---|
| Öltemperatur `updateBCOilTemperatureValue` | **live**, 64–67 °C (state 1), etwa jede Minute. Beim Start einmal state 2 / 192 (ungültig). |
| Kühlmittel `updateBCCoolantTemperature` | **live**, 64–67 °C |
| Außentemperatur | **live**, 4 °C |
| Getriebeöltemperatur `MidFrequent.gearboxOilTemperature` | **live**, 59–65 (−58 = noch kein Wert) |
| Batteriespannung `MidFrequent.batteryVoltage` | **live**, 12,45–13,2 V in 0,05-V-Schritten (5,0 = Startwert) |
| Bremsdruck `HighFrequent.brakePressure` | **live**, 0–27,6 bar (−30 = Ruhe) |
| Momentanverbrauch, Durchschnitt, Reichweite | Verbrauch live, Reichweite state 0 / 65535 (nicht geliefert) |
| Lichtzustände, Feststellbremse, Stillstand | live |
| Drehzahl, Ladedruck, Leistung, Quer-/Längsbeschleunigung, Gaspedal, Geschwindigkeit | **immer 0**. ViewOption state 1 = NOT_ACCESSIBLE, reason 2: Das Fahrzeug meldet sie als „nicht zugänglich“. |
| Gang, empfohlener Gang | immer 0 (ViewOption ebenfalls nicht zugänglich) |
| Reifendrücke | 0,0 (kein RDK mit Druckanzeige) |

`HighFrequent` kommt etwa 9 Mal pro Sekunde (540/min) und ist schon ohne Sport-Anzeige abonniert. Die Sport-Werte darin sind aber leer. Ein eigenes Abo würde daran nichts ändern. Für Ladedruck und Drehzahl bräuchte es eine andere Quelle, z. B. Gateway- oder Kombi-Codierung für die Sport-Daten (offen, nicht geprüft).

Die Standardseite zeigt deshalb nur Werte, die ankommen: `Oel {oil}  Wasser {cool} | Getriebe {gbx}  {volt} V | Aussen {out}`. Neu ist der Platzhalter `{brake}` (Bremsdruck).

## Offen
- Kommen die Bordcomputer-Temperaturen und `MidFrequent` am Gerät an? Das zeigt der Logger.
- Einheiten von `relChargingAirPressure` (Byte), `absChargingAirPressure` und den Reifendrücken: am Log kalibrieren.
- Sichtbare Breite und Zeilenzahl der MFA-Audioseite: mit `test=1` prüfen.
- Ob die MFA die Audioseite bei jeder Quelle mit 2 bis 4 Zeilen darstellt.

## Prüfungen (Host)
`sh test/aacar/run.sh <Ordner mit MIBHMI.jar>` prüft 36 Fälle gegen die echten OEM-Klassen:
- Formatierung und Platzhalter
- Gültigkeit (DSI-Flag und `state`)
- Seiten, Wechsel und Testbilder
- `Tap` (gibt immer `true` zurück, Grenzen)
- `ClusterHook.overrideAll` und die 70-Byte-Kürzung
