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
- Ein Wert wird nur geschrieben, wenn er sich ändert, höchstens alle `log_ms` Millisekunden (Standard 10000; HighFrequent-Werte höchstens alle 60 s). Die Zeilen werden gesammelt und nur alle 5 s bzw. ab 16 KiB auf die SD-Karte geschrieben; aahmi-Logs laufen über einen eigenen Schreib-Thread mit niedriger Priorität (alle 2 s bzw. ab 8 KiB), damit langsame SD-Karten keine Ruckler im HMI-Thread verursachen.
- Jede Minute kommt eine Zeile `rate/min`, die zeigt, wie oft jede Benachrichtigung kam.
- Bei 4 MB stoppt das Log.

## Anzeige
- Weg: `aamedia.ClusterHook`, BAP AudioSD Funktion 21 `CurrentStationInfo`. Sie hat 4 Textfelder, `BAPString` behält davon höchstens 70 Bytes. Bei `show=1` ersetzt die Seite den Audiotext bei **jeder** Quelle. Bei `show=2` wechselt sie sich mit dem normalen Audiotext ab.
- Wie viele Zeilen und Zeichen die MFA wirklich zeigt, ist offen. `test=1` zeigt ein Lineal, `test=2` einen Zeichentest mit Umlauten und Gradzeichen.
- Neu berechnet wird höchstens einmal pro Sekunde, und nur, wenn sich der Text ändert. Dafür ruft `aamedia.Component.kick()` auf dem BAP-Thread `CurrentStationInfo.process(-1)` auf.
- Konfiguration: `mods/config/aacar.cfg` (Vorlage mit allen Platzhaltern im Paket). Abschalten: `mods/config/schalter/HMI_OFF_aacar.Component`.

## Werteliste im Telefonmenü (phone=1)

Die FISCON-Box meldet sich am Kombi als Telefonmodul und zeigt ihre Werte im Telefonmenü. Das Radio hat denselben BAP-Kanal (Telefon, Ziel 1540004). Die OEM-Funktion FavoriteList (Funktion 60) holt die Favoriten aus `PhoneService.getPhonePresets()`. aacar setzt einen durchreichenden PhoneService in `APIFactory.phoneService` (nur die BAP-Seite, `getPhonePresets` hat keinen anderen Nutzer) und liefert dort die Werteliste. Die OEM-Funktion erledigt das Array-Protokoll (Positionen, geänderte Einträge). Der Wrapper wird nur bei phone=1 eingebaut und nur, wenn die OEM-Seite ihren PhoneService schon angelegt hat.

Befund 30.11.2026 (Foto Daniel): Das analoge Kombi mit Farbdisplay zeigt das Telefonmenü (Gerätename, Netzbetreiber). Beim Blättern erscheint „Calls – No entries available“, also eine Anrufliste. Deshalb liefert aacar die Werte auch in den Anruflisten (BAP CombinedNumbers 49, MissedCalls 46, ReceivedCalls 47, DialedNumbers 48, aus `getMixedCalls`/`getMissedCalls`/`getReceivedCalls`/`getDialedCalls`), einstellbar mit `phone_in`. Der Zähler verpasster Anrufe (`getCurrentMissedCallsCount`) bleibt der echte. Jede Minute schreibt aacar.log `phone asked: fav=.. calls=.. missed=.. dialed=.. received=..`, also welche Liste das Kombi wirklich abfragt.

Test 30.11.2026 20:09 (Foto): Unter „Calls“ stehen Oel 58 C, Wasser 71 C, Getriebe 55 C, Batterie 12.4 V mit Scrollbalken. Das funktioniert. Das rote Symbol kam von callMode 1. Zuordnung laut `PhoneUtil.convertEntryTypeDSI2ASLCallTypeBAP`: BAP 1 = verpasst, 2 = angenommen, 3 = gewählt, 0 = sonstiges. Neu: `phone_icon` (Standard 0).

Die Liste schließt das Kombi selbst nach einer Weile ohne Tastendruck (Menü-Timeout, Log: nur 1–2 Listen-Abfragen pro Minute). Das Radio kann das Kombi nicht zurück in die Liste schicken. Dauerhaft steht die Telefon-Startseite (Handyname, Netzbetreiber): `phone_net` / `phone_dev` ersetzen dort den Netzbetreiber (BAP NetworkProvider 20, `getNetworkName`) bzw. den Handynamen (ActiveUser 17) durch eine Wertezeile. Das ist reine Anzeige.

Während eines Anrufs (`isPhoneCallActive` oder `getCurrentPhoneCallCount > 0`) kommen die echten Favoriten zurück, und das Kombi zeigt den Anruf wie gewohnt.

### Auswählen ohne Anruf

Wählt man im Kombi einen Favoriten, schickt das Kombi BAP DialNumber (Funktion 26) mit der Nummer des Eintrags. DialNumber vergleicht die Nummer mit der Notrufnummer und ruft dann `PhoneService.setNumberForDailing()` auf. Das ist die einzige Stelle, an der die Nummer ans Telefon geht.

- Jeder Listeneintrag hat als „Nummer“ eine Kennung `AAC` plus zwei Buchstaben, ohne Ziffern und ohne `* # +`. Sie kann nie der Notrufnummer entsprechen und wird auch dann nicht wählbar, wenn das Kombi Buchstaben entfernt (leere Nummer lehnt DialNumber selbst ab, Fehler 131).
- Der Wrapper schluckt jede `AAC`-Nummer in `setNumberForDailing` und `startCall` (dort zusätzlich alle Eintrags-IDs ab 0x7AAC0000), unabhängig vom Zustand der Liste. Echte Nummern, Wahlwiederholung und Notruf gehen unverändert durch (Host-Test).
- Danach beendet aacar den Wählvorgang sofort mit dem OEM-eigenen HMI-Ereignis „Wählen fehlgeschlagen“ (163). Das Kombi zeigt dabei womöglich kurz einen Hinweis; ohne dieses Ereignis würde DialNumber nach 20 s von selbst abbrechen.
- Die Auswahl öffnet eine Unterliste (`>N Name`) oder geht zurück (`< Zurueck`). Ein reiner Werteintrag tut nichts.

Ungetestet im Auto: ob das analoge Kombi die Favoriten im Telefonmenü zeigt, wie viele Zeichen sichtbar sind und welcher Hinweis nach der Auswahl erscheint. aacar.log protokolliert `phone: list active` und jede Auswahl (`phone: select AACAB -> open list2`).

### Eigene Werte

- Formel hinter jedem Platzhalter: `*k /k +k -k` in Reihenfolge, z.B. `{oil*1.8+32}`.
- Nachkommastellen: `#n`, z.B. `{volt#2}`.
- Rohwerte: `{raw:Methode.feld}` liest jedes öffentliche Feld eines Werts, den der Logger sieht (Namen wie in aacar.log, `update` darf fehlen), z.B. `{raw:DynamicVehicleInfoMidFrequent.batteryVoltage}`. Formel und `#n` gehen auch hier.
- Gilt für die Listen und die Audio-Seiten.

## Tempolimit {limit} (01.12.2026)

Android Auto liefert kein Tempolimit (Protokoll 1.3 und 1.7 geprüft). aacar hört
deshalb zusätzlich passiv `DSITrafficRegulation.updateCurrentTrafficSign` (Kartendaten
der Werksnavigation, VZA) und `DSICarDriverAssistance.updateTSDSign1` (Frontkamera,
VZE, nur falls verbaut) mit. `{limit}` = Kamera, sonst Navi; `{limnav}`/`{limcam}`
einzeln; "frei" nach Aufhebungsschild. Standardliste beginnt mit `Limit {limit}`.
Ungetestet im Auto: ob die Navi das Limit auch ohne Zielführung liefert, zeigt
aacar.log (Zeilen `TrafficRegulation ...`). Details: docs/analysis/aa-speed-limit-mfa.md.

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

## Lenkwinkel für dynamische Rückfahrlinien (rvc=1, 03.12.2026)

Anfrage aus dem Thread „Dynamische Rückfahrlinien per Lenkwinkel“. aa_car wird nur einmal pro Sekunde
geschrieben, damit ruckelt das Overlay. Neu ist ein eigener Daemon-Thread `aacar-rvc` mit Priorität
MIN_PRIORITY+1. Er liest alle 40 ms den letzten Wert, den der passive VehicleStates-Tap für
`updateDynamicVehicleInfoHighFrequent` gesehen hat. Es gibt kein Abo, und die OEM-Zustellung bleibt
unverändert.

Ändert sich `wheelAngle` oder `vis`, schreibt der Thread `/ramdisk/sdmods/rvc` (nur RAM, über .part
und rename) mit diesem Inhalt:

    steer_deg10=<wheelAngle*10>
    vis=0|1

`vis` kommt aus dem Rückwärtsgang-Signal `DSIGeneralVehicleStatesListener.updateReverseGear(boolean
engaged, int validity)`. Diese Meldung sieht der bereits vorhandene passive GeneralVehicleStates-Tap,
weil die OEM-HMI sie selbst abonniert (`OpsVpsHsmTarget`, `HsmTargetCarViewOption`). Nativ kommt sie
von CarServices (`CAN_ReverseGearChanged` → `RefSWDispatcher::sendReverseGearChanged`). `vis=1` gilt,
solange `engaged=true` und `validity==1` (ATTRVALIDFLAG_VALID) ist, sonst `vis=0`. Der Thread prüft
das alle 40 ms und schreibt die Datei sofort bei einer Änderung. Jede einzelne Rückwärtsgang-Meldung
steht ungedrosselt mit Millisekunden-Zeitstempel im aacar.log:

    <s> rvc reverse engaged=true v=1 vis=1 t_ms=<ms>

CarServices hält das Kamerabild nach dem Auslegen per Timer noch einige Sekunden. Die Linien
verschwinden deshalb etwas früher als das Bild.

Der Lenkwinkel wird nur übernommen, wenn die ViewOption für wheelAngle gültig ist. Sonst bleibt der
letzte Wert stehen (am Anfang 0).
Alle 10 s steht im aacar.log die Rate der HighFrequent-Meldungen pro Sekunde
(`rvc HighFrequent rate/s= … vis=`).

Zusätzlich hängt aacar an `DSICarParkingSystemListener` („CarParking“) und
`DSIDisplayManagementListener` („DisplayMgmt“). Jede Änderung dieser beiden wird ohne Drosselung
geloggt, als zusätzliche Befundquelle (Kamera-/Display-Zustand).

GEM: `menu/menu-aacar-rvc.patch`, Seite „AA Lenkwinkel (Rückfahrlinien)“.

## Log-Volumen (05.12.2026)
In der Fahrt vom 05.12. wurde aacar.log in 80 min rund 1 MB groß, davon 193 KB allein `updateDynamicVehicleInfoMidFrequent`. Ab jetzt gilt für MidFrequent dieselbe Mindestpause wie für HighFrequent (60 s, bzw. log_ms, falls größer).
aaapp (hmi-ext.log): Die Tap-Klasse hatte das Argument-Array der OEM-Zustellung gespeichert. Die OEM gibt dieses Array nach der Zustellung in einen Pool zurück (ObjArrayPool) und verwendet es für andere Meldungen wieder. Deshalb standen Fahrzeugwerte unter "aaapp Bluetooth updateUserFriendlyName" und der Wert wechselte ständig, also wurde jede Zeile neu geloggt. Ab aaapp v4 wird das Array kopiert, und Meldungen eines fremden Listener-Typs werden ignoriert. Geloggt wird weiterhin nur eine Änderung.
