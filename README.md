# DelphiMIB2 AppConnect+

Mods für das VW-Radio **MIB2 STD Delphi 08xx** (3Q0 035 874 C, Firmware MST2_EU_VW_P0879D, HMI H29.319.115, QNX 6.5 auf ARMv7):
Android Auto mit 60 fps und AA-6.x-Funktionen, CarPlay, Erweiterungen der VW-HMI (Fahrzeugwerte und Tempolimit in der MFA,
Tastenbelegung, Menüs), Diagnose-Logger, die Android-App „AA-Fahrzeug“ und alle Analysen der Firmware.

Seit 02.12.2026 ist dieses Repo die **einzige Quelle** des Projekts. Es ersetzt
`SaulGoodman1337/Mib2DelphiAppconnect60fpsmod` (alle 47 Branches) und `SaulGoodman1337/mib2patch` (alle 8 Branches)
und enthält zusätzlich die Quelltexte, die bisher nur in den Projektdateien lagen. Wie und nach welcher Regel
zusammengeführt wurde: [`docs/umzug/UMZUG.md`](docs/umzug/UMZUG.md).

## Einstieg

| Was | Wo |
|---|---|
| Backlog: jedes Thema mit Status und nächstem Schritt | [`docs/BACKLOG.md`](docs/BACKLOG.md) |
| Gesamtübersicht aller RC-Varianten, Hooks, Befunde | [`docs/OVERVIEW.md`](docs/OVERVIEW.md) |
| Arbeitsregeln, **AP-Schutz-Liste** | [`AGENTS.md`](AGENTS.md) |
| Aktuelles SD-Karten-Paket | Releases mit Tag `sd-…` (siehe unten) |

## Struktur

```
app/android/        Android-App „AA-Fahrzeug“ (Gradle). Baut per GitHub Actions, Releases app-v<version>
features/           Radio-Funktionen als Quelltext + SD-Teil, je Ordner eine Funktion
                    (aa-hmi-ext = Java-Erweiterung der VW-HMI: aacar, aanav, aakeys, aareboot;
                     aa-link = App<->Radio-Kanal + Dongle-Hook; dcan2; bt-audio; bt-persist; cpupin; …)
release/rcNN-*/     RC-Linie des AndroidAuto-Patches (C-Quellen des Blobs, Build-Skripte, Emulatoren, aa.cfg).
                    Aktuell: rc45-aa6p. Die gebauten Binaries stecken im SD-Paket-Release.
release/sd-overlay/ Quelle des SD-Karten-Images (delphi.sh, boot.sh, Menü, Logger, CHANGELOG)
release/…           weitere Pakete (aa-carapp, aa-link, cp1-video, hmilat, sd-image-fahrt-20261202)
hmi-java/           ehemals mib2patch: ProjectionKeys/AppConnect-Java (Quellen, Build-Tools, Doku, Bytecode-Analysen)
research/           Dekompilierung und Protokollanalyse (androidauto-oem mit Ghidra-Export, aa6-protocol, video-codecs)
docs/               alle Befunde, Auswertungen, Analysen (docs/analysis), Archiv
logs/               ausgewertete Fahrt- und Testlogs
tools/              Analyse- und Build-Werkzeuge (QNX-SDK, Trace-Auswertung, vbench, …)
profiler/           Mess-Header für die Blob-Builds
firmware/           Index der Firmware-, ODX- und Flashdateien (liegen als Release-Assets, nicht im Git)
```

Unterordner `projektdateien/` enthalten Arbeitsstände, die bisher nur im Projektordner lagen (Diffs, Configs, Manifeste).

## Releases

| Tag-Präfix | Inhalt | Wer nutzt es |
|---|---|---|
| `sd-<name>-<datum>` | SD-Karten-Paket als `.zip` im Kartenformat (`delphi.sh`, `mods/` im Wurzelverzeichnis). Release-Text enthält `Kanal: stabil` oder `Kanal: test` | die App listet alle `sd-*`, neueste zuerst, und spielt das ZIP direkt aufs Radio |
| `app-v<version>` | APK der App | Installation am Handy |
| `fw-<name>` | Firmware, ODX, Flashdateien, VW-Jars | Analyse, nicht für die App |
| `archive-<name>` | Alte SD-Images, alte APKs, Binaries aus den Projektdateien, Git-Bundles der alten Repos (komplette Historie aller Branches) | Nachvollziehbarkeit |

## Feste Regeln (Kurzfassung, vollständig in AGENTS.md)

- Alles wird hier dokumentiert und committet: jede Dekompilierung, jeder Patch, jeder Befund, jede Entscheidung. Offene und zurückgestellte Themen stehen in `docs/BACKLOG.md`.
- AP-Schutz nie auslösen: die 11 Pfade in AGENTS.md nie ändern oder überlagern.
- Patches als installierbare SD-Karten-Pakete; neue Funktionen im gesamttest standardmäßig an und im GEM-Menü schaltbar; Logs direkt auf die SD-Karte.
- Keine Secrets (aa-proxy-Export, Schlüssel, Tokens) und keine Gerätedumps (fs0.bin, pers-Datenbanken, Full-Backups) ins Repo.
