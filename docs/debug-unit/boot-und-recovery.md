# Boot-Kette, Boot-Modi, serielle Konsole und die „IPL-RX-Shell"

Stand 30.11.2026, statisch. Images: IPL.bin, BOOT1/2.bin, EMB.bin, STDB.bin, STDF.bin aus
`mib2patch/firmware`. IPL disassembliert (ARM, Ladeadresse 0x40300000; BOOT @ 0x85100000),
QNX-Images per IFS-/F3S-Entpacker.

## 1. Boot-Kette (belegt)

```
ROM-Bootloader (DRA74, sysboot-Pins wählen Quelle: NOR/QSPI oder SD)
  └─ IPL  (NOR-Partition, @0x40300000)
       - prüft hw-Revision ("IPL for J6 NAV hw revision: %d"), BIST
       - sucht gültige BOOT1-, sonst BOOT2-Partition
       - schreibt Bootmodus/Partitionsnummer ins Scratch-RAM 0x85000000 (Offsets +8, +0xC)
       - übergibt an BOOT
  └─ BOOT1/BOOT2 (@0x85100000)
       - liest Scratch 0x85000004/08/0C
       - ConnectVIP: lädt die VIP-Firmware (Loader-Blocks)
       - Bootreason == 3  ->  "Emergency boot"  ->  EMB
         sonst            ->  STDB (normaler QNX-Boot)
  └─ STDB  -> /ffs/etc/rc -> procman -> HMI        (Normalbetrieb)
     EMB   -> /etc/rc -> autostart -> ApUpdateLight (Notfall/Update)
```

## 2. Gibt es eine „IPL-RX-Shell" für Notfall-Reflash?

**In dieser Firmware nicht belegt.** Das IPL enthält:

* I2C-, QSPI-, DPLL-, SDRAM-Init, BIST, Partitionswahl, Bootmodus-Übergabe.
* Bei fehlender Boot-Partition:
  ```
  no valid BOOT1 partition!
  checking BOOT2
  no valid BOOT2 partition!
  PLEASE INSERT RECOVERY SD CARD AND PERFORM SD CARD BOOT
  ```
  gefolgt von einer **Endlosschleife** (`b .`). Kein xmodem/ymodem/zmodem, kein serieller
  Empfangs-Interpreter, keine Shell. Der Text „RECOVERY SD CARD" + „SD CARD BOOT" verweist auf den
  **ROM-Bootloader-SD-Boot** (per sysboot-Pins), nicht auf eine IPL-eigene Shell.
* Auch BOOT1/BOOT2 haben keine RX-Shell — sie laden VIP + OS und springen weiter; bei Fehler
  „Emergency boot".

Wo also **kommt** ein Reflash im Notfall her:

* **EMB (Emergency Boot OS)** — ein vollständiges Mini-QNX. Sein `/etc/rc` startet eMMC/SD/USB,
  `ApUpdateLight` und `InstallationManagerLight`. `autostart` sucht `/sdc1/delphi.sh`; fehlt es, ruft
  es `ApUpdateLight -a -p?` und richtet/repariert bei „new/corrupted layout" die eMMC-Partitionen ein
  bzw. flasht aus `metainfo2.txt` (belegt im EMB-`autostart`-Script). Das ist der eigentliche
  Notfall-/Recovery-Weg.
* **ApUpdateLight/InstallationManagerLight** lesen die Recovery-Quelle von **SD** (`/sdc1/metainfo2.txt`,
  `/sdc1/delphi.sh`) oder USB und schreiben alle Partitionen inkl. **VIP1/VIP2** neu (belegt:
  `-m"EXTBIN_APPS IPL BOOT1 BOOT2 VIP1 VIP2 STDB STDF HOME EMB"`).

## 3. Serielle Konsole (belegt)

* STDB und EMB starten im `.script`:
  ```
  devc-seromap -T56 -O 1048576 -opriority=26 -e -F -b115200 -u3 -c48000000/16 0x48020000^2,106 /dev/ser3
  ```
  und danach eine **`ksh` als Konsole** (STDB: ein ksh auf flash_start + ein interaktives ksh; EMB:
  ksh auf flash_start, dann `/etc/rc`).
* Das ist eine **echte RX+TX-ksh auf UART3** (`/dev/ser3`, 115200 Baud, Registerbasis 0x48020000 =
  UART3 des DRA74). Damit gibt es eine serielle Shell in Normal- und Notfall-Boot — **sofern die
  Pins herausgeführt/kontaktiert sind**. Pad-Lage, Pegel (3,3 V erwartet) und ob Eingabe wirklich
  angenommen wird: **nicht aus der Firmware ableitbar**, nur durch Hardware-Inspektion am Board
  (Eigentümer, isoliert, RX-only passiv zuerst).
* EMB hat zusätzlich `dev/console` und eine „restricted shell". STDF/STDB bringen `devc-pty`, `dumper`
  (Core-Dumps nach `/tmp`), `dumphmi`, und den DebugTrace-Backend „SerialBackend".

## 4. Netz-/Telnet-Wartungszugang (belegt, projektbekannt)

* Kein `sshd` in der Firmware; Root-**Telnet** nur, wenn in GEM aktiviert (auf P0876D/P0879D ab Werk
  aus). Für SSH wird im Projekt Dropbear von SD genutzt (siehe `docs/.../ssh-wlan`-Thread). Das ist
  ein AP-seitiger Zugang und berührt den VIP-Debug-Eingang nicht.

## 5. Öffentliche Quellen

Recherche in mibwiki (D-Link-Patch-Seite), olli991-Toolbox-Wiki und Elektroda/MHH-Foren
(Zusammenfassung; Einzelaussagen als firsthand/hearsay markiert):

* **Developer-Mode = GEM-Codierung per Tester** (5F „Developer mode", VCDS/OBD11/VCP). Software-Adaption,
  keine Hardware-Umschaltung. Deckt sich mit der OTP-Trennung oben: der GEM-Dev-Mode ist nicht die
  OTP-Fuse.
* **Telnet root** bei Delphi ohne Passwort, Port 23, 192.168.1.4 — nur bei aktivierter MLP/Ethernet-
  Codierung; auf vielen Firmwares aus.
* **Recovery** wird durchweg über **EMB + SD + `metainfo2.txt`** beschrieben (deckt sich mit dem
  EMB-`autostart` oben). Bei totem STDB: QSPI-Image mit Programmer reparieren → BOOT startet EMB.
  **Unbestätigte** Forenaussage: „sysboot5 (DRA74, Pin L4) auf GND → IPL/ROM startet SD-Card-Boot".
* **Kein** öffentlicher Beleg für ein `dbg_unlock`-Geheimnis, für OTP-Entsperrung oder für eine
  IPL-RX-Shell. Die Community kennt den VIP-Debug-Eingang als Delphi-Besonderheit, aber keinen
  dokumentierten Freischalt-Schlüssel.

## Fazit zur RX-Shell-Idee

Die Vorstellung einer IPL-RX-Shell bestätigt sich nicht. Das robuste Notfall-Netz dieses Geräts ist:
**(a)** EMB mit automatischer SD-Recovery, **(b)** die ksh auf UART3, **(c)** als unterste Ebene der
ROM-SD-Boot über die sysboot-Pins, und **(d)** physisch der QSPI/NOR-Programmer am Flash-Chip als
letzter Ausweg. Der VIP selbst ist über `VIPUpdate`/`/dev/fs0` vom AP aus neu beschreibbar — dafür
ist weder der Debug-Eingang noch eine serielle Shell nötig.
