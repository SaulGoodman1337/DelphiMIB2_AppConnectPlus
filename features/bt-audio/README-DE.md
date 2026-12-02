# bt-audio: Bluetooth-Telefonie in Breitband (WBS/mSBC)

Befund und alle Adressen: [docs/analysis/bt-audio-wideband.md](../../docs/analysis/bt-audio-wideband.md),
Modul-Konfig-DB: [docs/analysis/alps-d409-konfig-db.txt](../../docs/analysis/alps-d409-konfig-db.txt).

| Datei | Zweck |
|---|---|
| `src/btaudio.c` | `status` / `mon` (nur lesen) / `hook` (Debug-Breakpoint in PWR_StartBt, reiht `WBS_enable=1` ein) |
| `build.sh` | ntoarmv7-gcc 4.4.2, `-marm` |
| `sd/mods/btaudio/` | Programm, Wrapper `btaudio.sh`, LIESMICH, SHA256SUMS (= `release/sd-overlay/btaudio/`) |

SD-Overlay: Block in `boot.sh` vor AndroidAuto (früh, damit der Hook vor dem BT-Start hängt),
Schalter `mods/BT_WIDEBAND` (kein Ordner gleichen Namens, FAT-Regel), GEM-Menü `btwb on|off|status`,
`log btaudio`. Log immer `mods/log/btaudio.log` direkt auf der Karte.

SBC-Bitpool: nicht host-seitig änderbar (siehe Analyse §6), daher kein Mod.

Getestet: Build ARM (file: ELF ARM EABI5), `status`/`mon` auf dem Host gegen ein Abbild des
PhoneServer-Adressraums (Signatur + alle Vergleichswörter ok), Wrapper und Menü mit Mock
(`pidin`/Programm-Stubs) unter ksh: on/off/status/--boot/log. **Nicht auf dem Radio getestet.**
