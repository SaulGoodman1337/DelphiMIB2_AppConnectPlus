# RC37-AA6S: vier Angaben in der Dienstliste (vr_media, car_name, ping_to, fuel)

Gesamtübersicht aller RCs und Hooks: `docs/OVERVIEW.md` (PR #69). Liste aller AA-6.x-Funktionen: `docs/aa6-protokoll-funktionen.md`.

## RC37-AA6S gegenueber RC36

Erste Punkte aus Daniels Wunschliste vom 2026-12-02, alle als Zusatz im umgeschriebenen ServiceDiscoveryResponse (`six_sdr`, `six_svc` in six.c). Kein neuer Hook.

- `vr_media=1`: session_configuration (Feld 13) bekommt Bit 8 CAN_PLAY_NATIVE_MEDIA_DURING_VR. Fehlt Feld 13, wird es angehaengt.
- `car_name=<Text>`: display_name (Feld 14), hoechstens 32 Zeichen.
- `ping_to=<ms>` (1000 bis 30000): connection_configuration (Feld 16) {1 ping_configuration {1 timeout_ms}}.
- `fuel=<1..12>`: supported_fuel_types (Feld 3) im SensorSourceService (Service-Feld 2), nur wenn dort noch keins steht.
- Sicherheitsnetz wie bisher: nach zwei abgelehnten Listen geht die Originalliste raus (strip-Modus fuegt nichts davon ein).
- Neue Schluessel K_VRMEDIA, K_PING, K_FUEL, Text S_CAR_NAME; BUF_SIZE 1588 -> 1572, struct cfg bleibt 0x70c. aa6.log hat eine zweite Kopfzeile `# cfg37`.
- Binary sha256 c32b551f0a3593d69a790457d46c207d69a51c83ce0aac96e9c5adc195fc6c5b (537732 Bytes). Nur Emulator: emu_rc37 98, emu_radio 108, alle aelteren Suiten gruen, v62 und v7.
- Ob und wie das Handy die Angaben nutzt, ist nicht belegt und muss die Fahrt zeigen (aatrace.log, aa6.log).

## RC36-AA6T gegenueber RC35

Zweck: ein einziger Test soll die offenen Fragen klaeren (Radio-Variante v1/v2, Medien vom Auto, Design-Anfrage 0x8011, Audio-Setup). Dazu schreibt `trace.c` jede Protokollnachricht jedes Kanals in beide Richtungen nach `mods/log/aatrace.log` (aa.cfg `trace=1`).

- Eingehend: Slot 7 (routeMessage) jedes Endpunkts in der Diensttabelle des GalReceivers (gal+0x100, Plaetze 1 bis 32) wird in einer eigenen vtable-Kopie je Objekt (64 Worte) durch `tr_route` ersetzt. Die Bibliothek und ihre vtables bleiben unveraendert. Kanal 0 kommt aus `six_route` (Controller-Kopie aus RC31).
- Ausgehend: `six_qout` (GOT-Hook MessageRouter::queueOutgoing, lib+0x11b3cc) und `six_cmq` (ChannelOpenResponse, lib+0x11b64c). Antworten der eigenen Module (radio.c, huui) rufen die Bibliotheksfunktion direkt und stehen in radio.log bzw. aa6.log.
- Begrenzung: je (Richtung, Kanal, Typ) 3 Nachrichten komplett (bis 768 Bytes), 27 gekuerzt (32 Bytes), danach nur Zaehler (N-Zeilen bei 100, 1000, ... und beim naechsten Sitzungsstart).
- Reihenfolge in nav_gal_start: six_video (RC35) vor tr_gal. Der Trace liegt als aeusserer Wrapper ueber dem huui-Wrapper, spaetere Starts stapeln nichts (Emulator-Test "later starts do not stack wrappers").
- Neuer Schluessel `trace` (K_TRACE), BUF_SIZE 1596 -> 1588, struct cfg bleibt 0x70c.
- Binary sha256 0e99f45fb2a4552dd41d399c5129feccf1d40182937a99875df6a485304f95e4 (536820 Bytes). Nur Emulator: emu_radio 108, emu_rc36 91 Checks, alle aelteren Suiten gruen, mit v62 und v7.

Zeilenformat aatrace.log:

    s.ms B gal=<x> eps=<n>                      Sitzungsstart
    s.ms E id=<n> obj=<x> vptr=<x> route=<x>    Endpunkt umgehaengt
    s.ms < ch=<n> type=<hex> len=<n> #<k>       Handy -> Radio, danach "  hex <offset> <daten>"
    s.ms > ch=<n> type=<hex> len=<n> #<k>       Radio -> Handy
    s.ms N <richtung> ch=<n> type=<hex> count=<n>

## RC35-AA6U gegenueber RC34

- Befund Geraet (RC34, 2026-12-01): Neuanmeldung und cmedia-Fix wirken (4 Sitzungen, Dienste 9 bis 13 jedes Mal da). Das Handy oeffnet Radio- und Medienkanal, schickt dort aber nichts, auch nicht nach RadioStateNotification.
- Neu: In jeder Sitzung schickt das Handy auf Kanal 1 (Video) Typ 32785 = 0x8011 (UpdateHuUiConfigRequest, 731 Bytes). Die 1.3-Bibliothek antwortet "unexpected message". huui=1 schreibt die Nachricht komplett nach aa6.log (Zeilen H), huui=2 beantwortet sie zusaetzlich mit leerem 0x8012. Sicherheitsnetz: /ramdisk/sdmods/aa6_huui.
- Hook: Objekt in der Diensttabelle Platz 1 (VideoSink, vptr lib+0x117358), eigene vtable-Kopie (32 Worte), Slot 7 routeMessage.
- Binary sha256 69f57217680a1bb26c16c33c629ca5f81daac9ef8aee20450a44208ded6e7451 (534252 Bytes), nur Emulator (emu_radio 95, emu_rc35 88, v62 und v7).

## RC34 gegenueber RC33

- Befund Geraet (RC33, 2026-12-01): ab der dritten AA-Sitzung fehlten die Dienste 9 bis 12, weil der neue GalReceiver an derselben Adresse lag. nav_gal_start prueft jetzt die Diensttabelle (gal+0x100) und meldet alles neu an (gal_forget).
- cmedia meldete "unexpected library (104914 104bc0)": die Basisklassen-Slots zeigen auf dem Geraet auf PLT-Stubs des AA-Programms. Pruefung jetzt mit ep_slot_ok.
- radio=2: das Handy oeffnete den Radio-Kanal, schickte aber nichts. RC34 sendet nach dem Oeffnen RadioStateNotification (0x8019) mit Senderliste (mods/aa/radio.txt oder /ramdisk/sdmods/aa_radio.list) und beantwortet die v1-Anfragen. Senderwahl steht in /ramdisk/sdmods/aa_radio.req. Der VW-Tuner wird noch nicht umgeschaltet.
- Binary sha256 2d5b0ed16859eba47f7911f229958b7696a1810837e25d78cbc7ec5092312c40 (532812 Bytes), nur im Emulator geprueft (emu_radio 83, emu_rc34 88 Checks, v62 und v7).

# RC33-AA6M (Basis, unverändert übernommen)

- **Fehler in RC31/RC32 behoben:** Die Antwort "Kanal geöffnet" läuft in der VW-Bibliothek über `ChannelManager::queueOutgoing` und nicht über `MessageRouter::queueOutgoing`. RC31/RC32 haben sie deshalb nie gesehen. Folgen: Die Sicherheitsmarke wurde nie gelöscht, ab der dritten AA-Verbindung seit dem Radiostart ging nur noch die Original-Dienstliste raus (Ränder, Theme, Material You aus), und `bye=1` hat nie ByeBye gesendet. RC33 hängt zusätzlich an lib+0x11b64c (`six_cmq`). Im Log: `S channel open ch=.. -> sdr accepted`.
- **Sicherheitsnetz deckt Radio ab:** Im Rückfall (`E sdr fallback`) nimmt das Radio auch den selbst angemeldeten Radio-Dienst wieder aus der Liste (`S sdr fallback ... removed_services=1`). Auch `radio=1` allein wird jetzt gezählt.
- **Neu `cmedia=1` (carmedia.c):** meldet den Dienst "Medien vom Auto" (Service-Feld 16 car_local_media_service, leer) an und loggt alles roh nach `mods/log/cmedia.log` (`O`, `C`, `M type= len= hex=`). Antwortet nicht. Dient dazu, die unbekannten Nachrichten für USB/SD-Medien mitzuschneiden.
- Tests: emu_rc33 88 Prüfungen (v62 und v7), emu_radio 39, emu_rc30/27/26/24/23/21/20, emu_bt, emu_gps OK.

# RC32-AA6R: RC31-AA6 plus Radio-Dienst (Stufe 1)

RC32 = RC31-AA6 unverändert plus `radio.c` vom Protokoll-Thread: `radio=1` meldet den Radio-Dienst der VW-Bibliothek beim Handy an (UKW 87,5-108 MHz, RDS). Stufe 1 loggt nur nach `mods/log/radio.log`, ob das Handy den Radio-Kanal öffnet und ob es Radio v1 oder v2 spricht. Senderwahl/VW-Tuner kommt in Stufe 2. Ist im Radio-Tab nichts bedienbar oder stört es: `radio=0`. Tests: emu_radio 39, emu_rc31 65 (mit Radio-Dienst in der Dienstliste) und alle alten Emulatoren OK.

# RC31-AA6: Android-Auto-6.x-Funktionen als Module

Basis: RC30-Nav (bitgleich aus den Quellen nachgebaut, alle Logger bleiben). Neu ist `six.c`.
Jede Funktion hat einen eigenen Schalter in `mods/aa/aa.cfg`, im Gesamttest alle AN.
Log: `mods/log/aa6.log` (flach, direkt auf der Karte).
Wirkt nur mit Protokoll 6.2/1.7 (`AA_PROTO=62`), weil das Handy nach Version freischaltet.

| Funktion | Schalter | Was passiert | Im Log |
|---|---|---|---|
| Touch abbrechen | `touch=1` (2 = Loslassen statt Abbruch), `touch_to=4000` | Verliert AA den Bildschirm (VW-Popup, Kamera, Menü) während ein Finger liegt, geht der letzte Touch als CANCEL ans Handy. Zusätzlich nach 4 s ohne Touch-Ereignis bei liegendem Finger. | `T D/U`, `T C why=focus/timeout`, `F mode=` |
| Sichere Fläche / Ränder / Theme | `ui=1`, `ui_l/ui_t/ui_r/ui_b` (Pixel), `ui_theme` (0 auto, 1 hell, 2 dunkel), `ui_hide` (1 Uhr, 2 Akku, 4 Empfang) | Feld 11 AdditionalVideoConfig in jeder Videokonfiguration der Dienstliste. Standard: nur Theme automatisch (unsichtbarer Test, ob das Handy das Feld annimmt). Für eine VW-Leiste oben z. B. `ui_t=40`. | `S sdr ... vc=1`, ganze Dienstliste als `S hex` |
| Material You | `myou=3` (2 = V2, 0 = aus) | MediaSinkService Feld 9 color_scheme_support am Video-Dienst: AA nimmt die Farben vom Handy-Hintergrund. | `S sdr ... myou=1` |
| Navi-Ansagen 48 kHz | `guid48=1` | Der Ansage-Kanal wird mit 48000/16/1 statt 16000/16/1 gebaut und angemeldet, dieselbe Rate geht an den VW-Audioausgang. | `# cfg ... guid_rate=48000` |
| Akkustand + sauberes Trennen | `bye=1` | Steuernachricht 23 (BatteryStatus vom Handy) wird dekodiert und nach `/ramdisk/sdmods/aa_battery` geschrieben ("Prozent Restsekunden kritisch"). Beim Ereignis EV_SYSTEM_SHUTDOWN (VW hat es bisher nur als "not processed" geloggt) schickt das Radio ByeBye POWER_DOWN. Unbekannte Steuernachrichten erscheinen roh. | `B level=`, `U type=`, `X EV_SYSTEM_SHUTDOWN byebye=1` |

## Sicherheitsnetz
Die geänderte Dienstliste wird in `/ramdisk/sdmods/aa6_sdr` markiert. Öffnet das Handy danach keinen einzigen Kanal (Handy lehnt ab), und das zweimal hintereinander, schickt das Radio bis zum nächsten Neustart wieder die Original-Dienstliste (`E sdr fallback`). AA bleibt also nicht dauerhaft schwarz.

## Wenn etwas nicht geht
- Ansagen klingen falsch/stumm: `guid48=0`.
- AA verbindet nicht mehr: `ui=0` und `myou=0` (oder warten, das Netz schaltet nach 2 Versuchen selbst ab).
- Touch-Verhalten seltsam: `touch=0` bzw. `touch_to` auskommentieren.

## Technik (für die Doku)
- Touch: AA-GOT `InputSource::reportTouch` 0x1761b0 und `VideoSink::setVideoFocus` 0x17635c. Die lib prüft die PointerAction nicht (`populateTouchEvent` ohne `PointerAction_IsValid`), CANCEL=3 geht also raus.
- Dienstliste: lib-GOT `MessageRouter::queueOutgoing` (lib+0x11b3cc); Kanal 0, Typ 6 wird als Protobuf neu geschrieben, alles andere bleibt bytegleich.
- Steuerkanal: vptr des Controllers (GalReceiver+0xd20) zeigt auf eine Kopie der vtable mit eigenem routeMessage; die lib-vtable bleibt unverändert.
- 48 kHz: neuer Aufruf an 0x11e8c4 (Ansage-Sink-Konstruktor 0x12196c, Stream-Typ 1).
- Shutdown: neuer Aufruf an 0x1124e4 (Server::onMessage, Ereignis 0x165).
- Keine AP-Schutz-Datei berührt, nur die AndroidAuto-Variante auf der Karte.

## Tests (Host, Emulator mit echter lib)
emu_rc31 (64 Checks: Aufrufstellen, Hooks, Dienstliste bytegenau, kaputte Liste unverändert, Sicherheitsnetz, Touch-Abbruch bei Fokusverlust und per Wächter, Akku, ByeBye, 48 kHz, alles aus = kein Modul) sowie emu_rc30/27/26/25/24/23/22/21/20/19, emu_gps, emu_bt: alle OK.

## Offen
- Radio Stufe 2 (Senderwahl über VW-Tuner) und Medien USB/SD baut der Protokoll-Thread.
- Akkustand in der MFA: die Datei `/ramdisk/sdmods/aa_battery` muss noch in aacar/hmi-ext angezeigt werden.
