# RC6 – kombinierter Prüfstandskandidat und Autostart-Analyse

Stand 2026-11-29. Eigentümer meldet: AA-60-FPS-Mod funktioniert sehr gut; bei der bisherigen Änderung der AndroidAuto-Binary hat AP Protection nicht ausgelöst. Das ist ein vom Eigentümer berichteter positiver Gerätetest, keine unabhängige Messung, keine Bestätigung der exakten laufenden Variante und kein Nachweis für künftige Patches. P0 HOLD gemäß AGENTS.md bleibt bestehen; Schutzmechanismen bleiben unverändert.

## RC6-Base (ohne Autostart)

Der Offline-Builder unter release/rc6 übernimmt die exakte RC5-Prüfstandsbinary (482967 Bytes, SHA-256 e2907d04218c9b8f4731b5138519913b0c7419ac3045919dbb8808d2014ef51b). RC5 enthält laut RC5-Dokumentation 60-FPS-Anmeldung, 110 DPI und vier geänderte Identitätsfelder. Die Entwicklererkennung auf dem Telefon ist nicht verifiziert. Der Builder setzt ausschließlich das niederwertige Byte des ARM-Befehls bei Dateioffset 0x24d94 von 01 auf 04 zurück (OEM: vier Frame-Credits). Die FPS- und DPI-Instruktionen werden geprüft, alle übrigen Bytes bleiben erhalten. Nur isolierter Prüfstand, kein Fahrzeugbetrieb. Keine Geräteinstallation, kein Installer und keine neue P0-Freigabe.

    python3 release/rc6/build_rc6.py /path/to/AndroidAuto.RC5 AndroidAuto.RC6-Base
    cd release/rc6
    python3 -m unittest -v

Vier synthetische Host-Tests bestanden lokal: exakter Ein-Byte-Diff, falscher Hash, falsche Instruktion trotz passendem Hash, falsche Größe. Echte RC5-Binary war in dieser Sitzung nicht verfügbar; deshalb kein tatsächlicher RC6-Binary-Output oder Zielhash und kein QNX-/Gerätetest. Die Ausgabe ist ausdrücklich kein Autostart-Build.

## Neu identifizierter OEM-Ereignispfad

Quellen: research/androidauto-oem/04-strings.txt, 01-disassembly.asm und ghidra-output/decompiled.c (Ghidra-Pseudocode, kein Originalquelltext). VA bezieht sich auf das dokumentierte OEM-ELF.

| VA / Ereignis | Statischer Befund |
|---|---|
| 0x1104c8, event 0x4e4 | Server::onMessage / EV_MH_USB_DEVICE_INFO: Pfad, devno, busno, status, mediatype. Bei mediatype 10 und status 4 wird Zustand +0x60 auf 1 gesetzt; Pfad und Gerätekoordinaten werden unter +8, +0x24 und +0x28 gespeichert. Bei status 1/5 werden Stop und Reset ausgelöst. |
| 0x1752 | Separater EV_AA_START_SERVICE: der Handler deserialisiert ein zusätzliches Objekt über 0x114400 und übergibt es an 0x113320. |
| 0x113320 | Server::processStartService. Liest den gespeicherten Pfad und devno/busno, übernimmt das zusätzliche Startobjekt; Zustand 2 wird abgewiesen. |
| 0x119528 | Serialisiert das Startobjekt, den Pfad und die Gerätekoordinaten; sendet internes Event 0x173c an App 0x59, Thread 4. |
| 0x118a98 / 0x118db8 | SinkThread verarbeitet 0x173c und führt den OEM-AOA-Verbindungspfad aus. |
| 0x119384 | Erzeugt Sink nach erfolgreichem AOA-Connect und ruft Sitzungsinitialisierung 0x11dfc8 auf. |
| 0x134028 / 0x1195b4 | Service-Started-Pfad; veröffentlicht 0x173d. |
| Event 0x1757 | Video-Streaming-Started: setzt Flag +0x5d; Video-Focus-Weitergabe ist vom vorhandenen Flag +0x5e abhängig. Dieser OEM-Fokuspfad muss erhalten bleiben. |

Die USB-Erkennung und der eigentliche Startservice sind getrennt. Das zusätzliche Startobjekt stammt aus der OEM-Startanforderung; dessen Herkunft und vollständige Semantik sowie die HMI-Freigabe sind noch nicht nachgewiesen. USB-Erkennung allein liefert nicht alle Startparameter. Keine synthetische Startnachricht mit geratenen Daten, keine Umgehung des Session-, Authentisierungs- oder Fokuspfads.

## Autostart-Implementierungsgrenze

Gewünschtes Verhalten: einmalige normale Startanforderung je erkanntem, freigegebenem AA-Gerät; OEM-Consent, Geräteauswahl, laufende Session, Disconnect, OEM-Video-/Audio-Fokus, Kamera/PDC und manuelles Verlassen bleiben maßgeblich. Eine bestehende Sitzung darf nicht dupliziert werden. Nach manuellem Verlassen nicht sofort zurückspringen; nach echtem Disconnect neu scharfstellen. Automatischer Wechsel zur Oberfläche muss über den OEM-HMI-Pfad erfolgen, nicht durch erzwungenen Video-Fokus.

Noch erforderlich: Ursprung und Typ des Startobjekts in EV_AA_START_SERVICE und erlaubte HMI-Aktivierung rekonstruieren, z.B. aus HMI-/AppConnect-Analyse oder passiven Diagnoseaufzeichnungen eines normalen manuellen Starts. Dann isolierte Tests für Kaltstart mit bereits verbundenem Telefon, USB-Anstecken, AAWireless, Nicht-AA-USB, doppelte Events, Trennung, manuellen Ausstieg und Prioritätsscreens. Kein Autostart-Binärpatch in diesem Commit; kein unbekannter Schreibzugriff auf ein Gerät.

