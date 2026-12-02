# B2.1 – Android Auto Medienmetadaten und Playback-Status

29.11.2026. Erste statische Integrationsanalyse. Noch keine OEM-Binary verändert; kein Device-Test. Autoconnect pausiert (#2).

## Receiver
Quelle libautoreceiver.so.decompiled.c (Ghidra) und ELF-Dynsym. Ghidra-Rebase +0x10000 gegenüber Dynsym bei diesen Funktionen.

| Funktion | Ghidra VA | ELF-Dynsym | Befund |
|---|---|---|---|
| MediaPlaybackStatusEndpoint::addDiscoveryInfo | 0x8d64c | 0x7d64c | legt Service mit MediaPlaybackStatusService im Discovery-Response an |
| handleMediaPlaybackMetadata | 0x8d734 | 0x7d734 | kopiert fünf String- und zwei weitere Felder in temporäre Struktur, ruft Callback-vtable +0xc |
| handleMediaPlaybackStatus | 0x8de0c | 0x7de0c | Callback-Nullprüfung, Statusstruktur mit String, weiteren Werten und Flags, Callback-vtable +8 |
| routeMessage | 0x8e258 | 0x7e258 | 0x8001 Status, 0x8003 Metadata; Protobuf ParseFromArray, Fehlerpfad bei ungültiger Nachricht |

Die Registrierung dieses Endpoints in AndroidAuto FUN_0011dfc8 ist bislang nicht nachgewiesen. Symbol-/Quelltextsuche in AndroidAuto/AndroidAutoServices ohne Treffer für MediaPlaybackStatusEndpoint/NowPlayingData/CoverArtUrl; stripped code und indirekte Aufrufe bleiben zu untersuchen. Nicht einfach Discovery erweitern: Callback-ABI, Lifetime, Message-Routing, Session-Shutdown und tatsächlich implementierte End-to-End-Funktion zuerst nachweisen.

## DSI und Java-HMI
Quelle dsiifc-org_dsi_ifc_androidauto2.javap.txt und MIBHMI/batch-0090.txt.
- TrackData: title, duration, album, artist, genre, composer. Einheiten/optionale Felder noch abgleichen.
- PlaybackInfo: status, shuffleMode, repeatMode, playbackApp.
- AndroidAutoTarget.dsiAndroidAuto2UpdateNowPlayingData(TrackData,int), UpdatePlaybackState(PlaybackInfo,int), UpdatePlayposition(int,int), UpdateCoverArtUrl(ResourceLocator,int): jeweils Trace-Logging und return bei Bytecode 13. Keine Nutzdatenweiterleitung.
- CoverArt ist separate ResourceLocator-Schnittstelle; Bilddaten, Speicherverwaltung und erlaubtes lokales Format noch untersuchen.

## Umsetzungsschritte
1. Receiver-Metadata-Feldzuordnung und Callback-/Objekt-ABI vollständig rekonstruieren; DSI-Serialisierung und gültige Updates identifizieren.
2. OEM-Medienmodell (ggf. CarPlay NowPlaying als Referenz) und normale ASL-Ereignisse identifizieren, aktive Medienquelle und Session-Ownership erhalten. Nur echte Metadaten anbieten.
3. Hostseitige Testvektoren für Titel/Interpret/Album, Unicode, fehlende Felder, Statuswechsel, Disconnect und veraltete Events. Cover-Art separat begrenzen und validieren. Erst danach native Implementierung und Java-Integration am isolierten Prüfstand testen.
4. Navigation danach, vorhandene Prioritäts-/Sicherheitsregeln unverändert. QNX SDP 6.5.0 verfügbar laut Eigentümer; ABI ungeprüft.

## B2.1 – zweite Analyse: Wire-Format, DSI-Subscription und Host-Modell

OEM libautoreceiver Ghidra 0xcbed8 (Metadata Serialize) und 0xcbfac (Status Serialize) bestätigen Feldnummern, Wire-Typen und Presence-Bits. 0x8e258 dispatcht 0x8003 Metadata, 0x8001 Status. Beide Callback-Pfade prüfen this+0x18 auf null, kopieren in temporäre C++-Objekte, rufen vtable +0xc bzw. +8 auf und zerstören danach die Strings. Ownership und ABI noch offen. Metadata-Callback ordnet String-Objekte nach OEM-Offsets +4, +0xc, +8, +0x10, +0x14 um; nicht blind eine moderne Proto-Struct casten. Kein exportierter Endpoint-Konstruktor/registerCallbacks in der Dynsym-Liste gefunden. Acht registerService-Aufrufstellen in AndroidAuto; zusätzlicher Service bisher nicht nachgewiesen. IsInitialized() liefert für beide Messages true; Felder sind optional.

| Nachricht | Feld | OEM Wire-Typ | Semantik (Abgleich mit offenem Protokoll) |
|---|---:|---|---|
| Metadata | 1 | String | Titel |
| Metadata | 2 | String | Interpret |
| Metadata | 3 | String | Album |
| Metadata | 4 | Bytes | Bilddaten (Cover-Art), keine URL |
| Metadata | 5 | String | unbekannt |
| Metadata | 6 | uint32 | unbekannt, Dauer NICHT belegt |
| Metadata | 7 | int32 | unbekannt |
| Status | 1 | Enum | 1 stopped, 2 playing, 3 paused (moderner Vergleich); OEM-Gültigkeitsprüfung 0xa6428 begrenzt auf 1–3 |
| Status | 2 | String | Quellen-App |
| Status | 3 | uint32 | Position in Sekunden (moderner Vergleich; DSI-Zeiteinheit offen) |
| Status | 4–6 | Bool | shuffle, repeat, repeat-one (moderner Vergleich) |

Vergleich: https://github.com/mrmees/open-android-auto/blob/main/docs/channels/media.md und https://github.com/mrmees/open-android-auto/blob/main/oaa/media/MediaPlaybackStatusMessage.proto. Das ist keine offizielle Google-Spezifikation und keine Aufzeichnung der Delphi-Session. Feld 6 im Metadata bewusst nicht als Dauer interpretieren. DSI enum 0 stopped, 1 playing, 2 paused (MIBHMI/batch-0000); Host-Kandidatenmapping 1→0,2→1,3→2; unbekannt→-1, keine OEM-Rückmeldung. Position nicht ohne Einheitenprüfung in DSI schreiben.

**Zusätzliche HMI-Lücke:** AndroidAutoTarget-Konstruktoren (batch-0090, Bytecode 90–107 bzw. 108) erstellen DSI_ANDROIDAUTO2_ATTR=[1,6,2]. initializeDSI() übergibt das Array unverändert an setNotification (197–214). DSIAndroidAuto2 (batch-0030) benennt 1 CallState, 2 TelephonyState, 3 NowPlayingData, 4 PlaybackState, 5 Playposition, 6 CoverArtUrl, 7/8 Turn/Distance. 3/4/5 fehlen im Abonnement; 6 ist abonniert, aber Callback nur Trace. Keine Aussage über andere Listener. DSI-Java-Transport existiert: delphi/batch-0120 delegiert UpdateNowPlayingData/PlaybackState/Playposition/CoverArt an Listener; kein Nachweis nativer Produktion der Daten.

**CarPlay-Vergleich:** CarPlay OEM hat PPS @nowplaying, iap2_nowplay_getartwork, CarPlayServices SUCarPlay::onCoverArt/onPlayPosition (Strings). Aber CarPlay HsmTarget DSI_CARPLAY_ATTR=[8,7,8,2,9,12] (batch-0030), ebenfalls keine Attribute 3/4/5/6. Daher nicht unterstellen, dass CP die native VW-Anzeige bereits per diesem Target aktualisiert. OEM-Medienmodell und alternativen iAP2/DSIMedia-Pfad erst verifizieren.

### Erster ausführbarer Baustein (Host, C++98)
`features/aa-metadata`: unabhängiger, begrenzter Protobuf-Wire-Decoder für bereits entpackte Payloads und sessionbezogenes Snapshot-Modell. Keine GAL-Framing-/TLS-Implementierung, kein OEM-Callback-Cast, kein Schreiben an DSI/PPS, kein Verändern der aktiven Quelle. Generation/Sequenz sind vom künftigen OEM-Adapter zu liefern, nicht Protokollfelder. Veröffentlichung nur bei bestätigter autorisierter Session und AA als aktiver Medienquelle; Source-Wechsel/Disconnect und alte Events abgesichert. UTF-8/Größen/Varints geprüft; keine Bilddekodierung, nur Größe; unbekannte Metadata-Felder übersprungen; optionale Statusflags separat, kein erfundener Wert. Full-snapshot-Semantik und App-/Track-Wechsel-Clearing sind bewusste konservative Designentscheidungen, noch gegen reale Traces zu prüfen. Hosttests mit ASan/UBSan, QNX-ABI nicht getestet.

Nächster Integrationsschritt: konkreten OEM-Media-Target/Property-Consumer und Native Producer identifizieren; ARM/QNX SDK-Probe; anschließend Callback-Objektaufbau, DSI-Serialisierung und subscription mit Prüfstandsszenarien. Nicht den Service ankündigen, bevor der vollständige Pfad implementiert ist.

### CarPlayServices: konkrete OEM-Producer als Vorlage (nicht ABI-kompatibel voraussetzen)
Quelle: EXTBIN CarPlayServices ELF, Ghidra e33e9385fb67010d/decompiled.c und references.tsv. Strings bei Datei-Offsets 0x564f4 / 0x5658c / 0x565b4 / 0x567a8, LOAD-Basis 0x100000. Querverweise und Funktionskörper bestätigen:
| OEM-Funktion | Ghidra VA | Attribut | Publisher VA |
|---|---|---:|---|
| SUCarPlay::onPlaybackData | 0x112070 | 3 | 0x11b8dc |
| SUCarPlay::onPlaybackState | 0x113450 | 4 | 0x11c764 |
| SUCarPlay::onPlayPosition | 0x112398 | 5 | 0x11bb8c |
| SUCarPlay::onCoverArt | 0x11227c | 6 | 0x11ba34 |

onPlaybackData konstruiert temporäres TrackData-ähnliches Objekt aus Titel/Album/Artist/Genre/Composer/Dauer und publiziert Attribut 3; onPlaybackState mappt drei enums und publiziert Attribut 4. onCoverArt erzeugt ResourceLocator-ähnliches Objekt und publiziert 6; onPlayPosition publiziert int an 5. Alle nutzen param_1+0x14 als Publisher-Kontext. Dies ist ein konkreter native-to-DSI-Referenzpfad, aber nicht der Nachweis eines aktiven VW-Medien-Consumers. Typen, Attribut-Publisher und Serialisierung für AA getrennt rekonstruieren, keine direkten CP-Aufrufe oder Cross-Service-Casts. Zielklassen für weitere HMI-Analyse in MIBHMI-Inventar: org.dsi.ifc.media.DSIMediaPlayer/Listener, DSIMediaRouter, DSIMetadataService, de.vw.mib.asl.api.media.ASLMediaAPI und ASLMediaAPIImpl, OnlineMetaDataHandler, ListenerActiveTrackMetaData. Diese Klassenkörper noch nicht exportiert, Verwendung für AA offen.

### Teststatus
[CI-Lauf 46316374722](https://github.com/SaulGoodman1337/Mib2DelphiAppconnect60fpsmod/actions/runs/46316374722) erfolgreich: C++98 -Wall -Wextra -Werror -pedantic mit ASan/UBSan, alle Assertions des Testprogramms bestanden (inklusive Unicode, ungültige Länge/UTF8, NUL, Varint-Overflow, unbekannte Wire-Typen, übergroße Bilder/Payload, Reihenfolge, Track-/App-Wechsel, Source-Gate, Disconnect und veraltete Generationen). PR #3 gemergt, Commit 8aa174bd33b93d4a9920e4bee440c6dc26e33123. Keine QNX-Kompilierung, keine tatsächliche Android-Auto-Sitzung, keine native Medienanzeige getestet. Die Obergrenzen 1 MiB Paket/512 KiB Bild/4096 Bytes Text sind konservative Prototyp-Parameter, keine OEM-Limits. Artwork wird nicht dekodiert oder gespeichert. Keine Live-API.

- [OEM-Medienmodell und Java-HMI-Adapter](aa-media-hmi.md) – OEM-List/Property-Pfad, Source-Ownership und compile-only Typprüfung.
