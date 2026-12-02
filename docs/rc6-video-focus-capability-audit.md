# Delphi 08xx – RC6 / Auto Video Focus / Capability-Audit

Stand 29.11.2026. Nur Offline-Kandidaten, P0 HOLD; keine Installation, kein Neustart, keine Änderungen an AP Protection, Watchdog, Fahrzeugzustand oder Prioritätsanzeigen. Dev-Identität nur am isolierten Prüfstand; Verhalten der Telefon-App und ihrer Sicherheitsregeln nicht validiert.

## Build

OEM AndroidAuto: 482967 Bytes, SHA-256 797264def1eb4bc96d3b8adcb63d54c3344d50889f760a23e69b2bc574cb81e0. Lokal aus dem bereits im privaten Projekt gespeicherten Analysearchiv gewonnen und erneut geprüft. Eigentümer meldet funktionierenden 60-FPS-Mod ohne ausgelöste AP Protection; keine objektive FPS-Messung oder allgemeine Freigabe.

- RC6-OEM-Identity: 60 FPS, 110 DPI, 4 Credits; exakt identisch mit der dokumentierten RC3-4Credits-Referenz, SHA-256 b80670b5bb241611a44b5189298bd4ba4ba2d49d66b789e277ab26b46817c9bc; zwei Bytes geändert.
- RC6-Dev-Bench: dieselben Performanceparameter, vier Identitätsfelder auf Google/Desktop Headunit ausgerichtet, SHA-256 cfbe90f6a63f0b852af12075070246b6c502136ee46e074754ce07ddec9b2c1d; 41 Byte-Differenzen gegenüber OEM. Neue Rekonstruktion, nicht exakte frühere RC5-Binary. Zwei lokale C-String-Adressloads in der Session-Initialisierung, vorhandene String-Konstruktoren und -Destruktoren bleiben erhalten. Softwareversion, Baujahr und Fahrstatus unverändert. Kein Beleg für telefonseitige Developer-Erkennung oder identische Sicherheitsregeln.

Builder: `python3 build_from_oem.py /path/to/AndroidAuto payload` (neuer Ausgabepfad). Prüft OEM-, RC3- und RC3-4Credits-Hashes, vollständige Originalbytes jedes Patches, Dateigröße sowie inverse Byteänderungen. LLVM-Disassembly der geänderten ARM-Befehle geprüft. Kein QNX-Gerätetest. Manifest enthält vollständigen Diff. Keine Installerfreigabe. Autostart nicht in diesen Binaries enthalten.

## Zwei unterschiedliche Autostart-Pfade

Screenshot: Android Auto meldet kabellose Verbindung zu Volkswagen, Einstellung „Immer“ ausgewählt. Dies beweist die Telefonpräferenz, nicht die Übertragung eines bestimmten Protokollfelds. AAWireless' frühere Option Auto Video Focus soll AA automatisch auf dem Display anzeigen, laut Update 35 (2021). Das passt zu einer bereits aufgebauten Session ohne sichtbare Projektion. Es ist nicht nachgewiesen, ob der Dongle damals eine Focus-Anfrage an die HU einfügte, einen Telefon-Parameter änderte oder anders vorging.

1. Session-Start: OEM USB event 0x4e4, separate EV_AA_START_SERVICE 0x1752, processStartService 0x113320, zusätzliches Startobjekt; siehe rc6-autostart-research.md. Telefon kann keinen VideoFocusRequest auf einem noch nicht aufgebauten AA-Kanal senden. Falls Session gar nicht existiert, hier untersuchen.
2. Anzeige-Start: bei laufender Session sendet Telefon auf dem Videokanal VideoFocusRequest (0x8007) mit Mode und Reason. HU meldet VideoFocusIndication (0x8008), mit Mode und unrequested-Flag. Aktuelle offene Reverse-Engineering-Quellen zeigen Mode PROJECTED=1, NATIVE=2, NATIVE_TRANSIENT=3 und PROJECTED_NO_INPUT_FOCUS=4; Reason 3 LAST_MODE, 4 USER_SELECTION. Nicht blind auf alte GAL-Version übertragen.

## Neuer statischer Befund: Delphi reicht Reason nicht weiter

Quellen: lokales OEM-ELF, Ghidra-Dump im Repository und Strings/Disassembly. Namen sind rekonstruiert, VAs sind OEM-ELF-Adressen.

| VA / Event | Befund |
|---|---|
| 0x125778 | videoFocusCallback: Log mit Mode und Reason. Nur Mode 1/2 wird an 0x1139ec übergeben. Andere Modi landen im unbekannt-Log. Reason verbleibt im Log. |
| 0x1139ec | serialisiert nur Mode, interne Nachricht 0x175b an App 0x59, Thread 1. |
| 0x1104c8 | Server::onMessage verteilt 0x175b an registrierte Listener. Bei Mode 2 zusätzliche OEM-Aktion über 0x119908, sonst anderer Parameter. Semantik dieser Nebenaktion nicht abschließend rekonstruiert. |
| 0x11dd20 | sendet Mode mit Listener-ID als Event 0x1747 an registrierten Client. Kandidat für HMI-/AppConnect-Handler. |
| 0x1756 / 0x1136cc | Focus-Rückmeldung der HMI. Vor Streaming-Start wird +0x5e als pending gesetzt; danach normaler Mode-1/2-Pfad. |
| 0x1757 | Video-Streaming-Started setzt +0x5d; bei pending +0x5e folgt der vorhandene Focus-Pfad. |
| 0x119698 -> 0x11f3e4 -> 0x125030 -> 0x104e60 | Bestehende Sink- und Session-Gates, schließlich VideoSink::setVideoFocus(int,bool). |

Der Grund wird nicht im Listener-Event 0x1747 mitgegeben. Das ist keine Garantie, dass genau dieser Informationsverlust Autostart verhindert: die HMI kann auf Mode 1 allein reagieren, wenn sie ihn akzeptiert. Auch nicht belegt, ob das Telefon bei „Immer“ oder der eingesetzte Proxy überhaupt eine Start-Focus-Anfrage bis zur Delphi durchreicht. Keine Änderung der Gates oder des pending-Flags; insbesondere kein erzwungener Video-Focus.

### Nächster konkreter Integrationspfad

HMI-/AppConnect-Consumer von Event 0x1747 in der passenden Delphi-08xx-Firmware ermitteln; den normalen Aufruf, der beim manuellen Öffnen der AA-Oberfläche stattfindet, aus dessen Handler heraus nutzbar machen. Falls noch keine Session besteht, zunächst den OEM-Startservice mit gültigem Original-Startobjekt auslösen. Nur einmal pro Verbindung und nur bei einer autorisierten Session/Anforderung; bestehende OEM-HMI-Freigaben, Consent, manuelles Verlassen, Kamera/PDC und andere Prioritätsanzeigen bleiben wirksam. Kein permanenter Fokus, keine synthetischen Geräteparameter. Aktuell fehlt der HMI-Consumer und dessen ABI. Die Image-LFS-Referenz ist bekannt, das vollständige Image ist nicht lokal verfügbar; kein belastbarer Binärpatch für diese Stufe.

### Vergleichsmessung (passive Logs; isolierter Prüfstand)

Pro Versuch vor Beginn trennen, dann Kaltverbindung; protokollieren: USB erkannt, Start-Service, Service Started, VideoFocusRequest Mode/Reason, Event 0x1747, HMI-Rückmeldung 0x1756, Stream begonnen, sichtbare Projektion. Vergleich A: USB direkt, Telefon „Immer“; B: USB direkt „Standard“; C: AAWireless Original mit/ohne Auto Video Focus; D: aa-proxy mit gleicher Telefonpräferenz. Wenn 0x1747 in C, aber nicht D auftaucht, liegt der Unterschied vor dem HMI-Consumer. Wenn es in beiden auftaucht und nur C öffnet, HMI-Zustand/Timing vergleichen. Falls überhaupt keine Session existiert, Session-Start separat analysieren. Manuell zurück zur OEM-UI, Disconnect/Reconnect und Prioritätsscreens testen. Keine privaten Daten im Log teilen.

Aktuelles aa-proxy-rs main beschreibt einen experimentellen Video-Focus-Toggle für Media-Tap-Keyframes in Richtung Telefon, ausdrücklich nicht als HMI-Autostart. Das ist kein Beweis, dass die eingesetzte Version Focus generell nicht unterstützt. Ein Proxy-Autostart müsste als einmalige normale HU-seitige Startanforderung unter OEM-Fokusregeln behandelt werden, nicht als Keyframe-Workaround. Die ursprüngliche AAWireless-Implementierung ist nicht verifiziert.

## Capability-Inventar

Statisch nachgewiesen in der Delphi-Sessionfunktion 0x11dfc8: acht registrierte Endpunkte (Video, Sensoren, Input, Bluetooth, zwei Audio-Sinks, Mikrofon, Vendor Extension) sowie Control. Video-/Audio-/Nav-Focus-Symbole sind vorhanden; Nav-Focus ist nicht gleich NavigationStatus-Kanal. USB/AOA-Transport. Reales ServiceDiscoveryResponse auf der Leitung noch nicht erfasst; „nicht gefunden“ heißt nicht, dass die separate libautoreceiver keine Implementierung besitzt. Vergleich mit moderner offener GAL/AAP-Dokumentation (kein offizielles Google SDK).

| Funktion | Delphi-Befund | Potenzial / Aufwand |
|---|---|---|
| Video Focus / Auto-Launch | Mode 1/2 vorhanden; Reason geloggt, nicht weitergegeben; HMI-Reaktion unklar | Hoch; HMI-Consumer zuerst |
| Video-FPS/Density/Credits | vorhanden und gepatcht | Hoch; objektive Messung, 4 vs 1 Credits |
| Video-Margins und mehrere Konfigurationen | addSupportedConfiguration vorhanden; tatsächliche Aushandlung zusätzlicher Profile offen | Mittel; z.B. Layout/DPI, Touch-Mapping prüfen |
| Decoder/Frame-Pacing | H.264, synchrone Decode-Pipeline | Hoch; Profiling, Pacing und Kopien optimieren, keine vorzeitigen ACKs |
| MediaPlaybackStatus / Metadata | kein eigener Endpoint in 0x11dfc8 belegt | Hoch; Titel/Interpret/Cover in OEM-UI; GAL und HMI nötig |
| NavigationStatus / Turn / Distance | Nav-Focus vorhanden, eigener Statuskanal nicht belegt | Hoch; Abbiegehinweise im OEM-/Kombiinstrument nur bei passender unterstützter Schnittstelle |
| MediaBrowser | kein Endpoint belegt | Mittel; native Medienbibliothek, zusätzlicher HMI-Code |
| PhoneStatus | Bluetooth vorhanden, kein separater PhoneStatus-Endpoint belegt | Mittel; Akkustand/Signal/Telefonstatus nur soweit tatsächliche Felder verfügbar |
| Weitere Displays / Cluster / Auxiliary | nur ein Video-Sink registriert | Mittel; zusätzlicher Decoder, Rendering, echtes Displayziel; kein bloßes Flag |
| Runtime UI config / Margins / Theme | kein klarer moderner Handler nachgewiesen | Mittel; dynamische Insets nur bei Telefon-/GAL-Support |
| H.265, VP9, AV1 | H.264-Pfad nachgewiesen; weitere Codecs nicht belegt | Niedrig; Hardwaredecoder/SDK prüfen, niemals blind anbieten |
| Native Wireless Projection | USB/AOA, kein nativer WiFi-Endpoint belegt | Niedrig; Dongle ist bereits Lösung, native WiFi benötigt Transport/BT und Systemintegration |
| Generische Notifications | kein Endpoint belegt | Niedrig; OEM-Regeln, Datenschutz und Ablenkungsschutz beachten |
| Radio/CarLocalMedia/CarControl | kein Endpoint belegt | Niedrig; keine Fahrzeugfunktionen ändern |

Wichtig: moderne AA-Versionen allein garantieren keine Nutzbarkeit der zusätzlichen Endpunkte. Für echte Erweiterungen zuerst unterstützte Klassen in libautoreceiver.so.1 inventarisieren, danach Service-Registrierung, Callback-ABI und HMI-Consumer nachweisen. Nur echte Fähigkeiten im SDP anbieten.

## Quellen
- Projekt: research/androidauto-oem/ghidra-output/decompiled.c, 01-disassembly.asm, 04-strings.txt, 06-symbols.tsv; docs/rc5-bench-identity.md und docs/rc6-autostart-research.md.
- https://github.com/mrmees/open-android-auto/blob/main/docs/channels/video.md
- https://github.com/mrmees/open-android-auto/blob/main/docs/protocol-cross-reference.md
- https://github.com/mrmees/open-android-auto/blob/main/docs/channels/architecture.md
- https://milled.com/indiegogo/update-35-from-aawireless-cHIBjBasygds5gVr
- https://github.com/aa-proxy/aa-proxy-rs/blob/main/static/config.json
- https://github.com/aa-proxy/aa-proxy-rs/issues/142