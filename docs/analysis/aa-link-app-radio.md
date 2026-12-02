# Verbindung eigene Android-App -> Radio (aa-link) und Tempolimit in der MFA

Stand 2026-12-02. Thread "Tempolimit per Handy-App in die MFA", Branch `claude/project-thread-9u1xjz`.
Firmware MST2_EU_VW_P0879D, Geraet MIB2 Delphi, Handy Pixel 8 Pro ueber aa-proxy-rs-Dongle (AAWireless-1-Hardware).

Status: gebaut und auf dem Host bzw. im Emulator geprueft. **Nichts davon lief bisher auf dem Radio, dem Dongle oder dem Handy.**

## 1. Aufgabe

Das aktuelle Tempolimit soll in der MFA des Golf 7 erscheinen. Android Auto liefert keins (PR #64, `docs/analysis/aa-speed-limit-mfa.md`), also ermittelt die eigene App AA-Fahrzeug es aus OpenStreetMap (`maxspeed`, Overpass-API, Handy-Position; seit App 0.6, PR #56) und muss es ans Radio schicken. Die Anzeige im Kombi gibt es schon: die HMI-Erweiterung aacar liest `/ramdisk/sdmods/aaapp/limit.txt` als `{limapp}` und nimmt es in `{limit}` (Reihenfolge Kamera, App, Werksnavi; PR #65). Es fehlte ein Weg, auf dem die App das Radio ueberhaupt erreicht.

## 2. Gepruefte Wege

| Weg | Befund | Urteil |
|---|---|---|
| WLAN direkt (aaappd, HTTP 7313) | Gebaut (PR #56). Das Handy-WLAN haengt waehrend Wireless-AA am Access Point des Dongles (5 GHz). Das Radio kann nur 2,4 GHz und ist nicht in diesem Netz. Dongle und Radio sind nur ueber USB (AOA) verbunden, dazwischen wird kein IP geroutet. | geht nur mit Kabel-AA |
| Radio als WLAN-Client im Dongle-Netz | Dongle muesste auf 2,4 GHz (weniger Durchsatz fuer 60 fps, stoert Bluetooth), Client-Modus und Firewall des Radios haengen am PhoneServer. | verworfen |
| Bluetooth PAN | Im PhoneServer nicht vorgesehen, RAM-Patch P2 scheitert ("Server fault on msg pass"), Thread "Bluetooth-PAN auf dem Radio freischalten". | blockiert |
| Bluetooth SPP/RFCOMM | Der Stack sitzt im ALPS-Modul, vom Host aus kein freier RFCOMM-Kanal (PR #71, #72). | nicht machbar |
| Vendor-Extension-Kanal im AA-Protokoll (Handy-App <-> Radio) | Auf dem Handy braucht `CarVendorExtensionManager` eine Berechtigung, die nur Google-signierte bzw. vom Hersteller eingetragene Apps bekommen. Eine sideload-App kommt nicht an den Kanal. | nicht machbar |
| Daten in vorhandenen AA-Nachrichten verstecken (Medientitel, Navi-Schritte der eigenen App, Audio-Fokus) | Geht nur, solange die eigene App die aktive Medien- bzw. Navi-App ist. Sie wuerde Spotify-Titel und die Maps-Pfeile im Kombi verdraengen. | verworfen |
| **Durch den Dongle in den AA-Datenstrom (aa-proxy-rs im MITM-Modus)** | Das Handy ist ohnehin im WLAN des Dongles, der Dongle hat einen Webserver mit WebSocket und entschluesselt im MITM-Modus beide Seiten. Ein WASM-Hook darf Pakete in Richtung Radio einfuegen. Auf dem Radio patchen wir das AndroidAuto-Programm ohnehin. Kein neues Funknetz, keine VW-Datei ausser AndroidAuto betroffen. | **gewaehlt** |

Warum der gewaehlte Weg der robusteste ist: Er nutzt nur Verbindungen, die fuer Wireless-AA sowieso stehen muessen (WLAN Handy-Dongle, USB Dongle-Radio, die AA-Sitzung selbst). Faellt eine davon aus, gibt es auch kein Android Auto und damit keinen Bedarf. Es gibt keine zweite Kopplung, keine Firewall-Regel, keinen DHCP und keine Abhaengigkeit von der WLAN-Kodierung des Radios.

Der direkte WLAN-Weg (aaappd) bleibt in der App als zweiter Versuch erhalten und deckt Android Auto am Kabel ab.

## 3. Aufbau

```
Handy                         Dongle (aa-proxy-rs, mitm=true)          Radio (QNX)
AA-Fahrzeug 0.7               Webserver :80                            AndroidAuto RC42 (link=1)
 LimitService (GPS + OSM)      /ws  WebSocket                           six_route (Kanal 0)
  DongleLink / WsLink  ------>  script_event topic "mib2link"            link_msg (link.c)
   "limit=80 osm"               Hook mib2link.wasm:                       /ramdisk/sdmods/aaapp/limit.txt
                                 ws-script-handler: merken                mods/log/aalink.log
                                 modify-packet (Handy-Seite):           hmi-ext aacar
                                 host.send -> Frame Richtung Radio  -->   {limapp} -> {limit} -> MFA (BAP)
                                 Kanal 0, Typ 0x4d32, verschluesselt
```

### 3.1 Nachricht

Text `schluessel=wert`, druckbares ASCII (0x20 bis 0x7e), 3 bis 200 Bytes, Schluessel `[a-z0-9_]{1,16}`.

- `limit=80 osm`, `limit=frei osm`, `limit=-- osm` (kein Wert). Erstes Wort des Werts ist das, was aacar auswertet (5 bis 300 km/h oder `frei`), der Rest ist Herkunft.
- Jeder andere Schluessel landet auf dem Radio in `/ramdisk/sdmods/aalink/<schluessel>.txt` und wird noch von niemandem gelesen. Der Testknopf der App schickt `ping=<Unixzeit>`.

Auf der AA-Strecke: ein eigenstaendiger Frame auf Kanal 0 (Steuerkanal), Flags `0x0b` (verschluesselt, erster und letzter Teil), Nutzlast = 2 Byte Nachrichtentyp `0x4d32` ("M2", big endian) + Text. Android Auto benutzt auf Kanal 0 die Typen 1 bis 26; `0x4d32` liegt weit daneben.

### 3.2 Dongle: WASM-Hook `mib2link` (`features/aa-link/dongle-hook`)

aa-proxy-rs (Quelle: github.com/aa-proxy/aa-proxy-rs, Stand main vom 2026-12-02, gelesen: `wit/world.wit`, `src/script_wasm.rs`, `src/web.rs`, `src/mitm.rs`, `src/proxy.rs`) laedt WASM-Komponenten der Welt `packet-hook` aus `/data/wasm-hooks` und ruft sie fuer jedes Paket beider Richtungen (`modify-packet`) und fuer WebSocket-Ereignisse (`ws-script-handler`).

Drei Eigenheiten bestimmen den Hook:

1. `web.rs` (`run_wasm_ws_hooks`) verwirft die Effekte eines `ws-script-handler`-Aufrufs. Ein dort gerufenes `host.send` geht verloren. Der Hook merkt sich die Nachricht deshalb nur (die Instanz lebt zwischen den Aufrufen weiter, `WasmScriptEngine.live`) und sendet sie beim naechsten `modify-packet`.
2. `host.send` schickt ueber `ctx.hu_tx`. Das ist in jeder der beiden Proxy-Aufgaben der Sender zur jeweils anderen Seite (`proxy.rs`: Aufgabe HeadUnit bekommt `tx_hu`, dessen Empfaenger die Handy-Aufgabe ist, und umgekehrt). Zum Radio geht ein Paket also nur, wenn der Hook es waehrend eines Pakets der Handy-Seite (`proxy-type = mobile-device`) sendet.
3. Rueckgabe `drop` wird in `pkt_modify_hook` zu `PacketAction::SendBack`. Im Lesepfad schickt das das Paket trotzdem weiter. Der Hook veraendert und verwirft deshalb nie ein Paket; einen Rueckkanal Radio -> App (der eine Antwortnachricht vor dem Handy verstecken muesste) gibt es in dieser Version nicht.

Ablauf im Hook:

- `ws-script-handler("mib2link", text)`: pruefen, je Schluessel den neuesten Wert merken (hoechstens 8 Schluessel), Antwort `ok aa=<0|1> q=<wartend> rx=<angenommen> tx=<gesendet> old=<verfallen> md=<Pakete Handy> hu=<Pakete Radio>`. `aa=1` heisst: in den letzten 3 s kam ein verschluesseltes Paket vom Handy, die AA-Sitzung laeuft. `?` als Text fragt nur den Zustand ab. Fremde Themen: leere Antwort, aa-proxy-rs behandelt sie dann wie ohne Hook.
- `modify-packet`: zaehlen; gesendet wird nur, wenn das ausloesende Paket von der Handy-Seite kommt, verschluesselt ist, nicht auf Kanal 0 liegt und ein letzter Teil ist. Das stellt sicher, dass die TLS-Sitzungen stehen und die Dienstkanaele offen sind. Werte, die aelter als 10 s sind, verfallen (keine AA-Sitzung).

Voraussetzungen am Dongle: aa-proxy-rs mit WASM-Hooks (Standard-Feature `wasm-scripting`, im Web-Interface gibt es dann den Bereich fuer Hooks) und `mitm = true`. Im Durchreich-Modus ohne MITM sieht kein Hook ein Paket.

### 3.3 Radio: `link.c` in AndroidAuto RC42-AA6L (`release/rc42-aa6l`)

Details und Zeilenformat des Logs in `release/rc42-aa6l/README-DE.md`. Kurz:

- Kein neuer Hook: `six_route`, der Wrapper um `Controller::routeMessage` aus RC31 (eigene vtable-Kopie am Controller-Objekt, Bibliothek unveraendert), gibt Typ `0x4d32` an `link_msg` und liefert 0. Die VW-Bibliothek sieht die Nachricht nie.
- `limit=...` -> `/ramdisk/sdmods/aaapp/limit.txt`, in einem `write` als fester 33-Byte-Satz ohne Abschneiden, damit aacar die Datei nie leer vorfindet; jede Nachricht erneuert die Dateizeit (aacar nutzt den Wert nur, solange die Datei hoechstens 15 s alt ist).
- Log `mods/log/aalink.log` auf der SD-Karte: Zeile bei jeder Aenderung und bei jeder 12. Wiederholung, Schreibfehler immer.
- `aa.cfg`: `link=1` (im Paket an). GEM: Seite "AA 6.x Zusatzmeldungen (RC39)", Eintrag "Handy-App ueber Dongle link" (`menu_rc42.py`).
- AP-Schutz: geaendert wird nur das AndroidAuto-Programm der SD-Variante (steht nicht auf der Schutzliste, PR #47), dazu Dateien unter `/ramdisk` und `mods/log`.

### 3.4 App: AA-Fahrzeug 0.7 (`features/aa-carapp/android`)

- `WsLink.java`: kleiner WebSocket-Client (RFC 6455, nur Text, ohne TLS) fuer `/ws` des Dongles, reines Java.
- `DongleLink.java`: sucht den Dongle als Gateway des WLAN (oder feste Adresse vom Handy-Bildschirm), bindet den Socket an das WLAN (das Netz hat kein Internet, Android wuerde sonst Mobilfunk nehmen), haelt eine Verbindung offen und schickt `script_event`. Zustandstexte: "Tunnel aktiv", "Dongle bereit, Android Auto laeuft nicht ueber den Dongle", "Dongle erreichbar, aber der Hook mib2link antwortet nicht", "Dongle nicht erreichbar", "kein WLAN".
- `LimitService`: alle 5 s `limit=<wert> osm` zuerst ueber den Dongle; nur wenn das nicht geht und ein Wert da ist, wie bisher direkt an aaappd. Der genutzte Weg steht in der Tempolimit-Zeile ("Weg Dongle/direkt/keiner").
- Handy-Bildschirm: Feld fuer die Dongle-Adresse, Knopf "Dongle speichern und Tunnel testen". Im Auto: Seite "Verbindung", Zeile "Weg ueber den Dongle".
- Wie bisher laeuft der Tempolimit-Dienst erst, wenn die App in Android Auto einmal geoeffnet wurde, und dann weiter, auch wenn Maps vorn ist.

## 4. Einrichten

Entscheidung Daniel 2026-12-02: zuerst der MITM-Weg (fertig gebaut), Passthrough ohne Zertifikate als Folgeaufgabe (Issue #75, Abschnitt 6a).

1. Dongle, MITM einschalten: Web-Interface oeffnen (Handy im WLAN des Dongles, `http://10.0.0.1`, siehe 4.1). Im Konfigurationsbereich `mitm = true`. MITM braucht in `/etc/aa-proxy-rs/` die fuenf Dateien `hu_key.pem`, `hu_cert.pem`, `md_key.pem`, `md_cert.pem`, `galroot_cert.pem` (aa-proxy-rs liefert sie nicht mit, README "MITM mode"). Kontrolle: `GET /certs-info`; Hochladen ueber `POST /upload-certs` bzw. den Zertifikatsbereich im Web-Interface. Nach Neustart muss im Log stehen, dass der Proxy nicht mehr "running in passthrough mode" laeuft; bei Zertifikatsfehlern faellt aa-proxy-rs selbst auf Passthrough zurueck ("SSL/certificate problem ... falling back to passthrough"), AA laeuft dann normal weiter, nur der Link nicht.
2. Dongle, Hook hochladen: "Upload hook" mit `release/aa-link/mib2link.wasm`, oder `curl -X PUT --data-binary @mib2link.wasm http://10.0.0.1/wasm-hooks/mib2link.wasm`. Kontrolle: `curl http://10.0.0.1/wasm-hooks` zeigt `"loaded": true`. Gibt es im Web-Interface keinen Hook-Bereich, ist die aa-proxy-rs-Version zu alt (Daniels Build 20261030_150516 / 96ceaac ist hier nicht geprueft) und muss aktualisiert werden.
3. Sonst keine Paketaenderungen am Dongle noetig (dpi- oder SDR-Overrides aus, siehe Thread aa-proxy-Hacks); MITM dient nur als Traeger.
4. Radio: SD-Karte mit RC42 (oder neuer, auf RC42 aufbauend), `link=1`. HMI-Jar mit aacar ab PR #65.
5. Handy: AA-Fahrzeug 0.7 (`release/aa-carapp/AA-Fahrzeug.apk`, kein Neubau noetig), einmal am Handy oeffnen (Standort erlauben), "Dongle testen".

### 4.1 Adressen im Dongle-WLAN (belegt aus Daniels Log und aa-proxy-rs-Quelle)

- Dongle: `<wlan_subnet>.1`, Standard 10.0.0.1 (`src/main.rs`, `init_wifi_config`: `format!("{}.1", cfg.wlan_subnet)`); im Log "Sending Host IP Address: 10.0.0.1" (diese Adresse bekommt das Handy auch per Bluetooth fuer die AA-Verbindung).
- Handy: per DHCP von dnsmasq auf dem Dongle (`/etc/dnsmasq.conf.in` -> `/var/run/dnsmasq.conf`), Log: "DHCP, IP range 10.0.0.2 -- 10.0.0.20, lease time 12h", "DHCPACK(wlan0) 10.0.0.7 ... Pixel-8-Pro". 10.0.0.7 ist also nicht fest eingetragen, sondern eine Lease; nach Ablauf oder mit anderem Handy kann es eine andere Adresse sein.
- aa-proxy-rs merkt sich die Handy-Adresse zur Laufzeit aus der eingehenden AA-TCP-Verbindung ("TCP server: new client connected: 10.0.0.7:49776", danach "companion reverse bridge ... Android IP: 10.0.0.7"), auch dort ist nichts fest.
- Die App traegt keine Adresse fest ein: `DongleLink.target()` nimmt eine manuell eingetragene Adresse, sonst das Gateway der WLAN-Verbindung, sonst (Android 11+) die Adresse des DHCP-Servers, also immer den Dongle. Die eigene Handy-Adresse braucht sie nicht. "10.0.0.1" kommt nur als Hinweistext im Eingabefeld vor.

### 4.2 Warum MITM Zertifikate braucht und was gesperrt werden kann

Im MITM-Modus fuehrt der Dongle zwei TLS-Sitzungen: zum Handy tritt er als Head Unit auf (`hu_cert.pem`), zum Radio als Handy (`md_cert.pem`). Die Android-Auto-App prueft das HU-Zertifikat gegen Googles Wurzel; die frei kursierenden Schluessel stammen aus Entwickler- bzw. Fremdprojekten (Links im aa-proxy-rs-README). Google kann so ein Zertifikat ueber ein Update der Android-Auto-App ablehnen oder es laeuft ab; dann scheitert der Handshake zum Handy. Die Radio-Seite (`md_cert` gegen die Wurzel in libautoreceiver) koennten wir notfalls selbst patchen, die Handy-Seite nicht. Daniels Sorge ist damit berechtigt. Im Durchreich-Modus terminiert TLS direkt zwischen Handy und Radio mit dem echten VW-Zertifikat, es gibt nichts zu sperren; deshalb ist Weg A (Abschnitt 6a) das Ziel. Damit aa-proxy-rs weiter offiziell aktualisierbar bleibt, soll der Klartext-Patch als Upstream-Beitrag eingereicht werden, nicht als eigenes Image.

### 4.3 Stand Einrichtung bei Daniel (2026-12-02 13:06, Screenshot + Dongle-Backup "backup 7")

Backup enthaelt private Schluessel, BT-Linkkeys und den SSH-Hostkey; es wird NICHT ins Repo gelegt. Nicht geheime Befunde:
- aa-proxy-rs Build 20261126_070847, git 41e245a-br#17b6ffb (neuer als der Export vom Morgen, 20261030), WASM-Hooks vorhanden (`wasm_hooks_dir = /data/wasm-hooks`, Grenzen 5 MiB / 16 Instanzen wie im Hosttest).
- `config.toml`: `mitm = true`, `tls_backend = "rustls"`. Alle fuenf Zertifikatsdateien vorhanden. Laufzeiten: `hu_cert` (Dongle -> Handy) bis 2048-08-01, `galroot` bis 2044-06-05, `md_cert` (Dongle -> Radio, "CarService") nur bis 2027-03-04. Ob libautoreceiver das Ablaufdatum prueft, ist offen; falls ja, faellt MITM ab Maerz 2027 auf Passthrough zurueck (ein weiterer Grund fuer Issue #75).
- `/data/wasm-hooks/mib2link.wasm` sha256 babbd7d6... = Release-Datei.
- Weitere aktive Paketaenderungen: `add_vendor_channel`, `video_in_motion`, `remove_tap_restriction`, `disable_driving_status`, `sdr_ui_override_enabled` (Thread aa-proxy-Hacks). Kollidieren nicht mit Kanal 0 / Typ 0x4D32.
- Das mitgesicherte Log endet vor dem Neustart mit MITM (letzter Start: "mitm: false", "running in passthrough mode", "initial loaded wasm script count=0", danach "Configuration saved"). Den Laufzustand belegt deshalb die App: "Tunnel aktiv (Dongle 10.0.0.1, gesendet 2, Fehler 0)" heisst, der Hook hat mit `aa=1` geantwortet; `aa=1` setzt der Hook nur, wenn er in den letzten Sekunden AA-Pakete gesehen hat, und Pakete sieht er nur im MITM-Modus. MITM + Hook liefen also. Die 2 Sendungen waren Test-Pings (`ping=<zeit>`).
- "Tempolimit: -- (aus)": `LimitService` startet erst, wenn die AA-Fahrzeug-App im Auto auf dem Radio-Display einmal geoeffnet wird (Car-App-Sitzung sichtbar), und laeuft danach als Vordergrunddienst weiter, auch wenn auf Maps gewechselt wird. Kein Fehler.

## 5. Pruefen

| Stufe | Wo | Erwartung |
|---|---|---|
| Hook geladen | `GET /wasm-hooks` am Dongle | `loaded: true`, kein `error` |
| App -> Hook | Handy, "Tunnel testen" ohne laufendes AA | "Dongle bereit, Android Auto laeuft nicht ueber den Dongle" |
| Hook -> Radio | mit laufendem AA | App: "Tunnel aktiv"; `mods/log/aalink.log`: `L #1 len=.. ping=..` und `W /ramdisk/sdmods/aalink/ping.txt rc=33` |
| Tempolimit | AA-Fahrzeug in AA oeffnen, fahren | `aalink.log`: `L ... limit=50 osm`, `W /ramdisk/sdmods/aaapp/limit.txt rc=33`; `aacar.log`: `app limit 50`; MFA zeigt den Wert |
| Mitschnitt | `trace=1` | `aatrace.log`: `< ch=0 type=4d32` |

Bereits geprueft (ohne Geraet):

- Hook: `features/aa-link/hosttest/run.sh`, 38 Pruefungen in einem wasmtime-38-Host, der die Komponente wie aa-proxy-rs laedt (Komponentenmodell, synchron, Epoch-Unterbrechung, WASI p2, Standardgrenzen 5 MiB Speicher).
- Radio: `emu_rc42.py` 50 Pruefungen im echten Binary mit der echten Bibliothek (v62 und v7), alle aelteren Suiten wie bei RC41.
- App: `features/aa-carapp/android/hosttest/run.sh`, WsLinkTest 14 Pruefungen gegen einen kleinen WebSocket-Server (Begruessung, Ping, fremdes Thema, fragmentierte Antwort, fehlender Hook). Die Android-Teile (DongleLink, Bildschirme) sind nur uebersetzt.

## 6. Offene Punkte und Risiken

- Welche aa-proxy-rs-Version auf Daniels Dongle laeuft und ob dort MITM schon an ist, ist nicht bekannt (Konfigurationsexport steht aus). MITM und WASM kosten Rechenzeit auf dem Dongle: jedes Paket wird ent- und wieder verschluesselt und fuer den Hook kopiert. Ob die AAWireless-1-Hardware dabei 60 fps haelt, muss die Fahrt zeigen. Ruckelt es: Hook loeschen bzw. `mitm` aus, dann ist alles wie vorher.
- Ob die VW-Bibliothek einen unbekannten Typ auf Kanal 0 bis zu `Controller::routeMessage` durchreicht, ist auf dem Geraet nicht belegt (in den gesicherten Logs steht bisher keine Steuernachricht, die `six_route` behandelt haette). Kommt nichts an: `trace=1` zeigt, ob der Frame den Wrapper erreicht.
- Ein eingefuegter Kanal-0-Frame kann zwischen den Teilen einer mehrteiligen Nachricht eines anderen Kanals liegen. Das AA-Protokoll setzt je Kanal getrennt zusammen und das Handy mischt selbst so; fuer die VW-Bibliothek 1.3 ist es nicht eigens geprueft.
- Kein Rueckkanal: die App weiss, dass der Dongle gesendet hat, nicht, dass das Radio geschrieben hat. Dafuer gibt es `aalink.log` und die Anzeige selbst.
- Jedes Geraet im WLAN des Dongles kann solche Nachrichten schicken (wie schon jede andere Funktion des Dongle-Webservers). Die Radio-Seite nimmt nur das feste Format an und schreibt nur zwei feste Verzeichnisse auf der Ramdisk.
- OSM-Daten brauchen Mobilfunk (Overpass), wie seit App 0.6. Offline-Daten sind nicht gebaut.

## 6a. aa-link ohne MITM und ohne WASM (Frage Daniel 2026-12-02, Backlog)

Daniel will `mitm` am Dongle abschalten, sobald die Hacks aus seiner aa-proxy-Konfiguration radioseitig nachgebaut sind (das Radio ist TLS-Endpunkt und kann ServiceDiscovery, dpi, Sensoren usw. selbst aendern). Der Hook `mib2link` laeuft dann nicht mehr: ohne MITM ist die Nutzlast Handy <-> Radio TLS-verschluesselt, der Dongle hat keinen Schluessel und kann keinen verschluesselten Frame erzeugen. In aa-proxy-rs (`src/mitm.rs`, `proxy()`, Zweig `passthrough = !cfg.mitm || cfg.runtime_mitm_failed`) werden im Durchreich-Modus weder `pkt_modify_hook` noch die WASM-Hooks aufgerufen.

Stand Dongle laut Daniels Export vom 2026-12-02 (enthaelt `aa-proxy-rs.log` und `messages`, keine `config.toml`): AAWireless 1, aa-proxy-rs Build 20261030_150516, git 96ceaac-br#740b7f4, Log-Zeile "running in passthrough mode (MITM disabled in config)". Diese als gut bezeichnete Konfiguration lief also bereits ohne MITM; der Hook `mib2link` wuerde dort nicht laufen. Ob dieser Build die WASM-Hooks und `/ws` enthaelt, zeigt das Log nicht.

Gepruefte Ersatzwege:

| Weg | Befund |
|---|---|
| A. Klartext-Frame im Durchreich-Modus | Der AA-Frame-Kopf (Kanal, Flags, Laenge) ist immer unverschluesselt; verschluesselt wird je Frame, angezeigt durch Flag 0x08. aa-proxy-rs zerlegt auch im Durchreich-Modus in ganze Frames (`read_input_data` liest Kopf, dann Nutzlast; `proxy()` reicht `Packet`-Objekte weiter). Ein zusaetzlicher Frame Kanal 0, Flags 0x03 (FIRST+LAST, ohne 0x08), Nutzlast `4D 32` + Text laesst sich also zwischen zwei Frames Richtung Radio einreihen, ohne TLS und ohne Rechenlast. Dongle: kleiner Patch an aa-proxy-rs noetig (WebSocket-Ereignis -> Packet in die Sendeschlange der HU-Seite, etwa 30 Zeilen), als eigener Build oder Upstream-PR. Radio: statisch geklaert, die VW-Bibliothek nimmt Frames ohne 0x08 auf Kanal 0 an (Abschnitt 6a.1); am Geraet noch zu belegen. |
| B. Kanal, den eine Dritt-App vom Handy aus fuellt | Medien-Metadaten (MediaSession Titel/Interpret): kommt beim Radio entschluesselt an, geht technisch, aber nur solange unsere App die aktive Medienquelle ist; verdraengt Spotify usw. und schreibt den Text ins Radio-Display. Navigationsstatus (Car App Library `NavigationManager`): nur fuer die aktive Navigations-App, kollidiert mit Google Maps und aanav. Benachrichtigungen: im Protokoll 1.3 kein Datenkanal zum Radio (werden ins Video gerendert). Kein brauchbarer Dauerweg. |
| C. Zweite USB-Funktion am Dongle (Composite: Accessory + CDC-ACM/ECM) | Unabhaengig vom AA-Strom, aber: Gadget-Aufbau von aa-proxy-rs aendern, QNX-Treiber im Radio noetig (devc-serusb bzw. USB-Netz), Verhalten des VW-USB-Managers bei Composite-Geraeten unbekannt, AOA-Umschaltung (Re-Enumeration) muss beide Funktionen ueberleben. Hoher Aufwand, hohes Risiko fuer die AA-Verbindung selbst. |
| D. Eigener TCP-Weg Dongle <-> Radio | Kein gemeinsames Netz: Dongle-WLAN 5 GHz AP fuers Handy, Radio nur 2,4 GHz, PAN/RFCOMM am Radio gesperrt (PR #71). Nur ueber C (USB-Netz). |
| E. MITM nur fuer Kanal 0 | Nicht moeglich: eine TLS-Sitzung fuer alle Kanaele; wer einen Frame aendert oder einfuegt, braucht den Sitzungsschluessel und muss dann alles umschluesseln. |

Empfehlung: Weg A. Reihenfolge: (1) RC42 mit MITM + Hook am Geraet pruefen (belegt den Radio-Teil), (2) im Disassembly klaeren, ob der Empfangspfad Klartext-Frames nach dem Handshake annimmt, sonst `link.c` an die Frame-Ebene haengen (RC43+), (3) aa-proxy-rs-Patch "inject plaintext frame" bauen, App bleibt unveraendert (gleiches WebSocket-Format). Bis dahin MITM anlassen, solange der Link gebraucht wird.

### 6a.1 Statische Pruefung Radio: Klartext-Frame auf Kanal 0 wird angenommen (2026-12-02)

Quelle: `libautoreceiver.so.1` (Variante v62; `ChannelManager::decodeFrame` ist byteidentisch zu v6), disassembliert mit llvm-objdump, Symbole aus der dynamischen Symboltabelle.

- `ChannelManager::decodeFrame` (0x724b0): liest Kanal, Flags, Laenge (und bei FIRST die Gesamtlaenge) aus dem Kopf. Bei 0x7268c..0x726a4: `ldr r0,[this,#0x818]` (SslWrapper), `cmp r0,#0; beq ende`, dann `ldrb r2,[frame,#1]; tst r2,#8; beq ende` mit Rueckgabe 0. Entschluesselt (`decryptionPipelineEnqueue/Dequeue`) wird also nur, wenn Flag 0x08 gesetzt ist. Ein Frame ohne 0x08 geht unveraendert weiter, auch nach dem Handshake; einen Zustand "ab jetzt nur noch verschluesselt" gibt es in dieser Funktion nicht.
- `ChannelManager::checkFragment` (0x739e4), 0x73bc0..0x73be8: `tst flags,#8; bne ok`; sonst `ldrb r3,[frame,#0]` (Kanal), `cmp r3,#0`, bei Kanal != 0 Fehler -3, bei Kanal 0 ok. Unverschluesselte Frames sind also genau auf Kanal 0 erlaubt, auf allen anderen Kanaelen werden sie abgewiesen.
- Danach derselbe Weg wie fuer verschluesselte Frames: `framesToMessage` -> `MessageRouter::routeMessage` (0x7f7ec, keine Flag-Pruefung, holt den Kanal-Handler und ruft dessen virtuelle Methode mit dem Typ aus `extractType`) -> Controller -> `six_route`.

Folgerung: Weg A braucht auf der Radio-Seite keine Aenderung, RC42 `link.c` reicht. Die Wahl von Kanal 0 fuer `mib2link` ist dafuer Voraussetzung. Zu beachten im Dongle-Patch: nur als Einzel-Frame (Flags 0x03) senden und nicht, waehrend eine mehrteilige Kanal-0-Nachricht in Richtung Radio offen ist (`checkFragment` prueft die Fragmentfolge je Kanal; der Zustand ist am unverschluesselten Kopf ablesbar). Am Geraet noch nicht belegt.

### 6a.2 Ist der Dongle-Patch noetig? (Frage Daniel 2026-12-02)

aa-proxy-rs verwirft im Durchreich-Modus nichts; es fuegt nur nichts ein. Geprueft an Upstream `main` (Daniels Build 96ceaac vom 2026-10-30 kann davon abweichen) und an Daniels Log:

- Die App kann nicht in den AA-Strom schreiben. Die AA-Verbindung (TCP Handy -> Dongle Port 5288, im Log "MD TCP server bound to: 0.0.0.0:5288") oeffnet die Android-Auto-App von Google; eine andere App hat auf diesen Socket keinen Zugriff. Unsere App erreicht am Dongle nur den Webserver (Port 80, direkt oder ueber die companion reverse bridge 10.0.0.7:9998/9999 -> 127.0.0.1:80).
- Zwischen Dongle und Radio gibt es genau einen Kanal: das USB-Accessory-Gadget (Log: "accessory gadget bound (vid=18d1, pid=2d00)", FunctionFS, ein Bulk-Endpunktpaar). Das Radio liest daraus ausschliesslich AA-Frames. Kein Netz, keine zweite USB-Funktion.
- Im Durchreich-Zweig von `proxy()` (`src/mitm.rs`) wird nur weitergegeben, was von der Gegenseite gelesen wurde. Alle Stellen, die `hu_tx` (Senden Richtung Radio) benutzen, liegen im MITM-Teil. Die REST-Endpunkte (`/battery`, `/odometer`, `/tire-pressure`, `/inject_event`, `/input/key`, `/toll-card`) senden Richtung Handy und mit Flag ENCRYPTED, brauchen also ebenfalls MITM. `/ws` `script_event` geht nur an WASM-Hooks. companion_bt (RFCOMM 23/24) und die reverse bridge sind Zugaenge zum Webserver des Dongles, keine Wege zum Radio.

Folgerung: Ohne MITM gibt es im vorhandenen Code keine Stelle, die Daten vom Webserver in den USB-Strom zum Radio legt. Entweder MITM an + Hook `mib2link` (fertig), oder der Klartext-Patch aus 6a (dann eigenes Dongle-Image oder Upstream-Aufnahme).

## 7. Dateien

| Teil | Pfad |
|---|---|
| Dongle-Hook, Quelle | `features/aa-link/dongle-hook/` (Rust, Ziel wasm32-wasip2, `wit/world.wit` aus aa-proxy-rs) |
| Dongle-Hook, fertig | `release/aa-link/mib2link.wasm` (sha256 in `SHA256SUMS.txt`) |
| Hosttest Hook | `features/aa-link/hosttest/` |
| Radio | `release/rc42-aa6l/` (`link.c`, Aenderungen in `six.c`, `cfg.c`, `aa.c`, `emu_rc42.py`, `menu_rc42.py`) |
| App | `features/aa-carapp/android/` (`WsLink.java`, `DongleLink.java`, `LimitService.java`), APK `release/aa-carapp/AA-Fahrzeug.apk` |
| SD-Paket | Projektdateien `rc42-aa6l/` |
