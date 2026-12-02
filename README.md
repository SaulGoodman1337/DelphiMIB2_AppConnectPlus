# DelphiMIB2 AppConnect+

Mods für das VW-Radio **MIB2 STD Delphi 08xx** (3Q0 035 874 C, Firmware MST2_EU_VW_P0879D, HMI H29.319.115, QNX 6.5 ARMv7)
und die Android-App **AppConnect+**.

Dieses Repo enthält nur, was man braucht, um das **komplette SD-Karten-Image** und die **Android-App** zu bauen.
Beides hängt fertig an den [Releases](https://github.com/SaulGoodman1337/DelphiMIB2_AppConnectPlus/releases);
die App lädt SD-Pakete und eigene Updates von dort.

Logs, Analysen, Dekompilate, Firmware-Index, alte RC-Stände und das Backlog liegen im **privaten** Begleit-Repo
(Submodul `privat/`, nur für Berechtigte).

## Struktur

```
app/android/          Android-App AppConnect+ (Gradle, Kotlin/Compose). CI baut die APK -> Release app-v<version>
release/sd-overlay/   Quelle des SD-Karten-Images: delphi.sh, boot.sh, Menü, Starter, Logger, Profile, CHANGELOG
release/rc45-aa6p/    aktueller AndroidAuto-Patch (C-Quellen des Blobs, Build-Skript build_rc45.py, Emulator-Tests, aa.cfg)
release/rc44-aa6n/    Vorgänger-Patch (im Image als Rückfall enthalten)
features/             übrige Bausteine des Images, je Ordner einer:
                      aa-hmi-ext (Java-Erweiterung der VW-HMI: aacar, aanav, aakeys, aaapp, aareboot),
                      aa-link (App<->Radio-Kanal über den Dongle), aa-flash (Flash über die App + Rollback),
                      cpupin, dcan2, bt-audio, bt-persist, chipid, full-backup, ssh-dropbear, wlan-no-ignition, aa-carapp (Radioteil)
tools/                QNX-Toolchain-Helfer (qnx_cc.py, stage_qnx_sdk.py, check_qnx_sdk.py)
releases/<tag>/       Nutzlast für neue Releases (siehe unten)
```

## Bauen

Benötigt (nicht im Repo, weil proprietär oder groß; liegt im privaten Repo bzw. auf dem Projekt-PC):
- QNX 6.5 ARM-Toolchain `qnx650-linux-arm-subset.tgz` (gcc 4.4.2): entpacken, `QNX_HOST`/`QNX_TARGET` setzen, immer `-marm` (Thumb führt zu SIGILL).
- Original-`AndroidAuto` aus MST2_EU_VW_P0879D (SHA-256 `797264de…`, 482.967 B) als Eingabe für `release/rc45-aa6p/build_rc45.py`.
- `MIBHMI.jar` (jxe2jar-konvertierte HMI H29.319.115) für `features/aa-hmi-ext/tools/package.py`.

Ablauf: AndroidAuto-Blob mit `build_rc45.py` bauen, HMI-Erweiterung mit `package.py`, dann das Kartenverzeichnis aus
`release/sd-overlay` zusammenstellen (Aufbau und Regeln: `release/sd-overlay/README-DE.md`, Änderungen: `CHANGELOG.txt`).
Jedes Paket braucht `delphi.sh` v2 (features/aa-flash), `mods/boot.sh`, `VERSION.txt`.

## Releases

| Tag-Präfix | Inhalt |
|---|---|
| `sd-<name>-<datum>` | SD-Karten-Paket als `.zip` im Kartenformat. Release-Text enthält `Kanal: stabil` oder `Kanal: test`. Die App listet alle `sd-*`, neueste zuerst |
| `app-v<version>` | APK; die App aktualisiert sich darüber selbst |

Neues Release: Ordner `releases/<tag>/` mit `TITLE`, `BODY.md`, `files/` (und optional `SHA256SUMS`) auf `main`
committen; der Workflow `.github/workflows/publish-release.yml` legt das Release an.

## Regeln (vollständig in AGENTS.md)

- AP-Schutz nie auslösen: die 11 Pfade in AGENTS.md nie ändern oder überlagern.
- Neue Funktionen im gesamttest standardmäßig an und im GEM-Menü schaltbar; Logs direkt auf die SD-Karte.
- Nie in dieses Repo: Logs, Gerätedumps, Persistenz-Datenbanken, Secrets (aa-proxy-Export, Schlüssel, Tokens), Firmware.
