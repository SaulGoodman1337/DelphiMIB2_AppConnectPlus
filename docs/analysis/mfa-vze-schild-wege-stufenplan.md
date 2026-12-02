# Tempolimit als echtes VZE-Schild im Kombi: Wege, Bewertung, Stufenplan (02.12.2026)

Wunsch (Daniel, 02.12.2026 19:23): „Dann von mir aus über ein OBD-Adapter. Ich will definitiv diese
Funktion haben, koste es was es wolle.“ Ziel ist das runde Verkehrszeichen der
Verkehrszeichenerkennung (VZE) in der MFA, nicht der Text `Limit 70`.

Vorgänger-Befund: [`mfa-tempolimit-schild-befund.md`](mfa-tempolimit-schild-befund.md)
(b4e7dfd, Thread „Fahrzeugwerte in der MFA anzeigen“). Er zeigt, dass das **Radio** das Schild nicht
auslösen kann. Dieses Dokument bewertet die Wege **am Radio vorbei**.

Status: **Bewertung fertig, nichts gebaut.** Gebaut wird erst nach Daniels OK und nach Stufe 0.

---

## 1. Ausgangslage: welches Auto, welcher Bus

| Merkmal | Wert | Quelle |
|---|---|---|
| Plattform | **MQB** (VW-Teilenummern 3Q0/5G0/5Q0) | Radio 3Q0 035 874 C, Display 5G6 919 605 B |
| Modell | Golf 7 (5G) vor Facelift, Diesel | Display-Teilenummer 5G6, Projektgedächtnis |
| Kombi | analog, MFA (laut aacar-Befunden farbiges Display) | aacar-Thread 30.11. |
| Werks-VZE | nicht aktiv: im aacar.log kommt nie `updateTSD*`, nur MKE | Vorgänger-Befund Abschnitt 4 |
| Radio-CAN | Infotainment-CAN über den VIP (V850/Cortex-M) | docs/reverse-engineering/VIP_CAN_FILTER_* |

MQB-Bustopologie (aus der VW-Systematik, für Daniels FIN mit Stromlaufplan zu bestätigen): Das
Gateway J533 verbindet Antriebs-CAN, Komfort-CAN, Infotainment-CAN, Extended-CAN
(Fahrerassistenz: Frontkamera R242, ACC-Radar J428), den Kombi-Bus und den **Diagnose-CAN**, der
allein an die OBD-Buchse (Pin 6/14) geht. Die Frontkamera hängt am **Extended-CAN**. Beim Golf 7.5
liegt dieser am Gateway auf T20/17 und T20/7, parallel auf dem schwarzen Verteiler T17d (Pin 12/13),
und es braucht die **High-Variante** des Gateways (Retrofit-Anleitung fededim, siehe Quellen).
Für den Vor-Facelift sind die Pins noch nicht verifiziert.

## 2. Wie das Schild ins Kombi kommt (Datenmodell)

Das Kombi zeichnet das Schild selbst. Es braucht dafür Daten vom VZE-Steuergerät, der Frontkamera
(Adresse A5). Wie diese Daten im Radio ankommen, zeigt das DSI-Datenmodell in MIBHMI.jar
(H29.319.115), weil das Radio dieselbe Funktion der Kamera mitliest:

```
org.dsi.ifc.cardriverassistance.TSDSignFct
  int sign                  Schildtyp (Code, Abbildung über ConfigurationManagerDiag.getVzeMappingDescription)
  int signDynamicValue      Zahl im Schild, z. B. 70
  int addSign               Zusatzzeichen (Nässe, Uhrzeit, LKW ...)
  int addSignDynamicValue
  TSDSignInfo signInfo      Bits: mph, sourceIsCamera, sourceIsDatabase, sourceIsFusion,
                            signEffective, signWarning, acousticWarning, roadWorkSign,
                            start/endUrbanArea, start/endTrafficCalmedArea
DSICarDriverAssistance: ATTR_TSDSIGN1..5, TSDViewOptions, TSDSystemMessages
  (disclaimer, roadSignRecognition, cameraBlind, navigationData, system, operationArea,
   roadSignRecognitionInit, speedWarning, wrongWayWarning*)
VZEHandling: 3 Schild-Plätze (signs[3]), roundSpeedValue()
```

Der Aufbau „Funktion + ViewOptions + SystemMessages“ ist das typische Schema einer **BAP-Funktion**
(Bedien- und Anzeigeprotokoll). Daraus folgt eine begründete **Hypothese**: Die Kamera ist für VZE
ein BAP-FSG (Sender), Radio und Kombi sind BAP-ASG (Anzeige). Das Kombi bekäme das Schild dann
nicht als einfache Signal-Botschaft, sondern als BAP-Telegramm über eine 29-Bit-CAN-ID der Kamera,
fragt beim Start die Funktionsliste ab und überwacht einen Heartbeat. Die zweite Möglichkeit ist eine
klassische zyklische Botschaft („VZE_01“) mit CRC und Botschaftszähler, wie sie MQB für viele
Botschaften nutzt. **Welche von beiden es ist, steht in keiner öffentlichen Quelle.** opendbc
(vw_mqb.dbc, vw_mqbevo.dbc, vw_mlb.dbc, vw_pq.dbc) enthält keine VZE-Botschaft; geprüft am 02.12.
Das wird in Stufe 2 durch einen Mitschnitt geklärt. Ohne diesen Schritt wäre jede ID geraten.

## 3. Die Wege im Vergleich

### Weg R: Radio sendet das Schild — verworfen

Siehe Vorgänger-Befund: BAP des Radios hat kein Feld, DSI-TSD ist nur lesend, Rohzugriff auf CAN hat
nur der VIP. Zusätzlich würde das Gateway eine Kamera-Botschaft vom Infotainment-CAN nicht zum
Kombi leiten. Ein VIP-Umbau ist durch die AP-Schutz-Regel ausgeschlossen.

### Weg O: Adapter nur an der OBD-Buchse — physikalisch nicht möglich

Die OBD-Buchse führt beim MQB nur den **Diagnose-CAN**. Das Gateway leitet von dort nur
Diagnose-Anfragen (UDS über ISO-TP an die Diagnoseadressen) an die Steuergeräte weiter. Zyklische
Anzeige- oder BAP-Botschaften, die man an der Buchse sendet, gelangen nie zum Kombi. Es gibt auch
keinen UDS-Dienst im Kombi, der ein Schild setzt (Anpassungen und Codierung schalten nur Funktionen
frei). **Die OBD-Buchse taugt also für Stufe 0 und 1 (Auslesen und Codieren) und als Stromquelle,
nicht als Einspeisepunkt.** Ein Adapter „im OBD-Gehäuse“ ist möglich, braucht aber zwei Leitungen
zum Kombi-Bus hinter der Verkleidung.

### Weg K: Kamera-Emulator am Kombi-Bus mit Limit aus der App — empfohlen

Ein kleines Steuergerät (ESP32 mit CAN-Transceiver) hängt **direkt am Kombi-Bus**, zum Beispiel am
Kombi-Stecker oder am Kombi-Zweig des Gateways. Es verhält sich gegenüber dem Kombi wie eine
VZE-Kamera und sendet nur die VZE-Daten. Den Wert holt es per **Bluetooth LE von der App
AA-Fahrzeug**, die das OSM-Limit ohnehin berechnet (`{limapp}`, siehe aa-link).

- Warum am Kombi-Bus und nicht am Extended-CAN: Am Extended-CAN müsste das Gateway die Kamera
  in seiner Verbauliste haben (A5 eintragen). Dann erwartet es auch Netzwerkmanagement und
  Diagnoseantworten der Kamera, sonst Fehlerspeicher „A5 keine Kommunikation“. Am Kombi-Bus spricht
  der Emulator nur mit dem Kombi. Das Gateway sendet dort keine VZE-Daten, weil es keine Quelle hat,
  also gibt es keine Kollision.
- Was nicht gefälscht wird: nichts aus Antrieb, Bremse, Lenkung, ACC, Lane Assist, Airbag.
  Nur die Anzeigefunktion VZE. Das Radio wird nicht angefasst, der AP-Schutz bleibt unberührt.
- Rückbau: Stecker ziehen, dann ist der Werkszustand wieder da.
- Bus-Schlaf: Der Emulator sendet nur, solange das Kombi selbst auf dem Bus sendet (Klemme 15 an).
  Ohne diese Regel hielte er den Bus wach, das leert die Batterie.
- Wenn die App keine Daten liefert (Handy weg, kein OSM-Limit „--“): nach 10 s Timeout „kein
  Schild“ senden, damit nie ein altes Limit stehen bleibt.
- Kennzeichnung: wenn das Kombi das Bit `sourceIsDatabase` darstellt, wird es gesetzt, damit klar
  ist, dass der Wert aus Kartendaten stammt. OSM-Limits können falsch sein, maßgeblich ist das Schild
  an der Straße.

Unsicherheiten, die vor dem Bau geklärt werden müssen:
1. Kann das Kombi VZE überhaupt darstellen und ist die Funktion per Codierung schaltbar? (Stufe 1)
2. Botschaftsform (BAP oder zyklisch), CAN-ID, Aufbau, CRC/Zähler. (Stufe 2)
3. Prüft das Kombi zusätzlich die Verbauliste des Gateways (Botschaft `Systeminfo_01`/Verbau-Bits)
   und blendet VZE ohne eingetragene A5 aus? Dann muss A5 im Gateway eingetragen werden. Der
   Fehlerspeichereintrag dort wäre nur kosmetisch, das prüft Stufe 3.

### Weg E: Original-VZE-Kamera nachrüsten — sicherer Fallback, teurer

Echte Frontkamera mit VZE einbauen, codieren, kalibrieren. Dann zeigt das Kombi das Schild, das die
**Kamera erkennt** (nicht das App-Limit). K-Electronic nennt als Voraussetzung für Golf 7 VZE:
Frontkamera PR-Nummer QK1 oder QK2 (QK0 passt nicht), Navi PR 7UF/7UG (kartenbasierte Fusion nur
mit „Navigationssystem High“), Kombi mit Bordcomputer PR 9S0/9S5/9S6/9S8/9S9. Für die Nachrüstung
braucht es laut fededim: Scheibe mit Kamerahalter (z. B. 5G0 845 011 AR NVB, beheizt, mit Halter für
Kamera und Regen-Licht-Sensor), Abdeckungen 5G0 868 437 A, 3G0 858 633/634, passenden Innenspiegel,
Leitungen zum Extended-CAN am Gateway (High-Gateway nötig), Codierung, Komponentenschutz und eine
ADAS-Kalibrierung beim Scheibenspezialisten. Die dort genannte Kamera 3Q0 980 654 H ist für den
Facelift; der Vor-Facelift hat eine andere Teilenummer (5Q0 980 653 x / 3Q0 980 653 x, Index mit VZE
noch zu bestimmen).

### Weg K+E kombiniert

Eine gebrauchte VZE-Kamera wird für Stufe 2 ohnehin gebraucht (Mitschnitt am Tisch). Sie ist kein
verlorenes Geld: Scheitert Weg K am Kombi, kann dieselbe Kamera für Weg E eingebaut werden.

## 4. Stufenplan

| Stufe | Was | Wer | Kosten | Ergebnis / Abbruchkriterium |
|---|---|---|---|---|
| 0 | **Bestandsaufnahme**: Auto-Scan aller Steuergeräte. Wichtig: 17 Kombi (Teilenummer, HW, SW, lange Codierung, Liste der Anpassungskanäle), 19 Gateway (Teilenummer → High/Low, Verbauliste), ob A5 existiert. PR-Nummern vom Datenträger-Aufkleber (Serviceheft oder Reserveradmulde). Foto der Scheibe hinter dem Innenspiegel. | Daniel, 30 min | 0 € mit vorhandenem Tool, sonst OBDeleven (ca. 60–80 € Adapter + Pro-Lizenz) oder VCDS | Ich lese daraus Kombi-Variante und VZE-Codierbyte |
| 1 | **Kombi-Probe**: VZE in 17 per Codierung einschalten (Byte laut VCDS-Wiki für Daniels Teilenummer), Codierung vorher sichern. Prüfen, ob in der MFA der VZE-Menüpunkt bzw. „Verkehrszeichenerkennung nicht verfügbar“ erscheint. Danach zurückcodieren oder lassen. | Daniel, 10 min, ich gebe die Bytes vor | 0 € | Erscheint nichts: Kombi kann kein VZE. Dann bleibt nur ein Kombi-Tausch, neu bewerten |
| 2 | **Mitschnitt**: gebrauchte VZE-Kamera am Labornetzteil (12 V), CAN-Adapter im Nur-Hören-Modus. Liefert IDs, BAP-Kennung oder Botschaftsaufbau, CRC und Zähler. Zusätzlich im Auto am Kombi-Bus nur zuhören (Kombi-Anfragen an die Kamera sichtbar machen). | Daniel steckt an, ich werte aus | Kamera 50–150 €, CANable 2.0 ca. 35 €, Netzteil ca. 30 € | Botschaftsbeschreibung im Repo (`features/vze-emu/PROTOKOLL.md`) |
| 3 | **Stand-Test**: Emulator sendet im Stand (Zündung an, Motor aus) feste Schilder 30/50/70/100/„Ende“ an das Kombi. | Daniel, ich liefere Firmware | ESP32-Board ca. 15–25 € | Schild sichtbar = Weg K funktioniert. Prüfen: Fehlerspeicher 17/19, Bus schläft nach Abschließen (Ruhestrom) |
| 4 | **App-Anbindung**: App sendet `{limit}` per BLE an den Emulator, Timeout-Regel, Logs auf den Emulator-Flash und in die App. GEM-Seite bleibt unverändert, das Radio ist nicht beteiligt. | ich | 0 € | Testfahrt |
| 5 | **Fester Einbau**: Stromversorgung über Sicherungsabgriff (Klemme 15, 2 A) oder OBD Pin 16 + Schlaflogik, Gehäuse, Abzweig ohne Schneiden (Steckverbinder-Adapter oder Pin-Abgriff am Kombi-Stecker). | Daniel | 15–30 € | Dauerbetrieb |

Fallback ab Stufe 1 oder 3: Weg E mit der Kamera aus Stufe 2.

## 5. Teileliste und Kosten

**Weg K (Emulator), gesamt ca. 150–300 €**

| Teil | Zweck | Preis ca. |
|---|---|---|
| ESP32-S3 oder ESP32-C3 Board + SN65HVD230 (3,3-V-CAN-Transceiver), oder Fertigboard mit CAN (z. B. LilyGO T-CAN485) | Emulator, BLE zur App, TWAI-CAN-Controller im ESP32 | 15–30 € |
| Kfz-taugliches DC/DC 12 V → 5 V mit Verpolschutz | Versorgung | 8–15 € |
| Mini-Sicherungsabgriff + 2-A-Sicherung | Klemme 15 | 5–8 € |
| CANable 2.0 (USB-CAN, candleLight/slcan) | Mitschnitt am Laptop, Nur-Hören | 30–40 € |
| gebrauchte VZE-Frontkamera Golf 7 (Index mit VZE) | Mitschnitt am Tisch, Reserve für Weg E | 50–150 € |
| Labornetzteil 12 V / 2 A | Kamera am Tisch | 25–40 € |
| Diagnose: OBDeleven 2 + Pro oder VCDS, falls nicht vorhanden | Stufe 0/1 | 60–300 € |
| Kleinteile: verdrillte Leitung, Pins/Abgriff, Gehäuse | Einbau | 10–20 € |

**Weg E (Original-Kamera), gesamt ca. 500–1500 €**: Kamera 80–250 €, Scheibe mit Halter falls nicht
vorhanden 250–600 € plus Einbau 150–250 €, Abdeckungen und Spiegel 50–150 €, Kalibrierung
150–300 €, Komponentenschutz und Codierung beim Händler 50–150 €, eventuell High-Gateway 50–150 €
gebraucht. Fertigsätze (z. B. K-Electronic 129,90 € für das reine Freischalten) helfen nur, wenn die
Kamera schon verbaut ist (PR QK1/QK2).

## 6. Risiken und Gegenmaßnahmen

- Falsch angeschlossener Bus (H/L vertauscht, zweiter Abschlusswiderstand): Fehlerspeicher in vielen
  Steuergeräten, Kombi-Ausfall bis zum Abklemmen. Gegenmaßnahme: zuerst nur zuhören, kein 120-Ω-
  Widerstand am Emulator, Tests im Stand.
- Ruhestrom: Senden nur bei Bus-Aktivität des Kombis, Schlafmodus des ESP32 mit CAN-Wake.
- Kombi-Fehlerspeicher „VZE-Steuergerät keine Kommunikation“, wenn der Emulator nach Codierung
  fehlt: Codierung in 17 erst setzen, wenn der Emulator fest verbaut ist.
- Falsche Limits aus OSM: nur Anzeige, `sourceIsDatabase`, Timeout, keine Warnfunktion
  (`speedWarning`/`acousticWarning` bleiben aus).

## 7. Offene Fragen an Daniel

1. Welches Diagnosewerkzeug hast du (VCDS echt oder Klon, OBDeleven, Carista, keins)?
2. Auto-Scan schicken, mindestens 17 (Teilenummer, SW, lange Codierung) und 19 (Teilenummer,
   Verbauliste).
3. PR-Nummern-Aufkleber fotografieren (Serviceheft oder Reserveradmulde) und die Scheibe hinter dem
   Innenspiegel von außen: gibt es ein Kamerafenster/einen Halter?
4. Weg K (Emulator mit App-Limit), Weg E (Original-Kamera) oder beides?
5. Traust du dir zu, Verkleidung am Kombi abzubauen und zwei Leitungen anzuklemmen, oder soll das
   eine Werkstatt machen?

## Quellen

- K-Electronic, „VW Golf 7 Verkehrszeichenerkennung freischalten“, Artikel 62015, abgerufen 02.12.2026:
  https://www.k-electronic-shop.de/VOLKSWAGEN/Golf/Golf-7-5G/VW-Golf-7-5G-Verkehrszeichenerkennung-VZE-sign-assist-freischalten.html
- fededim, „Front assist camera retrofit guide“ (Golf 7.5), OBDeleven-Forum, 01.04.2024:
  https://forum.obdeleven.com/thread/21767/front-assist-camera-retrofit-guide und PDF
  https://fededim.github.io/Retrofits/Golf_MK7.5/Lane%20Assist/Volkswagen%20Golf%20MK7.5%20Facelift%20Lane%20Assist%20Retrofit%20V1.0.pdf
- commaai/opendbc, DBC-Dateien vw_mqb, vw_mqbevo, vw_mlb, vw_pq (master, 02.12.2026): keine VZE-Botschaft.
- VCDS-Wiki MQB Verkehrszeichenerkennung (Codierbytes, Seite war per Abruf nicht lesbar, Daniel
  kann sie im Browser öffnen): https://wiki-online.vcds.de/de/Codierungen/MQB/Assistenten/Verkehrszeichenerkennung
- Eigene Analyse MIBHMI.jar H29.319.115: `org.dsi.ifc.cardriverassistance.TSD*`,
  `de.vw.mib.asl.internal.navigation.guidance.vza.handling.VZEHandling`.
