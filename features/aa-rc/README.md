# aa-rc: AndroidAuto-Varianten aus Quellen

`build.sh <AndroidAuto.OEM> <Ausgabe>` baut die ganze Kette OEM -> RC9 -> RC13 -> RC19 -> RC57-AA7B / RC58-AA7C
aus den Quellen (Blob-C-Code, ld-Skripte, Patch-/Link-Builder) und prüft jede Stufe per sha256:
RC9 91a82a69, RC13 c6dfca2f, RC19 379acb02, RC57 20993ee6, RC58 f534672c (bitgleich zu den bisherigen Binaries).
Voraussetzungen: clang, ld.lld, llvm-objcopy, llvm-nm, python3. Blobs sind ARM (`-marm`), nur rc7/rc8/rc9/rc11
haben noch Thumb-Zwischenblobs, die RC19 komplett ersetzt.
Emulator-Tests (unicorn): `emu_rcNN.py <AndroidAuto> libautoreceiver.so.1 aa.sym`, z. B. `emu_rc57.py`, `emu_rc56.py`.
RC57: Controller-Wrapper pro AA-Sitzung. RC58: guidduck nur bei unaufgeforderten VW-Verlusten.
RC61-AA7F (vkeep=): VW-Menü blendet das AA-Fenster nur aus, das Handy streamt weiter; Code-Grenze 0x18000. Test emu_rc61.py.
RC62-AA7G: Radio sendet nach Sitzungsende nichts mehr (Absturz 09.12. 08:01, ChannelManager nach MessageRouter::shutdown = 0). Test emu_radio.py.
RC63-AA7H (dr=): Koppelnavigation (Sensortyp 14) ans Handy: Lenkradwinkel aus /ramdisk/sdmods/rvc, Fahrzeugtempo als Tempo aller vier Raeder, aus dem GPS-Takt-Thread im live/busy-Gate. Test emu_rc63.py.
RC64-AA7I (plat=): Laufzeit Radio<->Handy per Protokoll-Ping (PingRequest mit jedem Touch-DOWN und nach jedem Handy-Ping, Antwort in six_route abgefangen), plat.log. Mess-RC fuer die Latenz der ganzen Kette. Test emu_rc64.py.
RC63-AA7H (sysaudio=): eigener SYSTEM_AUDIO-Sink (OEM-Konstruktor 0x1217e8, 16000/16/1), Ton wird im Blob in AA-Medien- bzw. Ansage-PCM gemischt (kein neuer VW-Audioweg, AP-Schutz). Test emu_rc63.py.
