# ALPS-UGZZF-Modul: Patch- & Flash-Plan (Experiment)

Stand: 2026-12-02. Daniel hat den Modul-Flash **ausdrücklich als Experiment** freigegeben. Dieser Plan
ist die Vorstufe; **vor dem ersten echten Schreibvorgang am Gerät** bekommt Daniel die genaue
Flash-Zusammenstellung gezeigt und bestätigt, was draufkommt. Gehört zu PR #72 /
`bt-wlan-modulfirmware-mods.md`.

> **STATUS 2026-12-02: ZURÜCKGESTELLT (Bastelprojekt).** Daniel besorgt sich ein Alternativ-Modul
> (A1A-Variante, C-Firmware). Die Flash-Arbeit an seinem jetzigen D409/01B-Modul ruht, bis er sie
> wieder aufgreift. Analyse und Plan sind vollständig dokumentiert; **kein Geräteeingriff**. Offener
> nächster Schritt bei Wiederaufnahme: UART-Loader-Protokoll fertig zerlegen + Minimal-Flasher bauen
> (Phase 0, §4/§5), danach Bench-Setup mit Daniel klären.

Modul = **D409 / X101B / 01B-Hardware** (siehe Variantenbefund). Stock-Image = Daniels Upload
`20150522_UGZZF_X101B_D409.mot` (sha1 `55f53b00…`) — das ist zugleich unser **Wiederherstellungs-Image**.
**C300 (X1A1A) kommt nie auf dieses Board.**

---

## 1. Wo die Signatur wirklich sitzt (und warum wir keinen Schlüssel brauchen)

Reverse Engineering von `BTUpdate` + `libMetainfoParser.so` (QNX-ARM, aus `EXTBIN_APPS.bin`):

- Die **RSA-Signatur ist ein reines Host-/Verpackungs-Gate.** `parse_metainfo_file` prüft
  `verify_Signature` (RSA, `Crypto_Rsa_ModExp`, über den `[Signature]`-Block von `metainfo2.txt`) und
  `verify_Checksum` (SHA-1 je 512-KiB-Block). Das passiert **in der Host-Software, bevor überhaupt die
  UART geöffnet wird.** Eine geänderte `metainfo2.txt` ließe sich nicht neu signieren (Delphis privater
  Schlüssel fehlt) — aber das ist nur relevant, wenn man BTUpdate benutzt.
- **Das Modul selbst prüft offenbar keine Signatur.** Das über UART geschobene `.mot` wird nur
  zeilenweise per **S-Record-CRC** geprüft (BTUpdate-Strings `CRC Error`, `Unknown S type`). Im
  D409-App-Image gibt es **keinen** Update-Signaturprüfer (die `*-verify from DUT`-Strings gehören zur
  CSR8311-Produktionstest-Programmierung, nicht zum eigenen Update). Der winzige Bootloader
  `fwdl.mot` (11,6 KB) hat keinerlei RSA/SHA-Logik.
- **Folgerung:** Ein **eigener, minimaler Flasher**, der das UART-Loader-Protokoll des Moduls spricht
  und das modifizierte `.mot` mit korrekt neu berechneten Zeilen-CRCs schiebt, **umgeht die Signatur
  komplett — ohne Schlüssel und ohne eine einzige AP-geschützte Datei anzufassen.** Wir benutzen
  `metainfo2`/BTUpdate gar nicht. (Die AP-Regeln bleiben gewahrt: BTUpdate/libMetainfoParser werden
  **nicht** gepatcht.)
- **Offen, am Gerät zu bestätigen:** dass der Modul-Loader (`fwdl`) das App-Image wirklich nicht
  zusätzlich prüft. Static spricht alles dafür, aber es ist der erste Prüfpunkt am Bench.

---

## 2. Flash-Architektur & Rettbarkeit (das Wichtigste)

BTUpdate schiebt in jeder Session **drei** Stufen über UART (`/dev/serN`, `uart_qnx.cpp`), je nach vom
Modul gemeldetem **Mode** (`Device:%s HWVersion:%s Mode:%s BufferSize:%d`):

| Stufe | Datei | Ziel | Was es ist |
|---|---|---|---|
| Control | `…_ctrl.sub` | RAM 0x1C000000 | Lade-Stub, der die nächste Stufe empfängt |
| Bootloader | `…_fwdl.mot` | RAM 0x1C008000 | eigentlicher Flash-Writer (läuft aus RAM) |
| Application | `…_D409.mot` | **Flash 0x18010000** | das App-Image (einziges, was in Flash geschrieben wird) |

Control + Bootloader werden **bei jeder Flash-Session neu ins RAM geladen**. Das ist die Signatur eines
**zweistufigen Loaders**: Es gibt einen **residenten Primär-Empfänger** (Masken-ROM bzw. geschützte
Region), der `ctrl.sub` ins RAM annimmt; `ctrl.sub` lädt `fwdl` ins RAM; `fwdl` schreibt die Application
in den externen Flash.

**Rettbarkeit:** Der Flash-Writer und der Primär-Empfänger liegen **nicht** in der Region, die wir
beschreiben. Wir schreiben **nur** die Application (0x18010000). Solange das Modul seinen Loader-Mode
wieder erreicht, ist ein fehlgeschlagener/falscher App-Flash durch **Neu-Flashen des Stock-D409**
rettbar.

**Der eine kritische Unbekannte:** Erzwingt das Modul den Loader-Mode auch bei **kaputter** Application
(z. B. Primär-ROM wartet bei jedem Boot auf ein Sync-Zeichen auf der UART)? Wenn ja → praktisch
unbrickbar für reine App-Fehler. Wenn der Loader nur aus einer **laufenden** App kommandiert werden kann
→ eine kaputte App wäre nicht mehr erreichbar = Brick. **Das muss am Gerät vor dem ersten riskanten
Schreibvorgang geklärt werden** (am besten per externem UART am Modul, siehe §4).

**Kein Readback:** BTUpdate kann das Live-Image nicht auslesen (nur `hw_module_ver`). Unser Backup ist
daher das **Stock-D409-`.mot`** als Golden-Image (haben wir). Ein Live-Dump ginge nur, falls der
Loader ein Read-Kommando hat — das klären wir beim Protokoll-RE mit.

---

## 3. Was ein Flash überhaupt bringen würde (ehrliche Zielbewertung)

Wichtig vorab, damit das Experiment nicht umsonst riskiert wird:

- **5 GHz:** HW-gated (Chip-Die/PA/Antenne), nicht per Flash erzwingbar. C300 hat sogar weniger
  5-GHz-Tabelle als D409. → **kein lohnendes Flash-Ziel.**
- **RFCOMM / Wireless AA:** bräuchte zusätzlich einen Host-Treiber-Patch (neue `BT_APPL`-Nachricht, die
  `devnp-ugzzf` nicht kennt). Ein Modul-Flash allein liefert **kein** funktionierendes Wireless AA. →
  kein sauberer Einzel-Flash-Gewinn.
- **Performance (EDR/AFH/Codec):** marginal bzw. host-seitig besser lösbar (WBS/mSBC).

**Daraus folgt der eigentliche Wert des Experiments:** nicht ein bestimmtes Feature, sondern der
**Nachweis, dass die Flash-+-Recovery-Pipeline funktioniert.** Erst wenn das steht, lohnt irgendein
funktionaler Patch. Darum der stufige Plan unten.

---

## 4. Stufiger Experiment-Plan (Go/No-Go-Gates)

**Phase 0 — Protokoll-RE (am Schreibtisch, kein Gerät):**
- UART-Loader-Protokoll aus BTUpdates Comm-Thread vollständig zerlegen: Sync/Handshake,
  Mode-Abfrage, Block-Format, ACK/NACK, CRC, Erase/Program, evtl. Read-Kommando.
- Minimalen eigenen Flasher schreiben (eigenes Binary, kein AP-Eingriff), der Stock-D409 1:1 schieben
  kann. **Gate 0:** Protokoll vollständig verstanden + Flasher baut.

**Phase 1 — Pipeline + Recovery beweisen (Bench, externer UART ans Modul, NICHT im Auto):**
- Modul-UART-Pins mit USB-UART-Adapter (FT232-Klasse) ansprechen, unabhängig vom Radio.
- **Gate 1a:** Loader-Mode erreichbar? Meldet Mode/HWVersion/BufferSize?
- **Gate 1b (Brick-Frage):** Lässt sich der Loader-Mode auch bei absichtlich ungültig gemachter App
  wieder erzwingen? → entscheidet, ob das Experiment überhaupt sicher ist.
- **Gate 1c:** Stock-D409 schreiben, Modul bootet, BT+WLAN funktionieren wie vorher.
- **Gate 1d:** **Trivialer, reversibler Patch** (z. B. ein harmloser Version-/Textstring), flashen,
  Boot + BT/WLAN ok, danach **Stock-D409 zurückflashen** → Recovery bewiesen.
- Erst wenn 1a–1d grün sind, ist die Pipeline vertrauenswürdig.

**Phase 2 — funktionaler Patch (nur nach grüner Phase 1 und Daniels Freigabe des konkreten Inhalts):**
- Konkreten Patch am D409 (SH-2A, Big-Endian) bauen, Zeilen-CRCs neu rechnen, flashen, testen,
  Recovery bereithalten. Kandidaten (nach Diff D409↔C300 und Machbarkeit zu präzisieren):
  SPP/SDP-Pfad, Coex/Timing, WLAN-Kanaltabelle — jeweils mit eigener Risikobewertung.

**Verbindliche Regeln fürs Experiment:**
- Nur die **Application**-Region schreiben, **nie** ctrl/fwdl/Primär-Loader.
- **Immer** Stock-D409 als Rückfall bereit; nach jedem riskanten Flash Recovery testen.
- Bevorzugt **am Bench mit externem UART**, damit ein Fehlschlag nicht vom Radio-Boot abhängt.
- **Kein Schreibvorgang am Gerät ohne Daniels Bestätigung der genauen Flash-Zusammenstellung.**
- AP-Schutzliste unverändert; BTUpdate/libMetainfoParser werden nicht gepatcht.

---

## 5. Nächste Schritte (ohne Geräteeingriff)

1. UART-Loader-Protokoll fertig zerlegen (BTUpdate Comm-Thread, Timer_Comm2..4, Block/ACK/CRC).
2. D409↔C300 Byte-Diff für saubere, kleine Patch-Kandidaten (und zur Herkunft der 5-GHz-Tabelle).
3. Minimal-Flasher + CRC-Neuberechnungs-Tool bauen, gegen Stock-D409 verifizieren (Schreibtisch).
4. Bench-Setup mit Daniel klären (Zugang zu den Modul-UART-Pins, USB-UART-Adapter).
5. Phase-1-Ablauf als Schritt-für-Schritt-Prozedur vorlegen, dann Daniels Freigabe einholen.

Solange steht Gate 0/Phase 0 — alles am Schreibtisch, **am Gerät passiert nichts**.
