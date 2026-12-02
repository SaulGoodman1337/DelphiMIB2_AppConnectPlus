# Backlog: alle Themen des Projekts

Stand 02.12.2026, 23:59 (MEZ). **Feste Regel (Daniel, 02.12.):** Alles wird im Repo dokumentiert,
damit nichts verloren geht. Jedes neue Thema, jeder Statuswechsel und jede Entscheidung kommt
hier in dieselbe Zeile. Einstieg für Varianten und Branches: [`OVERVIEW.md`](OVERVIEW.md).

Status: **läuft** · **wartet auf Test** (Daniel am Radio) · **zurückgestellt** (bis Datum) ·
**verworfen** · **erledigt**. Nummern mit # sind GitHub-Issues/PRs im **alten** Repo
`SaulGoodman1337/Mib2DelphiAppconnect60fpsmod` (bis 02.12.2026). Seit dem Umzug ist
`SaulGoodman1337/DelphiMIB2_AppConnectPlus` das einzige Repo ([`umzug/UMZUG.md`](umzug/UMZUG.md)).

## A. Android Auto: Stabilität und Leistung

| Thema | Status | Verweis | Nächster Schritt |
|---|---|---|---|
| 60 fps, vsync 0, 3 Puffer, Prio 21 (RC17) | erledigt | #29, RC17 | Basis aller Varianten |
| Zero-Copy copy=4, Absturz bei Navigation (#26) | wartet auf Test | #26, RC19/RC24 | Fahrt 01.12. 12 min stabil; bleibt laut Daniel im Test-Image aktiv. Weitere Fahrten mit crash.log beobachten, dann #26 schließen |
| Touch-Latenz im VW-Menü bei AA im Hintergrund | läuft | #30, Thread „Touch-Latenz", hmilat-Fix 7a6911a | hmilat-Daten aus der nächsten Fahrt lesen (bisher keine Messwerte) |
| CPU-Kern-Aufteilung (AA auf einem A15, HMI+Touch auf dem anderen, schaltbar) | gebaut in RC45-AA6P (cpu=1/2 in aa.cfg und Menü, AA-Seite im Binary, HMI-Seite mods/cpupin), am Gerät ungetestet | #32, Thread „Testkarte für morgen gegenprüfen", release/rc45-aa6p, features/cpupin | Ins gesamttest (boot.sh ruft cpupin.sh), dann mit HMI_LAT messen |
| Ton-Lag beim AA-Start und Navi-Start (Verdacht langsame SD-Karte) | Ursache begründet: Logger schrieben synchron aus den AA-Threads auf die Karte. RC45 logbuf=1 (RAM-Puffer + Schreib-Thread), Messung logio.log | docs/rc45-ton-lag-kerne-kartenwechsel.md, release/rc45-aa6p | Fahrt mit RC45, logio.log max_us auswerten; hmi-ext-Logger entkoppelt (0d4475c auf `n7xiz0`: aahmi-Schreib-Thread 2 s/8 KiB, aacar.log gesammelt 5 s/16 KiB, log_ms 10000). Offen: Shell-Logger |
| Kartenwechsel im Betrieb, leere Karte über die App bespielen | geklärt: Upload geht, Aktivierung nur wenn die App delphi.sh in die Kartenwurzel schreibt; FAT32 nötig | docs/rc45-ton-lag-kerne-kartenwechsel.md Abschnitt 4 | App-Änderung im Tempolimit-Thread, Gerätetest |
| Absturz 19:04 (RC28 + 6.2 + afocus=2) | erledigt (Ursache afocus=2) | RC26 | afocus=2 nicht mehr verwenden |
| Codecs H.265/VP9/AV1 | wartet auf Test | #27, PR #68, `tools/vbench` | vbench.log im Stand (Motor aus) vom Radio holen; danach Codec-Probe |
| Audio-/Video-Sync | zurückgestellt (ohne Datum) | #33 | – |
| Audioqualität AA (Ansagen 48 kHz, Medien) | läuft | RC31 `guid48`, **Auftrag 01.12. offen** | Nach Fahrt 02.12. bewerten: Ansagen hörbar besser? Medien-Rate/Bitrate prüfen |
| Logs der übrigen Funktionen auswerten (gps, bt, media, nav, cmedia, radio, aa6, btpers, crash) | läuft, **Auftrag 01.12. liegengeblieben** | `/mnt/project-files/sd-write/logs-*` | Logs der Fahrt 02.12. vollständig auswerten und Befund je Log hier eintragen |

## B. Android Auto: Funktionen und Protokoll 6.x

| Thema | Status | Verweis | Nächster Schritt |
|---|---|---|---|
| Protokoll 1.7 / 6.2 (Libs .v61/.v62, `AA_PROTO=62`) | erledigt | #37, PR #43 | – |
| 6.x-Module RC31–RC38 (Touch-Cancel, Insets/Theme, Material You, 48 kHz, Akku, ByeBye, Radio, Car-Media, 0x8011) | wartet auf Test | PR #70, Branch `xrcoa7`, Thread „Testkarte für morgen gegenprüfen" | Fahrt-Logs 02.12. (aatrace, aa6, radio, cmedia) auswerten |
| Volles AA-6.x-Feature-Set (Daniel 02.12. 09:59, ersetzt die Wunschliste von 07:11) | läuft | `docs-aa6/aa6-roadmap-vollausbau.md` (Branch `xrcoa7`), Thread „Testkarte für morgen gegenprüfen" | RC38 auf die Karte, Fahrt-Trace auswerten, dann RC39 |
| RC37 | gebaut | Branch `xrcoa7` | CAN_PLAY_NATIVE_MEDIA_DURING_VR (Wunsch 4) |
| RC38-AA6G | wartet auf Test | `/mnt/project-files/sd-write/20261202-0811` | GPS-Rate, Vorhalt, Navi-Taste |
| RC39: Stufe 1 komplett | geplant | Roadmap Stufe 1 | ui_hide (Uhr/Signal/Akku, Schalter), Ränder/Theme sichtbar (13), UpdateUiConfigRequest 0x8009, CallAvailabilityStatus (24), ServiceDiscoveryUpdate (26), Diagnose-Klartext (0x800B/0x8013/0x8015), **Kompass** aus GPS-Kurs, Audio-Geräte-Logger (/dev/snd) |
| RC40: Sensoren aus der HMI-Erweiterung | läuft (Radio-Seite fertig) | Jar-Seite: aacar `feed`, cfc83b0 auf `n7xiz0` | aacar schreibt jede Sekunde `/ramdisk/sdmods/aa_car` (pbrake, range_km, temp_c10, light, odo_km falls abonniert; rpm/steer_deg10/wheel_* nur bei ViewOption normal). fuel_pct und Türen liefert DSI auf dem Radio nicht. Offen: RC40-Blob im AndroidAuto, Test |
| RC41/RC42: neue Kanäle | geplant | Roadmap Stufe 3 | Benachrichtigungen in der MFA (13), Playlist in der MFA per Lenkrad (11), InputFeedback-Piep 0x8004 |
| RC43+: Audio | geplant | Roadmap Stufe 4 | Systemtöne in den Ansage-Strom mischen (Weg A), Telefonie-Kanal über AA; kein neuer AudioManager (AP-Schutz) |
| aa-proxy-Übernahme | wartet auf Daniel | Roadmap Stufe 5, [`analysis/aa-proxy-export-befund.md`](analysis/aa-proxy-export-befund.md), Thread „aa-proxy-Hacks ins Radio übernehmen“ | Export 02.12. = nur Logs: Dongle läuft **schon im Passthrough** (MITM aus), alle Hacks kommen bereits vom Radio, kein RC43 nötig. App-Link ohne MITM per Klartext-Frame auf Kanal 0 möglich (Dongle-Patch, #75). Offen: `config.toml` + `sdr-ui-overrides.toml` von Daniel, dann Restabgleich (Tap-Restriction, übrige Optionen) |
| Anzeigename „Golf" (16), Ping/Timeout für aa-proxy (17) | geplant | Wunschliste 07:11 | kleine Dienstlisten-Punkte, mit RC39 |
| Hart unmöglich: >800×480/Hochformat, H.265/VP9/AV1 in Hardware, Kombi als Display, Touchpad, Wireless AA direkt, AP-Dateien/AudioManager | verworfen | Roadmap Abschnitt 3 | – |
| Radio in AA (Senderliste, Senderwahl → VW-Tuner über aaradio) | wartet auf Test | RC34, HMI-Jar czywk7 d04fb35 | radio.log: öffnet das Handy den Kanal? Bisher keine Nachrichten vom Handy |
| USB/SD-Medien in AA | läuft | RC33 `cmedia=1` (nur Mitschnitt) | Nachrichten aus cmedia.log, dann Antworten bauen |
| Telefonie über AA-Protokoll (Telephony-Sink + AA-Mikrofon) | wartet auf Test | aa6-wishlist, Testoption Standard AUS | aatrace.log vom Testtelefonat 02.12. lesen |
| Navigation im Kombi (AA-Pfeile, Entfernung) | wartet auf Test | #5, PR #42, RC30, aanav | dir_cw=0 Standard (39b44b8). Kreisel ohne Winkel: Ausfahrt*90 (19dac6e). Test `leave=1`: nach Zielende 2 s Navi aus, damit das Kombi die Navi-Seite verlässt (06c53fd). Daniel: wohin springt das Kombi? |
| Titel/Interpret/Cover in der VW-Anzeige | erledigt (Titel/Album/Interpret in MFA) | #4, #9, PR #52 | Cover im Radio-Display offen |
| Phone Status | erledigt (Decoder/Trace) | #10, PR #41 | – |
| Media Browser | offen | #11 | Teil von Wunsch 2 |
| Benachrichtigungen | offen | #15 | Teil von Wunsch 1 |
| Dynamische DPI/Insets/Themes | läuft | #12, RC31 `ui=` | Wunsch 13 |
| Zusätzliche Displays / Cluster-Projektion | zurückgestellt | #13 | Kombi ist analog mit MFA, nur Text |
| Native LocalMedia | offen | #36 | über cmedia |
| Autostart / Cold-Boot-Autoconnect | wartet | #2 | intermittierend, keine neuen Daten |
| Private Apps (DHU-Kennung) | erledigt | PR #48 | – |
| AA-Tastaturgröße | verworfen (nur über dpi) | Branch `brde42` | – |
| Annäherungssensor | verworfen (nicht im Protokoll) | PR #62 | – |
| Wireless AA nativ | verworfen 30.11. | PR #51, PR #71 | aa-proxy bleibt |

## C. MFA, Fahrzeugwerte, HMI-Erweiterung

| Thema | Status | Verweis | Nächster Schritt |
|---|---|---|---|
| Fahrzeugwerte in der MFA (aacar, Ladedruck usw.) | erledigt | PR #53 | Werteliste im Kombi-Telefonmenü „Calls“ (flach, Temperaturen oben); Telefon-Startseite ÖL/DSG (`phone_dev`/`phone_net`). „Call failed“ beim Anwählen bleibt (stiller Abbruch vom Classifier blockiert, Diff in `/mnt/project-files/aacar/phone-list/`) |
| Tempolimit in der MFA per OSM und eigener Android-App | läuft | PR #64, #65, PR #56, Thread „Tempolimit per Handy-App in die MFA" | **Radio-Seite fertig** (`{limapp}` aus `limit.txt`). Offen: App ↔ Radio-Verbindung, Test auf der Fahrt |
| Kommunikation Android-App ↔ Radio | erledigt für die App: nur noch Dongle-Tunnel (aaappd/BT-PAN/WLAN entfernt, App 1.0 und Karte), Verbindung nur bei aktivem AA, Dongle-Suche automatisch | [`app/appconnect-plus.md`](app/appconnect-plus.md) Abschnitt 2, Thread „Android-App modernisieren mit AA-Dashboard“ | Gerätetest mit AppConnect+ 1.0; Passthrough ohne MITM bleibt #75 |
| AppConnect+ 1.0 (Nachfolger AA-Fahrzeug 0.9.4): Kotlin/Compose-UI, Flash als Vordergrund-Dienst mit %-Benachrichtigung, SD-Pakete + App-Update aus Releases, AA-App modernisiert, zweite AA-App „AC+ Dashboard“ mit animierten Instrumenten, cfg-Editor, OBDLink MX+ mit eigenen Befehlen | gebaut, wartet auf Test | [`app/appconnect-plus.md`](app/appconnect-plus.md), `app/android`, Workflow `app-apk.yml` (Release `app-v<VERSION>`), Thread „Android-App modernisieren mit AA-Dashboard“ | Prüfplan Abschnitt 8 am Auto; offen: Dashboard als Navigations-App am Gerät, VW-spezifische UDS-Kennungen aus der Fahrzeugforschung als OBD-Befehle |
| Tempolimit als VZE-Schild in der MFA | Bewertung fertig, wartet auf Daniel (Stufe 0: Auto-Scan 17/19, PR-Nummern, Weg-Entscheidung) | docs/analysis/mfa-vze-schild-wege-stufenplan.md, docs/analysis/mfa-tempolimit-schild-befund.md, Thread „Tempolimit als Schild im Kombi zeigen“ | Vom Radio und über die OBD-Buchse allein nicht machbar (Diagnose-CAN wird nicht zum Kombi geroutet). Empfohlen Weg K: ESP32-Kamera-Emulator am Kombi-Bus, Limit per BLE aus der App, ca. 150–300 €. Fallback Weg E: Original-VZE-Kamera nachrüsten (500–1500 €). Vor dem Bau: Kombi-Probe per Codierung (Stufe 1) und Mitschnitt einer VZE-Kamera (Stufe 2), weil VZE-Botschaft/BAP nicht öffentlich dokumentiert ist |
| Handy-Akku in der MFA | erledigt (wartet auf Test) | aacar `{aabatt}` | – |
| Tasten-Umbelegung (Lenkrad) | erledigt (aakeys v3) | Branch `48uzlx` | – |
| Radio-Neustart aus der Shell | wartet auf Test | hmi-ext aareboot | reboot.log prüfen |
| DCAN direkt (Fahrzeugdaten vom Radio aus) | verworfen | `reverse-engineering/DCAN_LIVE_READ_2026-12-01.md` | VIP besitzt die DCANs; Fahrzeugwerte nur über DSI |
| Golf-7-AID-Kombi statt analog | Idee | – | braucht Codierung/Verkabelung, nur auf Wunsch |

## D. Bluetooth, WLAN, Netzwerk

| Thema | Status | Verweis | Nächster Schritt |
|---|---|---|---|
| Bluetooth-Kopplungsverlust nach Absturz | läuft (ungelöst) | bt-pairing-persistence, BT_PERSIST | `/persistence/pers_db.sql.gz` wird nie geschrieben; prüfen, ob die Sicherung beim Start zurückgespielt wird |
| WLAN-Passwort geht verloren (#50) | offen | #50 | vermutlich gleiche Ursache wie Kopplungsverlust |
| WLAN ohne Zündung (#49) | blockiert | #49, Branch `9qwzu4` | Code-Schreiben in PhoneServer scheitert (EFAULT); Weg über Debug-Breakpoint wie pspatch v2 |
| PAN (Bluetooth-Netz) | zurückgestellt | Branch `77i7rb`, `pan_patch=0` | P2 auf P0879D wirkungslos; erst nach Lösung der Kopplung |
| BT-Telefonie in Breitband (WBS/mSBC) | wartet auf Test | PR #73 | btaudio.log nach Testtelefonat lesen |
| SBC-Bitpool | verworfen (nur per Modul-Flash) | PR #73 | – |
| Telefonie über aa-proxy `bt_sco` | zurückgestellt bis ca. 15.12. | PR #54 | Test mit aa-proxy-rs-Config |
| aa-proxy-Config-Export | teilweise (Logs 02.12., keine config.toml) | [`analysis/aa-proxy-export-befund.md`](analysis/aa-proxy-export-befund.md) | Ping/Timeout ist im Radio (`ping_to=8000`, RC37). Daniel liefert `config.toml` nach |
| BT/WLAN-Modul-Flash, 5 GHz | zurückgestellt (Bastelprojekt, ca. 16.12.) | PR #72, PR #71 | Daniel besorgt A1A-Modul (C-Firmware). C300 nie auf 01B flashen |
| USB-WLAN-Stick MT7921AU | verworfen | PR #67 | – |
| SSH über WLAN (Dropbear) | erledigt am Hotspot | PR #45 | SSH über **Heim-WLAN** noch unbestätigt |

## E. Display, Bild, CarPlay

| Thema | Status | Verweis | Nächster Schritt |
|---|---|---|---|
| Display-Auflösung / 720p | verworfen (Panel 800×480) | `display/`, display-panel | ABT DUV610-Firmware nebenbei suchen |
| Display-Helligkeit / Tag-Nacht | Analyse fertig | PR #63 | auf Wunsch HMI-Offset-Patch |
| Skin/DPI des VW-HMI | Analyse | Branch `se8gys` | – |
| CarPlay CP1 (60 fps usw.) | wartet auf Test | PR #55 | Fahrt mit iPhone |
| CarPlay #17–#23, #35 (Audit, Autostart, Metadaten, Kombi, Display, Wireless, Cover) | offen, nicht begonnen | #17–#23, #35 | nach AA-Wunschliste |

## F. System, Werkzeuge, Doku

| Thema | Status | Verweis | Nächster Schritt |
|---|---|---|---|
| Umzug ins Repo DelphiMIB2_AppConnectPlus (alle Branches beider Repos + Projektdateien) | läuft | [`umzug/UMZUG.md`](umzug/UMZUG.md), [`umzug/HERKUNFT.tsv`](umzug/HERKUNFT.tsv), Thread „Projekt ins neue Repo umziehen“ | Daniel entscheidet: Repo privat oder öffentlich (bestimmt, ob Dekompilate/Firmware/Logs rein dürfen) und `main` anlegen. Danach Push, Releases (sd-, fw-, archive-), alte Repos nur noch Archiv |
| SD-Pakete als GitHub-Releases für die App | geplant | Konvention `sd-<name>-<datum>`, `Kanal: stabil\|test`, README Abschnitt Releases | erstes Release sd-gesamttest-rc45-20261202 nach dem Push |
| Aufgeräumte Ordnerstruktur auf der SD-Karte (bin/, logs/, config/) | geplant | Wunsch Daniel 02.12. 23:42, Thread „SD-Karten-Overlay beim Start prüfen“ | Struktur festlegen (docs/sd-karte-struktur.md); App-Pfade in AppConnect+ 1.0 angepasst (mods/config, mods/config/schalter, erkennt altes Layout) |
| AP-Schutz verstanden, nie berühren | erledigt | PR #47 | gilt für jeden Patch |
| SD-Overlay, gesamttest, GEM-Menü | läuft | PR #46, Branch `7yp1xk` | mit jeder neuen Variante aktualisieren |
| Full-Backup im GEM | wartet auf Test | PR #59 | GEM „Quellen, Größen anzeigen" zuerst |
| VIP-Firmware, Debug-Eingang | Analyse fertig | PR #57, #58, #60, #61 | nie theft_enable/dbg_lock |
| Android Automotive | verworfen | PR #66 | – |
| Repo-Doku nachziehen, Übersicht | erledigt | PR #69, `OVERVIEW.md`, dieses Backlog | Branch-Kette nach Freigabe nach `main` mergen |
| Funktionsatlas, Bibliotheken | offen | #6, #7 | – |
| Release-Kandidaten reproduzierbar | offen | #24 | nach Merge der Branches |
