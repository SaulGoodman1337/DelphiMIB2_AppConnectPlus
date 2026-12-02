# Wie der Updater den VIP erreicht, ohne offenen Debug-Eingang

Stand 30.11.2026, statisch. Das ist die direkte Antwort auf Daniels Frage „Wie macht der Updater
das dann?".

## Die zentrale Erkenntnis

Der „Debug input" ist **keine** allgemeine Sperre für die Kommunikation AP↔VIP. Er schaltet nur
**einen einzigen** HiSIP-Pfad frei: den interaktiven Shell-Interpreter des VIP.

| Weg zum VIP | AID/Mechanismus | Prüft Debug-Eingang? | Vom Updater genutzt? |
|---|---|---|---|
| **NOR-Flash direkt schreiben** | `VIPUpdate` → `/dev/fs0` Partition 1/2 | nein (läuft auf QNX) | **ja** |
| **SW-Update-Protokoll** | HiSIP AID 0x70 (SW_UPDATE) | nein | ja |
| **Persistenz** | HiSIP AID 0x71 (PERSISTENT) | nein | ja |
| **Diagnose/SWDL-Steuerung** | HiSIP AID 0x06 (DIAGNOSTICS) | nein | ja |
| **Theft/Freischaltung** | HiSIP AID 0x08 (THEFT) | nein | ja |
| **interaktive Shell** | HiSIP AID 0xF1 / FID 0x06 | **ja** (`VIPCmd`) | nein |

Der Updater fasst den VIP also entweder physisch am Flash an oder spricht ihn über die dedizierten
Service-Kanäle an. Keiner dieser Wege geht durch die Debug-Shell.

## 1. VIPUpdate schreibt das NOR-Flash direkt (belegt)

`/extbin/apps/bin/VIPUpdate` (92 KB, QNX/XSAL). Usage-Text aus dem Binary:

```
usage: VIPUpdate [-f] <filename> [-p] <partitionnumber 1 or 2>
       VIPUpdate [-f] <filename> [-b]
-f <filename> -p <partitionnumber>: overwrite VIP partition <partitionnumber> in NOR flash with binary image
-f <filename> -b                  : overwrite both VIP partitions in NOR flash with same binary image
VIPUpdate -i : <Partitionsinfo>
```

* Schreibziel ist `/dev/fs0` (das NOR-Flash, 32 MiB, QNX-F3S-Partitionen). Beleg: String `/dev/fs0`
  und die Loader-Block-Ausgaben.
* Das heißt: Ein VIP-Update ist ein reines **Flash-Rewrite der VIP-Partition** plus Neustart. Der
  **laufende VIP-Code wird dabei nicht befragt** — er ist nicht der Torwächter. Die Autorität liegt
  beim AP/QNX, der Schreibzugriff aufs NOR hat.
* Deshalb spielt der Debug-Eingang beim Flashen keine Rolle. (Genau diese Eigenschaft ist auch das
  Recovery-Netz: ein defektes VIP-Image kann vom AP neu geschrieben werden.)

## 2. Der SWDL-Ablauf nutzt eigene HiSIP-Kanäle (belegt)

Aus der VIP-Kanaltabelle (0x80429B90) und den Decodern:

* **AID 0x70 SW_UPDATE** — Dispatcher `FUN_8012AFF8`. Eigener Nachrichtenbaum (FIDs 04/08/16/1A/1E/22/
  40…81/AB usw.) für den Software-Download. Er wertet das Flag `0x8042B132` (Debug-Eingang) **nicht**
  aus.
* **AID 0x71 PERSISTENT** — Dispatcher `FUN_80124D8C`, speichert u. a. VIP-Datensätze
  (`WriteVIPData`/`ReadVIPData`, am AP in InstallationManager belegt).
* **AID 0x06 DIAGNOSTICS** — Dispatcher `FUN_8012BDC4`, trägt die SWDL-Steuerbefehle (Session,
  Reset, Train-Auswahl).

Nur der **DEBUG-Kanal AID 0xF1** hat die Sperre: In `com_proxy_dbg.c` (`FUN_801319C8`) wird ein
FID-0x06-Kommando erst an den Shell-Interpreter (`FUN_800CF590`) übergeben, wenn das Flag
`0x8042B132 == 1` ist. Dieses Flag setzt allein `FUN_800E5980` („Debug input enabled: %d"), und das
hängt wiederum an der Theft-Entscheidung aus [freischaltung.md](freischaltung.md).

## 3. Der HKP wird analog erreicht (belegt)

Für den Standby-Controller (HKP, NEC 78K0R) gibt es dasselbe Muster:

* `HKPUpdate` (AP) flasht das HKP-Image über das Metainfo-Protokoll (belegt: Usage `-m metafile`,
  `-s automatic configuration via XSAL message`).
* Laufzeitbefehle an den HKP gehen als rohe HiSIP-Frames über **`ECDLink -m 0401F106<hex>`**, z. B.
  `watchdog disable`, `power hkp_coldstart` (belegt in `/proc/boot/wd_disable`, `wd_enable`,
  `hkp_coldstart`, `power_u1` im EMB-Image). `04` = Broadcast-Knoten, `01` Quelle, `F1 06` =
  DEBUG/Shell. Der HKP hat seine **eigene** Debug-Sperre (siehe HKP-Strings „Debug input NOT
  unlocked!", `dbg_unlock`/`dbg_lock`, „HKP TERMINAL LOCKED"), unabhängig vom VIP.

## Fazit

Der Updater umgeht die Debug-Sperre nicht — er benutzt sie nie. Er schreibt das VIP-NOR direkt und
redet über die Service-Kanäle. Die Debug-Shell (`VIPCmd`/`HKPCmd`) ist ein **zusätzlicher**,
abschaltbarer Wartungszugang, kein Teil des Update-Pfads. Wer den VIP über `VIPCmd` fernsteuern
will, braucht den Debug-Eingang; wer nur flashen oder regulär aktualisieren will, nicht.
