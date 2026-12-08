# aasound – Sound-Menü des Radios in Android Auto

HMI-Komponente der HMI-Erweiterung (`TestInterface-H29.319.115.jar`) für die App-Seite **Sound** in AppConnect+.
Sie macht das VW-Menü *Sound* (Golf 7 mit Dynaudio) aus Android Auto heraus bedienbar.

## Was geht

| App-Seite | VW-Menü | Befehl (`snd ...`) | HMI-Event (wie das VW-Menü) | Anzeige (Datapool) |
|---|---|---|---|---|
| Lautstärken | Verkehrsfunk-Ansagen | `ta <v>` | `0x40000504` SET_VOLUME, Quelle 3 | 1503 |
| | Navigationsansagen | `nav <v>` | SET_VOLUME, Quelle 1 | 1496 |
| | Sprachsteuerung | `sds <v>` | SET_VOLUME, Quelle 5 | 1502 |
| | Maximale Einschaltlautstärke | `onvol <v>` | SET_VOLUME, Quelle 4 | 1499 |
| | GALA (geschwindigkeitsabhängig) | `gala <v>` | `1073743107` TONE_SETTING, Ton 6 | 1488 |
| | AUX-Lautstärke leise/mittel/laut | `aux 0..2` | `1073743100` SET_AUX_VOLUME_LEVEL | 1471 |
| Klangcharakter | Authentic/Soft/Dynamic/Speech | `char 0..3` | `1073744222` DYNAUDIO_SOUNDCHARACTER_PRESET | 3423 |
| | Voreinstellung/Individuell | `charmode 1/0` | `1073744459` SET_DYNAUDIO_SOUNDCHARACTER_MODE | 3420 |
| | Subwoofer/Bass/Mitten/Höhen | `sub/bass/mid/treble <v>` | TONE_SETTING, Ton 7/3/2/1 | 1491/1486/1489/1492 |
| Klangfokus | Fahrer/Beifahrer/Alle/Hinten | `focus 0..3` (0 FL, 1 FR, 2 alle, 3 hinten) | `1073744223` DYNAUDIO_SOUND_FOCUS_PRESET | 3422 |
| | Voreinstellung/Individuell | `focusmode 1/0` | `1073744486` SET_DYNAUDIO_SOUNDFOCUS_MODE | 3421 |
| | Individuell (Kreuz) | `balfad <bal> <fad>` | `1073744349` Balance/Fader | 1485/1487 |
| Schalter | Touchscreen-Ton | `touch 1/0` | `1073743082` ACOUSTIC_TOUCHSCREEN_FEEDBACK (P0 0 = an) | SystemCommonPersistence |
| | Keine Navi-Ansagen bei Telefonaten | `navcall` (umschalten) | `1073743106` TOGGLE_NAV_VOLUME_DURING_PHONE_CALL | GuidanceSetup |

Die Events gehen über `ServiceRegister.triggerObserver` – genau der Weg, den `SoundActivity` (VW-Bildschirm) nimmt.
Damit machen `HsmSoundSetterHandling`, `HsmSoundWaveplayerHandling` und das Navi-Setup die DSI-Aufrufe,
die Persistenz und die Anzeige selbst. aasound ruft **keine** DSISound-Methode direkt auf.

Wertebereiche liest aasound aus den VW-Listen (`ListManager.getGenericASLList(id)`, Felder `*_min`/`*_max`),
zusätzlich prüft es feste Grenzen (Ton −9…+9, Lautstärke 0…63, Balance/Fader −9…+9).

## Dateien

- `mods/config/aasound.cfg`: `on`, `set` (0 = App darf nur anzeigen), `log`.
- `/ramdisk/sdmods/aaapp/sound.txt`: `snd.<schluessel>=<wert>` und `snd.<schluessel>.r=<min> <max>`;
  wird nur geschrieben, solange die App innerhalb der letzten 30 s einen `snd`-Befehl geschickt hat (`snd get` beim Öffnen/alle 10 s).
- Log: Zeilen `aasound ...` im Log der HMI-Erweiterung.
- Aus: `mods/config/schalter/HMI_OFF_aasound.Component` (GEM-Seite *AA Sound*), wirkt ab Neustart.

## AP-Schutz

Keine Datei auf dem Radio wird verändert. Die Komponente läuft im HMI-Jar der HMI-Erweiterung (wie aacar, aaradio);
keiner der 11 geschützten Pfade wird berührt.

Befund und Dekompilat: Reverse-Engineering-Repo `docs/radio-hmi/vw-soundmenue.md`.
