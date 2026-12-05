# aaradio v3.5: Sprung ins VW-Radiomenü kommt vom Senderwechsel (05.12.2026)

## Beobachtung
Daniel, Image 712b079f mit Jar cf5e4af9 (darin aaradio v3.4 mit ViewGuard), Installation bestätigt: Bei Play/Stop im AA-Radio springt die Anzeige weiterhin kurz ins VW-Radiomenü und dann zurück zu AA.

## Ursache (MIBHMI.jar)
Play ohne Frequenz wird in aaradio zu `tune <letzter Sender>`. Bis v3.4 stellte aaradio den Sender über das Sprach-Event 1073743036 an `ASL_RADIO_HSMTARGET_AMFM` ein. Das landet in
`StateAmFmActive.tuneFrequencyTriggeredBySpeechControl(String, int)`:
1. `new AmFmStation(kHz)`, `setServiceId(sub)`
2. `AmFmDsiApi.selectStation(station)`
3. `AmFmFactory.getAslAmfmModelController().updateCurrentStationInfo(currentStation)`
4. **`ServiceManager.eventDispatcher.createAndSubmitHMIEvent(218)`**. Das ist die Rückmeldung für den Sprachbefehl, und sie öffnet den Radio-Bildschirm. Bei ungültiger Frequenz wird stattdessen 217 gesendet.

Dieses HMI-Event läuft nicht über `EntertainmentContext.changeView()`. ViewGuard kann es deshalb nicht abfangen. Zurück zu AA ging es dann über den Refocus aus v3.3 (Event 6100018). Das erklärt „springt ins Radio und wieder zurück“.

Gegengeprüft: Alle drei Aufrufe von `changeView()` (EntertainmentController Offset 995 und 169, EntertainmentParticipants.requestContext) holen den Kontext über `TargetRegistry.get(ctx)`. Diesen Weg deckt ViewGuard ab.

## Fix v3.5
- `tune()` führt die Schritte 1 bis 3 selbst aus, ohne Schritt 4: `new AmFmStation((long) kHz).setServiceId(0)`, `AmFmDsiApi.selectStation`, `updateCurrentStationInfo`. Alle Klassen und Methoden sind public. Nur wenn das eine Exception wirft, fällt aaradio auf das Sprach-Event zurück (Log „fallback speech event“).
- ViewGuard unterdrückt jetzt jeden `changeView()` des Tuner-Kontexts innerhalb der 6 s nach aaradios eigenem `requestContext(1)`, nicht mehr nur den ersten. EntertainmentController kann bei einer Aktivierung mehrfach changeView auslösen (Aktivierung und LSM-Restore).
- Host-Test: 38 Prüfungen ok.

## Log-Zeilen (hmi-ext.log)
- `aaradio v3.5 running …`
- `aaradio: tune direct <kHz> …`: Der direkte Weg wurde benutzt.
- `aaradio direct tune, fallback speech event`: Der direkte Weg ist fehlgeschlagen, dann bitte das Log schicken.
- `radio screen jump suppressed`: ViewGuard hat gegriffen.

## v3.6 (05.12.2026, Fahrt-Auswertung)
Bei jeder AA-Sitzung kam kurz nach dem Start "tune 104.7 context=1", obwohl der Tuner 104,7 schon spielte (15x in 80 min). Ab v3.6 stellt aaradio nicht neu ein, wenn Kontext 1 (Tuner) aktiv ist, das Band stimmt und `currentKhz()` gleich der angefragten Frequenz ist. Das gilt für tune, play und mute 0. Statt des Tunes steht im Log `aaradio: play ignored, already on <kHz>`.
