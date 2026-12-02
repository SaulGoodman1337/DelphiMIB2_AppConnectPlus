# aa-proxy-rs: Befund aus Daniels Export (02.12.2026)

Thread „aa-proxy-Hacks ins Radio übernehmen“. Auftrag: alle Hacks, die aa-proxy-rs
per MITM am AA-Strom macht, auf die Radio-Seite (AndroidAuto-RC, `aa.cfg`) holen,
damit der Dongle auf reines Durchreichen (Passthrough) gehen kann.

## Was geliefert wurde

`aa-proxy-rs-1795962690697.tar.gz` (Download aus dem Web-Interface des Dongles):

| Datei | Inhalt |
|---|---|
| `aa-proxy-rs.log` | Log von aa-proxy-rs, nur die ersten ~47 s nach dem Booten, endet vor dem AA-Sitzungsstart |
| `messages` | BusyBox-syslog (Kernel, bluetoothd, hostapd, dnsmasq, swupdate) |

**Keine `config.toml` enthalten.** Das Archiv ist das Log-Paket, nicht der Config-Export.
Die Datei selbst liegt nicht im Repo (sie enthält MAC-Adressen und WLAN-Zugangsdaten).

## Was die Logs belegen

| Befund | Logzeile (gekürzt) | Bedeutung |
|---|---|---|
| Hardware AAWireless 1 (RV1109, Kernel 4.19.111) | `host device: AAWireless 1` | wie bekannt (`aawireless-7.1.2-fps-research.md`) |
| Build (vermutlich offiziell, kein Fork) | `build: 20261030_150516, git: 96ceaac-br#740b7f4` | `br#` = Buildroot-Hash. companion_bt und reverse bridge stehen auch upstream (`src/companion_bt.rs`, `mitm.rs`), Korrektur 02.12. 11:56 MEZ |
| **MITM aus** | `running in passthrough mode (MITM disabled in config)` (2x) | Dongle verändert keine AA-Nachricht |
| Config-Pfad | `config loaded from file: /etc/aa-proxy-rs/config.toml` | diese Datei wird gebraucht |
| SDR-Overrides | `SDR UI overrides: enabled file=/etc/aa-proxy-rs/sdr-ui-overrides.toml autocreate=true` | Änderungen an der ServiceDiscoveryResponse; wirken nur mit MITM, also aktuell **ohne Wirkung** |
| companion_bt | RFCOMM-Profil „AA Proxy Companion Control“, UUID `3f0d2c8e-7e7e-4f38-8c98-6a7a4d94c001`, Kanal 23, HMAC-Auth; SPP-Fallback Kanal 24 | Steuerkanal Handy↔Dongle über BT (Companion-App) |
| companion reverse bridge | `WS remote=<Handy>:9998 local=127.0.0.1:80`, SWUPDATE `:9997 -> :8080`, HTTP `:9999 -> :80` | Handy erreicht Web-UI/WebSocket des Dongles auch ohne direkte IP-Verbindung |
| bt-wireless-proxy / car-wifi-mitm | `PHONE TCP accepted on MD listener; commit barrier seq=1` | Startlogik (trotz Name kein AA-MITM, das bleibt aus) |
| WLAN | AP 10.0.0.1, DHCP 10.0.0.2–20, Handy 10.0.0.7 | Zugangsdaten stehen im Log, hier bewusst nicht wiedergegeben |
| USB-Start | erster Versuch `No USB accessory session available (gadget setup failed)`, nach ~47 s `accessory gadget bound (vid=18d1, pid=2d00)` | erster AOA-Anlauf scheitert, zweiter klappt. Auswirkung auf die Startzeit am Radio noch offen (Log endet hier) |

## Folgerung: Abgleich „im Dongle“ ↔ „im Radio“

Weil MITM aus ist, war in Daniels letzter guter Konfiguration **kein** Dongle-Hack aktiv.
Alle Einstellungen, die man typischerweise per aa-proxy-rs-MITM setzt, kommen schon heute vom Radio:

| Typische aa-proxy-rs-MITM-Option | Im Radio (RC42-AA6L, `aa.cfg`) | Status |
|---|---|---|
| DPI-Override | `dpi=110` (RC8+) | drin |
| Developer-Mode / Kennung „Desktop Head Unit“ | `make/model/hu_make/hu_model` (RC4+) | drin |
| Video 60 fps / FPS-Cap | `fps=60` (RC17+) | drin |
| Auflösung | `resolution=800x480` (Panel kann nur 800x480) | drin, nicht erweiterbar |
| Video-Credits / Unacked frames | `credits=4` | drin |
| Ping-Timeout (Funkaussetzer des Dongles) | `ping_to=8000` (RC37) | drin |
| Fahrzeugname | `car_name=Golf` (RC37) | drin |
| Kraftstoffart (EV/fuel) | `fuel=3` Diesel (RC37) | drin; EV-Akku-Daten entfallen (Diesel) |
| Sensoren GPS/Kompass/Fahrzeug | `gps`, `gps_rate`, `gps_lead`, `compass`, `car` (RC38–RC41) | drin |
| Theme/Insets/UI | `ui`, `ui_theme`, `ui_hide`, `myou`, `ui_upd` (RC31, RC39) | drin |
| Audio (Ansagen 48 kHz) | `guid48=1` (RC31) | drin |
| Remove-Tap-Restriction / Video in Fahrt | nicht im Radio | **offen**: hängt an der Fahrzustands-Meldung (Driving Status) ans Handy; erst nach Lesen der config.toml entscheiden, ob Daniel das überhaupt nutzte |
| Senderate/Bitrate am Dongle | nicht relevant | Passthrough reicht die Videodaten 1:1 durch |

Ergebnis: **Für Passthrough muss nichts portiert werden, Daniel fährt bereits Passthrough.**
Ein RC43 nur für die Übernahme ist nicht nötig. Endgültig erst, wenn `config.toml` vorliegt
(dort könnten Optionen außerhalb von MITM stehen, z. B. Bluetooth/Telefonie).

## Auswirkung auf den App→Radio-Link (RC42 `link=1`, PR #74)

Der WASM-Hook `mib2link` braucht `mitm=true` (siehe `aa-link-app-radio.md`). Mit der
exportierten Config (MITM aus) kommt beim Radio nichts an, `aalink.log` bleibt leer.
Im Passthrough ist der AA-Strom Ende-zu-Ende TLS zwischen Handy und Radio; der Dongle
kann nichts einschleusen. Handy→Dongle ist offen (companion_bt, reverse bridge), es fehlt
Dongle→Radio. Bekannte Alternativen sind verworfen (PAN, RFCOMM, Radio-WLAN nur 2,4 GHz).

Korrektur durch den Thread „Tempolimit per Handy-App in die MFA“ (02.12., 10:41 MEZ),
statisch belegt in `libautoreceiver.so.1` (v62, `decodeFrame` byteidentisch zu v6):
TLS gilt im AA-Protokoll **je Frame** (Flag 0x08), der Frame-Kopf ist immer Klartext.
`ChannelManager::decodeFrame` (0x724b0) entschlüsselt nur bei gesetztem SslWrapper **und**
Flag 0x08 (`tst r2,#8` bei 0x726a0). `ChannelManager::checkFragment` (0x73bc0) lässt
unverschlüsselte Frames genau auf Kanal 0 zu (andere Kanäle -3). Ein Klartext-Frame
Kanal 0, Typ 0x4D32, Flags 0x03 erreicht also auch ohne MITM `six_route` → RC42 `link.c`,
**ohne Änderung am Radio**.

Am Dongle zerlegt aa-proxy-rs auch im Passthrough in ganze Frames; es fehlt ein kleiner
Dongle-Patch, der ein WebSocket-Ereignis als Klartext-Frame in die Sendeschlange Richtung HU
legt (nicht während eine mehrteilige Kanal-0-Nachricht offen ist). WASM-Hooks laufen im
Passthrough nicht, deshalb ein nativer Patch. Doku: `aa-link-app-radio.md` Abschnitte 6a/6a.1
(Branch `claude/project-thread-9u1xjz`, PR #74), Issue #75.

Entscheidung:
- **MITM darf dauerhaft aus**, sobald der Dongle-Patch gebaut und auf Daniels Build geflasht ist.
- Bis dahin `mitm=true` nur für den Link-Test (ohne dpi-/SDR-Overrides, nur als Träger des Hooks).
- Daniels Build (`96ceaac-br#740b7f4`) ist vermutlich ein offizieller upstream-Build; der Patch
  wird gegen upstream aa-proxy-rs `96ceaac` gebaut. Upstream main geprüft: im Passthrough sendet
  nichts Richtung HU (alle `hu_tx`-Stellen im MITM-Teil), also ohne MITM nur der Klartext-Patch
  (`aa-link-app-radio.md` Abschnitt 6a.2). Die companion reverse bridge (Handy → Dongle-Port 80) liefert den Weg
  Handy→Dongle bereits.
- USB-Composite-Gadget: verworfen (QNX-Treiber nötig, zu riskant).

## Von Daniel noch benötigt

1. `/etc/aa-proxy-rs/config.toml` (Web-Interface `http://10.0.0.1` → Einstellungen, oder per
   SSH: `cat /etc/aa-proxy-rs/config.toml`). Passwörter/WLAN-Schlüssel werden nie committet.
2. `/etc/aa-proxy-rs/sdr-ui-overrides.toml`.
3. Ein Log, das eine ganze AA-Sitzung umfasst.
4. Ob MITM schon einmal an war und ob es dabei Probleme gab (Ruckeln, Last).
5. (entfällt: Build ist vermutlich offizieller upstream-Stand `96ceaac`)
