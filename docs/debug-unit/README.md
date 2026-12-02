# Debug-Unit und Debug-Eingang (Delphi MIB2, MST2_EU_VW_P0879D)

Stand 30.11.2026. **Nur statische Analyse.** Am Fahrzeug wurde nichts ausgeführt, geflasht oder
geändert. Keine AP-geschützte Datei und keine VIP-Firmware wurde verändert.

**Belegt** = direkt aus Firmware/Tabelle/Pseudocode abgelesen (Adresse angegeben).
**Vermutet** = plausible Deutung ohne vollständigen Codebeweis.

Grundlage: Vollbackup (`fs0.bin`, eMMC) und die Firmware-Images aus
`C:\Users\israz\Documents\Delphi MIB2 Software Upgrade` bzw. dem Repo `mib2patch/firmware`
(IPL, BOOT1/2, EMB, STDB, STDF, VIP1/2, EXTBIN_APPS, HKP-Image `m3poc_78k0r_*.bin`).
SHA-256 von VIP1 `e1892b72…1716`. Zerlegt mit `tools/vip/vip_unpack.py` + Ghidra (ARM Thumb-2)
und QNX-IFS-/F3S-Entpackern.

Weitere Dateien in diesem Ordner:
* [updater-pfad.md](updater-pfad.md) — **Daniels Kernfrage**: wie der Updater den VIP erreicht, obwohl
  der Debug-Eingang gesperrt ist.
* [freischaltung.md](freischaltung.md) — wie „Debug input" ein-/ausgeschaltet wird: Zustand,
  16-Byte-Geheimnis, OTP, Diagnose-Wege.
* [boot-und-recovery.md](boot-und-recovery.md) — IPL/BOOT/EMB, Bootmodi, serielle Konsole,
  die Frage nach einer „IPL-RX-Shell".
* [risiko-und-naechste-schritte.md](risiko-und-naechste-schritte.md) — ehrliche Risikobewertung und
  ein einziger lesender Live-Test, der die offene Frage klärt.
* [can-filter.md](can-filter.md) — CAN-Filterung im VIP und warum keine „freien" CAN-Daten zum AP
  gelangen.
* [ap-protection-pruefpunkt.md](ap-protection-pruefpunkt.md) — die AP-Protection-Prüfstelle um
  0x80046747 (Schutzmechanismus, nur dokumentiert, nicht verändert).
* [dcan-ap-zugriff.md](dcan-ap-zugriff.md) — kann der AP (QNX, root) selbst am gemeinsamen DCAN2
  mitlesen, statt dem VIP eine Whitelist zu geben? Machbarkeit, Risiken, sicherer Erst-Test.

---

## Kurzfassung (die vier Fragen)

### 1. Wie spricht der Updater mit dem VIP, wenn der Debug-Eingang gesperrt ist?

**Er braucht den Debug-Eingang gar nicht.** Der Debug-Eingang schaltet ausschließlich den
*interaktiven Shell-Interpreter* des VIP frei (HiSIP AID 0xF1 / FID 0x06, das Ziel von `VIPCmd`).
Die Software-Aktualisierung läuft über **andere, immer bediente Wege**:

* **`VIPUpdate` (QNX, `/extbin/apps/bin`) schreibt das VIP-Image physisch ins NOR-Flash** über
  `/dev/fs0` (Partition 1/2). Das geht am laufenden VIP-Code komplett vorbei — es ist ein reiner
  Flash-Schreibvorgang, danach bootet der VIP neu in das neue Image (belegt: Usage-Text und
  `/dev/fs0`-Zugriff in VIPUpdate; NOR-Partitionslayout in den IPL/BOOT-Strings).
* **Der laufende SWDL-Ablauf nutzt den dedizierten HiSIP-Kanal AID 0x70 (SW_UPDATE)** sowie die
  Persistenz- (0x71) und Diagnose-Kanäle (0x06). Diese Dispatcher werten den Debug-Eingang **nicht**
  aus — nur der Shell-Dispatcher (0xF1/06) tut das (belegt: Kanaltabelle, separate Dispatcher).

Kurz: Der Debug-Eingang ist eine Sperre nur für die *Ad-hoc-Kommandozeile*, nicht für das
Update-Protokoll. Mehr in [updater-pfad.md](updater-pfad.md).

### 2. Wie läuft die Freischaltung des Debug-Eingangs ab?

* **Zustand (belegt):** Der VIP entscheidet in `theft_sc_data.c` (`FUN_800a1720`):
  1. SC-Datenbyte `[0x0F] == 0xDE` → Debug-Eingang **frei** („Notify other processors to enable
     debug input"),
  2. sonst Diebstahlschutz aktiv (`FUN_8011997e() != 0`) → **gesperrt**,
  3. sonst („Dev unit – ignore PS contents and enable debug input") → **frei**.
  Das SC-Byte liegt im Theft-/SC-Datenblock in der **VIP-Persistenz** (nicht im Flash-Image, nicht
  in einer Fuse).
* **16-Byte-Geheimnis (belegt):** `dbg_unlock <32 Hex>` übergibt 16 Byte an `FUN_800e64f8`. Die
  werden mit `FUN_8013463c(erwartet, eingabe, 0x10)` gegen einen **AES-entschlüsselten Erwartungswert**
  verglichen. Bei Treffer schreibt der VIP `0xDE` ins SC-Byte und meldet den anderen Prozessoren die
  Freigabe. **Höchstens 3 Versuche**, danach „Too many unlock attempts: Reset unit to try again".
* **Herkunft des Schlüssels (teils vermutet):** Der Erwartungswert wird über den Theft-AES-Dienst
  aus dem gerätespezifischen Schlüsselmaterial (VIN/EC_STRUCT-Individualisierung, HKP-Keystore)
  abgeleitet. **Das 16-Byte-Geheimnis selbst steht nicht in der Firmware** und lässt sich aus dem
  Dump nicht rekonstruieren — es ist der VAG/Delphi-Entwicklerschlüssel.
* **OTP / Entwickler-Unit (belegt):** `OTP_readRadioUnitType` liest den OTP-Lock-Status des AP-SoC:
  **OTP nicht gesperrt → „Development Unit", OTP gesperrt → „Production Unit".** Das ist eine
  einmalig programmierbare Fuse — unumkehrbar. Eine Entwickler-Unit umgeht AP-Protection und
  (bei inaktivem VIP-Diebstahlschutz) auch die Debug-Sperre.
* **Diagnose-Wege:** Über UDS (SID 0x27 SecurityAccess) im VIP-Diagnoseserver nur lokal, kein
  CAN-Versand. Der reale Freischalt-Pfad geht über HiSIP THEFT (AID 0x08, FID 0x1E, Länge 0x14 =
  4+16 Byte), gespeist vom AP-Theft-Dienst. Mehr in [freischaltung.md](freischaltung.md).

### 3. Was heißt „Debug-/Entwickler-Unit" beim MIB2 Delphi, und wie erkennt das IPL das?

* **OTP-Lock-Status** = Hardware-Merkmal (AP-SoC-Fuse). Daniels Gerät ist eine **Entwickler-Unit**
  (OTP nicht gesperrt; `SysInfo -c` legt `/dev/shmem/developer` an, am Gerät bestätigt).
* **Das IPL prüft kein OTP für die Entwickler-Eigenschaft.** Das IPL wählt nur hw-Revision, Bootmodus
  (Scratch-Register `0x85000000`) und die gültige Partition. Die Dev/Prod-Unterscheidung macht die
  **AP-Software** (`SysInfo`, `SWaPOTP::readOTPStd`), nicht das IPL.
* Eine „Serial-Konsole" gibt es: STDB und EMB starten `devc-seromap … -b115200 … /dev/ser3` und eine
  ksh darauf. Eine **eigene RX-Shell im IPL existiert nicht** (siehe Punkt gleich). Details in
  [boot-und-recovery.md](boot-und-recovery.md).

### 4. Was ist öffentlich bekannt?

Forum/Community (mibwiki, olli991-Toolbox, Elektroda): Developer-Mode ist eine **GEM-Codierung per
Diagnosetester** (5F Adaption), keine Hardware-Änderung; Telnet root (bei Delphi ohne Passwort) ist
auf manchen Firmwares (u. a. P0876D) ab Werk aus; Recovery wird über EMB/SD + `metainfo2.txt`
beschrieben; ein genannter Hardware-Weg ist „sysboot5 (DRA74 L4) auf GND → SD-Card-Boot" — das ist
**unbestätigte Forenaussage**. Kein öffentlicher Beleg für `dbg_unlock`-Schlüssel, OTP-Entsperrung
oder eine IPL-RX-Shell. Zusammenstellung in [boot-und-recovery.md](boot-und-recovery.md#öffentliche-quellen).

---

## Die zwei Missverständnisse, die diese Analyse auflöst

1. **„Der Debug-Eingang muss offen sein, damit der Updater den VIP erreicht."** Nein. Der Updater
   nutzt den Debug-Eingang nie. Er schreibt NOR direkt (`VIPUpdate`) und spricht den VIP über die
   ungesperrten Update-/Persistenz-Kanäle an. Der Debug-Eingang betrifft nur `VIPCmd`.

2. **„Selbst das IPL bietet eine RX-Shell für den Notfall-Reflash."** In dieser Firmware nicht
   belegt. Das IPL hat keinen seriellen Empfangs-Interpreter; bei fehlender BOOT-Partition hält es
   an und verlangt einen **SD-Karten-Boot** (ROM-Bootloader über sysboot-Pins). Der eigentliche
   Notfall-Reflash läuft über **EMB** (automatische Recovery aus `metainfo2.txt` von SD) und die
   **ksh auf UART3** — nicht über eine IPL-Shell.
