# Gepatchte Radio-Bibliotheken (keine Quell-Kette im Repo)

Diese Dateien sind aus OEM-Originalen (Firmware MST2_EU_VW_P0879D, AndroidAuto-Lib) per Binärpatch
entstanden. Die Patch-Beschreibungen stehen im Reverse-Engineering-Repo
(`docs/radio-hmi/carplay-optimierung.md`, `docs/android-auto/proximity-sensor-aa.md`).
`build-sd.yml` kopiert sie in die Karte:

- `cp/*` -> `mods/bin/cp/` (CarPlay.CP60, libAirPlay.so.RX, libScreenStream.so.CP1, manifest.json mit sha256 der Ein-/Ausgaben)
- `aa-lib/libautoreceiver.so.1.v7`, `.v62`, `README-PROTO.md` -> `mods/bin/aa/lib/`
