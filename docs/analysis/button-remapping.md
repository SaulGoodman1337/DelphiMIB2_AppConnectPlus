# Tasten umbelegen (Lenkrad + Radio) – Befund

Stand 2026-11-30, Firmware MST2_EU_VW_P0879D, HMI H29.319.115. Statische Analyse von MIBHMI.jxe (jxe2jar) und AndroidAuto (RC25). Noch nichts am Gerät gemessen.

## Weg einer Taste
1. Radio-Tasten und MFL (Lenkrad) kommen beide als DSI `org.dsi.ifc.keypanel.DSIKeyPanelListener.updateKey2(kbd, key, state, ?, valid)` ins Java-HMI. Tastatur-IDs: `KBD_FCC=1` (Radio vorne), `KBD_MFW=4` (Multifunktionslenkrad). Tasten-IDs in `org.dsi.ifc.keypanel.Constants` (z. B. `KEY_MED=1, KEY_TEL=3, KEY_NAV=4, KEY_MENU=78, KEY_MFW_PTT_ON=50, KEY_MFW_HOOK=53, KEY_MFW_ARROW_A_UP=46 ...`). Zustände `KST_RELEASED=0, PRESSED=1, DOUBLEPRESSED=2, LONGPRESSED=3..5`.
2. `AslTargetSystemKeyPanelHandling.processKeyEvent` -> `KeyLockServiceImpl.processKeyEvent` (Tastensperren) -> `SystemKeyUtil.createAndSubmitHardkeyEvent(kbd,key,state)` -> HMI-Ereignis (Bildschirmwechsel) + `KeyListener` (ASL-Ziele). Log-Zeile im OEM-Code: `HK Received: KBD[..] KEY[..] KST[..]`.
3. Android Auto: `de.vw.mib.asl.internal.androidauto.target.KeyHandler` (PTT-Taste, keyId 15) sowie `ASLHandler`/`AudioHandler`/`SpeechHandler` rufen `DSIAndroidAuto2.postButtonEvent(androidKeycode, 0=down/1=up)`. Benutzte Codes: 84 SEARCH (Sprache), 85 PLAY_PAUSE, 87 NEXT, 88 PREV, 89 REW, 90 FF, 23 DPAD_CENTER, 126 PLAY.
4. Native `AndroidAuto`: `Server::processButtonEvent` -> `InputSource::reportKey` (libautoreceiver) -> Telefon. Beim Sitzungsaufbau meldet 0x12b454 dem Telefon diese Keycodes: 0, 21, 22, 3 HOME, 4 BACK, 5 CALL, 6 ENDCALL, 84, 85, 89, 90, 88, 87, 19, 20, 23, 126, 127, danach 0x10000 (Drehsteller). Nicht gemeldet: 65537 MEDIA, 65538 NAVIGATION, 65540 TEL (die AA-Kategorie-Tasten) und 82 MENU.
5. CAN: Die MFL-Botschaften wertet nicht das HMI aus; sie kommen schon als DSI-KeyPanel an. Für Umbelegung ist CAN nicht nötig.

## Eingriffspunkt (ohne AP-Dateien)
`DSIProxy.addListenerInterceptor(DSIKeyPanelListener.class, interceptor)` ist eine öffentliche OEM-API (wird schon von aacar passiv benutzt). In `DSINotificationListenerInvokationHandler` gilt: `before()` liefert `false` -> der OEM-Listener bekommt die Taste NICHT; die Argumente werden erst NACH `before()` kopiert -> Ändern von `args` belegt eine Taste auf eine andere VW-Taste um. Damit:
- Taste schlucken und stattdessen `DSIAndroidAuto2.postButtonEvent(code, state)` senden (nur wenn AA aktiv ist), oder
- Taste auf andere VW-Taste umbiegen (z. B. Lenkrad-Taste = Radio-Taste NAV).
Neue Klassen nur im HMI-Erweiterungs-Bundle (TestInterface-Jar + bundles.properties), keine OEM-Klasse ersetzt, keine AP-geschützte Datei.

Alternative geprüft: `SystemKeyUtil.setSystemKeyUtil()` ist öffentlich, reicht aber nicht, weil `KeyLockServiceImpl` die Instanz in einem final-Feld zwischenspeichert. Die alte ProjectionKeys-Lösung (mib2patch, Bootclasspath-Präfix) braucht eine Änderung an runHMI.sh und ist damit AP-geschützt, also verworfen.

## Erweiterung im AA-Binary (optional)
Für direkte AA-Kategorietasten (Medien/Navi/Telefon) müssen 65537/65538/65540 in die Keycode-Liste bei 0x12b454 (z. B. statt der Slots 89/90 REW/FF). Das wäre ein aa.cfg-Schalter in einer neuen RC.

## Am Gerät gemessen (Daniel, 30.11.2026)
- Radiotasten des Delphi kommen mit Tastatur-ID 13 (KBD_TOUCHSCREEN_FRONT), nicht 1: MEDIA 13:1, PHONE 13:3, RADIO 13:15, MENU 13:78, Drehknopf Encoder 13:16 (updateEncoder2 = DSI-Methode #4).
- Lenkrad (MFL, Tastatur 4): Sprache 50, Telefon 53 (HOOK), hoch 38, runter 39, Rolle 40.
- Interceptor funktioniert am Gerät; Methodennamen werden aufgelöst. DSI-Aufrufe kommen auf 'Pool thread N'.
- `de.vw.mib.asl.internal.androidauto.target.StartupHandler` ist package-private: Reflection braucht setAccessible auch für die public-Methode.
- Das Kombi wertet die MFL-Telefontaste selbst aus (Telefonseite in der MFA), auch wenn das Radio die Taste schluckt.

## Offen
- Am Gerät: Interceptor wird für KeyPanel aufgerufen? Welche KEY-IDs schickt das Golf-7-MFL wirklich? (erst Logger-Modus)
- AA-Vordergrund sicher erkennen (nur dann umbelegen; Anrufe, Rückfahrkamera, Tastensperre behalten Vorrang).
- Leitet `Server::processButtonEvent` jeden Code weiter oder filtert es?
