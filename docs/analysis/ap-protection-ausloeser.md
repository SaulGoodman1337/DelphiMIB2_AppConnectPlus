# AP Protection – was sie genau auslöst

Stand 30.11.2026. Nur statische Analyse von MST2_EU_VW_P0876D (MIB2 Delphi 3Q0 035 874 C). Nichts am Gerät ausgeführt, kein Image verändert, kein Schutzmechanismus verändert. Dieses Dokument ersetzt die offenen Fragen aus dem [P0-Audit](../p0-ap-protection-audit.md).

## Kurzfassung

1. **„AP“ heißt Application Processor.** Gemeint ist der J6-Prozessor mit QNX (im Image-Header steht `STD2Nav_EU_VW AP_20191212_SOP4.1`). Die AP Protection gehört zum Diebstahlschutz-Modul (`theft_*`) im **VIP**, dem Fahrzeug-Mikrocontroller des Radios, nicht zu QNX.
2. **Geprüft werden genau 11 feste Dateien**, zusammengefasst zu zwei CRC32-Werten („SWDL“ und „Apps“). Die Liste ist fest im `SystemManager` (Boot-IFS) einkompiliert. AndroidAuto, CarPlay, `iv`, alle Bibliotheken und `hashes.txt` stehen **nicht** darauf.
3. **Wann:** zur Laufzeit nach jedem Start, sobald der VIP im normalen Betriebsmodus ist (Runlevel Power-Save, HMI-Standby oder Full-On). Nicht im Bootloader, nicht während eines Updates.
4. **Reaktion:** Stimmen die Werte nicht mit den im VIP gespeicherten überein, zählt der VIP Fehlversuche. Ist das Limit erreicht, startet er den AP im **Emergency-Boot (EMB)** neu. Bei einem VIP im Entwicklungsstatus wird ein negatives Ergebnis ignoriert.
5. **Die aktuellen Änderungen sind sicher:** Starter-Skript statt AndroidAuto, `AndroidAuto.oem`, `iv`-Filter, `oem/iv`, alles in `/ramdisk` und der Link `/proc/boot/AndroidAuto` berühren keine der 11 Dateien. Das passt zum Gerätebefund (RC1 bis RC7 ohne Auslösung).
6. **Gefährlich sind:** Änderungen an `/etc/rc`, `/etc/procman_core.cfg` oder `runHMI.sh` sowie neue Dateien unter zwei Pfaden, die es im Original nicht gibt (`/extbin/apps/bin/AudioManager`, `/proc/boot/ConsoleManager`). **ProjectionKeys v1.0 ändert `runHMI.sh` und würde auf einem Seriengerät die AP Protection auslösen.**

## Ablauf im Detail

### 1. Prüfsummen auf dem AP: `SystemManager`

Datei: STDB-Boot-IFS `proc/boot/SystemManager`, SHA-256 `f8393d9e2fe5a1ac…`, Quellmodul `SMCheckSumCalculation.cpp`. Der Konstruktor (0x12e268, Duplikat 0x12e5c4) füllt zwei Listen:

| Wert | Datei | Im Original vorhanden? |
|---|---|---|
| SWDL | `/etc/rc` (= `/ffs/etc/rc`, STDF) | ja |
| SWDL | `/etc/procman_core.cfg` (STDF) | ja |
| SWDL | `/ffs/sbin/InstallationManager` (STDF) | ja |
| SWDL | `/ffs/sbin/APUpdate` (STDF) | ja |
| Apps | `/extbin/apps/bin/AudioManager` | **nein** (AudioManager liegt nur in `/ifs2`) |
| Apps | `/ifs2/SWaP` (delphibin.ifs, 752444 B, SHA-256 `0ab906568b283000…`) | ja |
| Apps | `/proc/boot/SystemManager` (629748 B) | ja |
| Apps | `/proc/boot/ConsoleManager` | **nein** (nicht im STDB-IFS) |
| Apps | `/extbin/apps/GEM/OnlineCoreServices.esd` (228 B) | ja |
| Apps | `/extbin/apps/GEM/OnlineServices.esd` (208 B) | ja |
| Apps | `/extbin/apps/hmi/HMI/runHMI.sh` (12222 B, SHA-256 `915877546533cbac…`) | ja |

- `CalculateChecksum` (0x12d9e0) startet mit 0xFFFFFFFF und verkettet über `obtainCRC` (0x12c888) den CRC32 (Tabelle `mCrc32tab`) über den Inhalt jeder Datei der Liste.
- Kann eine Datei nicht geöffnet werden („cannot open file“) oder hat sie eine unpassende Größe („wrong file size“), wird sie übersprungen und der bisherige Wert unverändert weitergereicht. Deshalb stören die zwei fehlenden Dateien im Original nicht. **Legt man sie an, ändert sich der Apps-Wert.**
- `sendReportToTheft` (0x12da74) schickt Modus, SWDL-CRC und Apps-CRC (je 4 Byte) an den VIP. Auslöser ist das VIP-Ereignis `EV_START_CHECKSUM_CAL`.
- Die Pfade laufen über den normalen QNX-Pfadnamenraum. Ein Prefix-Symlink (`ln -sP`) auf einen dieser Pfade oder ein Union-Mount darüber wirkt also genauso wie eine Änderung der Datei.

### 2. Bewertung im VIP: `theft_sc_fsm`

Datei: VIP1.bin, Modul `theft_sc_fsm.c` (Strings 0x45177 bis 0x47800). Ablauf laut Zustandsautomat und Logtexten:

1. Nach dem Power-Mode-Report: im normalen Modus „enter Wait for Verification state“, im SWDL-Modus SWDL-Zustand, im EMB EMB-Zustand.
2. Die Prüfung ist nur in `SYS_RL_PWR_SAVE`, `SYS_RL_HMI_STANDBY` und `SYS_RL_FULL_ON` erlaubt, sonst wird sie verschoben. Dann fordert der VIP die Prüfsummen an.
3. Vergleich mit den im VIP-Persistenzspeicher (PS) abgelegten Werten: „Both checksums match“, „Apps checksums mismatch“, „SWDL checksums mismatch“.
4. Bei Abweichung: „Increased failed attempt counter“, „Perform another verification attempt“. Ist das Limit erreicht: „Production Unit - negative verification“, „Negative verification - reset to EMB“, „Reboot to emergency boot mode enabled“, Neustart-Anforderung.
5. Sonderfälle: Stehen im PS noch die Initialwerte, gilt das Gerät als Entwicklungsgerät („Initial checksums detected in PS - DEVELOPMENT UNIT DETECTED“), und „Development Unit - ignore negative verification“. Erst die Aktivierung (`theft_Activate_Ap_Protection`, Diagnose/Fertigung) speichert echte Werte: „TRANSITION FROM DEVELOPMENT UNIT TO PRODUCTION UNIT“.
6. Nach einem regulären Software-Update ersetzt der VIP die gespeicherten Werte (`SC_FSM_STATE_REPLACE_CHECKSUMS`, `theft_Set_Swdl_Checksum`, `theft_Set_Apps_Checksum`). Ein Update ist damit der offizielle Weg, neue Referenzwerte zu setzen.

Nicht statisch bestimmt: der Zahlenwert des Fehlversuch-Limits und ob der Zähler einen Neustart überdauert. Der VIP-Entwicklungsstatus ist unabhängig von `/tmp/developer` bzw. `/tmp/production` (die kommen vom OTP-Status des J6 über `SysInfo -c`). Ohne Gegenbeweis gilt das Gerät als Seriengerät mit aktiver AP Protection.

### 3. Umschalten auf EMB: Bootloader

- IPL (`IPL.bin`, 0x40301ecc) liest den Bootmodus aus zwei GPIO-Eingängen (GPIO1 Bit 31 und GPIO4 Bit 21), die der VIP treibt, und legt ihn bei 0x8500000C ab. Dieselbe Adresse liest `/etc/rc` mit `MemTool -a 0x8500000C` (Wert 1 = Fertigungsmodus).
- BOOT1 (0x85100138): Bootmodus 3 → „Emergency boot“ → EMB-Image. Sonst wird STDB, dann STDF auf eine gültige Partition geprüft, sonst ebenfalls EMB.
- Die Gültigkeitsprüfung in BOOT1 vergleicht nur eine 16-Bit-Marke 0xFF0F am Partitionsanfang. **Der Bootloader berechnet keine Prüfsumme über Inhalte**, kennt `/extbin` nicht und prüft keine Dateien. Die Images tragen zwar einen CRC32-Header (Wert bei 0x20 über 0x24 bis Ende, für STDB, STDF, EMB, VIP1, HOME, DIAG nachgerechnet), den BOOT1 aber nicht auswertet. Er dient dem Update-Prozess.
- EMB startet `InstallationManagerLight` und wartet auf eine Software-Wiederherstellung.

## Was nicht zur AP Protection gehört

| Mechanismus | Wann | Bedeutung für Mods |
|---|---|---|
| `hashes.txt` (SHA-1 je 512-KiB-Block, `CheckSum`, `CheckSum1`, …) | nur Update: `PackageUpdate` (extbin), `InstallationManagerLight` (EMB), Pre-/Post-Checksum-Validierung | Ohne Update wirkungslos. Die offene Frage aus dem P0-Audit ist damit auch geklärt: CarPlay passt zu CheckSum und CheckSum1, wenn man je 0x80000 Byte hasht |
| Metainfo-Signatur (`verify_Signature`, Root Public Key im OTP) | nur Update | dito |
| Bootloader-Marke 0xFF0F | jeder Start | betrifft nur halb geflashte QSPI-Partitionen |
| `MountIFS` für `vwjxe.ifs`/`delphibin.ifs` | jeder Start | keine Prüfsummen-Strings gefunden; eine kaputte IFS bricht den Start, löst aber nicht die AP Protection aus |
| VW-Komponentenschutz (`TheftProtection_*` über MOST/CAN, `dsiifc.jar`) | Fahrzeug-Gateway | hängt an der Fahrzeugzuordnung, nicht an Dateien |

### AP Protection und Komponentenschutz

Beide liegen im Diebstahlschutz-Modul (`theft_*`) des VIP, sind aber getrennte Mechanismen:

| | Komponentenschutz (CP) | AP Protection |
|---|---|---|
| Prüft | Gehört das Radio zum Fahrzeug? (Gateway, Fahrzeugbus) | Sind 11 Systemdateien unverändert? (CRC32 vom `SystemManager`) |
| Folge | Funktionseinschränkung, Meldung „Komponentenschutz aktiv“ | Neustart in EMB nach Fehlversuch-Limit |
| Aktivierung | Fahrzeugzuordnung, Abschalten per VW-Online-Diagnose | einmalig in Fertigung/Diagnose (`theft_Activate_Ap_Protection`), neue Referenzwerte nur durch Update |

Im VIP-Automaten `theft_sc_fsm` hängt die Bewertung nur davon ab, ob im PS echte oder initiale Prüfsummen stehen. Eine Abhängigkeit vom CP-Status wurde nicht gefunden (nur über Strings und Zustandsnamen geprüft, VIP-Code nicht vollständig nachvollzogen). **Ein abgeschalteter CP schaltet die AP Protection nicht ab.**

## Bewertung der aktuellen Änderungen

| Änderung | Betrifft Prüfliste? | Bewertung |
|---|---|---|
| `/extbin/apps/bin/AndroidAuto` = Starter-Skript | nein | sicher |
| `/extbin/apps/bin/AndroidAuto.oem` (neu) | nein | sicher |
| `/extbin/apps/bin/iv` = Filter-Skript, `/extbin/apps/bin/oem/iv` (neu) | nein | sicher |
| AndroidAuto-Varianten RC3 bis RC8 | nein | sicher (deckt sich mit dem Gerätebefund) |
| `/ramdisk/sdmods/*` | nein | sicher, flüchtig |
| `ln -sP … /proc/boot/AndroidAuto` | nein | sicher |
| Dropbear von SD, eigene Prozesse | nein | sicher |
| `slay`/Neustart von AndroidAuto | nein | für die AP Protection egal |

Die Prüfung sieht nur den Inhalt der 11 Pfade. Neue Dateien in `/extbin/apps/bin` (außer `AudioManager`), neue Unterordner, neue Links unter `/proc/boot` (außer `SystemManager`/`ConsoleManager`) und alles in `/ramdisk` oder `/tmp` sind für sie unsichtbar.

## Regeln für künftige Patches

Nie anfassen, überlagern oder per Link umbiegen:

- `/etc/rc` bzw. `/ffs/etc/rc`, `/etc/procman_core.cfg`, `/ffs/sbin/InstallationManager`, `/ffs/sbin/APUpdate`
- `/ifs2/SWaP`, `/proc/boot/SystemManager`
- `/extbin/apps/GEM/OnlineCoreServices.esd`, `/extbin/apps/GEM/OnlineServices.esd` (andere, neue `.esd` sind unkritisch)
- `/extbin/apps/hmi/HMI/runHMI.sh`
- Nie anlegen: `/extbin/apps/bin/AudioManager`, `/proc/boot/ConsoleManager`

Folgen für bestehende Pläne:

- **ProjectionKeys v1.0** (`mib2patch/docs/v1.0/DEPLOYMENT.md`) ersetzt `runHMI.sh`. Auf einem Seriengerät ändert das den Apps-Wert und führt nach den Fehlversuchen zum EMB. Nicht installieren. Java-HMI-Erweiterungen brauchen einen Weg ohne `runHMI.sh`.
- Die Option „`/ffs/etc/rc` ändern“ aus dem SD-Overlay-Bericht (`docs/analysis/sd-overlay-boot.md`, PR #46) ist nicht nur „nicht empfohlen“, sondern löst die AP Protection aus. Dasselbe gilt für neue Einträge in `procman_core.cfg`.
- Der Starter in `/extbin/apps/bin` ist der richtige Einstieg für weitere Dienste. Er liegt außerhalb der Prüfliste.
- Installer sollten eine Sperrliste mit diesen Pfaden führen und abbrechen, wenn ein Schritt einen davon berühren würde.

## Belegstellen

| Fundstelle | Inhalt |
|---|---|
| STDB/STDF/EMB/VIP1-Header 0x20 bis 0xBF | CRC32 über 0x24 bis Ende, `STD2Nav_EU_VW AP_20191212_SOP4.1` |
| IPL 0x40301ecc, 0x403032bc | Bootmodus aus GPIO, Ablage bei 0x85000008/0x8500000C |
| BOOT1 0x85100138 bis 0x851001f0, 0x851004f0, 0x851005fc | Bootmodus 3 → EMB, STDB/STDF-Gültigkeit über Marke 0xFF0F |
| SystemManager 0x184d9c bis 0x184ea0 | Dateiliste, Referenzen im Konstruktor 0x12e2b8 bis 0x12e58c |
| SystemManager 0x12d9e0, 0x12da74, 0x12c888 | CRC-Verkettung, Bericht an THEFT, Dateifehler wird übersprungen |
| VIP1 0x45177 bis 0x47800 | `theft_sc_fsm.c`: Prüfung, Fehlversuche, EMB, Entwicklungs-/Seriengerät, Aktivierung, Update |
| STDF 0x10100 bis 0x11700 | `/ffs/etc/rc` (u. a. `clamp_30_protection` → nur SWDL-Runmode, kein Schutzmechanismus) |
| EXTBIN `hashes.txt`, `bin/PackageUpdate`, EMB `InstallationManagerLight` | Update-Prüfung |

Methode: EXTBIN-TAR entpackt, STDB (unkomprimiert) und EMB/`delphibin.ifs` (LZO) mit eigenem IFS-Parser gelesen, IPL/BOOT1 und SystemManager mit Capstone disassembliert. Die Liste und der Ablauf sind durch Code-Referenzen belegt. Das Überspringen fehlender Dateien folgt aus dem Kontrollfluss von `obtainCRC`, ist aber nicht vollständig Schritt für Schritt nachvollzogen. Das Fehlversuch-Limit ist nicht bestimmt.
