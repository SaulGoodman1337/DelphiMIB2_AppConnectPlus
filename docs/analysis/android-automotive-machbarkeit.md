# Android Automotive / AOSP auf dem MIB2 Delphi – Machbarkeit

Stand 01.12.2026. Nur Bewertung: nichts geflasht, nichts am Gerät ausgeführt, kein Paket gebaut.
Gerät: VW MIB2 Standard Delphi 3Q0 035 874 C, Firmware MST2_EU_VW_P0879D (AP-Build
`STD2Nav_EU_VW AP_20191212_SOP4.1`), QNX 6.5.0 SP1, SoC TI DRA74x (Jacinto 6, 2× Cortex-A15).

**Belegt** = direkt aus den Images im Repo mib2patch gelesen (Offset/String genannt). **Vermutet** = plausible
Deutung ohne Codebeweis. **Unbekannt** = weder aus Images noch aus Doku zu klären.

## 1. Ergebnis in einem Absatz

Ein *Kernel booten* wäre technisch nicht von Signaturen blockiert: die Bootkette prüft nach allem, was in den
Images steht, keine Signaturen. Ein *brauchbares Radio mit Android Automotive* ist trotzdem praktisch nicht
machbar. Der Grund ist nicht der Prozessor, sondern alles drumherum: Touch, Tasten, Zündung, CAN, MFA, Tuner,
Verstärker und Watchdog hängen am VIP (eigene Delphi-Firmware auf dem M4 im selben SoC) und werden über das
proprietäre HiSIP-Protokoll von über 30 QNX-Diensten bedient. Das alles müsste für Linux nachgebaut werden,
dazu Display-/LVDS-Init, DSP-Audio und ein WLAN/BT-Treiber für einen CSR-Chip, für den es unter aktuellem Linux
keinen Treiber gibt. TIs letztes öffentliches Android für J6 ist Android 8.1 (2020) und läuft nur auf TI-EVMs.
Aufwand realistisch mehrere Personenjahre, mit hohem Brick-Risiko beim Flashen. **Empfehlung: nicht verfolgen.**
Wer „Android-Apps auf dem Radiodisplay" will, kommt über Android Auto/CarPlay (vorhandener 60-fps-Pfad) oder
eine externe Android-Box, die sich als AA/CarPlay-Telefon meldet, viel billiger und ohne Risiko ans Ziel.

## 2. Bootkette (belegt aus den Images)

| Stufe | Datei (NOR/QSPI) | Befund |
|---|---|---|
| ROM | im SoC | lädt die erste Stufe aus QSPI |
| IPL | `IPL.bin` (SHA-256 `de6a14de…`) | Kopf `00 80 00 00 00 00 30 40` = TI-**GP-Header** (Größe 0x8000, Ladeadresse 0x40300000). Keine Krypto-/Signatur-Strings. Wählt BOOT1/BOOT2: „no valid BOOT1 partition! checking BOOT2", danach „PLEASE INSERT RECOVERY SD CARD AND PERFORM SD CARD BOOT". HW-Varianten „J6 Radio HW06", „J6 Nav HW04…08". |
| BOOT1/BOOT2 | `BOOT1.bin`, `BOOT2.bin` (A/B) | „Booter for J6Board". Lädt zuerst den **VIP** („[ConnectVIP] LoaderBlock…", „No valid VIP1 image found", „PANIC!!! No valid VIP found, stop booting!!!"), dann STDB/STDF, sonst „Emergency boot" mit EMB. Gültigkeit = Partitionsmarker (siehe AP-Schutz-Analyse: 0xFF0F, kein Inhalts-CRC). |
| VIP | `VIP1.bin`/`VIP2.bin` | SYS/BIOS-Firmware auf dem Cortex-M4 (IPU) des DRA7xx, siehe [docs/vip](../vip/README.md) (PR #57). |
| STDB | `STDB.bin` | QNX-Startup (`armv_setup_a15_dra74x`, „TI-DRA74X-PG1.1/PG1.0") + Boot-IFS ab Offset 0x24308 (procnto-smp-instr, SystemManager, ConnectDSP, screen-cda, VCapture, devb-sd …). Konsole: `devc-seromap … 0x48020000^2,106` → **UART3, 115200 Baud**. |
| STDF / EMB | `STDF.bin`, `EMB.bin` | zweites IFS bzw. Notfallsystem (EMB = Bootmodus 3, vom VIP per GPIO gewählt). |

Folgerungen:

* **Kein Secure Boot sichtbar.** Ein GP-Header wird von einem HS-(High-Secure-)DRA7 nicht akzeptiert, daher ist
  das SoC sehr wahrscheinlich ein GP-Gerät (vermutet, aber stark gestützt). Weder IPL noch BOOT enthalten
  SHA/RSA/Zertifikats-Code. Ein eigenes Image würde also nicht an einer Signatur scheitern.
* Der Bootloader ist **kein U-Boot**, sondern Delphi-eigen, und lädt QNX-IFS-Images an feste Adressen. Linux
  bräuchte entweder einen Wrapper im erwarteten Format oder einen ersetzten BOOT (= Flash der kritischsten Stufe).
* Der VIP wird **vor** dem Hauptsystem gestartet und überwacht es. Ohne passenden Gegenpart auf dem A15 greift
  dessen Watchdog (Abschnitt 4).
* Ein SD-Recovery-Boot ist vorgesehen (IPL-Meldung), wie man ihn auslöst (SYSBOOT-Pins/Testpunkt), ist
  **unbekannt**. Das wäre der einzige Rettungsweg nach einem kaputten IPL/BOOT.

## 3. BSP / Kernel

* TI bietet „PROCESSOR-SDK-ANDROID-AUTOMOTIVE-DRA7X" an. Neueste und einzig gelistete Version **6AO.1.1 vom
  14.09.2020 = Android 8.1 (Oreo MR1)**, Downloads nur nach Formular, Zielhardware ausschließlich TI-EVMs
  (J6, J6 Eco, J6 Entry, J6 Plus). Keine Aussage zu Pflege; faktisch seit sechs Jahren eingestellt.
  Quellen: <https://www.ti.com/tool/download/PROCESSOR-SDK-ANDROID-AUTOMOTIVE-DRA7X>,
  <https://software-dl.ti.com/infotainment/jacinto6/android/6AO_1_1_Release/index_FDS.html>
* Mainline-Linux/U-Boot unterstützen DRA7xx-EVMs (<https://docs.u-boot.org/en/latest/board/ti/dra7xx_evm.html>),
  aber kein Delphi-Board. Pinmux, DDR-Timing, Taktbaum, PMIC und I2C-Teilnehmer des Radios sind undokumentiert
  und müssten aus dem QNX-Startup/IPL rückentwickelt werden.
* GPU: J6 hat PowerVR SGX544 (QNX nutzt `screen-pvr2d.so`, `libWFDjacinto6.so`). Treiber gibt es nur als
  Binär-DDK zu alten TI-Kernels, nur OpenGL ES 2.0, kein Vulkan. Aktuelle Android-Automotive-Versionen setzen
  faktisch neuere GPU-Fähigkeiten voraus; realistisch wäre höchstens das alte 8.1.
* Speicher: RAM-Größe des Geräts unbekannt. Android Automotive wird üblicherweise ab 2 GB RAM betrieben, ein
  MIB2 Standard dürfte darunter liegen (vermutet). eMMC: 4 QNX6-Partitionen (`format_emmc`), Gesamtgröße noch
  nicht gemessen (Full-Backup-Menü liefert sie).

## 4. Hardware-Anbindung – was unter Linux fehlen würde

| Funktion | Heute (QNX) | Lage für Linux/Android |
|---|---|---|
| Display | J6 DSS → LCD1 → FPD-Link-II-Serializer → ABT (800×480 @ 60, `graphics.conf`); `screen-cda` schaltet LVDS und meldet „dispRdy2VIP" an den VIP | DSS-Treiber existiert (omapdrm), aber Serializer-Init und der Handshake mit dem VIP (LVDS_LOCK, sonst nach 5 s „LVDS_UNLOCKED") sind Delphi-spezifisch. Machbar, aber nur mit Rückentwicklung. |
| Touch + Display-Tasten + Annäherungssensor | ABT schickt HID über den FPD-Link-Rückkanal, der VIP leitet es per HiSIP weiter (AID 0x10 KEYBOARDS), HMI bekommt es über DSI | **Kein Linux-Treiber denkbar ohne HiSIP-Hoststack.** |
| Zündung, Power, Shutdown | VIP + HKP (Standby-Controller), HiSIP AID 0x04 POWER_SYNC, `PowerModeTool` | Muss nachgebaut werden, sonst geht das Radio nie richtig aus (Batterie) oder wird abgeschaltet. |
| Watchdog | VIP-Thread `WdgSuperVi`, HKP als übergeordneter Wd_Manager; tote AP-Prozesse → „Request HKP Reset" / „Request Shutdown to IOC/OFF" | Ohne korrekte Lebenszeichen vom A15 wird das Radio zurückgesetzt oder ausgeschaltet → Reset-Schleife. |
| CAN, MFA, Car-Menüs, Lenkradtasten | nur im VIP (BAP, Interaction Layer), AP sieht DSI/HiSIP AID 0x50/0x55 | Komplett über HiSIP; ein Android-VHAL müsste genau diese Nachrichten sprechen. |
| UKW/DAB-Tuner | VIP steuert NXP Dirana3 / „Sabre" (`tuner_dirana3_*`), AP `tunermanager` | Nur über HiSIP AID 0x40; kein Android-Broadcast-Radio-HAL vorhanden. |
| Audio | C66x-DSP mit Delphi-Firmware (`ConnectDSP`, `dsplogger`), McASP, Verstärker TAS54xx über VIP (AID 0x22) | DSP-Firmware und deren IPC sind proprietär; ohne sie kein Ton (vermutet: Mischung/Klangregelung im DSP). |
| WLAN/BT | ALPS UGZZF (CSR UniFi WLAN + CSR8311 BT) über SDIO, QNX-Treiber `devnp-ugzzf-dra74x.so` | CSR-UniFi-Linuxtreiber war nur kurz in staging und ist entfernt; praktisch neu zu schreiben. |
| USB (AA/CarPlay-Anschluss) | `devu-omap5-xhci.so` | dwc3/xHCI in Linux vorhanden – das einfachste Teil. |
| Rückfahrkamera | `VCapture` (J6 Video Input Port) | Linux-VIP-Treiber vorhanden, Board-Anbindung unbekannt. |
| GPS/Navi-Sensoren | VIP AID 0x17/0x18 (NAV_PSD/NAV_POS), Beschleunigungssensor AIS328DQ am VIP | Wieder nur über HiSIP. |

Das Muster ist eindeutig: der A15 ist bei diesem Radio nur der „Medien-/HMI-Rechner". Fast alles, was das Gerät
zu einem Autoradio macht, sitzt im VIP und spricht HiSIP mit den QNX-Diensten. Über welches physische Medium
HiSIP zwischen A15 und M4 läuft (Mailbox/Shared Memory oder UART), ist noch **unbekannt**.

## 5. AP-Schutz und Komponentenschutz

* AP-Schutz: der VIP vergleicht CRC32 über 11 feste QNX-Dateien ([ap-protection-ausloeser.md](ap-protection-ausloeser.md)).
  Ein Linux-System hätte diese Dateien nicht; fehlende Dateien werden übersprungen, der Wert ändert sich also →
  auf einem Seriengerät Fehlversuchszähler → Neustart in EMB. Daniels Gerät ist eine Entwicklungseinheit
  (`/tmp/developer`), dort wird der Vergleich laut Analyse ignoriert. Für andere Geräte wäre das ein harter Block.
* Komponentenschutz (CP) läuft über Gateway/VIP und die HMI. Ein Fremdsystem kann die CP-Kommunikation nicht
  bedienen; Folgen (Fehlerspeicher, eingeschränkte Funktion) sind **unbekannt**. CP aus heißt nicht AP-Schutz aus.

## 6. Brick-Risiko und Recovery

| Eingriff | Risiko | Rettung |
|---|---|---|
| Nur von SD booten (Flash unangetastet) | gering | Karte raus. Setzt voraus, dass der ROM-SD-Boot per Pin/Testpunkt erzwingbar ist (unbekannt, Gehäuse öffnen). |
| STDB/STDF ersetzen | hoch: kein QNX → VIP-Watchdog, keine SWDL-Funktion mehr | EMB (Bootmodus 3) bleibt, sofern der VIP ihn auslöst; SWDL-Update über EMB vermutlich möglich (vermutet). |
| EMB ersetzen (z. B. „Dual-Boot") | sehr hoch: Notfallsystem weg | keiner außer SD-Recovery/JTAG |
| IPL/BOOT/VIP ersetzen | Totalbrick möglich | nur SD-Recovery-Boot (Auslöser unbekannt) oder JTAG/QSPI-Programmer am ausgebauten Board |

Vor jedem Flash-Versuch wären nötig: vollständiges fs0-Backup (Full-Backup-Menü, PR #59), funktionierender
UART3-Zugang, nachgewiesener SD-Recovery-Boot und ein QSPI-Programmer als letzte Rettung.

## 7. Alternativen

| Variante | Bewertung |
|---|---|
| **A. Komplettes AAOS-Image** | Siehe oben. Mehrere Personenjahre (BSP-Bring-up + HiSIP-Hoststack + DSP-Audio + WLAN-Treiber + VHAL), Ergebnis bestenfalls Android 8.1 ohne GPU-Leistung für moderne Apps. **Nicht machbar im Hobbyrahmen.** |
| B. Dual-Boot | Nur über EMB-Slot oder geänderten BOOT – opfert das Notfallsystem bzw. ändert die kritischste Stufe. Löst keines der Treiberprobleme. **Nein.** |
| C. Android in einer VM | QNX 6.5 hat keinen Hypervisor (QNX Hypervisor erst ab 7.x), die A15 hätten zwar Virtualisierungserweiterungen, aber man müsste dafür QNX selbst unter einen eigenen Hypervisor legen. **Nein.** |
| D. Linux auf einem A15-Kern neben QNX (AMP) | QNX-Startup müsste auf einen Kern beschränkt und Speicher geteilt werden (STDB-Startup ändern, SystemManager selbst unberührt). Nur 2 Kerne, AA-Decoding braucht sie. Forschungsprojekt ohne Nutzen fürs Auto. **Nein.** |
| E. Linux von SD nur zur Forschung (Prüfstand) | Einziger vertretbarer Linux-Versuch: nichts flashen, nur ROM-SD-Boot. Erkenntnisgewinn (Board-Init, HiSIP-Transport), aber kein Nutzen im Alltag. Nur wenn SD-Boot-Auslöser gefunden wird. |
| **F. Android-Box am USB (AA/CarPlay-„AI-Box")** | Externe Android-Box meldet sich als AA- oder CarPlay-Telefon, das Radio zeigt sie über den vorhandenen Projektionspfad mit Touch an. Volle Android-Apps auf dem Display, null Risiko fürs Radio, nutzt den 60-fps-Mod. **Empfohlen, wenn das Ziel „Android-Apps im Auto" ist.** |
| G. Weiter wie bisher (QNX + AA/CP verbessern) | Bestes Verhältnis aus Aufwand und Nutzen; alle Fahrzeugfunktionen bleiben erhalten. |

## 8. Offene Punkte (nur falls doch weitergeforscht wird)

1. RAM-Größe und eMMC-Größe messen (lesend: `pidin info`, Full-Backup „Quellen anzeigen").
2. HiSIP-Transport zwischen A15 und VIP bestimmen (Treiber/Resource-Manager im STDF-IFS).
3. SD-Recovery-Boot: SYSBOOT-Beschaltung bzw. Testpunkt auf der Platine (Fotos der Platine nötig).
4. UART3-Pins auf der Platine finden (siehe mib2patch TODO).

## 9. Methode

`IPL.bin`, `BOOT1/2.bin`, `STDB.bin`, `EMB.bin` per Git LFS aus mib2patch geladen; Köpfe mit `od`, Strings mit
`strings`, STDB-Boot-IFS mit einem kleinen imagefs-Verzeichnisparser (Kopf bei 0x24308, dir_offset 0x5c)
gelistet und `.script` gelesen. VIP-Befunde aus [docs/vip](../vip/README.md), Display aus
`display-panel-5G6919605B-aufloesung.md`, Speicher aus [full-backup.md](full-backup.md). Kein OEM-Code ausgeführt.

## 10. Neubewertung 01.12.2026, 18:20: Flash auslöten erlaubt, VIP darf weg

Daniel: Der Flash-Chip darf zur Not ausgelötet und extern programmiert werden, die VIP-Firmware ist
uninteressant und darf komplett überschrieben werden. Das ändert zwei Punkte grundlegend.

**Brick-Risiko wird beherrschbar.** Mit Komplett-Dump des QSPI-NOR (vorher, per Programmer oder Full-Backup)
lässt sich jeder Fehlversuch durch Zurückschreiben rückgängig machen. Zusätzlich vorhanden: EMB-Notfallsystem
(ApUpdateLight von SD schreibt alle Partitionen inkl. VIP neu, siehe PR #58 boot-und-recovery.md) und die
UART3-Konsole. Voraussetzung: Chip-Typ und Gehäuse (SOIC-8/WSON-8/BGA) auf der Platine bestimmen.

**Der VIP ist kein eigener Chip, sondern Software im selben SoC.** Belegt durch Konstanten in `VIP1.bin`
(direkt und über den IPU-Alias 0x6xxxxxxx): DCAN1 0x4AE3C000, DCAN2 0x48480000 (25 Treffer im Alias),
I2C1–I2C5, UART1–UART9, GPIO1–GPIO8, Mailbox2. Alles, was „hinter dem VIP" liegt (Fahrzeug-CAN, Verstärker,
Tuner, Tastenfeld, Touch-Rückkanal, Beschleunigungssensor), hängt also an **SoC-Peripherie, die Linux auf dem
A15 auch direkt ansprechen kann**. Linux hat Treiber für DCAN (`c_can`), OMAP-I2C, OMAP-UART, GPIO, McASP.
Die Schicht „HiSIP-Hoststack nachbauen" entfällt; stattdessen muss man die Hardware selbst bedienen.

Bleibt von außen: der **HKP** (Standby-/Power-Controller, eigener Chip). Er ist übergeordneter Watchdog und
schaltet die Versorgung; er erwartet Lebenszeichen vom VIP (Weg vermutlich UART, nicht belegt). Ohne seine
Bedienung schaltet er das Radio ab oder nie richtig aus. Das ist der neue kritische Punkt Nummer 1.

### Neue Einschätzung je Baustein

| Baustein | Aufwand neu | Bemerkung |
|---|---|---|
| Linux-Boot (Mainline DRA7, UART, eMMC, USB) | mittel | Board-Init aus IPL/QNX-Startup ableiten (DDR macht der IPL schon; Linux kann hinter dem Delphi-BOOT oder einem eigenen U-Boot starten). |
| HKP (Power, Watchdog, Zündung) | hoch, kritisch | Protokoll unbekannt; muss aus VIP-Firmware (`sys_man*`, `wdg_supervisor.c`, HKP-Logger) rückentwickelt werden. |
| Display (DSS + FPD-Link-Serializer) | mittel | omapdrm vorhanden, Serializer-Register aus `screen-cda`/`libWFDjacinto6` ablesen. |
| Touch | mittel | kommt als HID über den FPD-Link-Rückkanal; vermutlich an einem der I2C-Busse (Bus und Protokoll nicht belegt). Wenn es HID-over-I2C ist, passt `i2c-hid` direkt. |
| Audio | mittel–hoch | DSP-Firmware weglassen, McASP direkt auf den Verstärker (TAS54xx/TDF85xx/DAX50, I2C-Steuerung aus VIP ablesbar). Klangregelung dann in Software. |
| Fahrzeug-CAN | hoch | Rohzugriff per SocketCAN ist einfach; Bedeutung der Botschaften (Klemme 15, NM/Wake, MFL-Tasten, MFA/BAP-Kombi) muss nachgebaut werden. VW-CAN-Datenbanken aus der Community decken Teile ab, Infotainment-/BAP-Teile kaum. Ohne korrektes NM hält das Radio den Bus wach (Batterie!). |
| Tuner (Dirana3) | sehr hoch | Kein Linux-Treiber, proprietär. Realistisch: Radio entfällt. |
| WLAN/BT (CSR UniFi/CSR8311) | sehr hoch | Kein aktueller Treiber. Realistisch: USB-WLAN/BT-Stick statt internem Modul. |
| GPU / Android-Version | Grenze | SGX544 nur mit alten TI-Binärtreibern (Android 8.1/9-Ära). Neueres AOSP nur mit Software-Rendering auf 2× A15 – für 800×480 grenzwertig, für AAOS zäh. RAM-Größe weiterhin unbekannt und entscheidend. |
| AP-/CP-Schutz | entfällt | Ohne Delphi-VIP gibt es niemanden mehr, der prüft. CP-Meldungen anderer Steuergeräte im Fehlerspeicher möglich. |

### Fazit neu

Vom Hobbyumfang her nicht mehr „unmöglich", sondern ein großes Bring-up-Projekt: grob **6–12 Monate
Freizeit bis zu einem bootenden Linux/AOSP mit Bild, Touch, USB und Ton**, weitere Monate für Zündung/Power
und CAN-Funktionen. Ergebnis wäre ein altes Android (8.1/9) oder ein neueres mit Software-Grafik, **ohne UKW/DAB,
ohne MFA-Anzeige und ohne Car-Menüs**, bis man diese selbst nachbaut. Für den Alltag ist es ein Rückschritt
gegenüber QNX + Android Auto, als Bastelprojekt am Prüfstand aber machbar.

### Sinnvolle erste Schritte (alle ohne Flashen)

1. RAM und eMMC messen: `pidin info` per SSH, Full-Backup „Quellen anzeigen" (lesend).
2. Platinenfotos: QSPI-Chip, UART3-Pads, HKP-Chip, Serializer, Verstärker, Tuner bestimmen.
3. Komplett-Dump des NOR (Full-Backup) und zusätzlich per Programmer, beide vergleichen.
4. Statisch aus der VIP-Firmware: HKP-Schnittstelle (UART-Nummer, Protokoll, Watchdog-Takt) und die
   I2C-Adressen von Touch-Rückkanal, Verstärker und Tuner extrahieren.
5. Erst dann: Linux von SD (ROM-SD-Boot) oder als Ersatz für STDB, mit Original-Dump als Rückweg.

## 11. Nur Theorie: erfüllt die Hardware die Android-Automotive-Anforderungen?

Frage Daniel 01.12.2026: Würde AAOS rein von der Hardware her laufen? Abgleich mit dem Android-CDD
(<https://source.android.com/docs/compatibility/16/android-16-cdd>; der Automotive-Abschnitt 2.5 war auf der
Seite nicht lesbar, Werte dazu aus dem Gedächtnis und als „nicht nachgelesen" markiert).

| Anforderung | J6 / MIB2 Delphi | Bewertung |
|---|---|---|
| CPU | 2× Cortex-A15, ARMv7, **nur 32 Bit**, NEON | CDD verbietet 32-Bit-only nicht (unter 2 GB RAM sogar „nur eine ABI"). Leistung etwa Smartphone-Niveau 2013. Geht, aber langsam. |
| RAM | **unbekannt** | CDD 32-Bit-Minimum bei kleiner Auflösung 416 MB, unter 1 GB gilt das Gerät als Low-RAM. Praktisch braucht AAOS deutlich mehr; ab ca. 1 GB lauffähig, 2 GB+ ist üblich. Messen! |
| GPU | PowerVR SGX544, nur OpenGL ES 2.0, kein Vulkan | Vulkan 1.1 ist laut CDD nur für 64-Bit-Geräte ohne Low-RAM Pflicht, ein 32-Bit-Gerät fällt nicht darunter. Neuere Android-Grafikpfade erwarten aber GLES 3.x/Vulkan, und SGX-Treiber gibt es nur für alte TI-Kernel. **Das ist die eigentliche Grenze.** |
| Display | 800×480, 8 Zoll, Touch | Automotive verlangt (nicht nachgelesen) mind. 6 Zoll und 750×480 dp → bei Dichte 1,0 knapp erfüllt. |
| Speicher | eMMC, Größe unbekannt | CDD: /data mind. 1,1 GB (≤ 1 GB RAM) bzw. 4 GB, plus System-/Vendor-Partitionen. eMMC messen. |
| Fahrzeugdaten (VHAL) | CAN liegt am SoC (DCAN1/2) | Automotive verlangt (nicht nachgelesen) u. a. Gang, Geschwindigkeit, Handbremse, Nachtmodus über VHAL. Aus CAN füllbar, notfalls mit festen Werten. |
| WLAN/BT, GNSS, Mikrofon | vorhanden, aber ohne Linux-Treiber (WLAN/BT) | für AAOS nicht zwingend, für Alltag schon. |

**Antwort:** In der Theorie ja, mit Einschränkung. Ein **älteres** Android Automotive (Android 9/10-Ära,
passend zu TIs SGX-Treibern und Kernel) erfüllt die Mindestanforderungen, sofern RAM und eMMC reichen.
Ein **aktuelles** AAOS (14 bis 16) scheitert nicht an einer harten CDD-Regel, sondern an der GPU (kein Treiber
für neue Kernel, nur GLES 2.0) und an der Leistung. Mit reinem Software-Rendering würde es zwar starten,
wäre auf 2× A15 aber zäh.
