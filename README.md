# DelphiMIB2 AppConnect+

Mods für das VW-Radio **MIB2 STD Delphi 08xx** (3Q0 035 874 C, Firmware MST2_EU_VW_P0879D, HMI H29.319.115, QNX 6.5 ARMv7)
und die Android-App **AppConnect+**.

Dieses Repo enthält nur, was man braucht, um das **komplette SD-Karten-Image** und die **Android-App** zu bauen.
Beides hängt fertig an den [Releases](https://github.com/SaulGoodman1337/DelphiMIB2_AppConnectPlus/releases);
die App lädt SD-Pakete und eigene Updates von dort.

Reverse Engineering, Firmware-Befunde und Dekompilate liegen im Repo
[DelphiMIB2_ReverseEngineering](https://github.com/SaulGoodman1337/DelphiMIB2_ReverseEngineering),
eingehängt als Submodul `reverse-engineering/` (`git submodule update --init`).

## Struktur

```
app/android/          Android-App AppConnect+ (Gradle, Kotlin/Compose). CI baut die APK -> Release app-v<version>
sd-karte/ Kartenaufbau mit neuer Struktur (mods/bin, mods/config, mods/config/schalter, mods/log), delphi.sh, boot.sh,
                      Werkzeuge move.py/xform.py. Pfadtabelle: reverse-engineering/docs/firmware-system/sd-karte-struktur.md
sd-karte/   bisherige Kartenquelle (Profile, CHANGELOG.txt, LIESMICH) als Basis der neuen Struktur
features/aa-rc/rc46-aa6q/    aktueller AndroidAuto-Patch (C-Quellen des Blobs, build_rc46.py, Emulator-Tests, aa.cfg)
features/aa-rc/rc45-aa6p/    Vorgänger-Patch (im Image als Rückfall enthalten)
features/             übrige Bausteine des Images, je Ordner einer:
                      aa-hmi-ext (Java-Erweiterung der VW-HMI: aacar, aanav, aakeys, aaapp, aareboot),
                      aa-link (App<->Radio-Kanal über den Dongle), aa-flash (Flash über die App + Rollback),
                      cpupin, dcan2, bt-audio, bt-persist, chipid, full-backup, ssh-dropbear, wlan-no-ignition
tools/                QNX-Toolchain-Helfer (qnx_cc.py, stage_qnx_sdk.py, check_qnx_sdk.py)
releases/<tag>/       Nutzlast für neue Releases (siehe unten)
```

## Bauen

Benötigt (nicht im Repo, weil proprietär oder groß; liegt im privaten Repo bzw. auf dem Projekt-PC):
- QNX 6.5 ARM-Toolchain `qnx650-linux-arm-subset.tgz` (gcc 4.4.2): entpacken, `QNX_HOST`/`QNX_TARGET` setzen, immer `-marm` (Thumb führt zu SIGILL).
- Original-`AndroidAuto` aus MST2_EU_VW_P0879D (SHA-256 `797264de…`, 482.967 B) als Eingabe für `features/aa-rc/rc46-aa6q/build_rc46.py`.
- `MIBHMI.jar` (jxe2jar-konvertierte HMI H29.319.115) für `features/aa-hmi-ext/tools/package.py`.

Ablauf: AndroidAuto-Blob mit `build_rc46.py` bauen, HMI-Erweiterung mit `package.py`, dann das Kartenverzeichnis nach
`release/sd-karte-neu` und `reverse-engineering/docs/firmware-system/sd-karte-struktur.md` zusammenstellen (Änderungen: `sd-karte/CHANGELOG.txt`).
Jedes Paket braucht `delphi.sh` v2 (features/aa-flash), `mods/boot.sh`, `VERSION.txt`.

## SD-Paket bauen (GitHub Actions)

Actions -> `build-sd` -> Run workflow. Eingaben: Tag (z. B. `sd-gesamttest-rc59-20261206`) und Kanal (`stabil` oder `test`). Der Workflow baut die HMI-Erweiterung aus `features/aa-hmi-ext` mit den Bauteilen in `build-deps/` und legt das Release mit dem ZIP an.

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
- Nie in dieses Repo: Logs mit persönlichen Daten, Gerätedumps, Persistenz-Datenbanken, Secrets (aa-proxy-Export, Schlüssel, Tokens). Build-Bauteile liegen in `build-deps/` (Git LFS).
