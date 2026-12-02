# AppConnect Gesamtexport und HMI-Befunde
Stand 29.11.2026, Delphi 08xx / H29.319.115. Statische Analyse, kein Gerätetest.

## Inventar und Export
EXTBIN_APPS SHA256 4241058e0d69dfdfaf1b0d7569b5cd42cf8db9c57037d3d6da6e3fbf91d6346c. 2355 TAR-Mitglieder, 387 ELF, 45 ausgewählte Pfade, 38 unterschiedliche Inhalte, alle ausgewählten Hashes verifiziert. 154 DT_NEEDED-Kanten; 98 nicht aufgelöste Kanten mit 12 unterschiedlichen Namen, 27 mehrdeutige Kanten. [Inventarisierung](https://github.com/SaulGoodman1337/mib2patch/actions/runs/46308700317), [Ghidra-Export: sechs erfolgreiche Jobs](https://github.com/SaulGoodman1337/mib2patch/actions/runs/46309262496). ZIP-Integrität, Funktions-TSV, Pseudocode-Einträge und SHA256-Zuordnung lokal geprüft. 794834 Referenzeinträge, 4535 externe Funktionseinträge (nicht dedupliziert).

| Komponente | Erkannte Funktionen | Exportiert | Fehler |
|---|---:|---:|---:|
| bin/AndroidAuto | 2214 | 2214 | 0 |
| bin/AndroidAutoServices | 1899 | 1899 | 0 |
| bin/AppConnect | 1342 | 1342 | 0 |
| bin/CarPlay | 3367 | 3367 | 0 |
| bin/CarPlayServices | 2559 | 2559 | 0 |
| bin/MirrorLinkApp | 3648 | 3648 | 0 |
| lib/ipod-drvr-iap2.so | 495 | 495 | 0 |
| lib/libAirPlay.so | 818 | 818 | 0 |
| lib/libAirPlaySupport.so | 2125 | 2125 | 0 |
| lib/libAudioStream.so | 387 | 387 | 0 |
| lib/libScreenStream.so | 279 | 279 | 0 |
| lib/libUtilities.so | 580 | 580 | 0 |
| lib/libales_osal.so | 649 | 649 | 0 |
| lib/libaoa-lite.so | 163 | 163 | 0 |
| lib/libaupnp.so | 153 | 153 | 0 |
| lib/libautoreceiver.so | 6404 | 6404 | 0 |
| lib/libbacktrace.so.1 | 122 | 122 | 0 |
| lib/libcares.so | 308 | 308 | 0 |
| lib/libcares.so.1 | 308 | 308 | 0 |
| lib/libcpp.so.4 | 1143 | 1143 | 0 |
| lib/libcrypto.so.2 | 7430 | 7430 | 0 |
| lib/libcurl.so | 1688 | 1688 | 0 |
| lib/libcurl.so.2 | 1806 | 1806 | 0 |
| lib/libdns_sd.so | 139 | 139 | 0 |
| lib/libexpat.so.2 | 246 | 246 | 0 |
| lib/libiap2client.so | 130 | 130 | 0 |
| lib/libiap2client.so.1 | 130 | 130 | 0 |
| lib/libixml.so | 243 | 243 | 0 |
| lib/libmlc_iface.so | 1480 | 1480 | 0 |
| lib/libprotobuf-lite.so | 551 | 551 | 0 |
| lib/libssl.so | 1643 | 1643 | 0 |
| lib/libssl.so.2 | 1861 | 1861 | 0 |
| lib/libstrm.so | 65 | 65 | 0 |
| lib/libthreadutil.so | 147 | 147 | 0 |
| lib/libupnp.so | 826 | 826 | 0 |
| lib/mss-ipodiap2.so | 353 | 353 | 0 |
| usr/lib/graphics/libpps.so | 232 | 232 | 0 |
| usr/lib/graphics/libscreen.so | 336 | 336 | 0 |
| Gesamt | 48269 | 48269 | 0 |

Aliaspaare identischen Inhalts: libaoa-lite.so/.1, libautoreceiver.so/.1, libdns_sd.so/.1, libprotobuf-lite.so/.7, libstrm.so/.1, libpps.so/.1, libscreen.so/.1. Unterschiedliche c-ares-, curl-, SSL- und iap2client-Versionen separat. Offen: libDebugTrace.so, libTSD.so, libXMLLib.so, libXSAL.so, libaoi.so.1, libc.so.3, libcpp-ne.so.4, libm.so.2, libmd.so.1, libsocket.so.3, libusbdi.so.2, libz.so.2. STDB enthält Hinweise auf proc/boot/libXSAL.so und proc/boot/libTSD.so. Dynamische Loads separat prüfen.

Lokaler Analyse-ZIP enthält Funktionslisten, Pseudocode, Referenzen, externe Funktionen, ELF/Strings, Inventar, Logs, Abdeckung, Java-Bytecode und Prüfsummen, keine OEM-Binaries. Git enthält Werkzeuge/Befunde, nicht alle Rohdekompilate. 100 % bedeutet ausschließlich die von Ghidra erkannten Funktionen dieser 38 Dateien, nicht vollständiges Verständnis oder OEM-Source.

## HMI
193 relevante Klassen mit javap -c -p -s -constants erfolgreich disassembliert (50 dsiifc.jar, 143 jdsi.jar). Pakete androidauto, androidauto2, carplay, mirrorlink, smartphoneintegration. Acht ASL-Debug-JARs enthalten Maps, keine Klassen. DSIAndroidAuto2.VERSION=2.11.2, RT_STARTSERVICE=1005. startService(ServiceConfiguration), videoFocusNotification(int,boolean); Listener videoFocusRequestNotification(int,int), videoAvailable(boolean,int). DSI-Proxy: Subcommand 19 StartService, 20 VideoFocusNotification. ServiceConfiguration umfasst Display/Touch-Auflösung, Fahrerposition, Rotary, Pairing.

[IFS-Abruf](https://github.com/SaulGoodman1337/mib2patch/actions/runs/46309845094). STDF SHA256 ca4f7ac7264d6fd604f8339ecbedc5793f901fe39ab61986bd89d59367512caf; STDB 98f5d8aa355866a5d5bdcf6f22de9a0432806a41a631ef50859c4638e376afad. STDF MountIFS verweist auf vwjxe.ifs und delphibin.ifs. Beide aus EXTBIN extrahiert, LZO-Block-Dekompression mit Größen-/Magic-Prüfung erfolgreich. vwjxe.ifs SHA256 4ced7bd12c4f684093f64549361c02bf86e42404401e3d9a515e7bc18bc4066b, 744 Blöcke, 48737560 Bytes dekomprimiert. delphibin.ifs SHA256 6ef6dcddd8cb46f5c4e89043ad7a2084cb7e9727e56c11a06cd5ef93b7fd543f, 367 Blöcke, 24014636 Bytes dekomprimiert.

Aus vwjxe: MIBHMI JXE bei 0xfefc, Länge 0x2840e79, SHA256 8a5bd5fbd4dfcf1327c092212f9c9c549a8c925bfa6855117365120f7a7cf152, 4593 ZIP-Einträge. Delphi JXE bei 0x285fefc, Länge 0x61ae17, SHA256 7f2d246e970f170595b002db2c942f50915961799e6e4dcc1ef897e22a275d8b, 186 Einträge. Beide CRC-geprüft. ROM-Klassen sind keine gewöhnlichen Java-Class-Dateien, J9-Konvertierung offen.

## Funktionspotenzial
libautoreceiver.so.1: MediaPlaybackStatusEndpoint::handleMediaPlaybackMetadata 0x7d734, handleMediaPlaybackStatus 0x7de0c, addDiscoveryInfo 0x7d64c; NavigationStatusEndpoint::handleNavigationNextTurnEvent 0x8008c, handleNavigationDistanceEvent 0x7fd1c, addDiscoveryInfo 0x7fef8; PhoneStatusEndpoint::handlePhoneStatus 0x816ec, addDiscoveryInfo 0x81604; MediaBrowserEndpoint::addDiscoveryInfo 0x7acc4 und routeMessage 0x7cfb8. ELF-Dynsym-Werte, nicht zwangsläufig Ghidra-rebasierte VAs. Keine Registrierung dieser vier Endpoints in der bisher untersuchten AndroidAuto-Session-Registrierung 0x11dfc8 nachgewiesen. DSI-Schnittstellen für Metadaten, Cover-Art und Turn/Distance vorhanden; kein Laufzeitnachweis.
CarPlay: native Strings/Imports für Siri, NightMode, modeChanges, PPS @nowplaying, iap2_nowplay_getartwork, ScreenRegister und maxFPS; libAirPlay Session-Start, libAirPlaySupport Screen-Registrierung.

## Autostart
GEM/AndroidAuto.esd: AndroidAuto Connectivity, Label Accept Video Focus Requests. AndroidAutoServices enthält MK_EM_AA_ACCEPT_VIDEO_FOCUS_REQUEST (Datei-Offset 0x465c4). Request-/Command-Handler Ghidra 0x130540 / 0x130988: Key 0x143b -> Config-Key 0x102. Getter 0x12a93c -> 0x12c83c liest Byte +5; Setter 0x12ac64 -> 0x12c858 speichert persistent Key 0x1001 und Byte +5. Persistence::loadDefaults 0x12c504: true als Fallback, wenn Lesen fehlschlägt. Kein Nachweis tatsächlich gespeicherten Werts.
SUAndroidAuto::onVideoFocusRequestNotification 0x112574 bildet Mode 1 -> 1, sonst 2; DSI-Vtable +0x54, zweiter Parameter konstant 1 (Semantik nicht verifiziert). Callback liest GEM-Option nicht direkt. ASL-Map: de.vw.mib.asl.internal.androidauto.target.AndroidAutoTarget, Callback .7 dsiAndroidAuto2VideoFocusRequestNotification, .8 VideoAvailable, .16 UpdateNowPlayingData, .19 UpdateCoverArtUrl, .20 UpdateNavigationNextTurnEvent, .21 UpdateNavigationNextTurnDistance. Klassenkörper im JXE noch zu konvertieren. Nächster Schritt: OEM-ASL-Consumer und Session-Start vollständig verfolgen, autorisierten Ablauf beibehalten, einmal pro Verbindung starten, OEM-Prioritäten respektieren.

## Grenzen
Kein vollständiger semantischer Funktionskommentar, kein kompiliertes Ersatz-Library-Set, kein Autostart-Patch. Rekompilierung benötigt passende QNX-ARM-Toolchain, rekonstruierte Typen/ABI, Build-Abhängigkeiten und Tests. Keine Hardwareprüfung.

## GEM / Reduced GEM – Nachtrag

Eigentümer meldet am 29.11.2026: Option nicht sichtbar, Reduced Green Engineering Menu aktiv. Im originalen EXTBIN-TAR sind die Verzeichnisse `extbin/apps.tmp/GEM/` und `extbin/apps.tmp/GEM_PROD/` getrennt. Nur GEM enthält `AndroidAuto.esd` (840 Bytes), mit `screen AndroidAuto Connectivity`, `label "Accept Video Focus Requests"` und `value per 0x01b800e1 179`. GEM_PROD enthält u. a. `VW_Main_red_V07.esd` und `VW_Engineering_red_V04.esd`, jedoch keine AndroidAuto.esd. Das erklärt plausibel die fehlende Menüoption; die tatsächliche Auswahl des Menüverzeichnisses und der gespeicherte Wert auf dem Gerät sind nicht nachgewiesen. Keine Änderung von Engineering-Zugriffsmodi oder OEM-Schutzmechanismen erforderlich für die weitere statische Analyse. Autostart-Analyse über ASL/HMI-Consumer fortsetzen; Konfiguration und tatsächliche Focus-Anforderung getrennt prüfen.
