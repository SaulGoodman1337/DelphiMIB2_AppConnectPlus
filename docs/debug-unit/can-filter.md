# CAN-Filterung im VIP und warum keine „freien" CAN-Daten zum AP kommen

Stand 30.11.2026, statisch aus VIP1.bin. Hintergrund der Frage: Lassen sich beliebige CAN-Botschaften
(z. B. Klimawerte) über den VIP an den AP bringen?

## Kurzantwort

Der VIP leitet **keine rohen CAN-Frames an den AP weiter.** Er dekodiert die Signale, die sein
Interaction-Layer kennt, und schickt sie als **semantische HiSIP-Nachrichten** an den AP (BAP_CM 0x50,
VEHICLE_IF 0x05 → dort als DSI). Es gibt **keinen** „CAN-ID X roh an AP"-Pfad und **keine zur Laufzeit
umstellbare Weiterleitungs-Whitelist**. Für wirklich beliebige CAN-Daten (andere Steuergeräte,
VCDS-artig) bleibt der OBD-Dongle der Weg — passend zum früheren Befund, dass der VIP keine
CAN-Tester-Rolle hat (`docs/vip`).

## 1. Software-Acceptance-Tabelle für TP/Diagnose (belegt)

Bei **0x801E1688** liegt eine **25-Einträge-Tabelle**, je 12 Byte: `{u32 CAN-ID, u32 cfg-Zeiger,
u32 Flags}`. Sie ist der Empfangsfilter des **Transport-/Diagnose-Layers**. Inhalt ausschließlich
Diagnose-/Schutz-IDs:

| Typ | IDs |
|---|---|
| 11-bit (UDS-Adressen des Radios) | `0x773`, `0x700`, `0x76D`, `0x76F`, `0x770`, `0x280` (4×, unterschiedliche Flags) |
| 29-bit (Komponentenschutz / BAP-Transport) | `0x17F8F073/F173/F273`, `0x17FAF073/F173/F273`, `0x17FC016D/016F/0170/0173`, `0x17FE05F0/05F1/05F2`, `0x17FE060E/0636/0647` |

Das ist eine echte Whitelist – aber nur für Diagnose/Transport, **nicht** für normale Fahrzeugsignale.
Die Tabelle liegt als **const im Code-Image** (Adresse im .text/.const-Bereich 0x80000000…0x801EFBA8),
also **nicht in der Persistenz** und ohne Firmware-Änderung nicht umstellbar (belegt: Adresslage;
vermutet: kein Persistenz-Lesepfad auf die Tabelle gefunden).

## 2. Hardware-Filter DCAN (teils belegt)

Der VIP treibt den **DCAN-Controller**. **Korrektur 30.11.2026:** Die früher genannte Basis
`0x481D0000` war falsch — das ist eine AM335x-Adresse und taucht im VIP-Image nur als
*unausgerichtete* Byte-Überlappung zweier fremder Wörter auf (bei `0x801E20BE`/`0x801E5B9A`), also
**kein echter Pointer**. Die echte, wortausgerichtete DCAN-Basistabelle liegt bei **`0x801E6370`** und
enthält **beide** DRA74x-DCAN-Basen nebeneinander: **DCAN2 `0x48480000`** (L4_PER) und **DCAN1
`0x4AE3C000`** (L4_WKUP). Beide werden vom VIP referenziert; welcher davon der Fahrzeug-CAN ist, ist
statisch **nicht** geklärt (nur live feststellbar). DCAN filtert über Message-Objekte mit
Arbitration-ID und Acceptance-Maske. Den genauen
Masken-/ID-Satz konnte ich **nicht sauber auslesen**: Ghidra hat diesen Treiberbereich als
Fehlinstruktionen geparst (`halt_baddata`), eine zuverlässige Maskentabelle ließ sich nicht
extrahieren. **Belegt** ist nur, dass die HW-Filterung existiert und in diesem Treiberbereich
konfiguriert wird; die konkreten Masken sind **offen**.

## 3. Normale Signale: generierter Interaction-Layer (belegt als Mechanismus)

Der reguläre Signalempfang läuft über `can_il_rx.c`/`can_il_tx.c` (Strings 0x80000310 / 0x80069086) –
ein **generierter, handle-basierter COM-/Interaction-Layer**. Die CAN-ID↔Signal-Zuordnung ist in
generierte Tabellen einkompiliert; eine einzelne lesbare ID-Array-Tabelle gibt es nicht und sie ist
**nicht zur Laufzeit konfigurierbar**. Codierung/Persistenz schalten Feature-Flags und BAP-
Funktionseinheiten (welche BAP-Units aktiv sind), aber **nicht** den CAN-Acceptance-Filter.

## Konsequenz für das Ziel

Um einen zusätzlichen Fahrzeugwert über den VIP an den AP zu bekommen, müsste der VIP dieses Signal in
seinem Interaction-Layer **dekodieren** und über BAP/VehIF ausgeben – das geht nur mit einer
Firmware-Änderung am VIP (laut Projektregeln ausgeschlossen). Werte, die der VIP schon dekodiert,
erreichen den AP über BAP_CM → DSI (das nutzen `aacar`/`hmi-ext` bereits). Für alles andere: OBD-Dongle.
