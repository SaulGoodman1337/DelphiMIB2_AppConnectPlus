# AA-Fahrzeug: VW-CAR-Menü als Android-Auto-App (v0.2, Prototyp)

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
