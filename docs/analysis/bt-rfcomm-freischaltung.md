# RFCOMM am Bluetooth-Modul freischalten? (Stand 2026-12-02)

Gerät 3Q0 035 874 C, Firmware MST2_EU_VW_P0879D. Frage von Daniel: Kann das BT-Modul per Treiber-Hack oder Mod einen frei nutzbaren RFCOMM-Dienst bekommen (z. B. für den Wireless-AA-Handshake mit der UUID `4de17a00-52cb-11e6-bdf4-0800200c9a66`)?

Vorgänger: [wireless-aa-machbarkeit.md](wireless-aa-machbarkeit.md) (PR #51, Issue #14, verworfen am 30.11.).

## Kurzfassung

**RFCOMM selbst ist vorhanden** (HFP läuft darüber). Es fehlt nicht RFCOMM, sondern ein **Weg vom Host (QNX) zu einem eigenen RFCOMM-Server mit eigener SDP-UUID**. Der komplette Bluetooth-Host-Stack läuft **im ALPS-Modul**, nicht auf QNX. Ein Treiber-Hack auf QNX-Seite kann deshalb keinen neuen Dienst erzeugen. Machbar wäre es nur über eine **gepatchte Modul-Firmware**, mit hohem Aufwand und echtem Brick-Risiko für BT/Telefon.

| Weg | Ergebnis |
|---|---|
| Treiber `devnp-ugzzf-dra74x.so` patchen | **nein**: reicht nur feste BT_APPL-Nachrichten durch, kein SDP/RFCOMM-Zugriff |
| PhoneServer patchen (Starter, AP-sicher) | **nein**: kann nur die 66 BT_APPL-Nachrichten senden, die das Modul versteht |
| CSR8311-PSKeys ändern | **nein**: CSR8311 ist nur HCI-Controller, RFCOMM/SDP liegen darüber im Modul-SH-Prozessor |
| Konfig-Parameter (`BT_APPL_SET_CONFIGURATION`) | **nein**: nur Timeouts/Prioritäten/Instanzwahl, keine UUID, kein Datenweg zum Host |
| DUN-Kanal (`/dev/serdun`) umbiegen | **nein**: HU ist DUN-Client (verbindet zum Telefon), Wireless AA braucht HU als Server mit AA-UUID |
| Modul-Firmware (BlueDragon) patchen und per BTUpdate flashen | **theoretisch ja**, Aufwand sehr hoch, Risiko hoch |
| Handshake extern (aa-proxy, ESP32) | **ja**, bereits im Einsatz (aa-proxy-Dongle) |

## Befunde

### 1. Architektur: Stack im Modul
`20170328_UGZZF_X1A1A_C300.mot` (S-Record, Lade­adresse 0x18010000–0x1837C3CC, 3,4 MB Binär, sha256 `1fe6c5e57a4d20b5…`) enthält den ALPS-Stack „BlueDragon" mit Quellpfaden für alle Schichten:
`layer\hci`, `layer\l2cap`, `layer\rfcomm\rfcomm.c`, `layer\sdp\sdp_db.c/sdp_con.c/sdp_cmd.c`, `layer\profile\spp.c`, `spp_abstract_trans.c`, `layer\OBEX\trans_rfcomm.c`, `layer\AV`.
Der Prozessor im Modul ist ein big-endian Renesas SH. Der CSR8311 (BlueCore) bekommt nur Patches und arbeitet als HCI-Controller. PSKeys steuern Funk/Baseband, keine SDP-Einträge oder RFCOMM-Dienste.

### 2. SPP im Modul existiert, endet aber im Modul
`4gaio\Adaption_layer\alps_spp\spp_adpt.c` mit `SPP_RegService`, `SPP_ServerOpen`, „SPP Server 1/2", `spp_dlc[0..1]`, `sppServerReopen`. Die Daten gehen an den internen PIM/SMS-AT-Parser (`pim data entry event`, `pending_sms_cmd`, Parameter `pim_spp`, `sms_spp`, `spp_instance_select`), nicht zum Host. Die AA-UUID kommt in der Firmware nicht vor (Bytesuche `4de17a0052cb11e6`: 0 Treffer). Die Bluetooth-Basis-UUID steht genau einmal (0x1812661C), SDP-Einträge werden im Code aufgebaut.

### 3. Host-Schnittstelle: 66 feste Nachrichten
`devnp-ugzzf-dra74x.so` (sha256 `a0d9c9a393f42f7a…`) spricht mit dem Modul per `devctl(DCMD_UGZZF_WR/RD)` über `/dev/ugzzf`. Bekannte Nachrichten: `BT_APPL_*` für Gerät/Pairing/SSP, `SET/READ_CONFIGURATION`, `SERVICE_CONFIG`, `GET_REMOTE_SERVICE`, `VOCLE_*` (Audio-DSP), `TEST_IF`, `DEBUG_TRACE_*`, sowie Datenkanäle **nur** für `BT_APPL_DUN_*` (→ `/dev/serdun`) und `BT_APPL_PAN_*` (→ `pan0`). Es gibt keine Nachricht zum Anlegen eines SDP-Eintrags oder zum Öffnen eines beliebigen RFCOMM-Kanals.
PhoneServer (sha256 `bc80d850e17884a3…`) kennt die Dienstmaske `ALPS_SERVICE_{AVP_A2DP, AVP_AVRCP, PIM_HFP, PIM_SPP, PIM_PBAP}`.

### 4. Konfig-Datenbank des Moduls
Über `BT_APPL_SET_CONFIGURATION` setzbare Parameter (Auszug): `auto_connect_*`, `link_recovery_timeout_*`, `connect_priority_*`, `ssp_*`, `incoming_sdp_sec_mode`, `enable_sdp_after_pairing`, `supported_function0/1`, `hf_supported_features`, `spp_instance_select`, `spp_sco_mode`, `opps_*`, `filter_*`. Keiner davon ändert UUIDs oder leitet SPP-Daten zum Host.

### 5. Flashen der Modul-Firmware
`/extbin/apps/bin/BTUpdate` flasht per UART über den Modul-Bootloader (`20151006_ver1211_ugzzf_fwdl.mot`) und prüft die `metainfo2.txt` mit RSA + SHA-1 (`AP_CryptoLib`, `Crypto_Rsa_ModExp`, `Crypto_Sha1_Calc`) sowie Prüfsummen (`NOK - Calculated Checksum`). Ein eigenes Image bräuchte also entweder ein eigenes Flash-Tool, das das Bootloader-Protokoll direkt spricht, oder einen Patch von BTUpdate im RAM. BTUpdate und die ALPS-Firmware stehen nicht auf der AP-Prüfliste (PR #47), das Modul selbst ist aber nicht abgesichert gegen ein kaputtes Image.

### 6. Was ein Firmware-Patch leisten müsste
1. SH-Code von „SPP Server 1" finden und den SDP-Eintrag auf die AA-UUID umstellen (oder einen dritten Eintrag anlegen).
2. Den Datenpfad dieses DLC vom PIM/SMS-Parser auf den DUN-Host-Kanal umbiegen, damit QNX die Bytes über `/dev/serdun` lesen/schreiben kann.
3. Zusätzlich ein HSP/HFP-Profil sichtbar halten (Gearhead verlangt es) und die HFP-Verbindung zum gleichen Telefon parallel zulassen.
4. Image neu packen, Prüfsummen anpassen, flashen.
Dafür ist eine SH-Disassemblierung von ~3,4 MB ohne Symbole nötig.

## Einschätzung

- **Machbar per Treiber-/Host-Mod:** nein.
- **Machbar per Modul-Firmware-Patch:** theoretisch ja, praktisch Wochen Reverse Engineering auf SH, Ergebnis nur 2,4-GHz-WLAN.
- **Risiko:** Ein fehlerhaftes Modul-Image kann BT, Telefon und WLAN lahmlegen. Ob der Bootloader dann noch ein Recovery-Flashing erlaubt, ist nicht geprüft.
- **Nutzen:** gering, weil der aa-proxy-Dongle Wireless AA bereits liefert (dort mit 5 GHz).
- **Empfehlung:** nicht verfolgen. Wenn überhaupt, dann der Hybrid aus der Vorgänger-Analyse (Handshake extern, Video über Radio-WLAN), der das Modul nicht anfasst.

## Quellen
- Firmware lokal beim Eigentümer: `Firmware/ALPS_BT/Update/1/default/*.mot`, `_build-staging/ps/PhoneServer`; `mib2patch/firmware/EXTBIN_APPS.bin` (`lib/devnp-ugzzf-dra74x.so`, `bin/BTUpdate`). Nichts davon wird veröffentlicht.
- Öffentlich: keine Community-Arbeit zu RFCOMM/Wireless-AA auf Delphi-MIB2 gefunden; [mib-std2-pq-zr-toolbox](https://www.github.com/olli991/mib-std2-pq-zr-toolbox) und [MIB2 STD PQ Reverse Engineering](https://hackaday.io/project/203094-mib2-std-pq-reverse-engineering) behandeln andere Hardware (Technisat/Harman).
