# Übergabe aus Thread "RFCOMM am Bluetooth-Modul freischalten" (2026-12-02)

Doku im Repo: Mib2DelphiAppconnect60fpsmod PR #71, docs/analysis/bt-rfcomm-freischaltung.md (Branch claude/project-thread-7csplq).

## WICHTIG: zwei Firmware-Versionen
- Analysiert habe ich bisher **C300** aus dem Update-Paket auf Daniels PC: `20170328_UGZZF_X1A1A_C300.mot`, sha1 07ae0969…, metainfo2 DeviceRelease 2300.
- Daniels Upload (ALPS_BT.zip) = **auf dem Modul laufend**: `20150522_UGZZF_X101B_D409.mot`, sha1 55f53b00…  Das ist NICHT C300. Adressen unten gelten für C300, für D409 neu suchen.
- Bootloader-Dateien identisch: `20151006_ver1211_ugzzf_fwdl.mot` sha1 8b494e20…, `..._ctrl.sub` (S-Record, lädt nach 0x1C000000–0x1C0004EC, RAM-Stub "ugzzf_ctsub").

## Image-Layout (C300)
- S-Record, S0 "4gaio   mot", Bereich 0x18010000–0x1837C3CC (3,4 MB binär, `objcopy -I srec -O binary`).
- Vektortabelle SH-2A-Stil: Reset-PC 0x180104D4, SP 0x3C13FFFC; Header "UGZZF   " + "20170328".
- CPU: Renesas **SH-2A big-endian** (32-bit-Befehle movi20/movu.b/movmu.l/jsr/n kommen vor).
- Disassembly: `apt install binutils-sh4-linux-gnu`; `sh4-linux-gnu-objdump -D -b binary -m sh2a -EB --adjust-vma=0x18010000`.
- Ghidra 11.1.2 headless: Sprache `SuperH:BE:32:SH-2A`, BinaryLoader, Basis 0x18010000 funktioniert (Import lief an, habe ich abgebrochen).

## Inhalt
- Kompletter BT-Host-Stack "BlueDragon" im Modul: layer\hci, l2cap, rfcomm\rfcomm.c, sdp\sdp_db.c/sdp_con.c/sdp_cmd.c, profile\spp.c, spp_abstract_trans.c, OBEX\trans_rfcomm.c, AV. CSR8311 = nur HCI-Controller (PSKeys bringen für RFCOMM nichts). Plus CSR UniFi WLAN-SME (CsrWifiSme*, ApMgr, P2P), nur 2,4-GHz-Kanaltabelle.
- `4gaio\Adaption_layer\alps_spp\spp_adpt.c`: SPP_RegService, SPP_ServerOpen ("SPP Server 1/2"), spp_dlc[0..1], sppServerReopen. Daten → interner PIM/SMS-AT-Parser, nicht zum Host.
- C300: SPP_ServerOpen-Funktion ab ca. 0x180766C6 (lädt Stringzeiger 0x1813B7E8 über Literal 0x18076880). Bluetooth-Basis-UUID genau 1x bei 0x1812661C. AA-UUID 4de17a00-52cb-11e6-… kommt nicht vor.
- Konfig-DB (über Host-Msg BT_APPL_SET_CONFIGURATION): auto_connect_*, link_recovery_timeout_*, ssp_*, incoming_sdp_sec_mode, enable_sdp_after_pairing, supported_function0/1, hf_supported_features, spp_instance_select, spp_sco_mode, WBS_enable, avp_*, … (Strings um "cmDbTestReq").

## Host-Seite
- Treiber /extbin/apps/lib/devnp-ugzzf-dra74x.so: devctl DCMD_UGZZF_WR/RD auf /dev/ugzzf, 66 benannte BT_APPL-Nachrichten, Datenkanäle nur DUN (/dev/serdun) und PAN (pan0), dazu WIFI_APPL_NME_*.
- PhoneServer: Dienstmaske ALPS_SERVICE_{AVP_A2DP,AVP_AVRCP,PIM_HFP,PIM_SPP,PIM_PBAP}.

## Flashen (nur gelesen, nichts ausgeführt)
- /extbin/apps/bin/BTUpdate (Delphi Krakau): `-m metainfo2.txt -i hwindex -l language -v`, macht `slay PhoneServer`, flasht über UART /dev/serN an den Modul-Bootloader (Control=ctrl.sub, Update/Bootloader=fwdl.mot, Application=.mot), schreibt /extbin/swdl/bt_hwid.dat.
- Prüft S-Record-Zeilen-CRC, FileSize und SHA-1 aus metainfo2: `Checksum` + `Checksum1..N` = SHA-1 je **512-KiB-Block der .mot-Datei** (verifiziert für C300). Neu berechnen ist trivial.
- Importiert Crypto_Rsa_ModExp + Crypto_Sha1_Calc (AP_CryptoLib) und libMetainfoParser → vermutlich RSA-Prüfung des [Signature]-Blocks von metainfo2. Noch NICHT disassembliert, ob BTUpdate bei Aufruf mit eigenem -m wirklich prüft.
- Offen: Bootloader-Protokoll, ob der SH-2A ein ROM-Boot/UART-Recovery hat (dann wäre ein Brick rettbar), ob das Modul selbst das Image prüft.
