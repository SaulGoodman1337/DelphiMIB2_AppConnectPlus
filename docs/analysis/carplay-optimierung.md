# CarPlay-Optimierung (CP1-Video)

Stand 30.11.2026, Firmware MST2_EU_VW_P0879D. Statische Analyse plus Host-Emulation, **nicht am Radio getestet**.

## Befund: CarPlay-Bildweg

| Datei | SHA-256 (OEM) |
|---|---|
| bin/CarPlay | 7a80632c766769f1cb635d805aac3a7543d301f8bdf6d4e37c2ee71d608c54c0 |
| lib/libAirPlay.so | ff1f00e43394c451c8578e4f7e237d0a58ebe9916a8d7b3e25e6132ff8392791 |
| lib/libScreenStream.so | 8ade6d6f458c1e1fa99caa508b7fcfe6df0177f639d67a58f4293a5583c3c769 |

procman startet CarPlay wie AndroidAuto über PATH (`-f CarPlay -n"carplay" -l20 -x10 -r -c15`, STDF).

Ein einziger Thread (AirPlay-Screen-Thread in libAirPlay, Einsprung bei 0x12d94) macht alles nacheinander:

1. `AirPlayReceiverSessionScreen_ProcessFrames` liest Kopf + Nutzdaten vom Socket.
2. `ScreenStreamProcessData` (libScreenStream 0x3bdc): AVCC → Annex B per memcpy in den MCP-Eingabepuffer, dann **`VP_Decode` synchron** (0x413c, wartet auf den IVA-HD-Decoder).
3. `gfxDisplayFrame` (0x5240): `memcpy` von w·h·1,5 Byte (NV12) aus dem Decoder- in den Screen-Puffer (0x5368), dann `screen_post_window` (0x53c8).
4. Fenster in `gfxInitInstanceOnce`: **2 Puffer** (`screen_create_window_buffers(win, 2)` bei 0x4710), Swap-Intervall nie gesetzt (Standard 1 = auf vsync warten). Fenster-ID `DPY_EXTERNAL_SMARTPHONE_CP`.

Folge: Mit vsync blockiert jedes Bild den Empfang bis zu 16,7 ms; Dekodieren (~6,7 ms, AA-Messung, gleicher Decoder) + Kopie (~3,8 ms) + Warten passen nicht in 16,7 ms. 60 fps wären mit dem OEM-Weg kaum zu halten.

Thread-Prioritäten (libAirPlay, `SetCurrentThreadPriority` → `pthread_setschedparam(self, SCHED_RR, p)` in libAirPlaySupport 0x81f44):

| Thread | Stelle | Prio |
|---|---|---|
| Screen (Empfang+Dekodieren+Anzeige) | 0x12d90 | 13 |
| RTP-Audio-Empfang (Jitter-Buffer) | 0x1507c | 14 |
| Timing/Zeitabgleich | 0x13de8 | 15 |

maxFPS: CarPlay 0x1334a8 `VLDR` Literal 0x33628 = 30 → `CFObjectSetPropertyInt64("maxFPS")` (bekannter Kandidat, jetzt eingebaut).

Weitere Funde: `configureScreen` (CarPlay 0x133198) wählt per Feld +0x4c 800×480 / 960×540 / 1024×480 / frei; `widthPhysical`/`heightPhysical` kommen aus Objekt +0x68/+0x6c (vom HMI). Eine Änderung der physischen Größe würde die CarPlay-UI skalieren (analog AA-dpi) – nicht umgesetzt, nächster Kandidat. `/home/root/carplay_fps_yes` schaltet nur eine Trace-Ausgabe (showFPS).

## Umsetzung CP1-Video (`release/cp1-video`)

- **libScreenStream.so.CP1:** Code-Blob (clang, `-marm`, `-fropi`, freestanding) als dritter PT_LOAD (früher PT_NOTE) bei VA 0xd000 / Datei 0xc000; RW-Segment `p_memsz` 0x400 → 0x9d0 (Zustand 0xca40..). Vier `bl` umgebogen: 0x4710 → `cp_buffers` (SWAP_INTERVAL 45 + Pufferzahl, Rückfall 2), 0x5368 → `cp_copy` (NEON, Prio des Screen-Threads einmalig über libc `pthread_setschedparam` 0x202f0, gefunden über den GOT-Eintrag von memset wie RC22, erste Befehlswörter geprüft), 0x53c8 → `cp_post`, 0x413c → `cp_decode` (Zeitmessung). Ohne cp.cfg: OEM-Verhalten.
- **libAirPlay.so.RX:** Audio 14 → 22, Timing 15 → 23 (zwei Befehlswörter).
- **CarPlay.CP60:** ein Byte (0x33628: 30 → 60).
- Laden: **CarPlay-Starter** an Stelle von /extbin/apps/bin/CarPlay (Original umbenannt in CarPlay.oem; CarPlay ist nicht AP-geprüft), RAM-Kopien in /ramdisk/sdmods/cp, `LD_LIBRARY_PATH` nur für CarPlay. Rückfall auf OEM nach >4 Starts pro Boot.
- Einstellungen `mods/cp/cp.cfg`: fps, video, vsync, buffers, copy, prio, rxprio, profile. GEM-Seite „CarPlay“.

AP-Schutz: keine der 11 geprüften Dateien betroffen, nichts unter /proc/boot, keine neuen Dateien AudioManager/ConsoleManager.

## Prüfungen

`release/cp1-video/test_cp1.py <OEM-Ordner>`: 12/12 (nur ARM, nur geplante Bytes, OEM-Code läuft in Unicorn über die umgebogenen Stellen bei Basis 0x40000000: Fensteraufbau inkl. Rückfall, NEON-Kopie bytegenau, Prio genau einmal, Profilzeilen, VP_Decode-Durchreichung, ohne cfg = OEM, libc-Abweichung → keine Prio). Starter und GEM-Menü per Mock-Test.

## Offen / Gerätetest

- Lädt ldqnx eine .so mit drittem PT_LOAD? (bei AA nur für das Executable belegt). Falls nicht: Starter fällt nach 4 Starts auf OEM zurück.
- cp-profile.log prüfen: `vsync_rc`, `buf`, `prio … old=13 rc=0`, n≈60 bei Bewegung.
- Audio mit prio=21 + rxprio=1 auf Knackser prüfen.
- Nicht übertragbar: AA-Credits (CarPlay hat keine Video-Credits), Zero-Copy (AA-Absturz offen), Protokollwechsel.
