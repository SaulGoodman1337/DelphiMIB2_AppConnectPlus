# Native Wireless Android Auto – Machbarkeit (Issue #14)

Stand 30.11.2026. Nur statische Analyse plus Live-Ausgaben, die der Eigentümer geschickt hat. Am Radio wurde nichts verändert.
Firmware MST2_EU_VW_P0879D, Gerät 3Q0 035 874 C (Delphi, J6/DRA74x, QNX 6.5).

## Kurzfassung

| Baustein | Befund | Bewertung |
|---|---|---|
| Video- und Steuerdaten über TCP statt USB | Der Transport in `AndroidAuto` ist eine austauschbare Klasse mit drei Methoden (stop, read, write) | **machbar**, überschaubarer Aufwand |
| WLAN-Hardware | ALPS UGZZF (CSR UniFi), AP- und Client-Modus vorhanden, Hotspot existiert | **vorhanden, aber nur 2,4 GHz** |
| Bluetooth-Handshake (RFCOMM-Dienst mit AA-UUID) | Der BT-Stack läuft komplett im ALPS-Modul. Der Host bekommt nur HFP, A2DP/AVRCP, PBAP, MAP, DUN und PAN, aber keinen frei belegbaren RFCOMM-Dienst | **im Radio nicht machbar** ohne Änderung der Modul-Firmware |
| Autorisierung, TLS, Protokoll | Läuft unverändert in `libautoreceiver` über den Transport. aa-proxy beweist, dass dieser Empfänger mit einem drahtlos verbundenen Handy funktioniert | **unverändert nutzbar** |

**Ergebnis:** Ein vollständig im Radio laufendes Wireless AA ist nicht realistisch, weil das Bluetooth-Modul keinen eigenen RFCOMM-Dienst zulässt und dessen Firmware (Renesas SH, big-endian, 10 MB) neu zu flashen ein hohes Brick-Risiko für Telefon und BT hat.
Machbar ist ein **Hybrid**: Das Handy verbindet sich mit dem WLAN-Hotspot des Radios und spricht AA per TCP direkt mit `AndroidAuto`. Nur der kurze Bluetooth-Handshake kommt von einem kleinen Zusatzgerät, z. B. dem vorhandenen aa-proxy-Pi oder einem ESP32.
Wegen 2,4 GHz und Funk-Koexistenz mit Bluetooth im selben Modul wird das voraussichtlich **nicht besser als der heutige aa-proxy-Weg über 5 GHz**. Der Gewinn ist vor allem: kein USB-Kabel zum Pi und ein Gerät weniger im Datenpfad.

## 1. Wie Wireless AA funktioniert

1. Das Handy ist per Bluetooth mit dem Auto gekoppelt. Gearhead sucht per SDP einen RFCOMM-Dienst mit der AA-UUID `4de17a00-52cb-11e6-bdf4-0800200c9a66` und erwartet zusätzlich ein Headset/HFP-Profil desselben Geräts (aa-proxy registriert dafür ein „Fake-Headset“).
2. Über RFCOMM: Head Unit → `SocketInfoRequest` (IP, Port 5288), Handy → `NetworkInfoRequest`, Head Unit → `NetworkInfo` (SSID, PSK, BSSID, Sicherheitsmodus, AP-Typ), Handy → `SocketInfoResponse` (Status).
   Felder laut `Bluetooth.proto` (android-auto crate 0.3.8): MessageId 1/2/3/7, SecurityMode u. a. WPA2_PERSONAL=8.
3. Das Handy tritt dem WLAN bei und baut eine **TCP-Verbindung als Client** zur Head Unit auf. Darüber läuft exakt dasselbe AA-Protokoll wie über USB (Version, TLS, Service Discovery, Kanäle).
4. Phone-seitige Auslöser ohne Bluetooth (Intent `WirelessStartupReceiver` mit `ip_address`/`projection_port`, „Wireless Helper“) blockiert Android Auto ab 17.4 ohne Root (open-headunit README, Issue #520). Als Dauerlösung ungeeignet.

## 2. AndroidAuto-Transport (Befund im Binary)

Quelle: `research/androidauto-oem` (AndroidAuto, SHA-256 siehe dortige SHA256SUMS).

- `vtable for Transport` 0x175cb0: Destruktoren + drei rein virtuelle Methoden (`__cxa_pure_virtual` 0x104b00).
- `vtable for UsbTransport` 0x175f30 implementiert sie:
  - 0x134ae4 **stop**: setzt Abbruch-Flag (+0x3c), schließt die Pipe-FDs +0x48/+0x44, joined den Readahead-Thread (+0x4c).
  - 0x134c58 **read(buf,len)**: `read(fd@+0x44)`; 0 → `SAL_Sleep(0)`, <0 → -1. Gelesen wird aus einer Pipe, die der USB-Readahead-Thread mit `aoa_bulk_rx` füllt.
  - 0x134cc4 **write(buf,len)**: `aoa_bulk_tx(handle@+0x30, ep@+0x38, 5000 ms, …)`.
- Ablauf einer Sitzung:
  - 0x118a98: Server-Nachricht 0x173c (USB-Geräteinfo von MediaHandler) → 0x118db8 → `aoa_connect` → **0x119384(server, aoaHandle)**.
  - 0x119384: `new(0x100)` Sink, 0x11b03c Konstruktor, 0x11dfc8 Init, 0x11eb74 läuft blockierend bis Sitzungsende, danach `SAL_Publish(0x1760)`. Der Aufrufer macht anschließend `aoa_disconnect`.
  - 0x11dfc8 (Sink-Init): erzeugt alle Endpunkte und am Ende **`new(0x50)` + 0x12122c(obj, galReceiver, aoaHandle, 1, 2) = UsbTransport**, abgelegt in sink+0x30.
  - 0x11eb74: `GalReceiver::start` → `Transport::start` → `Transport::waitForExit`.
- `GalReceiver`, TLS und alle Kanäle hängen nur am abstrakten Transport. Ein **TcpTransport** braucht nur read = `read(socket)`, write = `write(socket)` (Schleife bis alles geschrieben), stop = `shutdown/close`.

### Einbauplan im bestehenden RC-Schema (appended segment, -marm)

1. Eigene Vtable `TcpTransport` (Kopie der UsbTransport-Vtable, Slots 2–4 auf eigene ARM-Funktionen).
2. Hook auf den Aufruf 0x12122c in 0x11dfc8: Ist der Handle ein Magic-Wert, Objekt wie bisher anlegen, danach Vtable tauschen und Socket-FD in +0x44 setzen, keinen Readahead-Thread starten.
3. Eigener Listener-Thread (ARM-Entry, siehe Thumb-Lehre RC9–RC16): `accept` auf Port 5288 → `0x119384(server, MAGIC)` aufrufen. Den `aoa_disconnect` des Aufrufers gibt es auf diesem Weg nicht.
4. **Netzwerk-Stack:** WLAN hängt am zweiten io-pkt (`/dev/d_ugzzf`), AndroidAuto nutzt den Standard-Stack. Zwei Wege: (a) Listener öffnet den Socket mit `SOCK=/dev/d_ugzzf` (libsocket wertet SOCK pro `socket()` aus, auf dem Gerät prüfen), oder (b) ein kleines Relay vom SD-Hook mit `SOCK=/dev/d_ugzzf` nimmt WLAN:5288 an und reicht über `127.0.0.1` an AndroidAuto weiter.
5. Paketfilter: Laut Regeltext lässt `pf_wlan.conf` TCP aus dem Hotspot-Netz durch (Dropbear über WLAN funktioniert). Falls nicht: nur die RAM-Kopie `/ramdisk/pf_wlan*.conf` anpassen, nie `/etc`.

Offene Risiken (nur am Gerät klärbar): Ob die HMI eine Sitzung ohne vorheriges USB-Geräteereignis (0x173c) annimmt und in die AA-Ansicht wechselt; Verhalten bei `EV_AA_SHUTDOWN_AOAP`; ob gleichzeitiges USB-AA sauber gesperrt bleibt (sink+0xd8 != 0 verhindert eine zweite Sitzung bereits).

**AP Protection:** Nichts davon berührt die 11 geprüften Dateien. Geändert wird nur AndroidAuto (bewährter Starter-Weg) plus neue Dateien auf SD/RAM-Disk.

## 3. WLAN- und Bluetooth-Hardware

- Modul **ALPS UGZZF**, Firmware-Paket `ALPS_BT` Version 2300 (`20170328_UGZZF_X1A1A_C300.mot`, Bootloader 1211). Inhalt: CSR8311-Patches (BlueCore BT), CSR UniFi WLAN-SME (`CsrWifiSme*`, inkl. `CsrWifiSmeApMgr`, P2P), ALPS-eigener BT-Stack „BlueDragon“ (Quellpfade `4gaio_source\BlueDragon`), CPU im Modul big-endian Renesas SH (rts/nop-Muster).
- Anbindung per **SDIO**: `devnp-ugzzf-dra74x.so` stellt `wlan0`/`wlan1`, `pan0`, das Steuer-Device `/dev/ugzzf` (BT_APPL-Nachrichten) und `/dev/serdun` (DUN) bereit. `btstart` hängt den Treiber an io-pkt mit Präfix `/dev/d_ugzzf`.
- **Nur 2,4 GHz:** Die Modul-Firmware enthält nur eine 2,4-GHz-Kanaltabelle (2412/2417/… MHz), keine 5-GHz-Tabelle. Das GEM-Menü `Wifi.esd` listet Raten bis 65 Mbit/s (802.11n 1×1, 20 MHz). Für 800×480@60 bei ~5 Mbit/s reicht die Bandbreite, aber Google und aa-proxy stufen 2,4 GHz als unzuverlässig ein, und BT (A2DP/HFP) teilt sich dasselbe Funkmodul (Koexistenz-Parameter `coex_unity_3_wlan_deny`).
- **Bluetooth-Dienste:** Die Modul-Firmware hat SPP intern (`SPP_RegService`, „SPP Server 1/2“, `PIM_SPP`, `MSG_SPP`), aber die Host-Schnittstelle (190 `BT_*`-Nachrichten in PhoneServer/Treiber) bietet keine SPP- oder RFCOMM-Datenkanäle, nur `BT_APPL_DUN_*` und `BT_APPL_PAN_*`. Weder die AA-UUID noch die Apple-iAP-UUID kommen in Modul- oder Host-Firmware vor. Einen eigenen RFCOMM-Server mit AA-UUID kann der Host deshalb nicht anmelden.
- Live (Eigentümer, 30.11.2026): `SOCK=/dev/d_ugzzf ifconfig -a` zeigt `wlan0` (MAC ac:7a:4d:9c:62:6c, ALPS-OUI) als Client mit 192.168.151.98/22 und `pan0` inaktiv. `wlan1` fehlt; `sloginfo` zeigt „UG: … Removing WLAN1“ (Treiber entfernt die zweite Schnittstelle, das ist kein Abschalten des WLANs).

## 4. Nebenbefunde WLAN (eigene Issues)

### WLAN nur mit Zündung
PhoneServer koppelt WLAN und BT an die Klemmen: `PS_WLAN_On_Clamp_Change`, `PWR_SetClamps: clampS=%d clamp15=%d`, `EV_MIB_DSI_CLAMPSTATE`, `PWR_IsBtStartAllowed … clampS=%d …`. Die Entscheidung liegt also in PhoneServer (nicht in der AP-Prüfliste). Nächster Schritt: Zustandsmaschine `PS_WLAN_*` disassemblieren und die Clamp-Bedingung lokalisieren. Ein Patch wäre wie bei AndroidAuto über einen Starter möglich, muss aber das bewusst gewählte OEM-Verhalten (Batterieschutz) berücksichtigen.

### WLAN-Passwort im Client-Modus wird nicht gespeichert
PhoneServer speichert bekannte Netze als „Trusted Networks“ über den PersistenceManager (`WlanTrustedNws`, `WlanTrustedNws_<n>`, `ATTR_TRUSTEDNETWORKS`, `PersistenceSqFacade.cpp`). Autoconnect nutzt nur diese Liste („Scanned results not in trusted list. Cannot do AutoConnect“). Relevante Fehlertexte: `Pers write err: WlanTrustedNws_`, `Pers read err: WlanTrustedNws count`, `Persistence Data exceeds the allowed limit…`, `Formatting persistence for WLAN`, `Set off without persisting`.
Hypothesen: Schreibfehler/Größenlimit, Formatierung beim Start oder Persistenz wird nur beim regulären Herunterfahren (Klemme aus) geschrieben. Prüfen mit `sloginfo | grep -i -e Pers -e Trusted -e persisting` direkt nach dem Verbinden und nach einem Neustart.

## 5. Optionen und Empfehlung

| Option | Aufwand | Risiko | Erwartete Qualität |
|---|---|---|---|
| A. Status quo aa-proxy (Pi, 5 GHz, USB zum Radio) | – | – | beste |
| B. Hybrid: Radio-Hotspot + TcpTransport, BT-Handshake vom **aa-proxy-Pi** (gepatcht: meldet SSID/PSK/BSSID/IP des Radios) | mittel | gering (SD/RAM, AA-Binary) | 2,4 GHz, BT-Koexistenz |
| C. Wie B, Handshake von **ESP32** (Classic-BT, eigener SDP-Eintrag + Fake-HFP) | mittel–hoch | gering | wie B, ohne Pi |
| D. ALPS-Modul-Firmware um RFCOMM-Dienst erweitern | sehr hoch | **hoch** (BT/Telefon-Brick, Prüfsummen) | wie B, voll integriert |

Empfehlung: **A bleibt Alltag.** Wenn gewünscht, B als Prototyp in zwei Stufen:
1. **TCP-Beweis ohne BT:** TcpTransport-Build (RC20-Kandidat, schaltbar per aa.cfg `tcp=1`), Test mit Handy am Radio-Hotspot und einem Auslöser per adb (`am broadcast … WirelessStartupReceiver --es ip_address <Radio-IP> --ei projection_port 5288`). Funktioniert nur mit AA ≤ 17.3 oder Root; sonst gleich Stufe 2.
2. **BT-Auslöser:** aa-proxy-rs so anpassen, dass es im Handshake die Daten des Radio-Hotspots meldet statt des eigenen AP (Quellcode offen; eine fertige Option dafür ist nicht dokumentiert).

Nicht verfolgt: Authentisierung umgehen, Modul-Firmware flashen, Änderungen an den 11 AP-geprüften Dateien.

## Quellen
- Firmware: `Firmware/ALPS_BT/*`, `MMC01/EXTBIN_APPS` (PhoneServer, devnp-ugzzf-dra74x.so, AndroidAuto), lokal auf dem Eigentümer-PC; nichts davon wird veröffentlicht.
- [aa-proxy-rs](https://github.com/aa-proxy/aa-proxy-rs) (Handshake, 2,4-GHz-Hinweis, Fake-Headset-Profil)
- [android-auto crate, Bluetooth.proto](https://docs.rs/crate/android-auto/0.3.8/source/protobuf/Bluetooth.proto)
- [open-headunit](https://github.com/andreknieriem/open-headunit) und [Issue #520](https://github.com/andreknieriem/open-headunit/issues/520) (Intent-Auslöser, Sperre ab AA 17.4)
