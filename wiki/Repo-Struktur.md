# Repo-Struktur

```
app/android/          Android-App (Kotlin, Jetpack Compose, Gradle). Version in app/android/VERSION
app/radio/aaappd/     Radio-Dienst für die WLAN-Direktverbindung (C, QNX)
sd-karte/             Quelle des SD-Karten-Pakets: delphi.sh, mods/boot.sh, mods/bin, mods/config, Werkzeuge
features/aa-rc/       AndroidAuto-Varianten aus Quellen (RC9 bis RC58), Emulator-Tests, build.sh
features/aa-hmi-ext/  Java-Erweiterung der VW-HMI (aacar, aanav, aakeys, aaapp, aaradio, aamedia, aareboot)
features/aa-link/     Kanal App <-> Radio durch den Android-Auto-Datenstrom (WASM-Hook für den Dongle)
features/aa-flash/    Flash über die App, delphi.sh v2, Rückfall
features/             weitere Bausteine: bt-audio, bt-persist, cpupin, dcan2, chipid, full-backup,
                      ssh-dropbear, wlan-no-ignition
build-deps/           Build-Bauteile, die nicht aus Quellen entstehen (siehe Abschnitt Bauen)
tools/                QNX-Toolchain-Helfer (qnx_cc.py, stage_qnx_sdk.py, check_qnx_sdk.py, compare_qnx_abi.py)
reverse-engineering/  Submodul: Analysen, Dekompilate, Firmware-Befunde (eigenes Repo)
steuergeraete-firmware/ Submodul: OEM-Flashdateien der Golf-7-Steuergeräte, entschlüsselt (eigenes Repo)
.github/workflows/    app-apk, build-sd, build-blobs, qnx-probe
AGENTS.md             verbindliche Regeln für Änderungen (AP-Schutz, Datenschutz, Build)
```

---
