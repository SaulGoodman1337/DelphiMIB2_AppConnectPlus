# aakeys – Tasten am Radio und Lenkrad umbelegen

Teil der HMI-Erweiterung (Bundle 77 „AAHmiExt“). Stand 30.11.2026, v2 nach Daniels erstem Test: Aktionen kombinierbar, Fokus wird geholt, CarPlay berücksichtigt.

## Was es macht
- **Logger** (`log=1`): jede Taste, die das Radio bekommt, landet mit Tastatur, Tasten-ID und Zustand in `mods/log/aakeys.log`, z. B. `KEY kbd=4 key=50 st=1 … aa=1`. Zustand 1 = gedrückt, 0 = losgelassen, 3–5 = lang.
- **Umbelegung** (`remap=1`): Regeln aus `mods/config/aakeys.cfg`, nur solange Android Auto verbunden ist oder CarPlay läuft. Voreingestellt (Wunsch Daniel):
  - MEDIA am Radio holt AA nach vorne, bzw. CarPlay, wenn CarPlay läuft.
  - PHONE am Radio holt AA nach vorne und öffnet die Telefon-App (CarPlay: Telefon-Ansicht).
  - Sprachtaste am Lenkrad holt AA nach vorne und startet danach (400 ms, `voice_delay`) Gemini über den VW-Sprachweg. Funktioniert auch, wenn AA im Hintergrund ist. Mit CarPlay bleibt die Taste bei VW (Siri).
  - Telefontaste am Lenkrad: AA nach vorne + Telefon-App. Bei Anruf bleibt die VW-Funktion (annehmen/auflegen).
- Ohne AA-Verbindung arbeiten alle Tasten wie von VW.

## Wie (technisch)
Radio-Tasten (Tastatur 1) und Lenkrad (Tastatur 4) kommen als DSI `DSIKeyPanelListener.updateKey2` ins HMI. aakeys hängt sich mit der öffentlichen OEM-API `DSIProxy.addListenerInterceptor` davor: Liefert der Interceptor `false`, sieht das VW-HMI die Taste nicht. Eine Taste, die beim Drücken übernommen wurde, bleibt bis zum Loslassen bei aakeys. AA-Verbindung: `StartupHandler.isDeviceConnected()` des AA-Targets (Reserve: `videoAvailable` aus DSIAndroidAuto2Listener). Anrufe: `updateCallState` (passiv mitgelesen). Aktionen: `DSIAndroidAuto2.postButtonEvent`, CarPlay `DSICarplay.requestUI(0/2)` (wie der OEM), `RequestHandler.performVideoFocusRequestNotification(1)`, `SpeechHandler.checkAndStartGALSpeech()`.
Keine OEM-Klasse ersetzt, keine AP-geschützte Datei angefasst. Befund: `docs/analysis/button-remapping.md`.

## Test am Radio
1. HMI-Erweiterung mit aakeys installieren (Seite „AA Schalter“), Radio neu starten.
2. Ohne Handy jede Lenkrad- und Radiotaste einmal kurz und einmal lang drücken. Im GEM „AA Tasten“ → „aakeys.log anzeigen“. Steht dort `updateKey2=#-1`, Log schicken.
3. Mit Handy (AA verbunden): MEDIA, Sprachtaste, Telefontaste testen. Jede Aktion steht als `action …` im Log.
4. Anruf: Telefontaste muss weiter annehmen/auflegen.

## Abschalten
GEM „AA Tasten“ → „Umbelegung aus“ (nur Logger) oder „aakeys komplett aus“ (`mods/config/schalter/HMI_OFF_aakeys.Component`, wirkt nach Neustart).

## Befund aus Daniels Log (v1, 30.11.2026)
- Radiotasten kommen als Tastatur 13 (nicht 1): MEDIA 13:1, PHONE 13:3, RADIO 13:15, MENU 13:78; Drehknopf = Encoder 13:16. Lenkrad: Sprache 4:50, Telefon 4:53, hoch/runter 4:38/4:39.
- v1 erkannte AA im Hintergrund nicht: `StartupHandler` ist package-private, der Aufruf warf IllegalAccessException, die Reserve (videoAvailable) ist im Hintergrund 0. Ab v3 mit setAccessible plus Feld-Reserve.
- Telefontaste: Das Radio hat sie geschluckt (Regel griff), das Kombi sprang trotzdem auf seine Telefonseite. Das Kombi wertet die Lenkradtaste selbst aus; das Radio kann das nicht verhindern.

## Offen
- Echte Tasten-IDs des Golf-7-Lenkrads (Telefon 53 oder 55?) – Logger.
- Aktionen laufen im Thread der Tastenverarbeitung, nicht im Thread des AA-Targets. Das Log zeigt den Threadnamen.
