# USB-WLAN-Stick Fenvi AX1800 (MediaTek MT7921AU) am MIB2 Delphi – Machbarkeit

Stand 2026-12-01. Nur statische Analyse von Firmware (EXTBIN_APPS, STDF/STDB aus `mib2patch`) und QNX SDP 6.5.0 (DVD-ISO). Am Radio wurde nichts ausgeführt.

Stick: Fenvi AX1800, USB `VID_0E8D&PID_7961`, Chip MediaTek MT7921AU (Wi-Fi 6 2x2, 2,4 + 5 GHz, dazu Bluetooth 5.2 über dieselbe USB-Verbindung).

## Ergebnis in einem Satz

Ein Treiber ist technisch nicht unmöglich, aber es gibt keinen fertigen (weder QNX noch NetBSD/OpenBSD), der QNX-6.5-WLAN-Stack kennt nur 802.11a/b/g und WPA2 (kein 11n/ac/ax, kein WPA3), und ein Port des Linux-Treibers mt76/mt7921u ist ein Mehrmonatsprojekt ohne Debugmöglichkeit am Radio. **Empfehlung: nicht bauen.** Wenn das Radio 5-GHz-Netz braucht, über USB-Ethernet oder USB-Tethering gehen, das unterstützt die Firmware schon.

## Befunde

### 1. USB-Host auf dem Radio (belegt)

- `/etc/rc` (STDF) ruft `usbstart` auf. Das Skript startet zwei Host-Controller:
  - `io-usb -c -d omap5-xhci ioport=0x48890000,irq=108` → `/dev/io-usb/io-usb`
  - `io-usb -c -d omap5-xhci ioport=0x488D0000,irq=110 -n/dev/io-usb1/io-usb`
- `devu-omap5-xhci.so`, `libusbdi.so.2`, `io-usb`, `lsusb` liegen im IFS (STDB/STDF).
- Hinter dem Port hängt ein SMSC/Microchip USB2640 Hub (Usbcert-Skripte prüfen `0424:2640`). Praktisch also **USB 2.0 High-Speed**, real ca. 250–300 Mbit/s. Wi-Fi 6 kann darüber nie voll ausgefahren werden.
- Den Port belegen MediaHandler (Medien, iPod/CarPlay, AA). Ein Fremdtreiber kann sich per `usbd_connect()` gezielt auf VID/PID anmelden, so wie es die vorhandenen USB-Netztreiber auch tun.

### 2. io-pkt lädt USB-Netztreiber bereits (belegt)

- `/etc/rc` startet `io-pkt-v6-hc -i1` (Standard), `-i2 prefix=/dev/d_ugzzf` (internes WLAN) und `-i5 prefix=/dev/d_carplay`.
- Skript `netstart`/`netstart_vag` (STDF) erkennt per `lsusb` USB-Ethernet-Adapter (ASIX/D-Link 0x0b95/0x2001, SMSC9500, Pegasus, Moschip) und lädt `mount -Tio-pkt1 -olan=0 devn-$ADAPTERTYPE.so`, danach `dhcp.client -i en0`.
- EXTBIN `lib/` enthält: `devn-asix/mcs7830/pegasus/smsc9500.so` (alte io-net-Treiber über `devnp-shim.so`), `devnp-asix.so`, `devnp-smsc9500.so`, `devnp-ecm.so`, `devnp-ncm.so`, `devnp-usbdnet.so`.
- Ein eigener `devnp-*.so` von SD per `mount -Tio-pkt1 /fs/sdX/.../devnp-x.so` wäre also der normale Weg und berührt keine AP-geschützte Datei.

### 3. Internes WLAN ist FullMAC, kein Vorbild

`devnp-ugzzf-dra74x.so` enthält keine `ieee80211_*`-Symbole und keinen wpa_supplicant-Bezug, nur `ugzzf_ioctl`/`ether_ioctl`. Die gesamte WLAN-Logik (Scan, WPA, AP) läuft in der CSR-Firmware des ALPS-Moduls, QNX sieht eine Ethernet-Schnittstelle. Auf dem Radio gibt es **kein `wpa_supplicant` und kein `hostapd`**.

### 4. WLAN-Fähigkeiten von QNX 6.5 (belegt aus dem SDP)

| Teil | Befund |
|---|---|
| net80211 | in `io-pkt-v4-hc`/`io-pkt-v6-hc` des SDP einkompiliert (`ieee80211_ifattach`, 359 `ieee80211_*`-Symbole). NetBSD-4-Stand: **802.11a/b/g, keine HT/VHT/HE-Unterstützung** (keine ht/ampdu-Symbole) |
| wpa_supplicant | **v0.6.4** (2008), Backend `driver_bsd` + `QNX_LIST_NETWORKS`. Kann WPA/WPA2-PSK und -Enterprise. **Kein WPA3/SAE, kein PMF** (kam erst mit 2.x) |
| hostapd | v0.6.4, ebenfalls nur WPA2 |
| USB-WLAN-Treiber ARMv7 | `devnp-rum.so` (Ralink RT2501USB/RT73) und `devnp-ural.so` (RT2500USB), beide 802.11b/g 2,4 GHz. x86-only: `devnp-ath`, `devnp-ral`, `devnp-bcm43xx` |
| Konfig-API | `libwlconfig`, `wpa_ctrl.h` |

Ob das `io-pkt-v6-hc` im Radio-IFS net80211 enthält, ist **noch offen** (Binary im IFS nicht lesbar extrahiert). Prüfen bei Gelegenheit read-only: `grep -c ieee80211_ifattach /proc/boot/io-pkt-v6-hc`. Fehlt es, müsste ein Treiber net80211 selbst mitbringen.

### 5. Gibt es einen fertigen Treiber für MT7921AU?

- **QNX:** nein (auch nicht in neueren QNX-Versionen öffentlich).
- **OpenBSD:** `mtw(4)` unterstützt nur MT7601U (802.11n), nicht MT7921.
- **NetBSD:** nein.
- **FreeBSD:** mt76/mt7921 über die LinuxKPI-Schicht, nur PCIe und als experimentell beschrieben; USB-Varianten nicht ([FreeBSD Wiki mt76](https://wiki.freebsd.org/WiFi/Mt76)).
- **Linux:** `mt76` (Kern) + `mt76-connac-lib` + `mt792x-lib` + `mt7921-common` + `mt7921u`, zusammen grob 30–40 Tsd. Zeilen, eng verzahnt mit mac80211, cfg80211, nl80211, Linux-USB, Workqueues und skb. Firmware: `WIFI_MT7961_patch_mcu_1_2_hdr.bin` + `WIFI_RAM_CODE_MT7961_1.bin` (linux-firmware, frei weitergebbar).

MT7921 ist **SoftMAC mit Firmware-Offload** (Connac2): Authentifizierung, Assoziation, Schlüssel und Ratenwahl steuert der Host über MCU-Befehle (`sta_rec`, `bss_info`, `dev_info`-TLVs). Ein FullMAC-Abkürzungsweg wie beim ugzzf existiert nicht.

### 6. Was ein Port kosten würde

| Variante | Inhalt | Aufwand (erfahrener Treiberentwickler) | Ergebnis |
|---|---|---|---|
| A. „Legacy“ über QNX-net80211 | eigener `devnp-mt7921u.so`: USB-Endpunkte, Firmware-Download, MCU-Protokoll, TX-Deskriptoren, RX-Parsing, an net80211 wie `rum` angebunden; wpa_supplicant 0.6.4 vom SDP | ca. 2–3 Personenmonate | 5 GHz 802.11a, max. 54 Mbit/s, WPA2, kein Wi-Fi 6 |
| B. Voll-Port mt76 + mac80211-Ersatz | Linux-Kompatschicht für io-pkt, mac80211/cfg80211-Teilmenge, HE-Fähigkeiten, wpa_supplicant 2.10 mit eigenem Treiber-Backend | 6+ Personenmonate | 11ax/WPA3 theoretisch, USB-2.0-begrenzt |

Zusätzliche Hürden für beide Varianten:
- GCC 4.4.2 kann modernen Kernelcode nicht direkt übersetzen (kein `_Static_assert`, kein `asm goto`, keine `__builtin_*_overflow`), große Teile müssten umgeschrieben werden.
- Kein Debugger am Radio. Ein Fehler im Treiber reißt `io-pkt` mit, das Radio startet neu. Diagnose nur über Logs auf SD.
- Regulatory/DFS für 5 GHz muss selbst umgesetzt werden.
- Bluetooth des Sticks ist nicht nutzbar: das Radio hat keinen eigenen BT-Host-Stack, BT läuft komplett im ALPS-Modul („BlueDragon“).

### 7. Stromversorgung

Nicht belegt. Der Stick zieht unter Last typisch 400–600 mA bei 5 V. USB-2.0-Spezifikation sind 500 mA; viele MIB2-Ports liefern mehr, für den Delphi-Port ist das nicht dokumentiert. Bei einem eigenen Test besser einen aktiven Hub verwenden.

### 8. Wofür wäre der Stick nützlich?

- **Wireless AA:** 5 GHz ist nur eines der beiden Hindernisse. Das zweite, der fehlende BT-RFCOMM-Kanal für den Handshake, bleibt bestehen (Stick-BT ist ohne Host-Stack nicht nutzbar). Mit Variante A gäbe es 5 GHz, aber nur 54 Mbit/s 11a; das genügt bandbreitenmäßig für AA, ändert aber nichts am Handshake-Problem. aa-proxy-rs löst beides bereits extern. Bewertung bleibt: lohnt sich nicht.
- **Radio im Heim-WLAN (5 GHz, SSH, Updates, Logs holen):** möglich, aber viel billiger über USB-Ethernet + Mini-Reiserouter oder USB-Tethering (siehe unten).
- **Zweiter Hotspot / CarPlay drahtlos:** Wireless CarPlay braucht ebenfalls 5 GHz + BT-iAP2, gleiches BT-Problem.

## Empfohlener Weg statt Treiberport

1. **USB-Ethernet-Adapter (ASIX AX88772, z. B. D-Link DUB-E100) + 5-GHz-Reiserouter im Client-/Bridge-Modus.** Die Firmware erkennt ASIX/SMSC/Pegasus/Moschip selbst (`netstart`, Flags `/home/root/ethernet_yes` usw.), lädt `devn-asix.so` und holt per DHCP eine Adresse. Kein eigener Treiber, kein AP-Risiko, volles Wi-Fi 6 im Router.
2. **USB-Tethering (CDC-ECM/NCM):** `devnp-ecm.so`/`devnp-ncm.so` sind im EXTBIN vorhanden. Ein Gerät, das sich als ECM/NCM meldet (Handy, Raspberry Pi Zero 2 W im Gadget-Modus, manche LTE-Sticks), käme mit einem kleinen SD-Skript ans Netz. Muss noch geprüft werden, wie MediaHandler mit solchen Geräten umgeht.
3. Nur wenn unbedingt ein USB-WLAN-Stick direkt am Radio sein soll: einen RT73-Stick (Ralink RT2501USB) mit dem SDP-Treiber `devnp-rum.so` + wpa_supplicant 0.6.4 von SD. Das ist ein Abend Arbeit, bringt aber nur 2,4 GHz 802.11g, also nichts gegenüber dem internen Modul.

## AP-Schutz

Alle genannten Wege laufen zur Laufzeit von SD (`mount -Tio-pkt1 …`, Binaries in `/ramdisk`) und ändern keine der geschützten Dateien (`/etc/rc`, `procman_core.cfg`, `runHMI.sh` usw.).

## Quellen / Belege

- STDF: `usbstart`, `netstart`, `netstart_vag`, `/etc/rc` (io-pkt-Instanzen)
- EXTBIN_APPS `extbin/apps.tmp/lib/devn*-*.so`, `devu-omap543x-dwcotg3.so`, `devnp-ugzzf-dra74x.so`
- QNX SDP 6.5.0 DVD (`QNX_LINU.JAR`, InstallShield-Einträge zlib-entpackt): armle-v7 `wpa_supplicant v0.6.4`, `hostapd v0.6.4`, `devnp-rum.so`, `devnp-ural.so`, `io-pkt-v6-hc` mit net80211; `RTKIT/650_NET.TXT`, `THIRDPAR.CSV`
- [FreeBSD Wiki: MediaTek mt76](https://wiki.freebsd.org/WiFi/Mt76)
