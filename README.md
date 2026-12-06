# DelphiMIB2 AppConnect+

Mods für das VW-Radio **MIB2 STD Delphi 08xx** (Teilenummer 3Q0 035 874 C, Firmware `MST2_EU_VW_P0879D`,
HMI `H29.319.115`, QNX 6.5, ARMv7) und die zugehörige Android-App **AppConnect+**.

Das Repo liefert alles, was nötig ist, um aus Quellen zwei Dinge zu bauen:

1. das **SD-Karten-Paket** (Autostart auf dem Radio, ohne Eingriff in geschützte Firmware-Dateien),
2. die **Android-App** AppConnect+ (Handy-Oberfläche plus zwei Android-Auto-Apps).

Gebaut wird ausschließlich auf GitHub Actions. Im Repo liegen keine fertigen Binaries, ZIPs oder APKs; die Ergebnisse hängen
an den [Releases](https://github.com/SaulGoodman1337/DelphiMIB2_AppConnectPlus/releases), und die App lädt SD-Pakete und ihre
eigenen Updates von dort. Reverse Engineering, Firmware-Befunde und Dekompilate liegen im Schwesterrepo
[DelphiMIB2_ReverseEngineering](https://github.com/SaulGoodman1337/DelphiMIB2_ReverseEngineering), eingehängt als Submodul
`reverse-engineering/`. Die OEM-Flashdateien der Steuergeräte des Golf 7 GTD (zugeordnet nach VCDS-Autoscan, entschlüsselt) liegen in
[Golf7GTD_Steuerger-te_Firmwarefiles](https://github.com/SaulGoodman1337/Golf7GTD_Steuerger-te_Firmwarefiles), eingehängt als Submodul `steuergeraete-firmware/`.

> **Teststand.** Die meisten Funktionen sind im Emulator, per Host-Test oder statisch geprüft und teils auf dem Radio bestätigt.
> Was am Gerät bestätigt ist, steht in `sd-karte/CHANGELOG.txt` und in den README-Dateien der Bausteine unter `features/`.
> Neue Varianten gelten bis zur Testfahrt als Prüfstand-Kandidaten.

## Schnellstart

- **App:** APK aus dem neuesten Release `app-v<version>` installieren. Sie lädt SD-Pakete (`sd-*`) und ihre Updates aus den Releases.
- **SD-Karte:** ZIP eines `sd-*`-Release auf die Karte entpacken oder über die App einspielen; im Radio GEM-Menü, Seite „AA-Mods“.
- **Selbst bauen:** Actions → `build-sd` (SD-Paket) bzw. `app-apk` (App). Details im Wiki, Seite [Bauen](wiki/Bauen.md).

## Dokumentation

Die ausführliche Dokumentation liegt im Ordner [`wiki/`](wiki/Home.md) (Quelle der GitHub-Wiki):
[Funktionsübersicht](wiki/Funktionsuebersicht.md), [App](wiki/App.md), [SD-Paket](wiki/SD-Paket.md), [RC-Linie](wiki/RC-Linie.md),
[HMI-Erweiterung](wiki/HMI-Erweiterung.md), [Radio-Bausteine](wiki/Radio-Bausteine.md), [Bauen](wiki/Bauen.md), [Releases](wiki/Releases.md),
[Repo-Struktur](wiki/Repo-Struktur.md), [Reverse Engineering](wiki/Reverse-Engineering.md), [Regeln und Sicherheit](wiki/Regeln-und-Sicherheit.md),
[Screenshots](wiki/Screenshots.md).
Reverse Engineering und Firmware-Befunde: Submodul `reverse-engineering/` ([DelphiMIB2_ReverseEngineering](https://github.com/SaulGoodman1337/DelphiMIB2_ReverseEngineering)).

## Regeln

Verbindlich in [`AGENTS.md`](AGENTS.md): AP-Schutz nie auslösen, nur lesende Hardwarezugriffe, keine Logs, Dumps oder Secrets im Repo, nur Commits auf `main`.

