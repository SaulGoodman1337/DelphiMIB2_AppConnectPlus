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

## v3.7 (05.12.2026 nachts, Radio-Pause beim AA-Start)
Beobachtung Daniel 23:55: Beim Start von AA pausiert das Radio kurz und startet wieder, sobald AA bereit ist.

Ablauf in den Logs nach 23:50 (Uhrzeit = Sekunden seit Boot):
- aa6.log 533.747 `V vis=0 ... why=S`: die AA-Sitzung startet. 535.253 `V vis=1`: das AA-Bild ist da.
- media.log 534.855 `A req=1 vw=3`: das Handy fordert beim Verbinden kurz AUDIOFOCUS_GAIN an. 534.957 `A focus=1 sent=1`: VW gibt den Fokus. Schon 535.002 `A req=4`: das Handy gibt ihn nach rund 150 ms wieder ab.
- Der VW-Entertainment-Manager hat aber schon die Quelle gewechselt: Kontext 1 (Tuner) geht auf 8 (Android Auto). radio.log 535.407 `V vw playing=0`: der Tuner ist stumm.
- radio.log 542.766 `M type=801c hex=0800`: rund 7,5 s später schickt das Handy "play" für die AA-Radio-App. aaradio holt Kontext 1 zurück (hmi-ext.log `switch VW source to tuner FM, before: context=8`), und der Ton ist wieder da.

Fix v3.7: aaradio beobachtet alle 250 ms den VW-Kontext (`step()`). Es fordert Kontext 1 sofort wieder an (`activate(band)`, mit ViewGuard und Refocus wie bei play), wenn alle diese Bedingungen gelten:
- Der Tuner spielte vorher, also Kontext 1 auf UKW oder MW.
- Der Kontext springt auf 8, höchstens 10 s vor oder nach dem Start einer AA-Sitzung.
  - Sitzungsstart = `aahmi.AaSession.videoUp`. aakeys setzt den Wert bei DSIAndroidAuto2 videoAvailable false->true. Ein reiner Bildschirmwechsel zählt nicht.
  - Ist aakeys aus, gilt als Sitzungsstart die Flanke vis 0->1 in /ramdisk/sdmods/aa_vis.
- Die letzte AA-Radio-Aktion war nicht "pause" bzw. mute 1. Unbekannt (erste Sitzung nach dem Boot) zählt als "spielen".
- Der Wechsel kam nicht von aaradios eigener Pause (3 s).
- Es ist der erste Rückholversuch in dieser Sitzung.

Ein späterer Wechsel auf AA, z.B. per Media-Kachel mehr als 10 s nach dem Verbinden, bleibt unangetastet. Das play des Handys 7,5 s später läuft dann in v3.6 "play ignored, already on <kHz>".

Abschalten: Schalterdatei `mods/config/schalter/AARADIO_NO_RECLAIM` auf der SD-Karte anlegen. aaradio liest sie bei jedem Treffer neu, ein Neustart ist nicht nötig.

Log-Zeile (hmi-ext.log): `aaradio: AA start took the source from the tuner (<ms> ms after session start) - tuner requested back`. Steht statt "tuner requested back" der Zusatz `own pause, kept`, `last AA radio action was pause, kept` oder `switch AARADIO_NO_RECLAIM, kept`, hat aaradio den Tuner absichtlich nicht zurückgeholt.

Grenze: Die kurze Lücke vom Quellwechsel bis zur Rückholung bleibt hörbar. Das sind etwa 250 ms Poll plus der Kontextwechsel. Ganz ohne Lücke ginge es nur im RC-Blob: das kurze GAIN des Handys beim Verbinden nicht an VW weiterreichen, solange der Tuner spielt. Diese Option liegt beim Radio-Thread.

Host-Test: test/aaradio/run.sh, 49 Prüfungen, davon 11 für v3.7.

## v4 (10.12.2026): Seite „Radio“ der Handy-App

Daniel 10.12. 00:04: „Radio Tab auch einbauen. Favoriten bearbeiten, Senderliste, Sender ändern, Slider für Frequenz“,
00:07: Anzeige, ob ein Wert erfolgreich geschrieben wurde. Quelltext `src/aaradio/App.java`, Weitergabe in aaapp v7.

Weg: App schreibt `rad <befehl>` in `/ramdisk/sdmods/aaapp/cmd.txt` (Tunnel oder WLAN direkt), aaapp ruft
`aaradio.App.command()` auf, Antwort in `res.txt`. Solange die App in den letzten 30 s gefragt hat, schreibt der
aaradio-Thread jede Sekunde (bei Änderung, sonst alle 5 s) `/ramdisk/sdmods/aaapp/radio.txt`:
`rad.ok`, `rad.play` (1 = VW-Quelle ist der Tuner), `rad.ctx`, `rad.khz`, `rad.band`, `rad.name`, `rad.ln` +
`rad.l.<n>=<kHz> <Name>` (Senderliste UKW, dann MW, max. 80), `rad.pn.<band>` + `rad.p.<band>.<platz>=<kHz> <Name>` oder `-`.

| Befehl | Wirkung | Rücklesen bis 4 s |
|---|---|---|
| `get` | radio.txt frisch halten | – |
| `tune <kHz>` | wie AA-Radio-App: Quelle Tuner, direktes selectStation, ViewGuard (kein Sprung ins VW-Radiomenü) | Tuner aktiv und Sender = kHz |
| `play` / `pause` | Tuner an (letzter Sender) / Quelle an Android Auto | rad.play |
| `fav <kHz>` | erster freier Platz des Bands | Platz zeigt kHz |
| `pset <band> <platz> <kHz>` | beliebiger Sender auf beliebigen Platz (`AmFmPresetApi.storeFm/AmStationOnPreset`) | Platz zeigt kHz |
| `pdel <band> <platz>` | OEM-Event 1073743004 | Platz leer |
| `pname <band> <platz> <name>` | `AmFmPreset.setName(name, true)` per Reflection (persistiert) | Name |
| `pmove <band> <von> <nach>` | verschieben, die dazwischen rücken nach (nur geänderte Plätze werden geschrieben) | ganze Reihenfolge |

Antworten: `OK …` = zurückgelesen und bestätigt, `OK? …` = gesendet, aber noch nicht gesehen, `ERR …` = abgelehnt.
Die App wertet zusätzlich radio.txt aus (WriteCheck). Band 1 = UKW, 0 = MW; Plätze ab 0.
Befund zu den OEM-Methoden: RE-Repo `docs/radio-hmi/vw-radio-favoriten.md`.
Log-Zeilen (hmi-ext.log): `aaradio app: pset|pdel|pmove band=…`, `aaradio app: pname …`, `aaapp cmd rad … -> …`.

Host-Test: test/aaradio/run.sh, 68 Prüfungen (19 für v4); test/aaapp/run.sh kompiliert aaradio mit.
