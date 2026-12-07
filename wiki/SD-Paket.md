# SD-Karten-Paket

Quelle: `sd-karte/`. Alles läuft aus RAM oder aus Nicht-AP-Dateien; die AP-geprüften Dateien (Liste in `AGENTS.md`) werden nie geändert oder überlagert.

### Aufbau auf der Karte
```
delphi.sh              Autostart des Radios (Wurzel, v2 mit App-Flash und Rückfall)
VERSION.txt            Paketstand SD-<n> und AA-Variante (die App zeigt beides an, siehe Releases)
LIESMICH.txt           Aufbau und Bedienung
CHANGELOG.txt          alle Änderungen
mods/boot.sh           Startskript, ruft delphi.sh auf
mods/bin/              Programme
mods/config/           Einstellungen (aa.cfg, aacar.cfg, aanav.cfg, aakeys.cfg, aaapp.cfg, cp.cfg, rvcdyn.cfg, radio.txt)
mods/config/schalter/  Schalter: leere Datei = an, Datei löschen = aus
mods/log/              alle Logs (der App-Export nimmt den Ordner mit)
```
Programme in `mods/bin/`: `aa` (AndroidAuto-Varianten), `starter`, `cp` (CarPlay), `hmi-ext`, `menu` (GEM), `ssh`, `backup`, `btaudio`, `btpers`, `cpupin`, `diaglog`, `hmilat`, `nettest`, `reboot`, `rvcdyn`, `therm`, `wlan`, `wlanign`, `aaapp`.

### Schalter (`mods/config/schalter/`)
| Schalter | Wirkung |
|---|---|
| `AA_RC57`, `AA_RC58` | wählt die AndroidAuto-Variante, die höchste Nummer gewinnt (RC58 Standard, RC57 Rückfall) |
| `AA_PROTO` | AA-Protokollstufe (gepatchte Bibliothek im RAM) |
| `ENABLE_AA`, `ENABLE_AAAPP`, `ENABLE_CP` | Android-Auto-Mods, Handy-App-Komponente, CarPlay-Mods |
| `INSTALL_STARTER`, `INSTALL_CP_STARTER`, `INSTALL_MENU`, `INSTALL_HMI_EXT` | Starter, CarPlay-Starter, GEM-Menü, HMI-Erweiterung beim Start installieren |
| `WLAN_DIREKT`, `WLAN_NO_IGNITION` | WLAN-Direktverbindung zur App, WLAN ohne Zündung |
| `BT_PERSIST` | Bluetooth-Kopplung und WLAN-Netze sichern |
| `NET_TEST`, `THERM_LOG`, `DIAG`, `DUMPER`, `WATCH`, `HKP_HILFE` | Messung und Diagnose |
| `ENABLE_SSH`, `HIDE_STATUS`, `AUTO_REBOOT` | SSH, Statusanzeige verbergen, automatischer Neustart |
| `HMI_NO_AUTOUPDATE` | schaltet die automatische Aktualisierung der HMI-Erweiterung ab |
| `HMI_OFF_<Komponente>` | einzelne HMI-Komponente abschalten |

### GEM-Menü „AA-Mods“
Im Green Engineering Menu: MENU etwa 10 s halten → „AA-Mods“. Die Seiten haben höchstens etwa zehn Einträge und werden beim Start neu erzeugt. Per SSH entspricht dem `menu.sh <befehl>`:
- AA-Variante wählen, Werte setzen (Bild, DPI, Pixel-Seitenverhältnis, Tastatur-Voreinstellung, Ton, Logger), Standardwerte, Ident (Google/VW), Protokollstufe.
- Kombi: `nav` (Pfeiltest, Richtung spiegeln, Entfernung herunterzählen, Kreisverkehr, Ziel), `car` (MFA-Seiten, Testbild, Werteliste im Telefonmenü).
- Tasten: Umbelegung an/aus, einzelne Regeln, langer Druck = Original, Logger.
- CarPlay: Einstellungen, Starter, Neustart.
- Telefon: btaudio-Monitor, Telefon-Trace sichern.
- Netz und Wartung: WLAN-Adressen, SSH, WLAN ohne Zündung, nettest, therm, Backup (`fs0`, `voll`), Reboot, Android Auto neu starten, Rückfahrlinien (rvc), Log anzeigen.

### Logger
Alle Logger schreiben direkt auf die Karte nach `mods/log/`, gepuffert (`logbuf=1`, Ring und Schreib-Thread, `logio.log` misst die Karte). Wichtige Dateien:
`boot.log`, `menu.log`, `crash.log`, `aa6.log`, `aalink.log`, `nav.log`, `phone.log`, `media.log`, `bt.log`, `gps.log`, `profile.log`, `jitter.log`, `vim.log`, `aacar.log`, `aakeys.log`, `btaudio.log`, `therm.log`, `logio.log`, dazu `btdts/` (Telefon-Trace).

### Die wichtigsten Einstellungen (`aa.cfg`)
`dpi`, `par`, `fps`, `resolution`, `copy`, `vsync`, `buffers`, `prio`, `rxprio` (Video und Leistung); `vim` (Video während der Fahrt); `guidduck` (Navi-Ansage ducken); `radio` (AA-Radio-Stufe); `car`, `fuel`, `gps`, `gps_rate`, `gps_lead`, `nav_back`, `compass`, `call_avail`, `bye` (Fahrzeug-, GPS- und Telefon-Daten); `ui`, `ui_hide`, `myou`, `guid48` (6.x-Funktionen); `link` (Kanal zur App); `cpu` (Kern-Aufteilung); `jitter`, `pace` (Ruckel-Messung). Die Datei ist kommentiert und über GEM oder App editierbar.

---
