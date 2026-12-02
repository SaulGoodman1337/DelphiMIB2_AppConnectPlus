# Funktions- und Patchatlas

## Nachgewiesene Instruktionen (OEM)

| Funktion | Datei-Offset | VA | OEM ARM-Bytes (LE) | Variante |
|---|---|---|---|---|
| AA Frame-Credits | 0x24d94 | 0x124d94 | 04 10 a0 e3 | 1–4 (1 experimentell) |
| AA Density | 0x24df8 | 0x124df8 | a0 30 a0 e3 | 110 (0x6e) experimentell |
| AA FPS-Argument | 0x25008 | 0x125008 | 02 20 a0 e3 | 60 (0x3c) |

Die Originalinstruktionen wurden diesmal direkt in 01-disassembly.asm nachgesehen. Die Semantik stützt sich außerdem auf die frühere, im privaten Projekt dokumentierte Analyse von libautoreceiver.so.1. Die drei Änderungen sind RC3, keine neue Firmwareänderung in diesem Audit. 60 FPS ist eine Anforderung/Anmeldung; tatsächliche Ausgabe unbekannt. 1 Credit ist kleinster positiver Wert, nicht gesichert akzeptiert; kann Durchsatz limitieren. Density beeinflusst Telefon-Layout, nicht physische Panelauflösung. Lesbarkeit und OEM-Sicherheitsrestriktionen erhalten.

## Funktionsbereiche aus eingebetteten Quellpfaden, dynamischen Symbolen und Strings

| Quellmodul / Bereich | Beobachtbare Evidenz | Forschungsnutzen / Grenze |
|---|---|---|
| Application.cpp, Dispatcher.cpp | Originalpfade 0x67d40/0x67f38 | Initialisierung und Nachrichtenverteilung; noch keine vollständige Semantik |
| Server.cpp, SinkThread.cpp, AaSink.cpp | Pfade 0x68200/0x692ac/0x6a070, Server-Ereignisstrings | Sitzungslebenszyklus, HMI-/Projection-Koordination; nicht umpriorisieren |
| Graphics.cpp | Pfad 0x69ec0, screen_create_window_buffers, screen_post_window | Pufferlayout, Kopierkosten und Ausgabe messen; keine globalen Displayänderungen |
| AaVideoSink.cpp | Pfad 0x6c168, VideoSink::addSupportedConfiguration und VIDEO_STREAM-Logs | FPS, density, credits, echte Streamparameter; Focus-Verhalten erhalten |
| MediaVideoPlayer.cpp | Pfad 0x6c770, VP_Open/VP_Decode-Logs | Decode/IPC-Timing, H.264, NV12, Puffer-Lebensdauer |
| AaMediaAudioSink.cpp, AaGuidAudioSink.cpp, MediaAudioPlayer.cpp | Pfade 0x6cbe0/0x6d1dc/0x6d8f0, AudioSink::addSupportedConfiguration, DSP-Logs | Media/Nav-Audio-Synchronität; keine Audio-Focus-/ACK-Patches |
| AaInputSource.cpp | Pfad 0x6dd90, InputSource::reportTouch/reportKey/reportRelative | Touch-to-photon messen, korrekte Koordinaten erhalten |
| AaBluetoothEndpoint.cpp | Pfad 0x6e298, BluetoothEndpoint-Symbole | Verbindungsstabilität; Authentisierung unverändert |
| AaSensorSource.cpp, SensorData.cpp | Pfade 0x6e7e0/0x6f270, SensorSource-Imports | OEM-Fahrzeugdaten; keine Manipulation von Fahrstatus, Sensoren oder Sicherheitsgrenzen |
| AaVendorExtension.cpp | Pfad 0x6ee18, VendorExtension-Symbole | OEM-Erweiterungen, nicht vollständig rekonstruiert |
| AaAudioSource.cpp, Microphone.cpp | Pfade 0x6f608/0x70438, AudioSource::setConfig, Mic-Logs | Sprach-/Audioqualität; keine Veränderung der Mikrofonfreigaben |
| AaController.cpp | Pfad 0x6fb30, Controller-/GalReceiver-Symbole | Sessionsteuerung, Fokus und Registrierung; keine Auth-/Sicherheitsänderung |
| UsbTransport.cpp | Pfad 0x70068, aoa_bulk_rx/tx, UsbReadAhead | USB-Transport-Latenz und Durchsatz passiv messen |
| Logger.cpp, HeadUnit.cpp, HuTime.cpp | Pfade 0x70954/0x70a04/0x70ff8 | vorhandene Diagnose und Zeitbasis untersuchen |
| XSAL C++, SystemTimeAccess.c | Pfade 0x73658–0x74350, SAL-Imports | Threads, Nachrichten, Timer; Scheduling/Watchdog unverändert |

Diese Liste ist ein Modul-Inventar, nicht eine Wiederherstellung sämtlicher ursprünglicher Klassen oder Source-Dateien. Alle gefundenen Pfadstrings stehen in 09-source-path-hints.txt.

## Video-Datenpfad (vereinfachtes manuelles Modell, kein dekompilierter Quellcode)

1. Empfang über USB/AOA und libautoreceiver/GAL. Die genaue Zuordnung von USB-Transfers zu Access Units ist noch nicht ermittelt.
2. Video-Callback (frühere Analyse VA 0x125200) verarbeitet Payload. Decode-Aufruf bei VA 0x126cc8 -> 0x13ed00. Ausgabe-Renderaufruf bei VA 0x126db4 -> 0x11d36c. Diese BL-Instruktionen sind im aktuellen Dump bestätigt.
3. Displaypfad fragt Renderpuffer ab, kopiert dekodierte Daten (VA 0x11d498 -> memcpy-PLT 0x104944), ruft screen_post_window bei VA 0x11d4d0 -> PLT 0x105040 auf. Vor Post wird flags=0 übergeben. Nicht gleichbedeutend mit physisch dargestelltem Bild.
4. Video-ACK bei VA 0x125318 -> MediaSinkBase::ackFrames PLT 0x1048cc. Laut früherer Pfadanalyse nach Processing-Erfolg. Kein früher ACK ohne geklärte Ownership.

## Weitere modifizierbare bzw. untersuchbare Eigenschaften

| Thema | Stand | Nächster Forschungs-/Validierungsschritt |
|---|---|---|
| 60 FPS, Credits, DPI | konkrete Parameter nachgewiesen | aktuelle Variante tatsächlich messen, isolierte Vergleiche |
| Auflösung und Margins | bekannte Protokollfelder laut voriger Receiver-Analyse | nur bei nachgewiesenen Panel-/Decoder-/Touch-Kompatibilitäten; derzeit 800x480 behalten |
| Stream-Bitrate | kein nachgewiesenes Encoder-Bitratenfeld in AA-Binary | tatsächliche H.264-Datenrate, SPS/PPS, Profil, Farbmetadaten und Phone-Konfiguration untersuchen |
| MCP 10 Mbit/s | früher belegter Decoder-Erstellungsparameter außerhalb dieser Binary | keine Encoder-Bitratenwirkung nachgewiesen; nicht ändern |
| Frame-Pacing | screen_post_window bekannt | tatsächlich gepostete und sichtbare Frames unterscheiden |
| Zero-Copy | CPU-Kopie bestätigt, Importfähigkeit nicht bestätigt | Cache/Stride/Puffer-Ownership und Release-Synchronisierung prüfen; QNX-SDK fehlt |
| GPU-Blit | alternative Grafikbibliothek im früheren Audit | Kosten messen, nicht automatisch schneller |
| Sync/async decode | bestehender synchroner Pfad, async kein Ein-Byte-Patch | bounded pipeline und korrekte Callback-/Flush-Semantik erst nach Profiler |
| OEM-HMI FPS | andere Bibliothek und separate HMI | kein globales FPS-Limit in diesem AA-Atlas identifiziert |
| USB, Touch, Audio | Schnittstellen nachgewiesen | passiv messen, keine unbewiesenen Patches |

Für alle neuen Geräteänderungen gilt P0. Keine Veränderungen von Signatur-/Integritätsprüfungen, Fahrzeugdaten, Prioritätsanzeigen, Fahrerablenkungsschutz oder Authentisierung. Keine neue Installationsfreigabe. Kein tatsächlicher FPS-/Bitratengewinn gemessen. Die vollständige semantische Dekompilierung bleibt offen.
