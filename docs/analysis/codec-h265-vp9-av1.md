# H.265, VP9 und AV1 auf dem MIB2 Delphi (P0879D)

Stand 2026-12-01. Statische Analyse der Originalfirmware (EXTBIN_APPS.bin,
SHA-256 4241058e…6346c) plus TI-Dokumentation. Nichts davon wurde auf dem
Radio ausgeführt.

## Kurzfassung

- **In Hardware geht keiner der drei Codecs.** Der Videobeschleuniger IVA-HD
  (HDVICP2) im DRA74x kann die Formate nicht, und das ist eine Eigenschaft des
  Chips, nicht der Firmware.
- **Der DSP hilft nicht.** Das Radio nutzt einen C66x-DSP komplett für Audio.
  TIs eigener HEVC-Decoder für den C66x ist langsamer als die beiden
  ARM-Kerne mit NEON.
- **In Software ist es machbar.** FFmpeg (HEVC, VP9) und dav1d (AV1) haben
  NEON-Code für ARMv7. Für 800x480 sollte das auf zwei Cortex-A15 reichen,
  kostet aber einen großen Teil der CPU. Ob 60 fps mit Reserve drin sind, muss
  ein Benchmark auf dem Radio zeigen (`tools/vbench`).
- **Nutzen ist klein.** Bei 800x480 über USB bringt H.265 gegenüber dem
  vorhandenen H.264-Hardware-Decoder (6,7 ms pro Bild, fast keine CPU) kaum
  sichtbare Vorteile. Interessant ist es höchstens für die Bildqualität bei
  gleicher Bitrate über WLAN (aa-proxy).

## 1. Was die Firmware an Decodern hat

`bin/mcp.bin` (SYS/BIOS auf dem Cortex-M4 von IPU2) steuert den IVA-HD.
Die Codec-Tabelle bei 0x85e0ea28 (16 Byte pro Eintrag) hat genau drei
Einträge:

| Index | Open-Funktion | Codec |
|---|---|---|
| 0 | 0x85e1b413 | Platzhalter (vier kurze Stubs) |
| 1 | 0x85e0f263 | H.264-Decoder (`H264DecoderOpen`) |
| 2 | 0x85e1795b | MPEG-4-Decoder (`M4VDecoderOpen`) |

Danach folgen andere Daten (0x30, 0, 0, …). Die Strings bestätigen das:
`H264DecoderOpen`, `M4VDecoderOpen`, `H264EncoderOpen`, `IH264VDEC_ERR_*`,
`ti.sdo.fc.ires.hdvicp.hdvicp2`. Kein HEVC, VP8, VP9, AV1, MPEG-2, VC-1.

`bin/dsp.bin` (2,9 MB) ist die Audio-Firmware des C66x: Audio-Engine, AAC,
DAB, Echo-Unterdrückung, Mikrofon für Android Auto. Kein Videocode.
`ConnectMCP` lädt mcp.bin und holt IPU2 und IVA-HD (ICONT1, ICONT2, SL2) aus
dem Reset.

## 2. Hardware-Wege

**IVA-HD.** TI listet für IVA-HD auf AM57xx/DRA7xx: Decode H.264, MPEG-4,
MPEG-2, VC-1, MJPEG; Encode H.264, MPEG-4. HEVC decodiert TI im selben SDK
auf den ARM-Kernen (`h265dec threads=2`). Es gibt von TI keine
IVA-HD-Firmware für HEVC, VP9 oder AV1, weil dem Block die nötigen
Rechenstufen fehlen (HDVICP2 ist ein H.264-Design von 2009). Ein neuer
mcp.bin würde also nur MPEG-2/VC-1 bringen, mehr nicht.

**C66x-DSP.** TI bietet einen HEVC-Decoder für C66x an (C66XCODECS,
Version 01.00.01.00, Main Profile, kostenlos). TIs Zahlen bei 1,25 GHz:
1080p30 Low Delay braucht 3 Kerne. Für DRA76P schreibt TI im Forum, dass
nur eine Ein-Kern-Konfiguration geht, die keine P-Frames decodiert, und dass
selbst 720p30 eventuell nicht reicht. Beim MIB2 ist der DSP außerdem mit
Audio belegt. Ein zweiter C66x existiert im DRA74x, bräuchte aber eine
eigene Firmware, einen Lader und IPC, und wäre am Ende langsamer als zwei
A15 mit NEON. VP9 und AV1 gibt es für den C66x gar nicht.

**GPU (SGX544).** Kein Videodecoder, nur GLES2. Für Farbraumwandlung
nutzbar, nicht für Entropie-Decoding.

**Community.** Die Suche hat keine Mods gefunden, die IVA-HD um neue Codecs
erweitern. TIs eigenes Linux-SDK für dieselbe Chipfamilie decodiert HEVC
in Software auf den ARM-Kernen.

## 3. Software-Decoding

| Codec | Decoder | NEON ARMv7 | Rechenaufwand gegenüber H.264 (PC, 1 Thread, gleicher Clip) |
|---|---|---|---|
| H.265 | FFmpeg hevc | ja (IDCT, Deblock, SAO, QPEL) | etwa 2,9x |
| VP9 | FFmpeg ffvp9 | ja (vollständig) | etwa 1,7x |
| AV1 | dav1d | ja | etwa 2,0x |

Messung auf dem PC mit `tools/vbench/make-clips.sh` (800x480, 60 fps,
3 Mbit/s, keine B-Frames). Die Verhältnisse gelten nur grob für ARM.

Anhaltspunkt aus der Literatur: libde265 schafft auf einem Cortex-A15 mit
2,0 GHz bei 1080p rund 10 fps pro Thread und 17 fps mit zwei Threads
(arXiv 1601.05313). Umgerechnet auf 800x480 (5,4x weniger Pixel) und 1 GHz
sind das etwa 27 fps mit einem und 46 fps mit zwei Threads. FFmpeg ist
schneller als libde265, AA-Streams ohne B-Frames sind leichter als die
Testsequenzen. Erwartung: H.265 bei 30 fps sicher, bei 60 fps knapp und nur
mit beiden Kernen. VP9 etwas besser, AV1 ähnlich wie H.265.

Zwei Kerne voll auszulasten heißt aber: HMI, Navi und Audio des Radios
konkurrieren mit dem Decoder. Deshalb zuerst messen.

### Benchmark `vbench`

`tools/vbench/vbench.c` decodiert jede Datei mit 1 Thread, 2 Frame-Threads
und 2 Slice-Threads so schnell wie möglich und schreibt fps, CPU-Last,
Bildzeiten (Median, 99 %, Maximum) und eine Prüfsumme in eine Logdatei auf
der SD-Karte. `build-qnx.sh` baut dav1d 0.9.2, FFmpeg 4.4.2 und vbench mit
ntoarmv7-gcc 4.4.2 als ARM. Das Ergebnis braucht zur Laufzeit nur libc.so.3.

Anpassungen für GCC 4.4.2:

- dav1d: eigene `stdatomic.h` (ldrex/strex), `__builtin_unreachable`
  wegdefiniert, benannte Initialisierer anonymer Structs ersetzt
  (`dav1d-0.9.2-gcc44.patch`), `__ARM_NEON` gesetzt, damit NEON aktiv ist.
- NEON-Ausrichtungshinweise (`[rX, :128]`) aus den vld/vst-Befehlen von
  FFmpeg und dav1d entfernt (`strip-neon-align.py`). GCC 4.4.2 richtet
  Stack-Variablen auf ARM nur auf 8 Byte aus, mit Hinweis droht ein Fault.

Geprüft: dieselben gepatchten Quellen, für ARM-Linux gebaut, liefern unter
QEMU für alle vier Codecs und alle Thread-Modi dieselben Prüfsummen wie die
reine C-Version. Der QNX-Build selbst ist nicht auf dem Radio gelaufen.

SD-Paket: `/mnt/project-files/vbench/vbench-addon.zip` (Schalter
`mods/RUN_VBENCH`, Log `mods/log/vbench.log`, `sd/boot-snippet.sh` für boot.sh).

## 4. Android-Auto-Seite

- Das Handy schickt nur, was das Radio in der Service Discovery anmeldet.
  `VideoSink::addDiscoveryInfo` (libautoreceiver 0x8dc90) schreibt bei
  0x8dd78 das Feld `available_type` aus `VideoSink+0x14`.
- `MediaCodecType_IsValid` (0x91810) der OEM-Lib kennt nur 1 bis 4
  (PCM, AAC, H.264 BP, AAC ADTS). Neuere Protokolle haben VP9 = 5, AV1 = 6,
  H.265 = 7 und zusätzlich ein Codec-Feld pro `VideoConfiguration`. Die
  Prüfung betrifft nur empfangene Nachrichten, das Senden geht trotzdem.
- AndroidAuto prüft bei 0x124da4 `codec == 3`, bevor es den Decoder
  aufbaut, und ruft dann fest `VP_Open(VP_CODEC_H264, …)`.
- Ob ein Handy an eine Head Unit mit Protokoll 1.7 oder 6.2 überhaupt
  H.265/VP9/AV1 sendet, ist offen und lässt sich nur am Gerät klären
  (Codec anmelden, erste Bytes der Codec-Konfiguration loggen).

## 5. Umsetzungsplan

1. **vbench auf dem Radio** (SD-Paket, einmaliger Lauf, Log auf die Karte).
   Entscheidet, welcher Codec bei 60 fps tragfähig ist.
2. **Codec-Probe**: Variante, die H.265 (dann VP9, AV1) anmeldet und nur
   mitschreibt, was das Handy liefert. Bild bleibt dabei schwarz.
3. **Integration**, falls 1 und 2 positiv: eigener Decoder-Prozess mit
   FFmpeg, Daten per Shared Memory aus dem AA-Prozess, Ausgabe NV12 direkt
   in den Screen-Puffer. H.264 über IVA-HD bleibt Standard und Rückfall.

AP-Schutz: alle Schritte laufen über SD-Overlay, Starter und AndroidAuto,
keine der geschützten Dateien wird berührt.

## Quellen

- TI Processor SDK, Multimedia IVA-HD: https://software-dl.ti.com/processor-sdk-linux/esd/docs/06_03_00_106/linux/Foundational_Components_Multimedia_IVAHD.html
- TI E2E, DRA76P HEVC decode support: https://e2e.ti.com/support/processors-group/processors/f/processors-forum/1565040/dra76p-hevc-decode-support
- TI C66XCODECS: https://www.ti.com/tool/C66XCODECS
- HEVC auf Cortex-A15 (libde265): https://arxiv.org/pdf/1601.05313
