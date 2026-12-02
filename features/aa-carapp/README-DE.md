# AA-Fahrzeug: VW-CAR-Menü als Android-Auto-App (v0.6, Prototyp)

Stand 30.11.2026, MIB2 Delphi 3Q0 035 874 C, MST2_EU_VW_P0879D. Nicht am Gerät getestet.

## Idee und Ergebnis der Machbarkeitsprüfung

Ziel: CAR-/SOUND-Funktionen des Radios (Fahrzeugwerte, Reifendruck, Klang) schön innerhalb von Android Auto.

| Weg | Ergebnis |
|---|---|
| Radio legt eine eigene App in den AA-Launcher | **geht nicht**. Alle AA-Apps kommen vom Handy, das Protokoll hat dafür nichts. |
| Eigene Oberfläche im AndroidAuto-Prozess (über das AA-Bild malen) | machbar, aber eigener C-Renderer nötig. Touch läuft über die Java-HMI (`DSIAndroidAuto2.postTouchEvent`), wäre abfangbar. Viel Aufwand, sieht nie wie AA aus. Zurückgestellt. |
| **APK mit Car App Library + Server im Radio** | **gewählt**. Sieht aus wie jede AA-App, ist während der Fahrt bedienbar (AA-Vorlagen). Private Apps erscheinen, weil das Radio als „Desktop Head Unit“ auftritt. |

Verbindung Handy <-> Radio (v0.2): **Bluetooth-PAN** (empfohlen) oder ein gemeinsames WLAN. USB ist von AA belegt (bei Daniel über aa-proxy-rs), der AA-Vendor-Extension-Kanal ist Google-signierten Apps vorbehalten, und das ALPS-BT-Modul bietet dem QNX keinen freien SPP/RFCOMM-Datenkanal (SPP nur intern für PIM/Nachrichten).

### Bluetooth-PAN (v0.2)
Daniels Handy-WLAN hängt am aa-proxy-rs (Wireless AA), ein gemeinsames WLAN mit dem Radio geht also nicht. PhoneServer kennt aber das Profil **PANU** (Strings `PANU`, Interface `pan0` im WLAN/BT-Stack `/dev/d_ugzzf`), und `DSIBluetooth` hat `requestConnectService(addr, SERVICETYPE_PAN_NAP=262144, role)` — dieselbe Funktion, mit der die VW-Telefon-HSM (`StateBluetoothServiceConnectInit`) Profile verbindet.
- Handy: Bluetooth-Tethering an (Handy = NAP, teilt seine mobilen Daten, das WLAN bleibt frei).
- Radio (`pan=1` in mods/aaapp.cfg / GEM „Verbindung Bluetooth“): aaapp ruft alle `pan_every` s `requestConnectService` für das gekoppelte Telefon (das mit aktiver Verbindung, sonst `pan_addr`), solange pan0 keine Adresse hat. `aaapp.sh` startet `dhcp.client -i pan0` im BT-Stack und meldet die Adresse über `pan.up`. aaappd lauscht dort schon (INADDR_ANY im selben Stack).
- App: sucht das Radio in ihren eigenen /24-Netzen (Tethering-Netz) per `GET /ping`, ohne Bindung ans WLAN.
- Unbekannt bis zum Test: ob PANU in dieser Codierung freigeschaltet ist (`updateSupportedBTProfiles`, Bit 1048576, steht im hmi-ext.log), ob das Handy NAP anbietet (`bt_info` im GEM zeigt `bietet=` mit Bit 262144 = „(NAP!)“) und welche `pan_role` nötig ist. Nebenwirkung: Das Radio bekommt über pan0 eine Default-Route zum Handy-Internet.
- Alternative über den aa-proxy (Pi) verworfen: Das Radio-WLAN kann nur 2,4 GHz und kommt so nicht ins (meist 5-GHz-)Proxy-WLAN. USB-Ethernet neben AOA am Proxy würde Änderungen am Proxy-Image und am MIB-USB-Stack brauchen.

### PAN-Patch (v0.4, Standard aus)

Befund am Gerät (2026-11-30): Das Radio meldet `updateSupportedBTProfiles = 65538`
(HFP + A2DP). PAN fehlt, weil der PhoneServer es nicht abbildet. Codierungen
helfen nicht. Das ALPS-Modul (CSR8311, Stack auf dem Modul) kennt PANU
(ALPS-Funktion Bit 19 = 0x80000), und der Treiber legt `pan0` schon an.

`mods/aaapp/pspatch` schreibt nur in den Speicher des laufenden PhoneServer
(`/proc/<pid>/as`). Keine Datei wird geändert, nach einem Neustart ist alles
original, und der AP-Schutz ist nicht betroffen. Vor jedem Schreiben prüft
pspatch die Firmware-Signatur (String an 0x4b68c4) und die Original-Bytes.

| Patch | Adresse | Inhalt |
|---|---|---|
| P1 Daten | 0x4ce81c | Tabelle ALPS-Bit → DSI-Profil, Eintrag Bit 19: 0 → 0x100000 (PAN_USER) |
| P2 Code | 0x31b188 (7 Wörter) | DSI-Dienst → ALPS-Funktion: PAN_NAP/PAN_USER → 0x80000 (PANU); ersetzt nur den Fehler-Log-Zweig für „Ergebnis 0“ |
| P3 BSS | 0x4cec00 / 0x503040 | enabledFunctions_ \|= 0x80000, disabledFunctions &= ~0x80000 |

Danach schickt die hmi-ext-Komponente `bt_reconf`, also
`DSIBluetooth.requestSetA2DPUserSetting(<aktueller Wert>)`. Der PhoneServer
konfiguriert seine Bluetooth-Dienste dann neu, jetzt mit PANU. Das ist
derselbe Weg wie der OEM-Menüpunkt „Bluetooth-Audio“. Am Desktop geprüft:
Host-Test (`radio/test/run.sh`) und Emulation der gepatchten Funktionen
(0x426 → 0x10002 = Gerätewert, mit Bit 19 → 0x110002; PAN_NAP → 0x80000).

Ablauf im Auto: GEM „PAN-Patch prüfen“ (`aaapp.sh patch_check` + `patch_probe`,
schreibt nichts), dann „PAN-Patch anwenden“ (`patch_apply`), dann
„Bluetooth-PAN verbinden“. `pan_patch=1` in `mods/aaapp.cfg` wendet den Patch
bei jedem Start automatisch an, sobald Bluetooth läuft.
`aaapp.sh patch_undo` nimmt ihn zurück.

Risiko: Stürzt der PhoneServer ab, fallen Telefon und Bluetooth aus, bis das
Radio neu startet. Bleibende Schäden gibt es nicht.

### AA-Mods-Einstellungen und Logs in der App (v0.5)

- Kachel **AA-Mods**: zeigt dieselben Seiten wie das GEM-Menü „AA-Mods“. Die App holt sie mit `GET /m?a=catalog` (aaappd ruft `menu.sh catalog` auf). Jede Auswahl führt genau den menu.sh-Befehl aus, den auch GEM ausführt (z. B. `set copy 3`, `switch ENABLE_SSH on`). Dadurch gelten Prüfungen und Abhängigkeiten an einer Stelle, und das GEM-Menü bleibt Pflicht in jedem Paket. Erlaubt sind nur bestimmte erste Wörter (catalog status variant set unset ident proto defaults switch app car nav keys cp wlanign net restart reboot), Wörter nur `[A-Za-z0-9_.:=*-]`, ohne PIN (Wunsch Daniel). Änderungen an aa.cfg, Variante und Schaltern wirken wie im GEM erst bei der nächsten AA-Verbindung bzw. beim nächsten Neustart; menu.sh meldet das in seiner Antwort.
- Kachel **Logs**: listet `mods/log` (`GET /l`), zeigt das Ende einer Datei (`GET /l?<name>`) und exportiert alle Logs als ZIP nach Downloads auf dem Handy. Auf dem Handy-Bildschirm gibt es zusätzlich „Radio-Logs als ZIP exportieren und teilen“.
- aaappd bekommt dafür von aaapp.sh `-l <Karte>/mods/log` und `-m /ramdisk/sdmods/menu/menu.sh`.

### Tempolimit aus OpenStreetMap (v0.6)

Android Auto überträgt kein Tempolimit, und das Radio schickt keine Verkehrszeichen ans Kombi. Deshalb liefert die App einen eigenen Wert:
- Ein Vordergrund-Dienst (`LimitService`, Typ Standort) läuft, solange Android Auto die App-Sitzung hat. Er wird gestartet, sobald die App im Auto sichtbar ist, und läuft danach auch neben Maps weiter.
- Standortquelle: Androids Fused Location Provider (ab Android 12, sonst `gps`), 1 s. Die App nimmt also, was Android liefert, und folgt damit derselben Logik wie Maps: speist Android Auto die Autoposition ins Handy ein, kommt sie hier an, sonst die Handyposition. Die App kann die Quelle nicht selbst wählen, Android Auto bietet Apps dafür keine Schnittstelle.
- Quellen-Log `handy-gps.log` (App-Dateien, Rotation bei 2 MB nach `handy-gps.1.log`, im Log-ZIP unter `handy/`): je Fix `prov`, `mock`, `acc`, `spd`, `brg`, `alt`, `lat`, `lon` und die Extras des Fixes; bei jedem Wechsel von Provider oder Mock-Flag eine Zeile `QUELLE alt -> neu (angefragt fused)`, dazu `START`/`STOP`. Zum Abgleich mit `tx=1` im Radio-`gps.log` (RC28-GPS v2): Sendet das Radio Positionen ans Handy und tauchen sie hier nicht als eigene Quelle auf, nutzt Android sie nicht. Die Werte-Seite zeigt die aktuelle Quelle hinter dem Tempolimit.
- Limit-Daten: OpenStreetMap `maxspeed`. Die Wege im Umkreis von 400 m kommen per Overpass-API (`way(around:400)[highway~...]; out tags geom;`). Nach 250 m oder 10 min wird nachgeladen.
- Wahl des Weges (`OsmLimit`, Host-Test `android/hosttest/run.sh`): Abstand bis 35 m plus Kursabweichung, `maxspeed:forward/backward` je nach Fahrtrichtung, Gegenrichtung auf Einbahnstraßen stark bestraft. Ein neuer Wert gilt erst, wenn er zweimal hintereinander erkannt wird.
- Abbildung: Zahl, `mph`, `none` → frei, `DE:urban` → 50, `DE:rural` → 100, `DE:motorway` → frei, `zone30` → 30, `walk`/`living_street` → 7. `signals`/`variable` und Straßen ohne `maxspeed` ergeben keinen Wert.
- Alle 5 s schickt die App `GET /s?limit=80+osm` an aaappd. aaappd prüft den Wert (5..300 oder `frei`) und schreibt ihn atomar nach `/ramdisk/sdmods/aaapp/limit.txt`. hmi-ext aacar nutzt die Datei nur, solange sie höchstens 15 s alt ist ({limapp}, Reihenfolge Kamera > App > Navi). Gibt es keinen Wert oder ist GPS älter als 10 s, sendet die App nichts.
- Auf dem Handy: Schalter „Tempolimit aus OpenStreetMap ans Kombi senden“ (Standard an), Standort-Berechtigung, Hinweis „© OpenStreetMap-Mitwirkende (ODbL)“. Die Position geht dafür an die Overpass-API.

## Aufbau

```
Handy: App "Fahrzeug" (Android Auto)          Radio
  RadioLink --HTTP 7313 (WLAN)--> aaappd  (nativ, SOCK=/dev/d_ugzzf, aus mods/aaapp)
          <--UDP-Bake 7314-------    |  Dateien in /ramdisk/sdmods/aaapp
                                     v  values.txt / cmd.txt / res.txt
                              hmi-ext Komponente aaapp (Java-HMI)
                                     |  aacar.Component.value(...)  (passive DSI-Taps)
                                     |  DSICarComfort.setRDKPressureChanged()
```

Warum eine native Brücke: Die Java-HMI öffnet Sockets im Standard-Netzwerkstack, das WLAN (wlan0/wlan1/pan0) liegt aber in einem eigenen io-pkt-Stack `/dev/d_ugzzf`. `aaappd` läuft mit `SOCK=/dev/d_ugzzf` und schiebt nur Text zwischen App und RAM-Dateien hin und her.

### Protokoll (HTTP/1.0, mit dem Browser testbar)
- `GET /ping` -> `aaappd 1`
- `GET /v` -> `values.txt`: `ts=`, `aacar=1|0`, `v.<key>=` (gbx oil cool out volt gear brake cons range tank tfl tfr trl trr rpm boost kw nm latg longg), `rdk.cmd`, `rdk.last`, `car.<DSI-Methode>=` und `snd.<DSI-Methode>=` (Rohwerte, was die VW-HMI empfängt)
- `GET /c?<befehl>` -> `OK …` / `ERR …`. Befehle v0.1: `ping`, `rdk_set`. Zeichen nur `[a-z0-9_.=-]`, max. 40.

### Reifendruck SET
Die VW-HMI ruft bei CAR > Reifen > SET in `HsmTargetCarService.sendingPressureChange()` genau `DSICarComfort.setRDKPressureChanged()` auf (HMI-Event 1073744973). aaapp ruft dieselbe DSI-Funktion über den DSIProxy auf (Target 1540002/1540003 wie aareboot). In der App mit Bestätigungsschritt, im Radio per `rdk=0` sperrbar.

### Sound (v2)
`DSISound` hat setVolume/Bass/Treble/Balance/Fader/setPresetEQ/setPresetPosition (vermutlich Dynaudio-Klangcharakter/-Fokus), die ersten zwei int-Argumente sind aber noch unklar. v0.1 protokolliert deshalb nur passiv, was `DSISoundListener` liefert (`log=1` -> mods/log/hmi-ext.log). Daraus wird v2 gebaut.

## Was das Radio liefern kann und was nicht
- Live am GTD (aacar-Log 30.11.): Getriebeöl, Motoröl, Kühlmittel, Außentemperatur, Bordspannung, Verbrauch, Bremsdruck. Drehzahl, Ladedruck, Gang, Geschwindigkeit kommen auf diesem Auto als 0 (ViewOption NOT_ACCESSIBLE).
- Klima: `DSICarAirCondition` hat nur Bedienwerte (Temperatur, Gebläse, AC …). Kältemitteldruck/-temperatur, Kompressordrehzahl, Regelventil gibt es im Radio nicht (nur `BCmEEnergyFlowComfort.airConditionCompressor` als Ein/Aus, falls vorhanden).
- Freie CAN-Botschaften / Diagnose anderer Steuergeräte: Der CAN gehört dem VIP (TI SYS/BIOS auf Cortex-M „Ducati“, VIP1/VIP2.bin, Protokoll HiSIP zum QNX). Dessen UDS-Teil ist der Diagnose-**Server** des Radios (Adresse 5F), keine Tester-Rolle gefunden. VIP-Firmware wird nicht verändert. Für Messwerte wie Klima (Steuergerät 08) ist ein OBD-Adapter, den die App direkt anspricht, der sichere Weg (offen).

## Installation (Test)
1. SD-Image mit `mods/aaapp/` (aaappd, aaapp.sh), `mods/aaapp.cfg` und einer HMI-Erweiterung, die `aaapp.Component` enthält.
2. GEM (MENU 10 s) -> AA-Mods -> „AA-Fahrzeug-App“ -> an. Das setzt `mods/ENABLE_AAAPP` und startet die Brücke sofort.
3. Bluetooth: Am Handy Bluetooth-Tethering einschalten, im GEM „Verbindung Bluetooth (pan=1)“ wählen (oder „Bluetooth-PAN jetzt verbinden“). Alternativ Handy und Radio im selben WLAN.
4. `release/aa-carapp/AA-Fahrzeug.apk` aufs Handy installieren (wird von GitHub Actions gebaut, fester Test-Schlüssel, Updates ohne Deinstallation). Die App öffnet auf dem Handy eine Testseite mit Status und Werten.
5. In Android Auto erscheint „Fahrzeug“ im Launcher.

Fehlersuche: Browser am Handy `http://<radio-ip>:7313/v`; GEM-Seite „Status anzeigen“, `aaappd.log`, `hmi-ext.log`.

## Sicherheit / AP-Schutz
- Keine Datei in /etc, /extbin oder /proc/boot wird verändert; alles im RAM (`/ramdisk/sdmods/aaapp`). Firewall-Regel nur im RAM per `pfctl -R` (wie ssh-fw.sh), PhoneServer-Neuladen stellt OEM-Zustand her.
- Java-Seite nur passive Interceptors (wie aacar), einzige schreibende Aktion ist `setRDKPressureChanged()` auf ausdrücklichen Befehl.
- `aaappd` ist mit `-marm` gebaut (GCC 4.4.2, QNX 6.5 SDP), schreibt nur in sein RAM-Verzeichnis, Befehle sind auf eine Whitelist an Zeichen beschränkt.
- Jeder im selben WLAN kann `/c?rdk_set` aufrufen. Im eigenen Hotspot unkritisch; ein Token kommt bei Bedarf in v2.

## Bekannte Grenzen v0.1
- CAR-Taste öffnet nicht direkt die App (AA erlaubt kein Starten einer bestimmten App vom Radio aus). aakeys kann AA nach vorne holen; die App startet man über ihr Symbol.
- Sound nur Platzhalter. Werte-Liste zeigt während der Fahrt nur so viele Zeilen, wie AA erlaubt (meist 6).
- Nicht am Gerät getestet: aaappd auf dem WLAN-Stack, pf-Regel, Broadcast-Bake, IOT-Kategorie bei Sideload.

## Dateien
- `android/` App (Java, Car App Library 1.4.0, minSdk 26), CI: `.github/workflows/aa-carapp-apk.yml`
- `radio/aaappd.c`, `radio/build.sh` (QNX-Build), `sd/mods/aaapp/` (aaappd, aaapp.sh), `sd/mods/aaapp.cfg`
- `boot-snippet.sh` (Block für boot.sh, Schalter ENABLE_AAAPP), `menu-aaapp.patch` (GEM-Seite v1), `menu-aaapp-v2.patch` (Bluetooth-Einträge, gegen Overlay 00d7ef6)
- `../aa-hmi-ext/src/aaapp/` (Java-Komponente), `aacar.Component.value()`

## 0.7 (2026-12-02): Tempolimit ueber den Wireless-AA-Dongle

Das Tempolimit geht jetzt zuerst durch den aa-proxy-rs-Dongle im Android-Auto-Datenstrom zum Radio (kein eigenes WLAN, kein Bluetooth-Tethering noetig) und nur ersatzweise direkt an aaappd. Neu: `WsLink.java` (WebSocket-Client), `DongleLink.java`, Dongle-Feld und Testknopf am Handy, Zeile "Weg ueber den Dongle" auf der Seite Verbindung. Voraussetzungen: Hook `mib2link` auf dem Dongle und AndroidAuto ab RC42 mit `link=1`. Alles dazu in `docs/analysis/aa-link-app-radio.md`. Hosttest: `android/hosttest/run.sh` (OsmLimit und WsLink).

## 0.8 (2026-12-02): Debug-Seite und Wartung ueber den Tunnel

Braucht AndroidAuto RC43-AA6M (`link=1`) und den Dongle-Hook `mib2link` 0.2 (`release/aa-link/mib2link.wasm`). Protokoll: `release/rc43-aa6m/README-DE.md`.

**Debug** (`DebugActivity.java`, Knopf am Handy): schickt Testwerte ohne Fahrt.
- Tempolimit (Zahl, `frei`, `--`): `limit=<v> debug`, 2 Minuten lang alle 5 s wiederholt (aacar zeigt `{limapp}` nur, solange die Datei hoechstens 15 s alt ist). Die OSM-Abfrage sendet in dieser Zeit nichts (`LimitService.pauseUntil`).
- Navigation: Manoever (AA-NextTurnEvent, z. B. 4 Abbiegen, 13 Kreisverkehr), Seite, Ausfahrtwinkel, Ausfahrtnummer, Entfernung, Sekunden, Strasse. Gesendet als `nav=S 1`, `nav=T side= ev= ang= num= img=0 rlen=0 road=<hex>`, `nav=D m= s= e3= u=`. "Anfahrt simulieren" zaehlt die Entfernung mit 50 km/h (14 m/s) herunter, "Zielfuehrung beenden" schickt `nav=S 2`. Einheit: unter 1000 m `u=1` (Meter, e3 = m*1000), sonst `u=2` (km mit einer Nachkommastelle, e3 = m).
- Handy-Akku (`ram=aa_battery|<prozent> 0 <kritisch>`), Titel/Interpret (`ram=media/now.txt|seq=..`, nur ASCII, Umlaute als ae/oe/ue), freie Nachricht, Status von Dongle und Radio.
- Der Hook haelt je Schluessel nur die neueste Nachricht. Deshalb wartet die App nach jeder `nav=`-Zeile, bis die Warteschlange des Hooks leer ist (`q=0` in der Antwort auf `?`), bevor die naechste kommt.

**Wartung** (`MaintActivity.java`, Dateizugriff in `RadioFiles.java`, Hosttest `hosttest/RadioFilesTest.java`, 31 Pruefungen gegen eine Simulation von Hook und Radio):
- Version und Changelog: `VERSION.txt` und `CHANGELOG.txt` der Karte, INFO des Radios, Paket-Status.
- Logs exportieren: `mods/log` rekursiv (Ordner = Name ohne Punkt, der LIST beantwortet), Core-Dumps nur auf Wunsch, ZIP in Downloads und Teilen. Lesen mit 6 gleichzeitigen READ-Anfragen zu 4000 Bytes.
- Einstellungen: aa.cfg, aanav.cfg, aacar.cfg, aaapp.cfg, aakeys.cfg oder ein freier Pfad. Laden, bearbeiten, Speichern (vorher Kopie als `<datei>.bak`). Wirkt nach AA neu verbinden bzw. Radio-Neustart.
- Schalter in `mods/`: anzeigen, anlegen, loeschen (wirkt beim naechsten Start).
- ZIP einspielen: Auswahl ueber den Android-Dateidialog, Pruefung vor dem Hochladen (Kartenformat; ein einzelner Oberordner wird weggelassen; `mods/log/`, `aaflash/`, `__MACOSX` werden uebersprungen; Namen mit Leerzeichen und ein `mods/` ohne `mods/boot.sh` werden abgelehnt). Upload nach `aaflash/up_<zeit>/` mit WRITE-Bloecken zu 8000 Bytes (Rueckfall auf 4000, wenn nichts ankommt), danach `READY`. Geht ein Block verloren, meldet das Radio beim CLOSE die geschriebene Laenge und die App macht im Anhaenge-Modus dort weiter. Aktivierung und Rueckfall: `features/aa-flash/README-DE.md`. Knoepfe "Neue Version sofort als gut bestaetigen" (loescht `aaflash/TRIAL`) und "Rueckfall" (legt `aaflash/ROLLBACK` an).
- Waehrend einer Uebertragung bleibt der Bildschirm an. Android Auto sollte im Vordergrund laufen: die Befehle fahren auf den Paketen Handy -> Radio mit (bis 8 je Paket), ohne Video gibt es davon nur etwa einen pro Sekunde.
- Geschwindigkeit ist nicht gemessen. Grobe Schaetzung: bei 100 KB/s dauert der gesamttest (ca. 44 MB entpackt) rund 7 Minuten.

## 0.9 (2026-12-02): Upload pruefen, Radio aus der App neu starten

Daniel: "bau direikt ein das gerprüft wird ob die zip angekommen ist und lass die appo fragen ob er das radio neustarten soll".
- Nach dem Upload liest die App von jeder Datei auf der Karte 2 Bytes ab Groesse-1 (READ). Richtig ist genau 1 Byte, gleich dem letzten Byte im ZIP, plus Dateiende-Status. Das belegt die Groesse auf der Karte und das Ende der Daten, ohne Pruefsumme. Leere Dateien muessen 0 Bytes liefern. Fehlerhafte Dateien werden bis zu zweimal neu hochgeladen. Erst wenn alle stimmen, legt die App `READY` an. Vorher aktiviert `delphi.sh` nichts und loescht den Upload beim Start.
- Danach fragt die App "Radio jetzt neu starten?". Zusaetzlich gibt es den Knopf "Radio jetzt neu starten".
- Neustart-Weg (keine AP-Datei, kein neuer Radiocode): die App schreibt `ram/hmi_reboot.req`. Die HMI-Komponente aareboot (im HMI-Jar, prueft alle 2 s) benennt die Datei in `hmi_reboot.done` um und ruft `DSIPowerManagement.rebootSystem()` auf, wie VW nach einem Software-Update. Auf dem Geraet belegt: `mods/log/reboot.log` 2026-12-02 13:01:41 Anforderung, 13:02:00 "Neustart erfolgt". Die App schreibt bewusst kein `mods/log/reboot.pending`: sonst wuerde boot.sh im naechsten Start den einen AUTO_REBOOT unterdruecken, den es braucht, wenn das Paket ein neues HMI-Jar installiert.
- Anzahl Neustarts: normal **einer**. `delphi.sh` laeuft beim Start vor `boot.sh`, tauscht per `mv` und startet dann im selben Start das neue `mods/boot.sh`, das erst danach alles nach /ramdisk kopiert. Nur wenn das Paket `mods/INSTALL_HMI_EXT` mit einem geaenderten HMI-Jar enthaelt, startet boot.sh (AUTO_REBOOT) einmal selbst neu, weil die HMI das Jar nur beim Start laedt. Dieser zweite Start kommt vor 150 s und zaehlt im Probelauf als Start 2 von 3, ein Rueckfall entsteht dadurch nicht. Nimmt aareboot die Anforderung nicht innerhalb von 8 s an, entfernt die App die Anforderung wieder und meldet "bitte von Hand neu starten".
- Das Radio entpackt nichts: die App entpackt das ZIP auf dem Handy (java.util.zip), laedt jede Datei einzeln hoch, `delphi.sh` verschiebt beim Start nur mit `mv`.
- Hosttest RadioFilesTest 35 Pruefungen (neu: verkuerzte Datei wird erkannt und neu geladen, Neustart mit und ohne aareboot).

## 0.9.1 (2026-12-02): Debug-Wiederholung app-weit, debug.log

Befund Test 15:26 (`docs/test-20261202-1526-auswertung.md`): nur das erste `limit=80 debug` kam an, aacar verwarf es nach 15 s. Die Wiederholung hing an der Debug-Seite. Jetzt laufen Wiederholung (2 min alle 5 s) und Anfahrt-Simulation app-weit weiter, auch wenn die Seite zu ist. Jeder Sendeversuch steht in `debug.log` (App-Ordner, 256 KB, eine Vorgaengerdatei) und kommt im Log-Export als `handy/debug.log` mit. Hinweis auf der Seite: Debug-Pfeile nur ohne laufende Google-Zielfuehrung testen. Log-Export ueberspringt Namen mit `..` oder Leerzeichen.

## 0.9.2 (2026-12-02): leere Karte im Betrieb bespielen

Frage Daniel: leere Karte im laufenden Radio einlegen und ueber die App bespielen. Befund RC-Thread (`docs/rc45-ton-lag-kerne-kartenwechsel.md` Abschnitt 4): der Upload geht, aber auf einer leeren Karte gibt es kein `delphi.sh`, das `aaflash/up_*` beim Start aktivieren koennte.
- Fehlt `delphi.sh` in der Kartenwurzel (READ von 1 Byte schlaegt fehl) und enthaelt das ZIP eins, schreibt die App die Dateien direkt in die Wurzel statt nach `aaflash/`. Es gibt nichts zu sichern und keinen Rueckfall.
- `delphi.sh` kommt als letzte Datei, erst nachdem alle anderen geprueft sind (Groesse + letztes Byte). Ein abgebrochener Upload hinterlaesst so nie eine Karte, von der das Radio startet. Kein `READY` noetig.
- Beim naechsten Start ruft rc wie immer `/sdcN/delphi.sh` auf.
- Voraussetzungen: FAT32 (exFAT/NTFS mountet QNX nicht), die Karte muss im selben Steckplatz wieder unter dem Pfad aus `/ramdisk/sdmods/card` erscheinen. Offene Log-Dateien des Blobs zeigen nach dem Kartenwechsel ins Leere (Logs bis zum Neustart verloren), die Dateiuebertragung oeffnet jede Datei neu und ist davon nicht betroffen.
- Hosttest RadioFilesTest 38 Pruefungen (neu: leere Karte, Reihenfolge delphi.sh zuletzt, Karte mit delphi.sh weiter ueber aaflash).

## 0.9.3 (2026-12-02): Tempolimit startet auch ohne AA-App-Bildschirm, Log-Knopf ueber den Tunnel

Befund Screenshot Daniel 19:08: "Tempolimit: -- (aus)" trotz Haken, "ERR Export: kein Radio" trotz "Tunnel aktiv".
- Ursache Tempolimit: `LimitService` startete nur, wenn die App "Fahrzeug" in Android Auto geoeffnet wurde (`FahrzeugService`, Session `onStart`). Wer nur Google Maps nutzt, hatte nie eine OSM-Abfrage, also nie ein Limit. Jetzt startet die Handy-Seite den Dienst beim Oeffnen (Vordergrund, damit Android den Standortdienst erlaubt) und beim Setzen des Hakens; Haken weg = Dienst aus. Der Dienst beendet sich selbst nach 15 min ohne erreichbares Radio (weder Dongle noch direkt).
- Ursache Export: der alte Knopf auf der Hauptseite nutzte nur den direkten Netzweg zu aaappd (`RadioLink`, "suche Radio im Netz"). Ist der Tunnel aktiv, oeffnet er jetzt die Wartungsseite und startet dort den Export ueber den Tunnel.
- Statuszeile: bei aktivem Tunnel "Radio ueber den Dongle-Tunnel erreichbar" statt "suche Radio im Netz".

## 0.9.4 (2026-12-02): OSM ueber Mobilfunk, Tempolimit-Status im debug.log

Log 19:25: Dienst laeuft jetzt (aalink `limit=-- osm`, MFA-Seite `Limit --`), aber kein Wert. Der Grund ist im Log nicht sichtbar, weil der Status der OSM-Suche nirgends stand.
- Waehrend Wireless-AA ist das Handy-WLAN der Dongle ohne Internet. Die Overpass-Abfrage ging ueber das Standardnetz. Jetzt waehlt die App ausdruecklich ein Netz mit bestaetigtem Internet, das kein WLAN ist (Mobilfunk), sonst das Standardnetz.
- Jede Aenderung des Tempolimit-Status ("lade OSM", "OSM nicht erreichbar (...)", "Strasse ohne maxspeed (...)", "OSM <typ>") steht in `debug.log` (Export `handy/debug.log`).
