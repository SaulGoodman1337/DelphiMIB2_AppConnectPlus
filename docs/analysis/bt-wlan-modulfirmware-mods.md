# ALPS-UGZZF-Modulfirmware: vollständige Mod-Analyse (RFCOMM, Performance, 5 GHz)

Stand: 2026-12-02. Ziel: alle sinnvollen Modding-Möglichkeiten an der Funk-Modul-Firmware
des MIB2 Delphi (3Q0 035 874 C, MST2_EU_VW_P0879D) bewerten — RFCOMM/Wireless AA,
Performance (BT-Durchsatz, Codec, Latenz, WLAN-Durchsatz) und 5 GHz.

Quelle: von Daniel hochgeladene Firmware, die laut seiner Angabe **aktuell auf dem Modul läuft**
(`ALPS_BT.zip`). Baut auf PR #71 (`bt-rfcomm-freischaltung.md`) auf, dort war nur C300 vom PC analysiert.

> **Wichtig vorab:** Diese Analyse ist rein statisch (Lesen/Disassemblieren von Dateien, die Daniel
> besitzt). Es wurde **nichts geflasht und nichts am Gerät ausgeführt**. Eine konkrete Flash-/Patch-Empfehlung
> gibt es am Ende — Kurzfassung: **nicht lohnend und hohes Brick-Risiko**, Finger weg ohne zwingenden Grund.

---

## 0. TL;DR

| Vorhaben | Firmware-seitig möglich? | Lohnt sich? | Risiko |
|---|---|---|---|
| RFCOMM/SPP mit AA-UUID (Wireless AA) | technisch ja (neuer SPP-Server), aber nur per Modul-Flash | **nein** | sehr hoch |
| BT-Durchsatz / 3-Mbit-EDR / AFH | teils per PSKEY (ohne Flash), teils Flash | marginal | mittel/hoch |
| BT-Codec (SBC-Bitpool, mSBC/WBS) | Host-seitig konfigurierbar, kein Modul-Flash nötig | **ja, am ehesten** | gering |
| Latenz (Sniff/Coex) | teils PSKEY, teils Flash | gering | mittel |
| WLAN-Durchsatz (HT/40 MHz) | FullMAC fest, kaum änderbar | nein | hoch |
| **5 GHz WLAN** | Kanaltabelle in FW vorhanden, aber HW/Antenne spricht dagegen | **nein** | sehr hoch |

**Der entscheidende Befund:** Der komplette BT-Host-Stack *und* die WLAN-SME laufen **im Modul** auf
einer Renesas **SH-2A** (Big-Endian). Alles Interessante (RFCOMM, SDP, 5-GHz-Kanalwahl) sitzt dort.
Jede echte Änderung braucht einen **Flash der Modul-Firmware über BTUpdate**, und der Weg dahin ist
durch RSA-Signatur + SHA-1 abgesichert und ohne bestätigten Wiederherstellungsweg.

---

## 1. Versionsabgleich — Modul (D409) ≠ PC-Paket (C300)

Daniels Upload ist **nicht** dieselbe Version wie das Update-Paket auf dem PC. Es sind zwei
**unterschiedliche Hardware-Varianten**, nicht nur zwei Datumsstände:

| | Modul-Upload (läuft) | PC-Paket `Firmware/ALPS_BT` |
|---|---|---|
| Datei | `20150522_UGZZF_X101B_D409.mot` | `20170328_UGZZF_X1A1A_C300.mot` |
| sha1 (.mot) | `55f53b00…` | `07ae0969…` |
| Version (`update.txt`) | **3409** | **2300** |
| HW-Index im Image | **UGZZF_X101B** | **UGZZF_X1A1A** |
| Binär-Image (entpackt) | 3.767.408 B (0x18010000–0x183A7C70) | 3.589.080 B (0x18010000–0x1837C3CC) |
| 5-GHz-Kanaltabelle (36/40/44/48) | **vorhanden** @0x183721E4 | **fehlt** |
| Bootloader `..._fwdl.mot` / `..._ctrl.sub` | identisch (sha1 `8b494e20…` / `60196aad…`) | identisch |

Folgerungen:
- Die Dateinamen-Logik ist **kein simples „neuer/älter"**. D409/X101B und C300/X1A1A sind getrennte
  HW-Zweige (anderer HW-Index, andere Image-Größe, anderer 5-GHz-Stand).
- **C300 ist nicht als „Upgrade" auf dieses Modul gedacht.** Das PC-Paket zielt per `hwindex` auf X1A1A.
  Ein Flash von C300 auf ein X101B-Modul ist ein Griff ins Klo (falsche HW-Variante → potenzieller Brick).
- Kurios, aber wichtig: Das **Modul (D409) hat die 5-GHz-Kanaleinträge, das PC-Paket (C300) nicht.**
  Das 5-GHz-Thema steckt also schon in der laufenden Firmware (dazu §6).

---

## 2. Firmware-Architektur (D409)

- S-Record, S0-Header `4gaio   mot`; Reset über SH-2A-Vektortabelle ab 0x18010000.
- CPU: **Renesas SH-2A, Big-Endian** (movi20/movu.b/movmu.l/jsr/n). Disassembler:
  `sh4-linux-gnu-objdump -D -b binary -m sh2a -EB --adjust-vma=0x18010000`; Ghidra `SuperH:BE:32:SH-2A`.
- Quellbaum im Image sichtbar (`C:\home\UGZZF\Trunk\Sourcecode\4gaio_source\…`), zweigeteilt:
  - **`4gaio\Adaption_layer\`** — ALPS-Abstraktion: `alps_spp`, `alps_dun`, `alps_pbap`, `alps_hfp`,
    `alps_map`, `alps_opp`, `alps_bip`, `alps_syncml`, `alps_gen`.
  - **`BlueDragon\SrcBlueDragon\`** — kompletter BT-Host-Stack: `layer\hci`, `l2cap`, `rfcomm\rfcomm.c`,
    `sdp\sdp_db.c/sdp_con.c/sdp_cmd.c`, `profile\spp.c/dun.c/pan.c/pbap.c/map.c/opp.c/HandsFree.c`,
    `AV\avrcp.c/avdtp*.c/gavdp.c`, `OBEX\trans_rfcomm.c`, `bnep.c`, `sap.c`. Marker `BLUEDRAGON_Lib_Phase1`.
  - **CSR UniFi WLAN-SME** (`CsrWifiSme*`, `CsrWifiSmeApMgr`, `CsrWifiSmeNetworkSelector`, P2P/WPS) plus
    eingebettete **CSR8311-Patches** (`patch_*.xap/.c`, PSKEY-Textblock @0x181AEACC).
- CSR8311 = reiner HCI-Controller (Chip-ID-Strings `CSR8311 A06/A08`). PSKeys am Host bringen für
  RFCOMM nichts, weil der RFCOMM-/SDP-Layer eben nicht im CSR8311, sondern im SH-2A-BlueDragon liegt.

### Host-Seite (QNX, unverändert zu PR #71)
- Treiber `/extbin/apps/lib/devnp-ugzzf-dra74x.so`: `devctl` auf `/dev/ugzzf`, 66 benannte
  `BT_APPL`-Nachrichten; Datenkanäle nur **DUN** (`/dev/serdun`) und **PAN** (`pan0`), plus `WIFI_APPL_*`.
- `PhoneServer` mit Dienstmaske `ALPS_SERVICE_{AVP_A2DP, AVP_AVRCP, PIM_HFP, PIM_SPP, PIM_PBAP}`.
- Fazit: Der Host kann dem Modul keinen neuen SPP-Dienst „bestellen" — die 66 Befehle sind fest.

---

## 3. RFCOMM / Wireless AA über das Modul

Ziel wäre ein SPP-Dienst mit der AA-UUID `4de17a00-52cb-11e6-…`, damit das Radio den AA-BT-Handshake
führen kann. Befund:

- **AA-UUID kommt in D409 nicht vor** (auch nicht in C300). Die BT-Basis-UUID steht genau 1× (@0x1815B26C).
- SPP im Modul: `spp_adpt.c` mit `SPP_RegService`/`SPP_ServerOpen` („SPP Server 1/2"), `spp_dlc[0..1]`,
  `sppServerReopen`. In D409 liegt `SPP_ServerOpen` ab **0x18084D90** (lädt die Stringzeiger 0x18171248/
  0x18171228/0x18171238 via Literal-Pool 0x18084F48/0x18084F60/0x18084F70). Die beiden SPP-Server sind
  **fest an den internen PIM/SMS-AT-Parser gebunden**, ihre Daten gehen nicht zum Host.
- Konfig-DB (über Host-Msg `BT_APPL_SET_CONFIGURATION`): `spp_instance_select`, `priority_spp`,
  `incoming_sdp_sec_mode`, `enable_sdp_after_pairing`, `WBS_enable`, `hf_supported_features` u.v.m. —
  aber **kein** Parameter, um eine fremde UUID als Host-Datenkanal zu registrieren.

**Bewertung:** Ein dritter SPP-Server mit AA-UUID, der seine Nutzdaten an den Host weiterreicht, wäre
nur durch **Patch der Modul-Firmware** machbar (neuer `SPP_RegService`-Aufruf + neuer Datenpfad zum
Host + passender SDP-Record + neue `BT_APPL`-Nachricht, die der Host-Treiber gar nicht kennt). Das ist
ein tiefer Eingriff in ein signiertes Image **und** erfordert parallel einen Treiber-Patch am Host.
Deckt sich mit dem Ergebnis aus `wireless-aa-feasibility.md`: **praktisch nicht sinnvoll**, Daniels
`aa-proxy`-Dongle bleibt der richtige Weg.

---

## 4. Performance-Mods (BT)

Was realistisch etwas bringt — sortiert nach Aufwand/Risiko:

### 4a. Audio-Codec / Wideband (geringes Risiko, kein Modul-Flash)
- Image hat `A2DP SNK`/`A2DP Service`, AVRCP, und **`WBS_enable`** (Wideband Speech, mSBC für HFP).
  SBC-Bitpool und WBS werden über die **Host-Konfig** (`BT_APPL_SET_CONFIGURATION`, PhoneServer-DB)
  gesteuert — das lässt sich ohne Modul-Flash anfassen.
- **Empfehlung:** Wenn Telefonqualität das Thema ist, `WBS_enable` prüfen/setzen und den HFP-Codec auf
  mSBC zwingen. Das ist der Hebel mit dem besten Verhältnis von Nutzen zu Risiko. Gehört aber zum
  **PhoneServer-/Host-Teil**, nicht zur Modul-Firmware — eigener Patch-Thread, nicht hier.

### 4b. BT-Durchsatz / EDR / AFH (PSKEY, mittleres Risiko)
- Der eingebettete CSR8311-PSKEY-Block (`&xxxx = …`, @0x181AEACC) setzt u. a. Coex (`coex_scheme
  Unity-3e+`), PCM-Routing, BT-Adresse, PIO-Map. Diese PSKeys werden **beim Modulstart in den CSR8311
  geladen**. 2-/3-Mbit-EDR und AFH sind Standard und bereits aktiv; hier ist wenig zu holen.
- Reale Grenze ist nicht die Funk-PHY, sondern dass A2DP-Audio als SBC über BlueDragon läuft — der
  Durchsatz reicht dafür locker. **Kein lohnender Hebel.**

### 4c. Latenz / Coex (mittleres Risiko)
- Coex-Timing (`coex_unity_express_timings &248A`) und Sniff-Parameter beeinflussen die BT↔WLAN-Koexistenz.
  Da BT und WLAN **denselben CSR-Funkteil** teilen, kostet jede WLAN-Last BT-Latenz und umgekehrt.
- Spürbar wird das v. a., wenn WLAN (aa-proxy-Hotspot bzw. PAN) und A2DP/HFP gleichzeitig laufen.
  Feintuning möglich, aber Modul-Flash-relevant und mit Rückschlagrisiko. **Niedrige Priorität.**

---

## 5. WLAN-Durchsatz

- Die UniFi ist **FullMAC** (SME/MLME im Modul, kein `net80211` am Host — siehe `usb-wlan-stick.md`).
  HT/40-MHz/MCS-Entscheidungen trifft die Modul-Firmware; von außen kaum steuerbar.
- `bandwidth`, `dot11CountryString`, `country_code` sind vorhanden, aber die nutzbare Bandbreite ist
  durch die 2,4-GHz-PHY (≈65 Mbit/s brutto) und das Auto-Umfeld (Antenne, Koexistenz) gedeckelt.
- **Kein lohnender Hebel** ohne tiefen FW-Eingriff, der sich nicht auszahlt.

---

## 6. 5 GHz — Hardware vs. reine Firmwaresperre

Das ist die interessanteste Frage, darum ausführlich. Befunde aus D409:

**Pro 5 GHz (Firmware kennt es):**
- **Kanaltabelle 36/40/44/48** (`24 28 2c 30`, Count `0x0004`) @0x183721E4, referenziert vom
  `CsrWifiSmeNetworkSelector`. Das sind die UNII-1-Kanäle — 5-GHz-Low-Band.
- 5-GHz-PSKEY-Enums in der UniFi-SME: `external-pa-feedback-5g`, `external-pa-bias-5g`,
  `iodac-5g`, `iodac-2g4-5g`, `RxAntenna_5G`, `RxDualReceive_5G`, `unifiUF602xTxPower…`.
- Daneben die vollständige 2,4-GHz-Tabelle (2412…2472 + 2484) @0x183727F8.

**Contra 5 GHz (warum es trotzdem praktisch nicht geht):**
1. **Chip-Variante.** Die CSR-UniFi-Familie (UF60xx) gibt es als reine 2,4-GHz- und als Dual-Band-Dies.
   Die 5-GHz-PSKEY-Enums sind **in jeder SME-Firmware** vorhanden (es ist dieselbe Codebasis), sagen also
   nichts darüber aus, ob *dieses* Die 5 GHz kann. Ein konkreter `UF60xx`-Typstring ließ sich im Image
   nicht festnageln — der Chiptyp müsste an der realen Hardware (SME-ChipId beim Boot) verifiziert werden.
2. **HF-Frontend/PA.** Selbst ein Dual-Band-Die braucht einen 5-GHz-PA-Pfad und 5-GHz-Anpassnetzwerk auf
   der ALPS-Modulplatine. Die PSKEY-Struktur kennt zwar „external-pa-…-5g", aber ob das Modul diesen Pfad
   bestückt hat, ist offen und auf einer 2,4-GHz-BT/WLAN-Combo-Platine **unwahrscheinlich**.
3. **Antenne.** Die Fahrzeug-/Modulantenne samt Matching ist auf 2,4 GHz getrimmt. Auf 5 GHz würde sie
   massiv fehlangepasst strahlen → Reichweite/Durchsatz miserabel, selbst wenn Chip und PA mitspielten.
4. **Regulatorik.** Der NetworkSelector listet nur 4 UNII-1-Kanäle; VW gibt den Hotspot ohnehin nur auf
   2,4 GHz frei. Das wäre der *kleinste* der vier Blocker.

**Fazit 5 GHz:** Es ist **keine reine Softwaresperre, die man „umlegt"**. Die Firmware trägt eine
5-GHz-Kanaltabelle, aber ob 2,4→5 GHz real funktioniert, scheitert mit hoher Wahrscheinlichkeit an
Chip-Die, PA-Pfad und Antenne — und das lässt sich **nur destruktiv** (Flash + Funktest am echten Modul)
beweisen. Aufwand/Nutzen/Risiko sind klar negativ. **Nicht verfolgen.** Wenn 5 GHz gebraucht wird, ist ein
externer Dual-Band-Pfad (Reiserouter/Tethering, siehe `usb-wlan-stick.md`) die einzig vernünftige Option.

---

## 7. Flash-Weg und Absicherung (nur gelesen)

Damit klar ist, *warum* alles oben „nur per Modul-Flash" so schwer wiegt:

- **Flasher:** `/extbin/apps/bin/BTUpdate` (QNX ARM-ELF, Delphi/Krakau). Ruft `slay PhoneServer`, öffnet
  die UART (`/dev/serN`, `uart_qnx.cpp`), spricht den Modul-Bootloader an (Control = `ctrl.sub`,
  Bootloader = `fwdl.mot`, Application = `.mot`), schreibt am Ende `/extbin/swdl/bt_hwid.dat`.
- **Integritätsprüfung (in `libMetainfoParser.so`):** `parse_metainfo_file` ruft nacheinander
  `verify_Signature` **und** `verify_Checksum`:
  - `verify_Checksum` — SHA-1 über `MetafileChecksum` + `Checksum1..N` (SHA-1 je **512-KiB-Block** der
    `.mot`). Für C300 verifiziert. Diese Hashes sind bei einer Image-Änderung **trivial neu berechenbar**.
  - `verify_Signature` — nutzt **`Crypto_Rsa_ModExp`** (RSA) gegen den `[Signature]`-Block von
    metainfo2 (D-SIGNATURE/P-SIGNATURE). Fehlertexte: „D-SIGNATURE decryption failed",
    „Incorrect D-SIGNATURE value" usw. Die RSA-Signatur braucht Delphis **privaten Schlüssel**, den wir
    nicht haben — eine geänderte metainfo2 ist damit **nicht neu signierbar**.
- Beobachtung in `parse_metainfo_file`: Das Ergebnis von Signatur/Checksum wird zu einem Fehler-Flagwort
  verodert; ein Konfig-/Entwicklerflag kann einzelne Fehlerbits maskieren. Das sitzt aber **in den
  Host-Binaries** `BTUpdate`/`libMetainfoParser.so`. Die stehen auf der **AP-Schutzliste** bzw. im
  signierten EXTBIN und dürfen laut Projektregel **nicht** angefasst werden — und selbst wenn, bliebe die
  **modulseitige** Prüfung offen (ob der SH-2A-Bootloader das Image selbst noch verifiziert, ist aus den
  Dateien **nicht geklärt**, siehe §8). Ein „Weg um die Signatur herum" existiert damit **nicht auf einem
  Weg, der mit unseren Regeln und ohne Brick-Risiko vereinbar wäre.**

---

## 8. Wiederherstellung / Brick-Risiko

- Der Bootloader `fwdl.mot` lädt nach 0x1C008000 (RAM-Stub `ugzzf_fwmot`), `ctrl.sub` nach 0x1C000000.
- **Offen und kritisch:** Es ist **nicht bestätigt**, dass der SH-2A einen vom Hauptimage unabhängigen
  ROM-/UART-Recovery-Boot hat. Ohne einen solchen rettbaren Pfad bedeutet ein abgebrochener oder falscher
  Flash einen **Hard-Brick des Funkmoduls** → **BT, Telefon und WLAN gleichzeitig tot**. Das Modul sitzt
  tief im Radio; ein Austausch ist aufwändig und das Radio ist AP-geschützt.
- Daniels Fahrzeug nutzt BT/Telefon und (über aa-proxy) WLAN täglich — ein Brick ist hier kein
  „Neu-flashen und gut", sondern ein echter Ausfall.

---

## 9. Empfehlung — was sich lohnt, was nicht

**Nicht verfolgen (Aufwand/Risiko ≫ Nutzen):**
- RFCOMM/Wireless-AA per Modul-Flash (§3) → `aa-proxy`-Dongle bleibt.
- 5 GHz (§6) → scheitert an Chip-Die/PA/Antenne, nur destruktiv beweisbar.
- WLAN-Durchsatz, BT-EDR/AFH (§4b, §5) → kaum Hebel.
- **Keinesfalls C300 auf das X101B-Modul flashen** (§1) → falsche HW-Variante.

**Am ehesten einen eigenen (Host-seitigen, flash-freien) Thread wert:**
- **BT-Audio/Telefon-Qualität (§4a):** `WBS_enable`/mSBC und SBC-Bitpool über PhoneServer/`BT_APPL`-Konfig
  prüfen. Kein Modul-Flash, geringes Risiko, spürbarer Nutzen bei Telefonie. Das ist der einzige klare
  Gewinn aus dieser Analyse.

**Grundsätzlich:** Jeder echte Firmware-Mod am Modul erfordert (a) RSA-Signatur, die wir nicht erzeugen
können, (b) Eingriff in AP-geschützte Host-Binaries, die wir nicht anfassen, und (c) einen Flash ohne
bestätigten Wiederherstellungsweg. **Ohne Daniels ausdrückliches Okay wird nichts geflasht**, und selbst
mit Okay rate ich vom Modul-Flash ab, bis ein Recovery-Pfad am realen Modul nachgewiesen ist.

---

## Anhang — verifizierte Adressen (D409, Basis 0x18010000)

| Fundstelle | Adresse |
|---|---|
| HW-Index-String `UGZZF_X101B` | 0x18159DB4 |
| `SPP_ServerOpen` (Code) | 0x18084D90 |
| SPP-Stringzeiger „SPP Server 1/2" | 0x18171248 / 0x18171257 |
| `SPP_RegService` / `SPP_ServerOpen` / `sppServerReopen` (Strings) | 0x18171228 / 0x18171238 / 0x181712AC |
| BT-Basis-UUID (1×) | 0x1815B26C |
| CSR8311-PSKEY-Textblock | 0x181AEACC |
| WLAN 2,4-GHz-Freq-Tabelle (2412…2484) | 0x183727F8 |
| **WLAN 5-GHz-Kanaltabelle (36/40/44/48)** | **0x183721E4** |
| `CsrWifiSmeNetworkSelector` (Struct) | 0x183721C8 |

Werkzeuge: `binutils-sh4-linux-gnu` (`-m sh2a -EB`), Ghidra `SuperH:BE:32:SH-2A`, `binutils-arm-linux-gnueabi`
für die QNX-Host-Binaries. Arbeitskopien der Host-Binaries liegen unter
`C:\Users\israz\…\_analyse-arbeitskopie\bt\` (aus `EXTBIN_APPS.bin` extrahiert).
