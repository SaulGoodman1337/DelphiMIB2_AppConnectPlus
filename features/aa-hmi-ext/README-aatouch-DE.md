# aatouch: Touch-Latenz messen (H0) und ABT-Einstellungen bei Android Auto (H1)

Komponente der HMI-Erweiterung (seit 08.12.2026). Hintergrund und Pfadanalyse:
`reverse-engineering/docs/android-auto/touch-latenz-aa.md`.

## Was sie tut

**Messen (immer, nur lesend).** Zwei passive DSI-Interceptoren, die OEM-Zustellung bleibt unverändert:
- `DSIKeyPanelListener.updateGesture2` (Touchscreen vorne, Tastatur 13) auf dem JDSI-Pool-Thread, dem
  frühesten Punkt im Java-HMI. Zeile `G <ms> g=<Gestencode> x= y= abt=<ABT-Zeit ms> fg=<AA vorne>`.
- `DSIAndroidAuto2.postTouchEvent`, den der OEM-`GestureHandler` nach ASL-Thread → GUI-Thread → ASL-Thread
  an AndroidAuto schickt. Zeile `P <ms> a=<Aktion> i= n= x= y= q=<ms> ql=<ms>`.
  `q` = Zeit von der passenden Geste (gleiche Koordinaten, älteste noch offene, max. 1,5 s) bis zum
  Aufruf, also die Laufzeit durch die drei HMI-Warteschlangen. `ql` = Abstand zur neuesten Geste.
- Alle 10 s mit Aktivität `S`: Anzahl Gesten/Aufrufe, q Mittel/p90/Maximum, Drag-Ereignisse pro Sekunde
  (Maximum), `jit` = wie stark der Ankunftsabstand vom ABT-Zeitabstand abweicht (Zittern vor dem HMI).
- Einmal pro Start werden die ABT-Einstellungen 101–115 gelesen (`requestGenericSetting`), Zeilen `A <id>=<Wert>`.

Gestencodes (`org.dsi.ifc.keypanel.Constants`): 1 TAP, 2 DOUBLETAP, 3 RELEASE, 4 PRESS, 5 DRAG, 6 FLICK,
7 ROTATE, 8 PRESS2, 9 DRAG2, 10 FLICK2, 11 ZOOM, 12 RIGHTCLICK, 14 RAW2, 15 RAW2PLUS.
Aktionen an AA: 0 DOWN, 1 UP, 2 MOVE, 5 POINTER_DOWN, 6 POINTER_UP.

**ABT-Einstellungen (H1, `abt=1`).** Solange Android Auto vorne ist (Telefon verbunden und Videofokus
PROJECTED), bekommt der Touchcontroller neue Werte, beim Verlassen von AA die gelesenen Originalwerte zurück:
- 102 `TOUCHSCREEN_DRAGSTEP` (Standard 50 %): mehr Bewegungs-Ereignisse beim Wischen, früherer Drag-Beginn.
- 105 `TOUCHSCREEN_MCLICKTIME` (Standard 50 %): wenn der ABT nach einem Tipp auf einen Doppeltipp wartet,
  kommt das Loslassen (UP) früher bei AA an.
- 101 `TOUCHSCREEN_CLICKTIME` (Standard unverändert).

Nur zur Laufzeit über `DSIKeyPanel.setGenericSetting` (SysServices → HiSIP → ABT), keine Datei, kein Flash,
keine AP-geschützte Datei. Geschrieben wird nur, was beim Lesen geantwortet hat. Zeilen `W <id> alt->neu`,
danach `A`-Zeile mit dem zurückgelesenen Wert, beim Verlassen `R <id>=<Original>`.
Die Bedeutung der Einheiten ist nicht dokumentiert (vermutlich Pixel bzw. 10 ms). Deshalb nur Prozente
vom gelesenen Wert und Rücksetzen beim Verlassen. Im VW-Menü gelten immer die Originalwerte.

## Einstellungen

`mods/config/aatouch.cfg` (gilt nach max. 10 s): `log`, `abt`, `drag_pct`, `mclick_pct`, `click_pct`,
`set_<id>=<Wert>`. Komplett aus: `mods/config/schalter/HMI_OFF_aatouch.Component` (GEM-Seite „AA Touch“).

## Auswerten

1. Im Stand mit AA vorne 1–2 Minuten tippen und wischen (Liste in Spotify/Maps).
2. `aatouch.log`: `A`-Zeilen = ABT-Werte. `S`-Zeilen: `q_avg`/`q_p90`/`q_max` = HMI-Anteil,
   `drag_hz_max` = Meldungen pro Sekunde beim Wischen, `jit_max` = Zittern vor dem HMI.
3. Mit RC60 (`tlat=1`) steht in `tlat.log` der Rundlauf Radio → Handy → Radio pro Tipp.
4. Einmal mit `abt=0` gegenprüfen (GEM), dann mit `abt=1`: Unterschied in `drag_hz_max` und im Abstand
   PRESS → TAP/RELEASE der G-Zeilen.

## Klickton bei Berührung (Wunschliste 6, 09.12.2026)

`beep=1` (Standard im Dev-Paket): Bei jedem Aufsetzen des Fingers (Aktion 0 im `postTouchEvent` an
Android Auto) spielt das Radio den VW-Tastenklick. Weg: `ASLSoundServices.createBeep(beep_tone)` →
Ereignis 4000038 (`ASL_SOUND_CREATE_BEEP`) → Wave-Player des Sound-Targets
(`HsmSoundWaveplayerHandling`), derselbe Weg wie bei den VW-Sensortasten (`SensorKeyToneManager`,
Ton 4) und dem PTT-Fehlerton (`BeepPlayer`, Ton 0). Das Protokoll-Gegenstück `InputFeedback` (0x8004)
schickt das Handy bei Touchscreens nicht: im Trace vom 09.12. kam auf dem Eingabekanal (ch 2) keine
einzige Nachricht vom Handy, nur die 90 Touch-Meldungen des Radios. Deshalb entscheidet das Radio selbst.
`beep_ms` (80) verhindert Doppelklicks, `S`-Zeilen zählen `beeps=`. GEM: Seite „AA Touch“, erster Eintrag.
Ungetestet: ob der Ton bei laufender AA-Musik hörbar ist und ob er mit Verzögerung kommt.
