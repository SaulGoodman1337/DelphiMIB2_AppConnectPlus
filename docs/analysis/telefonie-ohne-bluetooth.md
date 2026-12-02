# Telefonie ohne Bluetooth zum Radio (Analyse 2026-11-30)

Ziel: Über die Autolautsprecher telefonieren, ohne das Handy per Bluetooth mit der MIB2 zu koppeln.

## Ergebnis in einem Satz

Ein Telefonie-Kanal im AA-Protokoll, den Handys wirklich nutzen, existiert nicht. Machbar ist es trotzdem mit
**aa-proxy-rs** (`bt_sco`): Der Dongle ist dann das Bluetooth-Headset des Handys und leitet den
Gesprächston über den AA-Guidance-Kanal ins Radio und das Radio-Mikrofon über den AA-Mic-Kanal zurück.
Die MIB2 braucht dafür zunächst keine Änderung.

## 1. AA-Protokoll

- `AudioStreamType` kennt `GUIDANCE=1`, `SYSTEM_AUDIO=2`, `MEDIA=3`, `TELEPHONY=4`.
- Android routet Anrufe trotzdem immer über Bluetooth HFP/HSP (oder Hörer). Ein Head Unit, das einen
  TELEPHONY-Sink anbietet, bekommt keinen Gesprächston. Sonst bräuchte aa-proxy-rs die SCO-Brücke nicht.
- Die Firmware kennt TELEPHONY auch gar nicht: `bin/AndroidAuto` (P0879D) enthält nur
  `AUDIO_STREAM_GUIDANCE`, `AUDIO_STREAM_MEDIA`, `AUDIO_STREAM_SYSTEM_AUDIO`, `AUDIO_STREAM_NOT_SUPPORTED`.
- Vorhanden ist der Mikrofon-Kanal (AV-Input, `MEDIA_MESSAGE_MICROPHONE_REQUEST` 0x8005). Auf der MIB
  läuft er über den DSP (`AndroidAuto_MicCapture_Cmd_Arm2DspQueue` / `_Data_Dsp2ArmQueue`), derselbe Weg
  wie beim Google Assistant.
- PhoneStatus (Kanal 10, Anrufer, Nummer, Zustand) und die Tasten `KEYCODE_CALL=5` / `KEYCODE_ENDCALL=6`
  gibt es im Protokoll. Beides ist für die Anzeige und die Lenkradtasten nutzbar (siehe 4).

## 2. Was aa-proxy-rs macht (Quelle: `src/bt_sco.rs`, `src/mitm.rs`, `src/config.rs`, Stand main 2026-11)

1. Der Pi meldet sich beim Handy zusätzlich als Headset (HSP, UUID 0x1108). Mit `bt_sco_hsp_responder`
   beantwortet er die AT-Befehle, damit Android den Anruf an ihn schickt.
2. Er nimmt die SCO-Verbindung an (8 kHz, s16le, mono, 60-Byte-Pakete).
3. **Downlink:** 8 kHz wird auf 48 kHz hochgerechnet (`repeat` oder `linear`), verstärkt
   (`gain_percent`, Standard 300) und im MITM-Modus als PCM-DATA in einen schon offenen AA-Audio-Sink des
   Radios eingespeist. Er sendet dafür selbst `MEDIA_MESSAGE_START`/`STOP` auf diesem Kanal. Empfohlen ist
   der **Guidance**-Sink, weil manche Radios Media während eines Gesprächs stummschalten.
4. **Uplink:** Er schickt dem Radio einen `MICROPHONE_REQUEST`, als käme er vom Handy, nimmt die
   Mic-PCM (bevorzugt 16 kHz mono), rechnet sie auf 8 kHz herunter und schreibt sie in den SCO-Socket.
   Gegen Echo gibt es `ducking` (Mic leiser, solange der Gesprächspartner spricht).
5. Alles hängt an `mitm = true`. Die Funktionen heißen im Code ausdrücklich experimentell.

Damit ist aa-proxy-rs das Telefon-Headset. Das Radio sieht nur normale AA-Audio-Daten und eine
Mikrofon-Anfrage.

### Vorgeschlagene Konfiguration (`/etc/aa-proxy-rs/config.toml`)

```toml
mitm = true
bt_sco = true
bt_sco_keep_bluetooth_alive = true
bt_sco_hsp_responder = true
bt_sco_media_bridge = true
bt_sco_media_bridge_audio_type = "guidance"
bt_sco_media_bridge_resampler = "linear"
bt_sco_mic_bridge = true
bt_sco_mic_request = true
bt_sco_mic_echo_control = "ducking"
```

Voraussetzung: Das Handy darf **nicht** mehr per Bluetooth mit dem Radio verbunden sein (in der MIB
entkoppeln oder am Handy für das Radio „Anrufe“ abschalten), sonst gewinnt das Radio-HFP.

## 3. MIB2-Seite: was passieren dürfte

| Punkt | Erwartung | Risiko |
|---|---|---|
| Ton | Läuft als Navi-Ansage: Lautstärke = Navi-Lautstärke, Musik wird geduckt | Navi-Ansagen und Gespräch teilen einen Kanal |
| Audiofokus | aa-proxy sendet START ohne vorherige Fokus-Anfrage des Handys | Unklar, ob `AndroidAuto` den Guidance-Ton ohne Fokus abspielt. Erster Test |
| Mikrofon | DSP-Mic wie beim Assistant | Für Spracherkennung abgestimmt, vermutlich ohne Echo-Unterdrückung für Telefonie. Gegenüber hört evtl. Echo |
| Klang | 8 kHz Schmalband, wie HFP ohne mSBC | kein Wideband |
| Klingelton | hängt am Handy (In-Band über SCO oder am Handy selbst) | testen |
| VW-Telefonseite / MFA | leer, weil kein HFP | über AA-PhoneStatus nachbaubar |
| Lenkrad Annehmen/Auflegen | geht an das VW-Telefon, das nichts tut | über Tasten-Remapping auf `KEYCODE_CALL/ENDCALL` |

Keine AP-geschützte Datei ist betroffen. Für den ersten Test wird auf dem Radio nichts geändert.

## 4. Mögliche MIB-Folgearbeiten (nur wenn der Test klappt)

1. **Audiofokus-Hilfe** in `AndroidAuto`, falls der Guidance-Ton ohne Fokus verworfen wird (neue RC-Variante, GEM-Schalter).
2. **Anrufanzeige in MFA/MIB aus AA-PhoneStatus** (Anrufer, Nummer, Dauer lokal zählen). PhoneStatus-
   Daten kommen auf dem Gerät nachweislich an (RC22 phonetrace). Gehört zum Schalter `phone_fake` des
   Threads „Fahrzeugwerte in der MFA anzeigen“.
3. **Lenkrad-/Radiotasten** auf `KEYCODE_CALL`/`KEYCODE_ENDCALL` legen (Thread „Button-Remapping“).

## 5. Ohne Dongle?

Nicht möglich. Bei kabelgebundenem AA direkt am Radio braucht das Handy ein Bluetooth-Headset als
Anrufziel. Das wäre das Radio-HFP selbst, also genau das, was vermieden werden soll.

## Aufwand

- Test mit aa-proxy-rs: Konfiguration ändern, aa-proxy-rs auf aktuellen Stand bringen, ein Testanruf.
- Folgearbeiten 1 bis 3: je eine eigene RC/Addon-Stufe, 2 und 3 überschneiden sich mit bestehenden Threads.
