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

## RADIO-Taste und langer Druck (v4, 04.12.2026)
Wunsch Daniel: „Radio-Taste aufs Radio mappen“ und „alle gemappten Tasten bei langem Drücken mit Original-Funktion“.

**RADIO-Taste (13:15) → Aktion `radio`.** Regel `x:15 = radio` in `mods/config/aakeys.cfg`, nur wenn Android Auto verbunden ist (mit CarPlay bleibt die Taste bei VW). Ablauf:
1. `performVideoFocusRequestNotification(1)` holt AA nach vorne (wie Aktion `screen`).
2. aakeys schreibt `key<ms> play 0` nach `/ramdisk/sdmods/aa_radio.req` (über `.part` + rename). Das ist dieselbe Anfrage-Datei, die der AndroidAuto-Blob für das AA-Radio benutzt. aaradio (gleiches Jar, ab v3.2) liest sie: `play` ohne Frequenz stellt den zuletzt in AA gewählten Sender ein, sonst FM. Dafür schaltet aaradio die VW-Quelle mit `requestContext(1)` + `activateWaveband` auf den Tuner. Ab v3.3 holt aaradio danach das AA-Bild mit Event 6100018 zurück, weil `requestContext(1)` die VW-HMI auf den Radio-Bildschirm springen lässt.
Die AA-Radio-App selbst öffnet das Radio nicht auf dem Handy. Android Auto hat keinen Tastencode, der gezielt die Radio-Quelle der Headunit öffnet. Der Ton kommt also vom VW-Tuner, AA bleibt vorne mit der zuletzt offenen App.

**Langer Druck → VW-Funktion (`long=1`, Standard an).** DSI liefert pro Taste Zustände `KST_RELEASED 0`, `KST_PRESSED 1`, `KST_DOUBLEPRESSED 2`, `KST_LONGPRESSED 3`, `KST_LONGPRESSED2 4`, `KST_LONGPRESSED3 5` (org.dsi.ifc.keypanel.Constants). Mit `long=1` gilt für jede umbelegte Taste (außer `vw:`-Regeln):
- Beim Drücken (1/2) hält aakeys die Taste zurück. VW sieht nichts, die Aktion läuft noch nicht.
- Kommt das Loslassen (0) vor einem Lang-Zustand: kurzer Druck. Die Regel läuft einmal (Drücken und Loslassen direkt nacheinander), VW sieht die Taste nie.
- Kommt `KST_LONGPRESSED` (3–5): langer Druck. aakeys gibt dieses Ereignis an VW weiter, umgeschrieben auf `KST_PRESSED` der Originaltaste. Alle weiteren Zustände bis zum Loslassen gehen unverändert an VW. VW macht also, was die Taste ohne Umbelegung macht.
Folge: Kurze Aktionen wirken erst beim Loslassen statt beim Drücken (wenige 100 ms später). `vw:`-Regeln bleiben bei der direkten Umbelegung, weil pro Ereignis nur eine VW-Taste geliefert werden kann. `aa:`-Regeln senden bei kurzem Druck Taste runter und hoch direkt nacheinander.
Annahme, am Auto zu prüfen: Die Radio- und Lenkradtasten melden beim Halten `st=3`. Das Log zeigt jede Taste mit `st=`. Steht dort beim langen Druck nur `st=1` und dann `st=0` (die Haltedauer steht im Feld `x`, vermutlich in 100 ms), meldet das Gerät keinen Lang-Zustand. Dann läuft auch beim langen Druck die Umbelegung, und eine Zeitschwelle über die Haltedauer muss nachgerüstet werden.
GEM: Seite „AA Tasten“ → „Lang druecken = VW-Funktion“ (`menu.sh keys long 0|1`, Patch `menu/menu-aakeys-long-radio.patch`). Die Umbelegung und der Logger sind dort jetzt je ein Umschalt-Eintrag, damit die Seite bei ~10 Einträgen bleibt.

## Rückmeldung Daniel 05.12.2026 und Änderungen (v4.1)
Wichtig: Laut Daniel lief die HMI-Installation auf der frischen Karte nicht. Das Jar dc80815f war also vermutlich gar nicht aktiv, und was er sah, kam vom vorher installierten Jar. Darin gab es die RADIO-Regel, den langen Druck und ViewGuard noch nicht. Das passt zu allen drei Beobachtungen (RADIO = VW-Radio, langer Druck wirkungslos, Stop/Play springt ins Radiomenü). Erst nach einer erfolgreichen Installation lässt sich das bewerten.
- MEDIA (13:1) soll auf den AA-Startbildschirm: Regel jetzt `x:1 = screen+aa:3`. AA kommt nach vorne, dann folgt KEYCODE_HOME (3, steht in der Liste der Tastencodes, die AA annimmt). Mit CarPlay gilt weiter nur `screen`: aa:-Teile werden übersprungen, die Regel greift aber trotzdem. Vorher fiel eine Regel mit aa: unter CarPlay komplett an VW.
- RADIO soll direkt die AA-Radio-App öffnen: Der Radio-Thread hat im Binary AndroidAuto (keycodes_supported ab 0x12b4e0) gefunden, dass VW auch 65537 MEDIA, 65538 NAV, 65539 RADIO und 65540 TEL ans Handy meldet. Meine frühere Angabe "nicht freigegeben" (Tabelle 0x12b454) war falsch. Regel jetzt `x:15 = radio+aa:65539`: Erst schaltet radio den Tuner im Hintergrund, dann geht KEYCODE_RADIO ans Handy. Was das Handy mit 65539 macht, zeigt erst der Test (erwartet: AA-Radio-Ansicht). Fallback wäre `aa:65537` (Medienansicht). Doku: docs/analysis/radio-taste-aa-radio-app.md (Branch l7zeg2).
- Stop/Play springt ins VW-Radiomenü: Das behebt aaradio v3.4 (ViewGuard), das im Jar dc80815f steckt, aber noch nicht installiert war.

## Offen
- Echte Tasten-IDs des Golf-7-Lenkrads (Telefon 53 oder 55?) – Logger.
- Aktionen laufen im Thread der Tastenverarbeitung, nicht im Thread des AA-Targets. Das Log zeigt den Threadnamen.
