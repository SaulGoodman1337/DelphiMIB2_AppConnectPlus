# DCAN- und Chip-ID-Lesung am Gerät, 01.12.2026 – Auswertung

Bezug: Issue #61, `tools/dcan2read/`, `docs/reverse-engineering/VIP_QNX_DCAN_FEASIBILITY.md`.
Ausgewertet am 02.12.2026. Rohdaten: `logs/dcan-2026-12-01.log`, `logs/chipid-2026-12-01.log`
(von Daniels SD-Karte, `mods/log/`, abgeholt 01.12. 21:22 und 22:28; beide Abzüge bytegleich,
es gab also genau **einen** Lauf).

Lauf: manuell aus dem GEM-Menü („jetzt lesen"), nicht im Boot-Pfad, Radio-Uhrzeit
`2015-02-01 07:10` (RTC nicht gestellt). Beide Werkzeuge endeten mit `rc=0`, das Radio
hing nicht. **Damit ist belegt: das AP kann beide DCAN-Register-Blöcke nach dem Boot
lesend einblenden, ohne dass etwas hängt.** Der Hänger vom 01.12. morgens kam vom
Register-Lesen im Boot-Pfad, nicht vom DCAN-Lesen an sich.

## 1. Wichtige Korrektur: Teile des Logs sind ungültig

`dcan2read` v1 hatte ab Offset 0x50 ein falsches Register-Layout und rechnete mit
128 Message-Objects. Das D_CAN des DRA74x hat **64** MOs, und das Layout ist
(Linux `drivers/net/can/c_can`, `reg_map_d_can`, gilt für `ti,dra7-d-can`):

| Register | v1 las bei | richtig |
|---|---|---|
| ABOTR | 0x50 | 0x80 |
| TXRQ12 / 34 | 0x58 / 0x5C | 0x88 / 0x8C |
| NWDAT12 / 34 | 0x6C / 0x70 | 0x9C / 0xA0 |
| INTPND12 / 34 | 0x80 / 0x84 | 0xB0 / 0xB4 |
| MSGVAL12 / 34 | 0x94 / 0x98 | 0xC4 / 0xC8 |

Folgen:

* „Belegte Message-Objects (gueltig): **0 von 128**" ist **falsch**. MSGVAL wurde gar
  nicht gelesen. Die statische VIP-Analyse (Phase 2–4) zeigt, dass der VIP alle 64 MOs
  je Controller initialisiert; das Gerät hat dem **nicht** widersprochen.
* Die Aktivitätstabelle (8 Samples) las reservierte bzw. falsche Register und ist ohne
  Aussage.
* Gültig sind die Register 0x00–0x20 und das Rohfenster. Im Rohfenster liegen bei
  richtigem Layout 0x80 ABOTR, 0x84–0x94 TXRQ, 0x98–0xA0 NWDAT_X/12/34: alle 0 in
  dieser einen Momentaufnahme.

Korrigiert in `tools/dcan2read` v2 (Commit „dcan2read v2"), gebaut mit ntoarmv7-gcc 4.4.2
`-marm`, sha256 `defa4bdf0bc3e2819e6ee87bd91557ef1842f9a48cc5ff9a03eccafb7dbae638`,
Binary unter `/mnt/project-files/dcan-read/v2/`.

## 2. Was die gültigen Werte zeigen

Beide Controller zeigen identische Werte (bis auf PERR):

| Register | DCAN2 @0x48480000 | DCAN1 @0x4AE3C000 | Bedeutung |
|---|---|---|---|
| CTL 0x00 | 0x0200140a | 0x0200140a | Init=0, CCE=0 → **läuft im Normalbetrieb**. IE0=1, EIE=1 (Fehler-Interrupts an), SIE=0, DAR=0 (automatische Wiederholung an), PMD=0x5 (Parität aus), WUBA=1 (Aufwachen bei Busaktivität), PDR=0 |
| ERRC 0x08 | 0 | 0 | TEC=0, REC=0, nicht error-passive → Bus fehlerfrei |
| BTR 0x0C | 0x00001643 | 0x00001643 | BRP=4, SJW=2, TSEG1=7, TSEG2=2 → 10 Zeitquanten/Bit, Abtastpunkt 80 % |
| INT 0x10 | 0 | 0 | kein Interrupt anstehend |
| TEST 0x14 | 0x80 | 0x80 | Bit 7 Rx = 1: RX-Pin in diesem Moment rezessiv |
| BRPE 0x18 | 0 | 0 | keine Prescaler-Erweiterung |
| PERR 0x1C | 0x010 | 0x111 | Alt-Wert (Parität ist aus), ohne Bedeutung |
| 0x20 | 0xa3170504 | 0xa3170504 | Core-Release-Register, gleiche IP-Version |

**Bitrate:** Der DCAN-Funktionstakt ist auf dem DRA74x SYS_CLK1 = 20 MHz (TRM, Annahme
nicht am Gerät gemessen). 20 MHz / (4 × 10) = **500 kbit/s auf beiden Controllern**.
Das passt zum Infotainment-CAN im MQB (500 kbit/s). Ein zweiter Bus mit gleicher Rate
(z. B. ein Komponenten-/Privat-CAN) ist möglich; welcher Controller an welchem Bus hängt,
ist weiterhin offen.

## 3. Chip-ID (chipid.log)

```
die_id0=0x1401200f id_code=0x1b99002f die_id1=0x015a7f31 die_id2=0x054e0f00
die_id3=0x6ccc00a1 core_status=0x000000f7 device_type=GP
```

* `id_code` 0x1B99002F: Hawkeye **0xB990** = DRA74x/DRA75x (Jacinto 6), Revisionsfeld 1
  (nach Linux-OMAP-Zuordnung ES1.1). Bestätigt die SoC-Annahme des Projekts.
* `device_type=GP`: General-Purpose-Gerät, **kein HS (High-Secure)**. Der ROM-Code
  erzwingt also keine signierte Boot-Kette auf AP-Seite. Der AP-Schutz ist rein
  software-/VIP-basiert (siehe PR #47), keine eFuse-Sperre. Das ändert nichts an der
  Regel, die 11 AP-geprüften Dateien nicht anzufassen.
* `die_id0..3` = eindeutige Seriennummer dieses Chips. Nur für die Doku; nicht öffentlich
  weitergeben.

## 4. Was das für Fahrzeugwerte/MFA bringt

* **Direkt nichts.** Die DCANs gehören laufend dem VIP (Init=0, Interrupts an, fehlerfreier
  Bus). Die CAN-IDs und Nutzdaten eines Message-Objects sind nur über die
  IF-Command-Register lesbar, und ein IF-Command ist ein **Schreibzugriff**, der mit dem
  VIP kollidiert. Passiv mitlesen von Fahrzeugdaten vom AP aus geht nicht.
* Fahrzeugwerte bleiben auf dem Weg **VIP → HiSIP → DSI → HMI** (aacar, PR #53). Ladedruck
  kommt dort bereits als echter DSI-Wert an.
* Wer echte Rohframes braucht: externer Listen-only-CAN-Adapter am OBD-/Gateway-Bus, nicht
  über das Radio.
* Nutzen des Laufs: Gerät verträgt das manuelle Lesen; beide Busse 500 kbit/s und
  fehlerfrei; SoC ist DRA74x GP. Mit `dcan2read` v2 lässt sich als Nächstes zählen, wie
  viele MOs der VIP belegt und wie viele davon laufend neue Daten bekommen. Das bleibt
  Statistik ohne IDs und hat für die MFA keinen direkten Nutzen; nur bei Bedarf laufen lassen.

## 5. Sicherheitsregeln (unverändert)

Nur manuell aus dem GEM nach dem Boot, nie automatisch. ES (read-to-clear) und
IF-Register bleiben ausgelassen. Kein Register wird beschrieben.
