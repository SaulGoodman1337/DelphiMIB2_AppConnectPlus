# aasetup – VW-Fahrzeugmenü (CAR → Einstellungen) als eigene Android-Auto-App

HMI-Komponente der HMI-Erweiterung (`TestInterface-H29.319.115.jar`) für die AA-App **Fahrzeug-Einstellungen**
(AppConnect+ ab 1.0.48, eigener Eintrag im AA-Startbildschirm). Muster wie `aasound` (Sound-Menü).

## Weg

App `car <schlüssel> [wert]` → Tunnel → `/ramdisk/sdmods/aaapp/cmd.txt` → aaapp v6 → `aasetup.Component.command`
→ `ServiceRegister.triggerObserver(event, …)` → die VW-Targets (`HsmTargetCarOpenClose`, `HsmTargetCarMirror`,
`HsmTargetCarWipers`, `ASLCarLightHsmTarget`, OPS `StatePopupOff`, `HsmTargetCarAssistants`,
`ASLCarBordComputerHsmTarget`) machen die DSI-Aufrufe (DSICarComfort/-Light/-ParkingSystem/-Kombi) wie beim
Tippen im VW-Menü. aasetup ruft keine DSI-Methode selbst auf.

Werte: `/ramdisk/sdmods/aaapp/setup.txt`, nur solange die App in den letzten 30 s gefragt hat (`car get` alle 10 s):
`cs.<schlüssel>=<wert>`, `cs.<schlüssel>.a=0|1` (verfügbar), `cs.sia`/`cs.oil` (Serviceintervall), `cs.set`.
Ein Punkt erscheint nur, wenn `ASLCarContainer.functionExistent[funktions-id]` true ist (vom VW-Target
`HsmTargetCarViewOption` aus den BAP-ViewOptions der Steuergeräte), genau wie im VW-Menü.

## Punkte

| Schlüssel | VW-Menü | Art | Event | Anzeige |
|---|---|---|---|---|
| `light.sens` | Einschaltzeitpunkt (früh/mittel/spät) | 0..2 | 1073744880 | DP 10149 |
| `light.rain` | Automatisches Fahrlicht bei Regen | Schalter | 1073744879 | DP 10150 |
| `light.drl` | Tagfahrlicht | Schalter | 1073744877 | DP 10147 |
| `light.afs` | Dynamisches Kurvenlicht | Schalter | 1073744878 | DP 10148 |
| `light.mdf` | Light Assist | Schalter | 1073744883 | DP 10152 |
| `light.blink` | Komfortblinken | Schalter | 1073744873 | DP 10144 |
| `light.tourist` | Reiselicht | 0/1 | 1073744874 | DP 10145 |
| `light.instr` | Instrumenten-/Schalterbeleuchtung | 0..100 | 1073744881 | DP 10151 |
| `light.foot` | Fußraumbeleuchtung | 0..100 | 1073744888 | DP 10155 |
| `light.chome` / `light.lhome` | Coming / Leaving Home | 0..30 s, 5er | 1073744871 (P1 0/1) | Liste 10143 Zeile 0/1 |
| `sight.sync/lower/fold/heat/dim` | Spiegel | Schalter | 1073744925/26/27/30/31 | DP 10208/09/10/13/14 |
| `sight.rain` / `sight.rear` | Regensensor / Heckwischer | Schalter | 1073744928/29 | DP 10211/12 |
| `oc.comfort` | Komfortöffnung (alle/Fahrer/aus) | 0..2 | 1073744917 | DP 10199 |
| `oc.unlock` | Entriegeln (alle/Einzeltür/Seite) | 0..2 | 1073744918 | DP 10200 |
| `oc.autolock/autounlock/rain/winclose/interior` | Öffnen und Schließen | Schalter | 1073744919/20/24, 1073745184/85 | DP 10202/03/07/10589/10591 |
| `pdc.auto` | Einparkhilfe automatisch aktivieren | Schalter | 1073744896 | DP 10161 |
| `pdc.volf/freqf/volr/freqr` | Lautstärke/Klang vorn/hinten | 1..9 | 1073744898 (P0 Wert, P1 0..3) | Liste 10162 |
| `as.autohold` | Auto Hold (immer/nie/letzter) | 0..2 | 1073744948 | DP 10230 |
| `mfa.*` (14) | Multifunktionsanzeige-Inhalte | Schalter | 1073745192 (P0 Zeile 0..13) | Liste 10129 |
| `bc.reset1` / `bc.reset2` | Zurücksetzen Seit Start / Langzeit | Aktion | 1073744867 / 1073744868 | – |
| `reset.oil` | Ölwechsel-Service zurücksetzen (Rückfrage in der App) | Aktion | 1073744978 | – |
| `reset.factory` | Fahrzeug-Werkseinstellungen (nur Fahrzeug, Rückfrage) | Aktion, P0 0 | 1073744866 | – |
| `disp.bright` / `disp.daynight` | Radio-Helligkeit 0 (hell)..4, Tag/Nacht/Auto | 0..4 / 0..2 | 1073743164 / 1073743156 | DP 1605 / 1602 |
| `disp.prox` / `disp.clock` | Annäherungssensor, Uhr im Standby | Schalter | 1073743194 / 1073743198 | DP 1684 / 1693 |
| `time.h` `time.m` `date.d` `date.mo` `date.y` | Radio-Uhr/Datum, `car time.h 1` / `-1` | Schritt | INCREASE/DECREASE_* | DP 1640/1641/1598/1599/1600 |
| `time.src` `time.zone` `time.dst` `time.autodst` `time.fmt` `date.fmt` | Zeitquelle (0/2), Zeitzone 0..34, Sommerzeit, auto, 12/24 h, Datumsformat | s. RE-Doku | ASLSystemSetter | DP 1593/1594/1631/1648/1643/1601 |
| `unit.dist` `unit.speed` `unit.temp` `unit.vol` `unit.press` `unit.cons` | Einheiten | 0/1 bzw. Auswahl | ASLSystemSetter | DP 1584/1590/1592/1596/1588/1587 |

Radio-SETUP-Punkte (ab aasetup v2) erscheinen nur, wenn das Radio sie selbst als vorhanden führt
(Datapool `*_OPTION_AVAILABLE`); ausgegraut über `*_OPTION_ACCESSIBLE`. Details und Herleitung:
RE-Repo `docs/radio-hmi/vw-fahrzeugmenue.md` Abschnitt 6.

TOGGLE-Events kippen im VW-Target den zuletzt gemeldeten Zustand. aasetup sendet sie deshalb nur, wenn der
gelesene Wert vom gewünschten abweicht, und lehnt ab, solange der Wert unbekannt ist.

## Dateien und Schalter

- `mods/config/aasetup.cfg`: `on`, `set` (0 = nur anzeigen), `log`.
- Aus: `mods/config/schalter/HMI_OFF_aasetup.Component` (GEM-Seite *AA Fahrzeug-Einstellungen*), ab Neustart.
- Log: Zeilen `aasetup ...` im Log der HMI-Erweiterung.

## AP-Schutz

Keine Datei auf dem Radio wird verändert; die Komponente läuft im HMI-Jar der HMI-Erweiterung. Keiner der
11 geschützten Pfade wird berührt, `/extbin/apps/bin/AudioManager` und `/proc/boot/ConsoleManager` werden nicht angelegt.

Befund und Dekompilat: Reverse-Engineering-Repo `docs/radio-hmi/vw-fahrzeugmenue.md`, `research/hmi-car/`.
