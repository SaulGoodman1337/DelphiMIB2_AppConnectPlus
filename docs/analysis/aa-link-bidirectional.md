# aa-link in beide Richtungen: Configs, Werte, Logs, SD-Pakete (Stand 2026-12-02, gebaut als RC43 + App 0.8)

> **Umsetzung (2026-12-02 nachmittags).** Daniel: "Keine Prüfsummen. Übertreibs nicht. Nur ich benutze diesen dongle. Videoruckeln während image schreiben,lesen und logs exportieren ISF mir auch egal." Gebaut wurde deshalb eine schlanke Fassung **ohne** HMAC, Kopplungscode, SHA-256 und Ratenbegrenzung:
> - Rueckrichtung **ohne aa-proxy-Patch**: der Hook mib2link 0.2 kopiert die Antwort 0x4D33 des Radios und ersetzt den Frame per `replace_current` durch einen PingRequest. Das Handy sieht keinen unbekannten Typ. Der in Abschnitt 2 genannte Patch ist damit nicht noetig.
> - Radio: RC43-AA6M, Binaerbefehle 0x4D34 (INFO, READ, OPENW, WRITE, CLOSE, REMOVE, LIST, MKDIR), Pfade nur auf der Karte und unter /ramdisk/sdmods. Details `release/rc43-aa6m/README-DE.md`.
> - Pakete: Upload nach `aaflash/up_<zeit>/`, Aktivierung beim naechsten Start durch `delphi.sh` v2, Rueckfall auf die alte Version nach 3 Starts ohne 150 s Laufzeit (`features/aa-flash/README-DE.md`). Kein Pruefsummenvergleich, die Vollstaendigkeit sichert die vom Radio gemeldete Laenge je Datei und die Datei `READY`.
> - App 0.8: Wartungsseite (Version/Changelog, Logs, Einstellungen, Schalter, ZIP, Rueckfall) und Debug-Seite (Tempolimit, Pfeile, Strasse, Akku, Titel), `features/aa-carapp/README-DE.md`.
> - Fahrzeugwerte in AA (Stufe 1, Radio sendet regelmaessig) sind noch nicht gebaut.
> Die folgenden Abschnitte sind die urspruengliche Analyse und bleiben zum Nachlesen stehen.

Frage Daniel 2026-12-02: Kann der Tunnel App -> Dongle -> Radio (siehe `aa-link-app-radio.md`) auch Configs bearbeiten, Werte auslesen und in AA anzeigen, Logs holen und neue SD-Pakete aufspielen? Dieses Dokument ist nur Analyse und Vorschlag. Gebaut wird erst nach Daniels OK.

## 1. Heutiger Stand

- Richtung App -> Radio funktioniert: Text `key=value`, hoechstens 200 Byte (`LINK_MAX` in `release/rc42-aa6l/six.c`), Kanal 0, Typ 0x4D32. Am Geraet bestaetigt ist bisher nur, dass der Hook laeuft ("Tunnel aktiv", aa=1). Die Ankunft im Radio (`aalink.log`) fehlt noch.
- Eine Rueckrichtung Radio -> App gibt es nicht.

## 2. Rueckrichtung Radio -> App

**Senden im Radio:** `libautoreceiver.so.1` exportiert `MessageRouter::queueOutgoingUnencrypted(unsigned char ch, void*, unsigned)` (0x7f758, v62) und `MessageRouter::queueOutgoing` (0x7f5d8). Unser Code in AndroidAuto kann damit einen eigenen Kanal-0-Frame Richtung Handy senden, zum Beispiel Typ 0x4D33. Die genaue Signatur und die Thread-Sicherheit muessen vor dem Bau im Disassembly geklaert werden.

**Abfangen am Dongle: hier ist ein Patch an aa-proxy-rs noetig, auch mit MITM.** Geprueft in `src/mitm.rs` (Upstream main):
- `run_wasm_hooks` (um Zeile 1245) gibt bei `Decision::Drop` `Some(true)` zurueck.
- `pkt_modify_hook` macht daraus `PacketAction::SendBack` (Zeile 2198).
- Im Lesepfad des Endpunkts (um Zeile 4767ff) fuehrt `SendBack` zu `tx.send(pkt)`, also zum Weiterleiten an die Gegenseite, genau wie `Forward`.

Ein Hook kann ein Paket vom Radio damit nicht verschlucken. Ein Rueckframe vom Radio wuerde immer auch beim Handy ankommen. Wie die Android-Auto-App auf einen unbekannten Kanal-0-Typ reagiert (ignorieren, "unexpected message" oder Abbruch), ist nicht belegt. Ohne Patch bauen wir das deshalb nicht.

**Noetiger Patch:** WASM-`Drop` im Lesepfad wirklich verwerfen (vermutlich eine Zeile: `PacketAction::Drop` statt `SendBack`, wenn der Hook verworfen hat). Das ist eher eine Fehlerbehebung und passt gut als Upstream-Beitrag. Zusammen mit dem Klartext-Einspeisen aus Issue #75 ergibt das einen Beitrag "Kanal-0-Erweiterung", der mit und ohne MITM funktioniert und aa-proxy offiziell updatebar laesst. Im Passthrough faengt der Dongle den Klartext-Frame 0x4D33 ab und gibt ihn per WebSocket an die App, statt ihn ans Handy weiterzuleiten.

## 3. Groessen, Durchsatz, Video

- **Frame:** Ein AA-Frame hat ein 16-Bit-Laengenfeld, also hoechstens 65535 Byte Nutzlast. aa-proxy-rs und die VW-Bibliothek arbeiten ueblicherweise mit 16 KiB je Frame. Unverschluesselte Frames sind laut `checkFragment` nur auf Kanal 0 erlaubt. Vorschlag: nur Einzel-Frames (FIRST|LAST) bis 8 KiB, groessere Daten in nummerierten Bloecken mit Bestaetigung je Block. Dann gibt es keine Fragmentierung auf Kanal 0 und keine Kollision mit `checkFragment`.
- **Engpass ist nicht USB** (USB 2.0 High Speed, AA-Video nur einige Mbit/s), **sondern die Dongle-CPU unter MITM.** Der AAWireless 1 ist ein ARMv7 (CPU-ID 410fc075, Cortex-A7). Er ent- und verschluesselt jedes Videopaket. Jeder zusaetzliche Block kostet dort Kopieren, TLS und den WASM-Aufruf.
- **Vorschlag:** Rate begrenzen, anfangs 64 KiB/s (8 Bloecke zu 8 KiB je Sekunde), messbar machen und erst dann erhoehen.
  - Logs (meist unter 1 MB): unter 20 s.
  - SD-Paket wie der aktuelle gesamttest (24 MB ZIP): etwa 6 Minuten bei 64 KiB/s, etwa 2 Minuten bei 200 KiB/s.
  - Uebertragung nur im Stand oder mit Pause, wenn Video ruckelt. Das Video hat immer Vorrang.

## 4. Schreiben auf die SD-Karte im laufenden Betrieb

- Unser Code schreibt schon heute im Betrieb auf die Karte (`mods/log/*.log`). Schreiben ist also technisch moeglich.
- **FAT ist nicht journalisiert.** Bei Spannungsabfall (Zuendung aus) kann eine halb geschriebene Datei entstehen. Deshalb gilt:
  - immer in eine Temp-Datei schreiben (`mods/stage/<name>.part`),
  - danach SHA-256 pruefen (eigene Implementierung im Blob, das Radio hat kein `cksum`),
  - erst dann umbenennen.
- Laufende Dateien (`mods/aa/AndroidAuto`, HMI-Jar) werden nie direkt ersetzt. Neue Pakete landen in `mods/stage/`. Aktiviert werden sie erst beim naechsten Start durch `delphi.sh` (Eigentuemer: Thread "SD-Karten-Overlay beim Start pruefen"), mit Rueckfall auf den vorherigen Stand, wenn die Pruefsumme nicht stimmt.
- Ein **komplettes Kartenimage** (Rohbild) kann man im Betrieb nicht schreiben, weil die Karte gemountet ist. Moeglich ist nur das gewohnte ZIP-Overlay-Format (Dateibaum unter `mods/`).
- **AP-Schutz:** Schreiben nur per Pfad-Positivliste: unter `<SD>/mods/` und `/ramdisk/sdmods/`, kein `..`, keine absoluten Pfade ausserhalb. Die Dateien der AP-Schutzliste (`/etc/rc`, `procman_core.cfg`, `InstallationManager`, `APUpdate`, `/ifs2/SWaP`, `SystemManager`, `*.esd`, `runHMI.sh`, kein `AudioManager`/`ConsoleManager`) sind damit gar nicht erreichbar. Es gibt keinen Befehl, der etwas ausfuehrt.

## 5. Configs und Werte

- **Configs:** `aa.cfg` liest AndroidAuto beim Start des Prozesses. Aenderungen wirken nach AA neu verbinden oder Radio-Neustart. Vor jedem Schreiben wird eine Sicherung angelegt (`aa.cfg.bak`). Nur bekannte Dateien sind erlaubt (Positivliste: `aa.cfg`, `aanav.cfg`, Menue-Schalter). Die App zeigt die Datei, bearbeitet sie und schickt sie komplett zurueck. Das Radio prueft vor dem Speichern das Format (bekannte Schluessel).
- **Werte in AA:** Die AA-Fahrzeug-App zeigt schon heute Getriebeoel, Motoroel, Kuehlmittel, Aussentemperatur usw. in Android Auto an. Diese Werte holt sie bisher ueber aaappd per Netz, und dieser Weg ist im Auto nicht verfuegbar. Ueber die Rueckrichtung schickt das Radio diese Werte alle 1 bis 5 s als kleinen Text (`oil=92 dsg=71 ...`). Dafuer braucht die App nur einen neuen Transport, die Anzeige gibt es schon.

## 6. Sicherheit

- Das Dongle-WLAN ist WPA2-geschuetzt, normalerweise ist nur das Handy darin. Das Web-Interface von aa-proxy-rs hat selbst keine Anmeldung. Wer im WLAN ist, kann schon heute die Dongle-Config aendern und Hooks hochladen.
- **Fuer Schreiben und Log-Lesen trotzdem eine eigene Absicherung im Radio:**
  - Beim ersten Start erzeugt das Radio einen Schluessel und legt ihn auf der Karte ab (`mods/aa/link.key`).
  - Das GEM-Menue zeigt daraus einen Kopplungscode. Der Code wird einmal in der App eingegeben.
  - Jeder schreibende oder lesende Befehl traegt HMAC-SHA256 ueber Inhalt und einen fortlaufenden Zaehler (Schutz gegen Wiederholung).
  - Ohne gueltigen HMAC nimmt das Radio nur `limit=` und Status an.
  - Jeder Schreibvorgang wird in `aalink.log` protokolliert.
- Logs enthalten GPS-Positionen (gps.log) und sind deshalb auch nur mit HMAC lesbar.

## 7. Vorschlag in Stufen

Voraussetzung fuer alle Stufen: Die Ankunft im Radio ist mit der ersten Fahrt belegt (`aalink.log`).

| Stufe | Inhalt | Braucht | Risiko |
|---|---|---|---|
| 0 | aa-proxy-rs-Patch: WASM-Drop im Lesepfad + Klartext-Einspeisen/-Abfangen (Upstream-Beitrag, deckt Issue #75 mit ab) | Rust, Hosttest | gering, Dongle-Seite |
| 1 | Rueckkanal + Fahrzeugwerte in AA (Radio sendet 0x4D33 mit Status/Werten, App zeigt sie) | Stufe 0, RC43, App 0.8 | gering, kleine Daten |
| 2 | Kopplung/HMAC + Logs lesen (blockweise, gedrosselt) | Stufe 1 | gering, nur Lesen |
| 3 | Configs bearbeiten (Positivliste, Sicherung, Formatpruefung, wirkt nach Neuverbinden) | Stufe 2 | mittel, falsche Config -> AA-Start mit Rueckfall auf .bak |
| 4 | SD-Pakete hochladen nach `mods/stage/`, SHA-256, Aktivierung beim Start durch delphi.sh mit Rueckfall | Stufe 2, Overlay-Thread | mittel bis hoch, nur im Stand |

Bis Stufe 0 upstream angenommen ist, kann der Patch als eigener Build auf dem Dongle laufen. Das widerspricht aber Daniels Wunsch nach offiziell updatebarer Software und ist deshalb nur eine Uebergangsloesung.
