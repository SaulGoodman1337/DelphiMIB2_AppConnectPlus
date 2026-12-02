# Display-Helligkeit und Tag/Nacht im MIB2 Delphi (MST2_EU_VW_P0879D)

Stand: 2026-12-01. Rein statische Analyse von `MIBHMI.jar` (HMI H29.319.115, `javap -c`)
und der VIP-Teardown-Daten aus PR #57 (`docs/vip/`). Nichts auf dem Gerät ausgeführt,
nichts geändert. Native Seite (QNX-DisplayManager, VIP-Dimmcode) ist **nicht** disassembliert;
alles dazu ist als *abgeleitet* markiert.

## Kurzfassung

* Das Gerät hat **keine eigene Umgebungslicht-Regelung** in der HMI. „Adaptiv“ ist die Helligkeit
  nur über das **Fahrzeug**: Der VIP empfängt die CAN-Botschaft `DIMMING_01` (Klemme 58,
  Werte `xs` 0–127 und `xd` 0–255) und regelt damit die Display-Hintergrundbeleuchtung.
* Die HMI liefert nur einen **Benutzer-Offset** in 5 Stufen (0–4 → 100/75/50/25/0 %), persistent
  im SystemCommon-Profil.
* Das **Nacht-Design** (dunkler Skin) und der **Android-Auto-Nachtmodus** folgen dem
  Fahrzeugsignal `DisplayDayNightDesign` (DSIGeneralVehicleStates, Attribut 16).
  Der Modus kommt aus einer Konfig-Konstante (Default 2 = automatisch), nicht aus einem Menü.

## 1. HMI-Pfad (belegt)

| Klasse / Methode | Befund |
|---|---|
| `asl.framework.internal.displaymanagement.ASLDisplayManagementTarget.changeBrightness(EventGeneric)` | liest Stufe aus Event, vergleicht mit `SharedSystemCommonPersistence.getDisplayBrigtness()`, rechnet `mapValue(stufe, 0, 4, 100, 0)` und ruft `DisplayBrightness.writeDefaultDisplayBrightnessToDsi(pct)` |
| `…ASLDisplayManagementTarget.loadDataFromSharedPersistence()` | gleiche Umrechnung beim Start (`Init Data from PersistenceNsEarly`) |
| `…DisplayBrightness.writeDefaultDisplayBrightnessToDsiInternal(int)` | `DSIDisplayManagement.setDisplayBrightness(0, pct)` + `getDisplayBrightness(0)`; Display-ID 0 = `DISPLAYID_PRIMARY_DEFAULT` |
| `…DisplayBrightness.writePendingDisplayBrightnessToDsi()` | puffert den Wert bis „HMI ready“ bestätigt ist |
| `SystemUtil.mapValue(v, inMin, inMax, outMin, outMax)` | lineare Abbildung mit Rundung → Stufe 0=100 %, 1=75 %, 2=50 %, 3=25 %, 4=0 % |
| `ASLDisplayManagementTarget` Event `ASL_DISPLAY_DIM_ON_OFF` | „Display aus“: setzt `DSI_DISPLAY_BRIGHTNESS_DIMMED` (= 0) bzw. wieder den Profilwert. Log: „Display is dimmed! (Backlight Off)“ |
| `ConfigurationManagerImplGenerated.getSystemDisplayBrightnessDefault()` | Werkseinstellung = Konstante `intValues[26]`, Fallback 2 (Mitte) |
| `DisplayBrightness.setBrightness/changeBrightness` | separate Helligkeit **pro Video-Displayable** (Video, TV, Rückfahrkamera, Wertebereich −128..127, Datapool 116/10181) – nicht die Hintergrundbeleuchtung |

`DSIDisplayManagement` bietet zusätzlich `setBrightness/Contrast/Color/Tint` pro Displayable
(Bildparameter, nicht Backlight).

Die HMI wertet `DSIGeneralVehicleStates.updateDimmedHeadlight` **nicht** für die Helligkeit aus
(nur Listener-Adapter, keine Logik). Die Java-Seite kennt also weder Lichtsensor noch Klemme 58.

## 2. Tag/Nacht-Design (belegt)

* `asl.internal.system.daynight.DayNightServiceImpl` abonniert `DSIGeneralVehicleStates`
  Attribut 16 (`ATTR_DISPLAYDAYNIGHTDESIGN`). `updateDisplayDayNightDesign(night, state)` → Sensorwert
  2 = Nacht, 1 = Tag.
* `AslTargetSystemGeneral.processDayNight(mode)` mit `mode = ConfigurationManagerDiag.getSystemDayNightModeDefault()`
  (Konstante `intValues[24]`, Fallback 2). Bei 2 folgt das Design dem Fahrzeugsignal, sonst fest.
  Datapool-ID 1583, Observer-Event 4300038. Ein Benutzermenü, das den Modus umschaltet, ruft
  `processDayNight` in dieser HMI nicht auf.
* Android Auto: `asl.internal.androidauto.target.ASLHandler` liest beim Verbinden
  `DayNightService.getDayNightModeSensorValue()`, `convertDayNightSensorValueToIsNightBoolean`
  (2 → Nacht) und meldet per `handleAslSystemDayNightMode` → `setNightModeActive`. AA-Dunkelmodus
  folgt also dem Fahrzeug-Tag/Nacht-Signal.

Woher das Fahrzeug `DisplayDayNightDesign` nimmt (Lichtsensor des Regen-/Lichtsensors bzw.
Abblendlicht/Lichtschalter im BCM), ist nicht im MIB entschieden, sondern im Fahrzeug.

## 3. VIP / Hintergrundbeleuchtung (abgeleitet aus PR #57)

* VIP-Task `Dimming` (id 36, prio 6), Modul `DIMMING`, Quellen `dimming_*`.
* Zeitüberwachte CAN-Botschaft `DIMMING_01`; Events `FDIM_EV_CAN_DATA`, `CAN_EV_DIMM_VAL_REQ`,
  `SYS_EV_TD_DIMMING_VALUE`.
* AP→VIP über HiSIP: `COM_PROXY_EV_SYSTEM_DIMMING_PWM_CMD/REQ` (vermutlich Ziel des
  `setDisplayBrightness`-Prozentwerts), `DIM_EV_SET_DISP_STATE` (Display an/aus).
* Shell-Befehl `dim xs xd` („set Dimming level xs(0-127) xd(0-255)“) – nur mit VIP-Debug-Input
  (Dev-Gerät), siehe `docs/vip/befehle.md`. **Nicht verwenden.**

Abgeleitetes Modell: `Backlight-PWM = f(KL58-Dimmwert aus DIMMING_01, HMI-Prozent)`. Die genaue
Formel (Kurve, ob der HMI-Wert bei Tag anders wirkt als bei Nacht) steckt im VIP-Code
`dimming_*` bzw. im nativen DisplayManager und ist noch nicht disassembliert.

## 4. Was lässt sich einstellen

| Ebene | Möglichkeit | Status |
|---|---|---|
| HMI-Menü | Helligkeit 5 Stufen (Offset) | Werk, sofort nutzbar |
| Fahrzeug (BCM, VCDS/OBDeleven) | Dimmung Klemme 58 (Rändelrad am Lichtschalter), Lichtsensor-Empfindlichkeit, wann Nacht-Design kommt | außerhalb des MIB, keine AP-Gefahr |
| HMI-Konfig-Konstanten | `SystemDayNightModeDefault`, `SystemDisplayBrightnessDefault` | in den HMI-Konstanten fest, Ändern hieße OEM-Daten ändern → nicht empfohlen |
| Mod (hmi-ext) | Laufzeit-Aufruf `DSIDisplayManagement.setDisplayBrightness(0, pct)`, z. B. eigene Tag-/Nacht-Stufen über `DayNightService`-Listener, feinere Stufen als 25 % | machbar, AP-sicher (nur RAM, keine geschützte Datei), nicht gebaut |
| VIP-`dim` | Dimmwert direkt setzen | nur Dev-Gerät, nicht empfohlen |

AP-Protection: Alle oben genannten Mod-Wege laufen über die bereits genutzte hmi-ext-Erweiterung
zur Laufzeit; keine der geschützten Dateien wird berührt. Kein Registerzugriff beim Boot.

## Offen

* Native Formel HMI-Prozent × KL58 (VIP `dimming_*` disassemblieren).
* Ob der HMI-Offset nachts überhaupt wirkt oder nur KL58 zählt – am Gerät testbar, indem man
  nachts mit Licht an die Stufe 0 ↔ 4 umstellt.

---

# Teil 2 (2026-12-01 nachmittags): Fahrzeugseite und Codierung für die App

## 5. CAN-Botschaft `Dimmung_01` (belegt aus öffentlicher DBC)

Quelle: commaai/opendbc `vw_mqb.dbc` (öffentliche MQB-Signaldefinition, Sender Gateway).

| Signal | Bits | Bereich | Bedeutung (abgeleitet) |
|---|---|---|---|
| `DI_KL_58xd` | 0..7 | 0–253 | Display-Dimmwert (Klemme 58 „d“ = Displays) |
| `DI_KL_58xs` | 8..14 | 0–100 % | Schalter-/Tastenbeleuchtung (Rändelrad) |
| `DI_Display_Nachtdesign` | 15 | 0/1 | Nacht-Design anfordern |
| `DI_KL_58xt` | 16..22 | 0–100 % | weitere Dimmgruppe (Text/Tasten) |
| `DI_Fotosensor` | 24..39 | 0–65535 | **Rohwert des Lichtsensors** (Regen-/Lichtsensor) |

* CAN-ID `0x5F0` (1520), zyklisch vom Gateway.
* Das passt exakt zum VIP-Befehl `dim xs xd` („xs(0-127) xd(0-255)“): der VIP nutzt also
  `DI_KL_58xs` und `DI_KL_58xd` für die Backlight-PWM.
* `DI_Display_Nachtdesign` ist sehr wahrscheinlich die Quelle von
  `DSIGeneralVehicleStates.updateDisplayDayNightDesign` (Nacht-Skin, AA-Nachtmodus).
* `DI_Fotosensor` kommt in keiner DSI-Schnittstelle der HMI an (Suche nach
  fotosensor/photosensor/lightsensor in `MIBHMI.jar`: nur Ambientebeleuchtung). Die echte
  Umgebungshelligkeit ist im Radio also nicht sichtbar, nur der fertige Dimmwert.

**Folgerung:** Wer die Dimmwerte im Auto rechnet, ist das Bordnetzsteuergerät (BCM, Adresse 09)
aus Lichtsensor, Lichtschalter und Rändelrad. Das Radio setzt sie nur um. Echte adaptive
Helligkeit (z. B. auch tagsüber nach Umgebungslicht) ist daher nur möglich, wenn
`DI_Fotosensor` gelesen wird, und das geht nicht über den VIP (kein Roh-CAN zum AP, siehe
`docs/debug-unit/can-filter.md`).

## 6. Codierung im Bordnetzsteuergerät 09 (öffentliche Quellen, nicht am Auto geprüft)

Öffentlich dokumentiert ist für MQB wenig. Gefunden:

| Steuergerät | Kanal / Codierung | Werte | Wirkung |
|---|---|---|---|
| 09 Bordnetz | Anpassung „Hilfslicht-Funktion – Empfindlichkeit Lichtsensor“ (Login 31347) | normal (Default) / empfindlich / … | ab welcher Dunkelheit Licht automatisch an geht; damit vermutlich auch, wann `DI_Display_Nachtdesign` kommt |
| 09 Bordnetz | Lange Codierung Subsystem „RLS – Regen- und Lichtsensor“ Byte 00 | Bits für Funktionen | RLS hängt per LIN am BCM |
| 09 Bordnetz | Leuchten-Kanäle `LeuchteXX`: Lichtfunktionen „Dimmung Klemme 58xs“, „Dimmung Klemme 58xt“, „Klemme 58xd Dimmer“, Dimmwert AB..GH 0–100/0–127, Dimmrichtung | | **Außen-/Innenleuchten**, die der Klemme-58-Dimmung folgen sollen; nicht der Displaywert selbst |

Nicht öffentlich gefunden: ein Kanal „Display-Helligkeit bei Tag“, „Mindestwert 58xd“ oder
„Kennlinie Lichtsensor → 58xd“. Solche Parameter existieren in BCMs oft als Anpassung, die Namen
hängen aber vom BCM-Softwarestand ab.

Quellen: gerritspeek.nl (Golf 7 Anpassungen), vagdata.de / vwcoding.ru (MQB-Leuchtenkonfiguration),
DV52 „MQB lighting explanation“ (PDF).

## 7. Konzept für die App mit DCAN-Anbindung

**Lesen/Schreiben der BCM-Anpassungen ist normales UDS:**

| Steuergerät | Diag-CAN Anfrage / Antwort (MQB-Standard, abgeleitet) |
|---|---|
| 09 Bordnetz (BCM) | `0x70E` / `0x778` |
| 19 Gateway | `0x710` / `0x77A` |
| 17 Kombiinstrument | `0x714` / `0x77E` |
| 5F Infotainment | `0x773` / `0x7DD` |

Ablauf für eine Anpassung: `10 03` (Extended Session) → `27 xx` Security Access (bei MQB
Adaptions-Login 31347 bzw. Seed/Key je nach Steuergerät) → `22 <DID>` lesen → `2E <DID> <Wert>`
schreiben. Messwerte (z. B. Lichtsensorwert im BCM) ebenfalls per `22 <DID>`.

Die DIDs der Kanäle sind **softwarestandabhängig** und nicht öffentlich. Praktischer Weg:
Einmal mit VCDS am eigenen Auto im 09 die Kanäle „Empfindlichkeit Lichtsensor“ und alles
mit „Dimm“/„58“ öffnen; VCDS zeigt dabei die Kennung (`IDE…`/`MAS…`) bzw. lässt sich mitloggen.
Daraus werden die DIDs, die die App dann direkt nutzt.

**Transport:** Der VIP kann kein UDS-Tester sein und kein Roh-CAN liefern
(`vip-firmware`, `debug-unit/can-filter.md`). Für die App bleibt:

1. **OBD-Dongle** (ELM327/CAN-fähig) am Diagnosestecker – sicherer Weg, UDS über Gateway
   funktioniert damit zuverlässig.
2. **DCAN direkt vom AP** – nur wenn sich ein sicherer Weg findet; Registerzugriffe niemals beim
   Boot (Boot-Hang 2026-12-01), Init-Bit nie setzen (Bus-Off-Gefahr), keine Kollision mit dem VIP.

**Mögliche App-Funktionen:**

* Lichtsensor-Empfindlichkeit umstellen (bestimmt, wann Nacht-Design/Dimmung einsetzt).
* `DI_Fotosensor` live anzeigen (nur mit Roh-CAN-Zugang zum Komfort-/Infotainment-CAN; über
  OBD in der Regel durch Gateway gesperrt, dann alternativ BCM-Messwert per UDS).
* Eigene Display-Kennlinie im Radio (hmi-ext, `setDisplayBrightness(0, pct)`) gespeist vom
  Lichtsensorwert, den die App per UDS liest und ans Radio schickt (Transport wie aaapp).

## Offen (aktualisiert)

* VIP `dimming_*`: genaue Formel aus `DI_KL_58xd`/`xs` + HMI-Prozent → PWM (VIP-Image liegt
  nur auf Daniels PC).
* DIDs der 09-Kanäle am eigenen Auto ermitteln (VCDS-Log).
* Ob über den OBD-Stecker `Dimmung_01` passiv sichtbar ist (Gateway-Firewall).

---

# Teil 3 (2026-12-01 abends): VIP-Dimmcode disassembliert

Quelle: `VIP1.bin` von Daniels PC (SHA-256 `e1892b72…1716`, VIP_20191212_SOP4.1), entpackt mit
`tools/vip/vip_unpack.py` (PR #57), Thumb-2 mit capstone. Strings werden per `ADR` (PC-relativ)
referenziert, Event-IDs per Namenstabelle `0x801B35B8` (1573 Einträge, Index = Event-ID).
Nichts ausgeführt, nichts geändert.

## 8.1 Eingang: `Dimmung_01` → Event `DIM_EV_CAN_DATA` (0x5E2)

Handler `0x8010CC54` (Dimming-Task, dimming_vag.c), Nutzlast 3 Byte `{invalid, xs, xd}`:

* Kanal 0 = **KL58xs**: bei `invalid` → 127; 101…125 → auf 100 begrenzt; 126 bleibt 126.
* Kanal 1 = **KL58xd**: bei `invalid` → 255; 254 bleibt.
* Werte werden persistent gespeichert (`0x8011469E`, dimming_vag_ps.c, PS-Block 0x15).
  127 (xs) bzw. 255 (xd) bedeuten „keine Dimmung“ (`0x8010CBC0`).

## 8.2 Rechnung: Kennlinie → PWM in Promille

`0x8010CC08` rechnet für **2 PWM-Ausgänge** (Tabelle `0x801EDFC4`, je 6 Byte
`{u16 id, u16 300 (Hz?), u16 Eingangskanal}`; beide Einträge nutzen **Eingangskanal 0 = xs**):

* Eingang = „keine Dimmung“ (xs = 127, also Licht aus / Tag) → **fest 800 ‰ (80 %)** (`0x8010CBF2`).
* sonst lineare Interpolation (`0x8010834C`) auf der Kennlinie aus RAM (`.data`, Initialwerte im Image):

| Kennlinie | x (Eingang) | y (PWM ‰) | genutzt |
|---|---|---|---|
| Kanal 0 (xs) @ `0x8042B20C/0x8042B210` | 0, 50, 100 | 0, 500, 1000 | **ja** (beide Ausgänge) |
| Kanal 1 (xd) @ `0x8042B216/0x8042B21C` | 0, 10, 50, 100, 220, 253 | 20, 20, 60, 100, 800, 1000 | im Image vorhanden, laut Tabelle nicht verdrahtet |

* Ergebnis (< 1001) in `0x80418C2C[out]`; alle 2 s oder bei Änderung an den AP gesendet:
  `0x800DD1D6` → HiSIP `COM_PROXY_EV_SYSTEM_DIMMING_PWM_CMD` (0x371), 6 Byte `{id, 300, pwm}`.
  Der AP stellt damit die Hintergrundbeleuchtung ein.

**Bedeutung:** Tagsüber (Licht aus) läuft das Display fest mit 80 % PWM. Mit Licht an folgt es
**linear dem Rändelrad-Wert KL58xs** (0–100 % → 0–100 % PWM). Der Lichtsensor-Rohwert und
`KL58xd` gehen in dieser Firmware-Konfiguration nicht in die Display-PWM ein.

## 8.3 HMI-Stufe: AP → VIP → CAN

* HiSIP-Kommando „Brightness“ (2 Byte, Handler `0x801247F4` → `0x80113538` → `0x80028C22`)
  → Event `KP_EV_SET_DISPLAY_BRIGHTNESS_HMI` (0x3E8) mit `{display 0..2, wert 0..100}`.
* Keypanel-Handler `0x80027A7C`: speichert den Wert persistent je Display (`0x8012CC52`, PS-Block 0x1D,
  Default `{50, 0, 0}` @ `0x801EF518`) und rechnet ihn in **Offset-Stufen −5…+5** um:
  * grob (`0x800279F6`): 0 → −5, <26 → −2, <51 → 0, <76 → +2, sonst +5
  * fein (`0x80027A1A`, wenn Flag `0x80418D30` = 1): 0 → −5, dann in 10er-Schritten −4…+4, ≥91 → +5
* Ergebnis geht als `CAN_EV_DISPLAY_BRIGHTNESS_CHG` (0x229) an den CAN-Task, also **ins Fahrzeug**
  (vermutlich als Helligkeits-Offset für die Dimmkennlinie des BCM/Kombi). Die zugehörige
  CAN-Botschaft ist noch nicht identifiziert.
* Die VIP-Display-PWM (8.2) verwendet diesen Offset **nicht direkt**. Ob die HMI-Stufe auf dem AP
  zusätzlich die PWM skaliert (nativer DisplayManager), ist offen.

## 8.4 Folgen für Mods und App

* Die Kennlinien liegen im VIP-RAM und sind zur Laufzeit von außen nicht änderbar (kein HiSIP-Befehl
  dafür gefunden, VIP-Firmware tabu). → **Kein VIP-Mod.**
* Machbar ohne VIP-Eingriff:
  1. Tagsüber feste 80 %: Wer es heller/dunkler will, kann nur über den AP-Pfad gehen
     (hmi-ext `setDisplayBrightness`) – Wirkung auf die PWM erst am Gerät messen.
  2. Nachts: Rändelrad = Displayhelligkeit, unverändert.
  3. Für echte Umgebungsanpassung bräuchte man `DI_Fotosensor` (nur über Diagnose/OBD aus dem BCM)
     plus einen AP-seitigen Stellweg für die PWM.
* Test am Gerät (passiv, sicher): nachts Licht an, Rändelrad von min bis max drehen und HMI-Stufe
  0 ↔ 4 wechseln; beobachten, ob die HMI-Stufe überhaupt etwas ändert.
