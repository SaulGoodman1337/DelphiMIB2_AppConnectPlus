# Gesamtübersicht: Varianten, Patches, Befunde und wo sie liegen

Stand 02.12.2026 00:00 (MEZ). Firmware MST2_EU_VW_P0879D, Delphi MIB2 3Q0 035 874 C.
Diese Datei ist der Einstieg. Sie sagt, **was es gibt, was es tut und wo der Quelltext liegt**.
Details stehen in den verlinkten READMEs und Befund-Dokumenten.

> **Wichtig zum Repo-Stand:** Seit dem 30.11. wurde nichts mehr nach `main` gemergt. Die Arbeit
> liegt auf Thread-Branches `claude/project-thread-*`, teils mit offenem PR, teils ohne. Die
> Tabelle in Abschnitt 5 zeigt, welcher Branch was enthält. Wer etwas sucht, nimmt zuerst den
> dort genannten Branch.

## 1. Feste Regeln (gelten für jeden Patch)

* **AP-Schutz:** Die 11 vom VIP geprüften Dateien werden nie verändert (`/etc/rc`,
  `/etc/procman_core.cfg`, `/ffs/sbin/InstallationManager`, `/ffs/sbin/APUpdate`, `/ifs2/SWaP`,
  `/proc/boot/SystemManager`, `OnlineCoreServices.esd`, `OnlineServices.esd`, `runHMI.sh`; nie
  anlegen: `/extbin/apps/bin/AudioManager`, `/proc/boot/ConsoleManager`). Befund: PR #47,
  `docs/p0-ap-protection-audit.md`.
* Alle Mods laufen vom SD-Overlay (`delphi.sh` → `mods/boot.sh`) im RAM (`/ramdisk`).
  Die AndroidAuto-Variante wird über den Starter aus `mods/aa/AndroidAuto.RCnn` geladen.
* Mod-Code immer **ARM (`-marm`)**, nie Thumb; Toolchain ntoarmv7-gcc 4.4.2 aus dem QNX-6.5-SDK.
* Logs flach nach `<Karte>/mods/log/`, keine festen `/sdcN`-Pfade.
* Register-Lesen (Chip-ID, DCAN) nie im Boot-Pfad, nur manuell aus dem GEM.
* FAT ist case-insensitiv: kein Schalter darf wie ein `mods/`-Ordner heißen.

## 2. AndroidAuto-Varianten (RC)

Alle Varianten sind Laufzeit-Patches auf `AndroidAuto` (OEM-Binary, GAL-Lib 1.3). Basis seit
RC19 ist `AndroidAuto.RC19-ZeroCopy` (sha `379acb02…`). Binaries liegen **nicht** im Repo
(OEM-Code), nur Quellen, Patches, Build-Skripte, Emulator-Tests und SHA-256 im `manifest.json`.
Gerätestatus: **G** = am Radio gelaufen, **E** = nur Emulator/Prüfstand.

| RC | Name | Was neu ist | Status | Quelle im Repo |
|---|---|---|---|---|
| 6 | Base | 60 fps, RC5-Identität, 4 Credits | G | `release/rc6` (main) |
| 7–9 | delphi60fps, Config, Profiler | aa.cfg-Schalter, Profiler | G | nur Project Files `rc7`–`rc9` (Quellen in späteren RCs enthalten) |
| 10 | NavTrace | Navi-Trace Kanal 9 | G | `release/rc10-navtrace` (Branch `pdioed`) |
| 11–13 | PhoneTrace | Telefonstatus-Decoder | G | Branch `7bbi1s` (PR #41), `phone_trace.c` in allen späteren RCs |
| 14–16 | FastCopy / ARM | schnellere Bildkopie, copy=1..3, ARM-Schleife | G | `pipeline.c` in `release/rc22`ff. (Branch `2fj3kr`, PR #40) |
| 17 | Latency | vsync=0, 3 Puffer, Prio 21, Credits 4/8 | G, **stabil** | Branch `2fj3kr` |
| 18 | Stream | Videostrom-Analyse | G | Branch `2fj3kr` |
| 19 | ZeroCopy | copy=4 | G (Fahrabsturz #26 nicht mehr reproduziert, 01.12.) | Branch `2fj3kr` |
| 20 | Media | Titel/Interpret/Album/Cover vom Handy | G | `release/rc20-media` (Branch `czywk7`, PR #52) |
| 21 | NavRoute | Kanal-9-Fix, Navi unter 1.7 | G | `release/rc21-navroute` (`czywk7`/`xrcoa7`) |
| 22 | CrashLog | `crash.c`: sigaction über memset-GOT 0x17636c, libc memset 0x5c228 / sigaction 0x198ec → `crash.log` | G | `release/rc22-crashlog` |
| 23 | CfgHeap | aa.cfg ohne 1791-Byte-Grenze | G | `release/rc23-cfgheap` |
| 24 | FocusFix | kein Absturz beim Wechsel ins Radiomenü mit copy=4 | G | `release/rc24-focusfix` |
| 25 | RxPrio | feste SCHED_RR-Prio für Audio-/USB-Empfang | G | `release/rc25-rxprio` |
| 26 | AFocus | Audiofokus-Log, Verlust als transient | G | `release/rc26-afocus` |
| 27 | AFReply | Fokus-Anfrage sofort mit letztem VW-Gain beantworten | G | `release/rc27-afreply` |
| 28 | GPS | GPS-Logger: GOT 0x1763e8 reportLocationData, 0x17641c reportGpsSatelliteData; v2 loggt Sensor-Abos (P-Zeilen) | G | **`release/rc28-gps` (dieser Branch, neu)** |
| 29 | BT | BT-/Kanal-Logger: 7 GOT-Slots (BluetoothEndpoint 0x176190/0x176400/0x1763a4 …, onChannelOpened/Closed), 2 RW-vtable-Slots 0x175e18/0x175f08 → `bt.log` | G | **`release/rc29-bt` (neu)** |
| 30 | Nav | 0x8003–0x8005 roh als L-Zeilen, `aanav.cfg test=0` | G | **`release/rc30-nav` (neu)** |
| 31 | AA6 | `six.c`: Touch-Cancel (GOT 0x1761b0/0x17635c), AdditionalVideoConfig/Theme/Insets + Material You (lib-GOT MessageRouter::queueOutgoing lib+0x11b3cc), 48-kHz-Ansagen (Aufruf 0x11e8c4), BatteryStatus + ByeBye (0x1124e4), Sicherheitsnetz `aa6_sdr` | E (Test 02.12. abends) | `release/rc31-aa6` (Branch `xrcoa7`) |
| 32 | AA6R | + `radio.c` Stufe 1: Radio-Dienst anmelden, nur loggen (`radio=1`) | E | `release/rc32-aa6radio` (`xrcoa7`, `hxn2hf`) |
| 33 | AA6M | Fix: ChannelOpenResponse läuft über `ChannelManager::queueOutgoing` (lib-GOT 0x11b64c) → RC31/32 haben `aa6_sdr` nie gelöscht und nie ByeBye gesendet; + `carmedia.c` (`cmedia=1`, Dienst-Feld 16, nur Log) | E | `release/rc33-aa6m` (`xrcoa7`) |
| 34 | AA6R2 | `radio=2`: Radio-Dienst antwortet (Status, Senderliste aus `mods/aa/radio.txt`, Senderwahl → `/ramdisk/sdmods/aa_radio.req`); Neuanmeldung nach Receiver-Neubau; cmedia-vtable-Prüfung. Tuner schaltet über HMI-Brücke `aaradio` | E | `release/rc34-aa6r2` (`xrcoa7`) |
| 35 | AA6U | Video-Kanal-Wrapper (VideoSink-vtable lib 0x117358, Slot 7): Handy-Nachricht **0x8011** UpdateHuUiConfigRequest (731 Byte, jede Sitzung, von der 1.3-Lib verworfen) wird geloggt (`huui=1`), mit `huui=2` leer mit 0x8012 beantwortet; Sicherheitsmarke `/ramdisk/sdmods/aa6_huui` | E | `release/rc35-aa6u` (`xrcoa7`) |

SHA-256 der Binaries (RC31–RC35):

| Variante | Bytes | sha256 |
|---|---|---|
| RC31-AA6 | 523036 | `ad7c6cae46f6752739ac3143ffdb07d7d97641fc875d4f023fa7871a7344002b` |
| RC32-AA6R | 525244 | `5cfab2bec213b990db13afd0502039bb63b46be16d99cc99263d85d3e73b16f7` |
| RC33-AA6M | 528392 | `65990cd089ddf10c74bf3287f9af83485b82195845d2091551b69b0c2aac7235` |
| RC34-AA6R2 | – | `2d5b0ed16859eba47f7911f229958b7696a1810837e25d78cbc7ec5092312c40` |
| RC35-AA6U | – | `69f57217680a1bb26c16c33c629ca5f81daac9ef8aee20450a44208ded6e7451` |

**Doku-Lücke, bekannt:** Die READMEs von RC34 und RC35 (Project Files und Branch `xrcoa7`)
haben nur die neue Überschrift und darunter den RC33-Text; der eigene Abschnitt fehlt. Die
Beschreibung oben stammt aus Quelltext-Diff (`six.c` RC34→RC35) und Overlay-Changelog. Der
Owner-Thread (6.x-Funktionen) ist informiert.

Protokoll-Versionen: GAL-Lib 1.3 original; `.v6/.v61/.v62/.v7`-Libs vom Protokoll-Thread
(PR #43), `AA_PROTO=62` im GEM. 6.x schaltet nichts von selbst frei, jede Funktion ist ein
eigenes Modul (RC31 ff.). Feldnummern: `research/aa6-protocol/FIELDS.md`.

## 3. SD-Overlay, GEM-Menü und Zusatzpakete

| Komponente | Was | Status | Quelle |
|---|---|---|---|
| SD-Overlay (`boot.sh`, Starter v8) | lädt Varianten, aa.cfg, Logger, HMI-Erweiterung | G | Branch `w0nksa` (PR #46), Changelog `docs/changelog/sd-overlay-CHANGELOG.txt` |
| GEM-Menü AA-Mods | Variante, aa.cfg, Schalter, Logs, Protokoll, Seite „AA 6.x", Selbst-Update per awk-Hash | G | Branch `7yp1xk`, Befund `docs/findings/GEM-Menue-Befund.md`, `claude/menu-catalog` |
| BT_PERSIST (`btpers.sh`) | PersShell -f nach Boot/AA-Sitzung/alle 10 min gegen Kopplungsverlust; Diagnose pers-ram/pers-bkup | G, Wirkung offen (rc=255) | Branch `77i7rb`, `7yp1xk` |
| PAN-Patch (pspatch) | P1 geht, P2 vom BT-Server immer abgelehnt; v2 als Debug-Breakpoint, `pan_patch=0` | G, wirkungslos auf P0879D | Branch `77i7rb`/`9td22t` |
| HMI-Erweiterung (TestInterface-Jar) | aacar, aanav, aakeys, aaapp, aabatt, aaradio | G | Branch `czywk7` (ein gemeinsames Jar!), PR #52/#53/#64/#65 |
| aacar (MFA-Fahrzeugwerte) | Logger + MFA-Seite, {limit}, {limapp}, {aabatt} | G | `czywk7`, `n7xiz0`, `ihkvyy` |
| AA-Fahrzeug-App | APK + aaappd + hmi-ext aaapp | G | Branch `9td22t` (PR #56) |
| CarPlay CP1 | 60 fps, vsync 0, 3 Puffer, Prio 21 | G | Branch `x1tndg` (PR #55, in `w0nksa`) |
| Full-Backup | GEM-Seite Backup, mibdump | E | Branch `zfyf7c` (PR #59, in `w0nksa`) |
| Dropbear-SSH über WLAN | flüchtig vom SD | G | Branch `9qwzu4` (PR #45), `docs/findings/SSH-WLAN-Befund.md` |
| WLAN ohne Zündung (#49) | Klemme-S-Modus, ungetestet | E | Branch `9qwzu4` |
| hmilat (#30) | Touch-Latenz-Messung | G | Branch `ltr83q` |
| chipid / dcan2read | nur manuell im GEM | G (01.12.) | `tools/dcan2read` (dieser Branch, v2) |

Aktuelle SD-Pakete: `/mnt/project-files/sd-overlay/` (gesamttest, rc17-stable, rc22-crashlog,
eingefrorenes BACKUP `mib2-sd-image-BACKUP-stabil-20261201.zip` sha `b6511ccd…`).

## 4. Befunde (Analyse, Dekompilation)

| Thema | Ergebnis | Dokument / Branch |
|---|---|---|
| AP-Schutz | CRC32 über 11 Dateien, VIP vergleicht nach jedem Boot | PR #47 |
| VIP-Firmware | statisch zerlegt; kein CAN-Tester; VIPCmd nur mit Debug-Eingang | PR #57 (`cua0gg`), PR #58 (`4dcusx`) |
| VIP-DCAN | Akzeptanzfilter, Empfangsobjekte, Dispatcher | `docs/reverse-engineering/VIP_CAN_FILTER_*` (main) |
| **DCAN-Live-Lesung 01.12.** | beide DCANs laufen, 500 kbit/s, fehlerfrei; MSGVAL-Teil des Logs ungültig (falsche Offsets); SoC DRA74x GP | **`docs/reverse-engineering/DCAN_LIVE_READ_2026-12-01.md` (neu)** |
| Codecs H.265/VP9/AV1 | Hardware nur H.264/MPEG-4; Software-Decode-Benchmark | PR #68 (`gmbgqk`) |
| Display/Helligkeit | VIP-Dimmkennlinie, HMI-Offset | PR #63 (`nfupia`) |
| Annäherungssensor | im AA-Protokoll nicht vorhanden | PR #62 (`xfopo8`) |
| Wireless AA | verworfen (kein RFCOMM, nur 2,4 GHz) | PR #51 (`662lhm`) |
| Telefonie ohne BT | aa-proxy-rs SCO-Brücke, pausiert | PR #54 (`epeisz`) |
| Android Automotive | nicht praktikabel | PR #66 (`q8ll9b`) |
| USB-WLAN MT7921AU | nicht machbar | PR #67 (`14gbgr`) |
| Private Apps | „Desktop Head Unit"-Kennung | PR #48 (`1ji8bl`) |
| AA-Tastatur | nur über dpi | Branch `brde42` |
| Skin/DPI | MCF-Extraktor | Branch `se8gys` |
| Tasten-Umbelegung | DSIKeyPanelListener / DSIProxy-Interceptor | Branch `48uzlx` (aakeys) |
| AA-Protokoll 1.6/1.7/6.x | Funktionsinventar | PR #43 (`l7zeg2`) |

## 5. Branch-Karte (Stand 01.12. 22:32 UTC)

| Branch | Inhalt | PR |
|---|---|---|
| `claude/project-thread-xrcoa7` | **alle RC-Quellen RC20–RC35** (`release/rc2x…rc35`) | **kein PR** |
| `claude/project-thread-hxn2hf` | RC32 (Stand vor RC33) | kein PR |
| `claude/project-thread-w0nksa` | SD-Overlay, gesamttest, CP1, Full-Backup | #46 |
| `claude/project-thread-7yp1xk` | GEM-Menü, BT_PERSIST, Overlay-Stand | kein PR |
| `claude/project-thread-77i7rb` | btpers, PAN | kein PR |
| `claude/project-thread-czywk7` | HMI-Jar (aacar/aanav/aakeys/aabatt/aaradio), RC20 | #52 (→ `2fj3kr`) |
| `claude/project-thread-n7xiz0`, `-ihkvyy` | aacar-Erweiterungen | in `czywk7` gemergt (#53, #64, #65) |
| `claude/project-thread-2fj3kr` | RC14–RC27, Codec-Forschung | #40 |
| `claude/project-thread-9td22t` | AA-Fahrzeug-App | #56 |
| `claude/project-thread-ha4e5o` | **diese Übersicht, RC28–RC30-Pakete, DCAN-Auswertung, dcan2read v2** | neu |

Empfehlung: Die PR-Kette sollte in dieser Reihenfolge nach `main`: #40 (`2fj3kr`) → #52
(`czywk7`) → `xrcoa7` (braucht noch einen PR) → #46 (`w0nksa`) → `7yp1xk`. Gemergt wird nur
nach Daniels Freigabe.

Alle offenen, zurückgestellten und verworfenen Themen: [`BACKLOG.md`](BACKLOG.md).
