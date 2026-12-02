# MIB2 Delphi AppConnect 60 FPS Mod

Experimentelle, versionsgebundene Offline-Forschung für VW MIB STD2 **Delphi 08xx** (HMI H29.319.115 laut Geräteprojekt). Nicht Preh, nicht MIB2 High. Ziel: native 60 FPS für Android Auto und CarPlay, weniger Touch-to-Photon-Latenz und bessere Bildqualität. Stand: 2026-11-29.

**Status: statische Befunde bestätigt; Patchkandidaten nicht am Radio getestet. Ein früher erzeugter experimenteller SD-Installer ist gesperrt.** Keine proprietären Original- oder modifizierten Firmware-Binaries im Repository. Keine Änderungen an Fahrzeug, Flash, Bootloader, Watchdog, Priorität von Kamera/PDC oder Ablenkungsschutz. Tests ausschließlich am Prüfstand bzw. im stehenden Fahrzeug nach Backup- und Recovery-Prüfung.

## P0 – AP Protection: allerhöchste Priorität

**AP Protection darf niemals getriggert werden. Kein EMB-Wechsel, kein Bootloop, kein Verlust des normalen Systemstarts.** Diese verbindliche Vorgabe hat Vorrang vor allen Performancezielen. Sie gilt für sämtliche Änderungen, Installer, Profiler- und Zero-Copy-Experimente.

**Aktuell: HOLD – RC1 nicht installieren.** Die OEM-Hashliste enthält AndroidAuto und CarPlay; der konkrete Boot-Prüfpfad ist noch nicht ausreichend geklärt. Keine Geräteänderung, solange die Kompatibilität mit der unveränderten AP Protection nicht belastbar nachgewiesen ist. Keine Deaktivierung, Umgehung oder Manipulation der Schutzmechanismen. Bei Unsicherheit abbrechen. Auch bereits heruntergeladene RC1-ZIPs sind von dieser Sperre betroffen.

Verbindliche Entwicklungs- und Freigaberegeln: [AGENTS.md](../../AGENTS.md).

## Verifizierte Ausgangsdateien

| Datei | SHA-256 |
|---|---|
| EXTBIN_APPS.bin | 4241058e0d69dfdfaf1b0d7569b5cd42cf8db9c57037d3d6da6e3fbf91d6346c |
| STDF.bin | ca4f7ac7264d6fd604f8339ecbedc5793f901fe39ab61986bd89d59367512caf |
| STDB.bin | 98f5d8aa355866a5d5bdcf6f22de9a0432806a41a631ef50859c4638e376afad |
| EMB.bin | 849e786e1106f37a421037035fea5ef51869c259e73dd42501b06ef4183e2b63 |

EXTBIN_APPS.bin ist ein gzip-komprimiertes TAR-Archiv mit 2355 Einträgen unter extbin/apps.tmp/. Die relevanten Executables sind ELF32 ARM little endian. Die Offsets unten beziehen sich ausschließlich auf die daraus extrahierten Originaldateien, NICHT auf das komprimierte Image.

## V0.1 – native FPS-Aushandlung

### Android Auto

In bin/AndroidAuto, VA 0x125008, Dateioffset 0x25008, steht ARM `mov r2, #2` (02 20 A0 E3). Bei 0x125010 folgt der Aufruf von VideoSink::addSupportedConfiguration(int,int,int,int,int,int,int) über PLT 0x104e78.

In lib/libautoreceiver.so.1 wird das zweite explizite Argument bei VA 0x8df84 aus r2 nach r8 kopiert. Bei 0x8dfe8 wird es mit 60 verglichen, bei Gleichheit wird 1 gesetzt, sonst 2; bei 0x8e000 wird dieser Wert im Konfigurationsobjekt gespeichert. Das stützt die Interpretation des bisherigen Aufrufs als 30-FPS-Konfiguration. Der richtige experimentelle Aufrufparameter ist **60, nicht 1**. Die auf der Leitung tatsächlich übertragene Protokollkonfiguration und die Auswahl durch das Smartphone sind noch zu messen.

### CarPlay

In bin/CarPlay findet sich der String maxFPS (Dateioffset 0x9867c). Bei VA 0x1334a8 lädt VLDR einen 64-Bit-Wert aus VA 0x133628 (Dateioffset 0x33628), anschließend Übergabe an CFObjectSetPropertyInt64 bei 0x1334c8; ScreenRegister folgt bei 0x133508. Der Literalwert ist 30. Das ist der Kandidat für maxFPS = 60. Keine Aussage über die tatsächliche Telefon- oder Decoderleistung ohne Laufzeittest.

### Patchkandidaten (nur für die obigen Originale)

| Datei | Offset | Originalbytes | Kandidat |
|---|---|---|---|
| bin/AndroidAuto | 0x25008 | 02 20 A0 E3 | 3C 20 A0 E3 |
| bin/CarPlay | 0x33628 | 1E 00 00 00 00 00 00 00 | 3C 00 00 00 00 00 00 00 |

Die Kandidaten wurden lokal im Speicher anhand der Originalbytes auf unveränderte Dateigröße und genau ein geändertes Byte je Datei geprüft. Das ist kein Hardwaretest und kein Nachweis für die Integrität eines neu gepackten Firmware-Images.

## Video-Pipeline und Latenz

* usr/lib/graphics/jacinto6/graphics.conf: display 2, 800 x 480 @ 60, RGBA8888/RGBX8888/NV12. Konfiguration, keine live gemessene Bildwiederholrate.
* lib/libScreenStream.so enthält VP_InitializeProxy, VP_Open, VP_Decode, gfxDisplayFrame sowie Logstrings für H.264, SYNCHRONOUS, VP_YUV_420SP und VP_MEMTYPE_RAW. Der synchrone Decode-Pfad ist ein konkreter weiterer Untersuchungspunkt, aber kein nachgewiesener Engpass.
* bin/mcp.bin enthält HDVICP2-Referenzen sowie VPlayerCmd_Ap2McpQueue, VPlayerRsp_Mcp2ApQueue, VPlayerNtf_Mcp2ApQueue.
* AndroidAuto importiert MediaSinkBase::ackFrames und screen_create_window_buffers. Timing, Anzahl belegter Puffer und tatsächlicher Zero-Copy-Pfad sind weiter zu verifizieren.
* libScreenStream.so enthält /home/root/carplay_fps_yes (Offset 0xa3e8) und showFPS() - %d / %5dms -> %4.1ffps (0xa52c). Aktivierung und Semantik der Messung müssen vor Nutzung geklärt werden.

## Roadmap

- [x] Originalarchive identifizieren und Prüfsummen erfassen.
- [x] Statische ARM-Befunde für AA und CarPlay erfassen.
- [x] Versionsgebundene 60-FPS-Kandidaten auf Byteebene prüfen.
- [ ] P0: OEM-Integritätsanforderungen und AP-Protection-Kompatibilität nachweisen; bis dahin keine Geräteinstallation.
- [ ] V0.1: Verifizierte Recovery-Möglichkeit, isolierte Tests je Protokoll, tatsächliche FPS und Stabilität prüfen.
- [ ] V0.2: Decode-Zeit, IPC-Wartezeit, ACK-Timing, Render-Wartezeit und Queue-Tiefe messen. Veraltete bereits dekodierte Frames ggf. verwerfen; H.264-Referenzframes nicht blind verwerfen.
- [ ] V0.3: Bitrate und H.264-Konfiguration untersuchen; keine Qualitätseinbußen durch Überlastung. Auflösung nur ändern, wenn Display/Codec/Protokoll dies sinnvoll unterstützen.
- [ ] V0.4: Vergleich 30/60 FPS, p50/p95 Touch-to-Photon, Frame-Pacing, Dropped Frames, CPU/RAM, Temperatur und Audio/Video-Synchronität. OEM-Funktionen und Prioritätsscreens unverändert testen.

## Reproduktion

Mit lokal vorhandener, autorisierter Originalfirmware: SHA-256 bilden, TAR-Mitglieder gezielt auslesen, `readelf -h -lW -Ws` und `llvm-objdump -d` für die oben genannten Adressen nutzen. Keine unbekannten Firmware-Programme ausführen. Ein 60-Hz-Modus oder eine 60-FPS-Anmeldung allein beweist keine 60 tatsächlich dargestellten individuellen Bilder pro Sekunde.

Die ursprünglichen Firmware-Referenzrepos und das separate Preh-Projekt werden nicht verändert.
