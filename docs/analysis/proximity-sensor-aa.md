# Annäherungssensor (Proximity) und Android Auto

Stand: 2026-12-01, Firmware MST2_EU_VW_P0879D (HMI H29.319.115), Analyse ohne Gerätetest.

## Kurzfassung

- Android Auto kennt **keinen** Annäherungssensor. Weder der Sensor-Kanal noch der
  Input-Kanal des AA-Protokolls (GAL 1.3 in der OEM-`libautoreceiver`, auch die 1.7-Variante
  `libautoreceiver.so.1.v7`) haben ein Feld für "Hand nähert sich" oder Hover.
- Der Sensor-Wert kommt im MIB2 nur in der **Java-HMI** an, über dieselbe DSI-Schnittstelle
  wie die Tasten (`DSIKeyPanelListener`). Das native `AndroidAuto`-Binary weiß davon nichts.
- Eine Weiterleitung "Annäherung -> AA blendet etwas ein" ist daher **nicht** möglich, weil
  das Telefon nichts damit anfangen kann.
- Machbar ist, die Annäherung in der HMI abzufangen (gleicher AP-sicherer Hook wie `aakeys`)
  und in **AA-Aktionen** zu übersetzen, z. B. eine Wischgeste vor dem Display = nächster
  Titel. Das wäre eine Erweiterung der vorhandenen hmi-ext-Komponente `aakeys`.

## 1. Wie das MIB2 den Sensor nutzt

### DSI-Quelle

| Element | Wert |
|---|---|
| Schnittstelle | `org.dsi.ifc.keypanel.DSIKeyPanel`, Instanz `ConfigurationManager.getSystemKeyPanelInstance()` |
| Einfache Annäherung | `ATTR_PROXIMITY = 18` -> `DSIKeyPanelListener.updateProximity(int, int, int)` |
| Erweitert (Position) | `ATTR_ADVANCEDPROXIMITY = 27` -> `updateAdvancedProximity(10 x int)` |
| Gesten | `ATTR_GESTURE2 = 20` -> `updateGesture2(...)` (Gestensteuerung, nur bestimmte Displays) |

`ProximitySensorComponent` meldet sich mit `setNotification(18, listener)` an. In
`ProximitySensorComponent$1.updateProximity(a, b, c)` wird nur das **zweite** Argument
ausgewertet: `b != 0` heißt "Hand nah", `b == 0` heißt "weg". Das Ergebnis geht an
`installProximityValue(boolean)`.

`ProximityInputDeviceImpl` (Input-Gerät, Attribut 27) rechnet die erweiterten Werte um:
drei Werte `/100.0f` (Positionen), zwei Werte `/6.0f` (Ausdehnung). Konstanten in
`ProximityInputDeviceListener`: `PROXIMITYAREA_NEAR = 1`, `PROXIMITYAREA_FAR = 2`,
`PROXIMITYPOSITION_DISAPPEARED = 254`, `PROXIMITYPOSITION_UNAVAILABLE = 255`. Daraus macht
`ProximityInputDeviceHandler` u. a. die "Space Gesture" (Wischen ohne Berühren).

### Verarbeitung in der HMI

```
DSIKeyPanel ATTR_PROXIMITY (18)
  -> ProximitySensorComponent / TouchComponent
  -> Filter: EnablementProximityFilter (an/aus), PauseProximityFilter (Views pausieren)
  -> ProximityServiceImpl (ProximityService: getCurrentProximityState, Listener)
       -> ProximityModelUpdater: Property 1647 (Annäherung), Property 2110041 (Benutzer-Interaktion),
          SystemEventDispatcher.createAndSubmitProximityEvent, SystemHasBridge.setPropertyMainDisplayApproximity
       -> LegacyAslEventSender: ASL-Events an alte Targets
```

Die Views (Skin) reagieren auf Property 1647, z. B. Einblenden der Softkey-Leiste in Radio
und Media. Views können die Annäherung über HMI-Events 1073743179/1073743189 pausieren
(`ProximityModelPauseHandler`, Target 1420022).

### Ein/Aus und Codierung

`ProximityEnablementManager` (Target 1420016):

- Aktiv nur, wenn **Benutzereinstellung** `SystemCommon.isProximityEnabled()` an ist
  (Menü-Toggle über HMI-Event 1073743194, Property 1684) **und** der Sensor vorhanden ist.
- "Vorhanden" = `AbtFeatureService.getProximitySensor() != 0` (vom Display gemeldet);
  bei gesetztem Feature-Flag 391 entscheidet stattdessen Feature-Flag 390 (Codierung).
- Werksreset setzt auf `ConfigurationManagerDiag.getSystemProximityOnDefaultBoolean()`.

Ob Daniels Display (ABT DUV610, 5G6919605B) den Sensor meldet, ist im Code nicht
erkennbar. Ein passiver Logger würde das in Sekunden zeigen (siehe unten).

## 2. Was Android Auto kennt

Geprüft in `libautoreceiver.so.1.v7` (Symbole und `*_IsValid`-Funktionen):

- `SensorType_IsValid`: gültig 1..21. Das sind genau die bekannten Typen (Location, Compass,
  Speed, RPM, Odometer, Fuel, Parking Brake, Gear, Diagnostics, Night Mode, Environment,
  HVAC, Driving Status, Dead Reckoning, Passenger, Door, Light, Tire Pressure,
  Accelerometer, Gyroscope, GPS Satellite). Kein Proximity.
- `PointerAction_IsValid`: gültig 0..6 (Down, Up, Moved, Pointer Down, Pointer Up).
  Kein Hover (Android-Hover wäre 7/9/10).
- Input-Kanal: Touchscreen, Touchpad, Tastencodes, `InstrumentClusterInput`. Kein
  Annäherungs-Event.
- Das OEM-Binary `AndroidAuto` enthält keinen String zu proximity/hover/approach.

Folge: Auch eine eigene Protokoll-Erweiterung brächte nichts, weil die AA-App auf dem
Telefon keine Reaktion auf so ein Signal hat. Die AA-Oberfläche blendet ihre Leiste
ohnehin dauerhaft ein.

## 3. Was machbar wäre (nur auf Wunsch umsetzen)

Alles in der Java-HMI über `DSIProxy.addListenerInterceptor(DSIKeyPanelListener.class, ...)`,
denselben Hook, den `aakeys` schon für Tasten nutzt (AP-sicher, keine geschützte Datei,
keine Register beim Boot):

1. **Logger** (`aakeys.cfg prox_log=1`): schreibt `updateProximity`/`updateAdvancedProximity`/
   `updateGesture2` nach `mods/log/aakeys.log`. Klärt, ob der Sensor da ist und wie schnell
   er meldet.
2. **Wischgeste -> AA-Taste**: nah und wieder weg innerhalb z. B. 600 ms ohne Touch =
   `postButtonEvent(87)` (nächster Titel) oder 85 (Play/Pause). Nur während AA verbunden ist.
3. **Annäherung -> AA nach vorne** (`aa_screen`), wenn gerade ein VW-Menü offen ist. Eher
   störend, weil schon die Hand zum Lautstärkeknopf auslösen kann.
4. **VW-Einblendungen unterdrücken**, falls die Annäherung während AA etwas über das Bild
   legt (Interceptor gibt `false` zurück, nur bei AA im Vordergrund).

Risiko: Fehlauslösung bei jeder Handbewegung Richtung Mittelkonsole. Deshalb zuerst der
Logger und dann eine Entscheidung anhand echter Werte.

## 4. Neuere AA-Protokollversionen (Nachtrag 2026-12-01)

Es gibt Versionen über 1.7. Öffentlich belegt (Open-Source-Head-Units, nicht offizielle Spezifikation):

- aasdk (average-web-dev) PR #30: Fairphone 4, Anfrage 1.6 -> Telefon wählt 1.7, Anfrage 5.1 -> Telefon wählt **6.1**.
  Das Telefon wählt selbst, der Head Unit schlägt nur vor. Request-Bytes für 5.1: `00 01 00 05 00 01`.
- openauto-prodigy: wählbare Anfragen 1.7, 4.3, 5.0, 5.1, 6.0 (Default 6.0).
- aa-proxy-rs: Default 5.1; ein echter Head Unit wurde dort von 1.7 auf 5.1 gehoben.
- Kein 1.8 oder 2.x. Kein zusätzlicher Auth-/Zertifikatsschritt für höhere Versionen, aber das Telefon
  schaltet je nach angefragter Version Funktionen frei und schickt neue Nachrichten.

Was neuere Versionen mitbringen (laut diesen Projekten): 4.3+ neue Display-Metadaten; 5.0+ Audio ohne ACK
vom Telefon; 5.1+ MediaOptions (0x8014), VehicleEnergyForecast (0x8008); 6.0+ erweiterter Videostart.
Neue Nachrichten 0x8009..0x8014 (UI-Config, Overlay, Media-Stats).

**Annäherung/Hover:** auch in den neueren Definitionen nicht vorhanden. Sensoren gehen bis
SENSOR_RAW_EV_TRIP_SETTINGS = 26 ohne Proximity, Input bekommt nur PointerAction CANCEL dazu.
Eine höhere Version ändert an der Antwort dieses Dokuments also nichts.

Technisch für unsere Bibliothek: die Major-Version steht in `sendVersionRequest` (0x74fe8..0x74ff8) im selben
Register wie der Nachrichtentyp 0x0001. Ein 5.1-Request bräuchte 3 umgestellte Befehle statt einem
(z. B. 0x74ff0 `mov r3,#5`, 0x74ff4 `strb r3,[r0,#3]`, 0x74ff8 `strb r2,[r0,#2]`, Minor 0x75004 `#1`).
Die OEM-1.3-Bibliothek kennt die neuen Nachrichten nicht; Risiko wie beim 1.7-Test (unbekannte Nachrichten,
Audio-Verhalten ohne ACK ab 5.0). Nur als Prüfstand-Variante sinnvoll.
