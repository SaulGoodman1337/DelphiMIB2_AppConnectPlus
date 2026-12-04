# Wechsel ins VW-Radio-Menü beim Quellenwechsel unterdrücken (aaradio v3.4)

Anlass Daniel 04.12.2026 22:53: Beim Umschalten springt die HMI ins Radio-Menü und bleibt dort. Er will das ganz unterdrückt haben.

## Woher der Sprung kommt (MIBHMI.jar, javap)
- `EntertainmentManagerServiceImpl.requestContext(1)` sendet Event 1400025 (ACTIVATE_CONTEXT) an den Entertainment-Manager (Ziel 1130000).
- `EntertainmentController` ruft bei einer expliziten Kontextanforderung (`AbsoluteActivation.isExplicitContextRequest`) und nötigem Kontextwechsel `TargetRegistry.get(ctx).changeView()` auf.
- `DefaultEntertainmentContext.changeView()`: Ist `viewChangeEvent != -1`, folgt `ServiceManager.eventDispatcher.createAndSubmitHMIEvent(viewChangeEvent)`. Dieses HMI-Event öffnet den Hauptbildschirm der Quelle, beim Tuner also das Radio-Menü. Den Wert liefert `TargetRegistry.defaultViewChangeEvent(ctx)` bei der Registrierung.
- `activateWaveband` (weakRequest) löst keinen changeView aus, schaltet aber auch die Quelle nicht um (Abendtest 04.12.: context=8 blieb).

## Abfangen (AP-sicher, nur RAM, in der HMI-Erweiterung)
`aaradio/ViewGuard.java`: Der Eintrag für Kontext 1 in `TargetRegistry.contexts` (private IntObjectOptHashMap, per Reflection wie aakeys/aacar) wird durch einen Wrapper ersetzt. Alle Methoden gehen an das Original. Nur `changeView()` wird übersprungen, und zwar einmal innerhalb von 6 s nach aaradios eigener Anforderung (`ViewGuard.arm()` direkt vor `requestContext(1)`). Kachel, Taste und Sprache öffnen das Radio-Menü weiter wie gewohnt. Das Handshake-Set bleibt unberührt. Alle 2 s wird geprüft, ob der Radio-Teil ein neues Objekt registriert hat; dann wird neu umhüllt. Bei einem Fehler wird abgebrochen (`failed`), und es bleibt das OEM-Verhalten.

Fallback aus v3.3 bleibt: Ist das AA-Bild trotzdem weg, folgt das Service-Event 6100018 (AA-Canvas).

Log (hmi-ext.log): `view guard installed on tuner context <Klasse>`, `radio screen jump suppressed (changeView of the tuner context)`.
Host-Test 37/37 (Wrapper: Durchreichen ohne Anforderung, genau ein Überspringen nach arm(), danach wieder Durchreichen, Delegation). Am Radio ungetestet.
