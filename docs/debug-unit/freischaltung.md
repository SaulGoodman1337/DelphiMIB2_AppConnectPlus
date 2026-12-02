# Freischaltung des Debug-Eingangs — Zustand, Geheimnis, OTP, Diagnose

Stand 30.11.2026, statisch aus VIP1.bin (`VIP_20191212_SOP4.1`). Funktionsadressen beziehen sich auf
die Ladeadresse 0x80000000. **Diese Analyse beschreibt den Mechanismus; sie ist keine Anleitung zum
Scharfschalten des Diebstahlschutzes.** Die Projektregeln verbieten das Deaktivieren oder
Manipulieren von Schutzmechanismen; `theft_enable`, `dbg_lock`, `dbg_unlock` werden hier nur
dokumentiert, nicht ausgeführt.

## 1. Wo der Zustand liegt (belegt)

Die Entscheidung trifft `FUN_800A1720` (`theft_sc_data.c`), aufgerufen beim Hochlauf und nach jeder
SC-Datenänderung:

```c
iVar3 = FUN_800A16E0();            // liest SC-Datenbyte [0x0F]
if (iVar3 == 0xDE) {               // (1) explizit entsperrt
    // "Notify other processors to enable debug input"
    enable();
} else if (FUN_8011997E() != 0) {  // (2) Diebstahlschutz aktiv
    // "Notify other processors to disable debug input"
    disable();
} else {                           // (3) Dev unit / Theft inaktiv
    // "Dev unit - ignore PS contents and enable debug input"
    enable();
}
```

* Das **SC-Byte `[0x0F]`** liegt im SC-/Theft-Datenblock in der **VIP-Persistenz**
  (`theft_ps.c`, Blöcke `theft_ps_AP_data`/`theft_ps_HKP_data`). Nicht im Flash-Image, nicht in einer
  Fuse. Es ist der eigentliche „Debug input ein/aus"-Schalter.
* `FUN_8011997E` liefert den Diebstahlschutz-Status (`*DAT_80119AE8`). Ist er ≠ 0, ist die Unit
  „scharf" und der Debug-Eingang gesperrt — sofern das SC-Byte nicht 0xDE ist.
* Das Flag, das daraufhin die Shell frei-/sperrt, ist `0x8042B132`; gesetzt in `FUN_800E5980`
  („Debug input enabled: %d", sperrt zugleich die TCS-RX-Kanäle: „TCS RX channels LOCKED/UNLOCKED").

## 2. Das 16-Byte-Geheimnis und die 3-Versuche-Grenze (belegt)

`dbg_unlock <32 Hex>` landet über den Shell-Parser (`FUN_80121DD6`, vergleicht Eingabe mit
`"dbg_unlock "`) in `FUN_800E64F8(code, callback)`:

```c
bVar4 = *versuchszaehler;                 // Byte bei 0x8042B757
if (bVar4 != 0xFF) {
    *versuchszaehler = bVar4 + 1;
    if (bVar4 + 1 < 4) {                  // höchstens 3 Versuche
        if (theft_inaktiv) {
            cmp = FUN_8013463C(erwartet_dev, eingabe, 0x10);
        } else {
            status = FUN_800A1984();      // SC-Datenstatus
            erwartet = FUN_800A19A4();    // = *SC_ptr + 0x10 (AES-Resultat)
            cmp = FUN_8013463C(erwartet, eingabe, 0x10);
            if (cmp == 0) {
                FUN_800A0B50(0xDE);       // SC-Byte[0x0F] = 0xDE  -> entsperrt
                callback(ok);
            }
        }
    }
} else {
    // "Too many unlock attempts: %d/%d. Reset unit to try again."
}
```

* Der Vergleich ist ein **16-Byte-Abgleich** (`FUN_8013463C`, Länge 0x10) der Eingabe gegen einen
  **Erwartungswert, der per AES aus dem SC-Datenblock abgeleitet wird** (`FUN_800A19A4` = SC-Zeiger
  + 0x10; die SC-Daten werden über den Theft-AES-Dienst ent-/verschlüsselt, Events
  `THEFT_EV_OS_AES_CALC_REQ`, `THEFT_EV_SWAP_AES_CALC_REQ`).
* **Nur 3 Fehlversuche**, danach ist bis zum Neustart Schluss (Zähler `0x8042B757`).
* Bei Erfolg setzt `FUN_800A0B50(0xDE)` das SC-Byte und `FUN_800A1720` meldet die Freigabe an AP und
  HKP.

### Herkunft des Schlüssels (teils vermutet)

* Das Erwartungs-Secret steckt **nicht im Klartext** in der Firmware. Es wird zur Laufzeit aus dem
  **gerätespezifischen Schlüsselmaterial** gebildet: Die Theft-Individualisierung (`theft_indiv.c`)
  verrechnet **VIN und EC_STRUCT** (AES-ver-/entschlüsselt, Funktionen `FUN_8007B44C`, `FUN_8007C218`
  u. a.), der HKP hält den AES-Schlüssel-Keystore. Der Abgleichwert ist also an VIN/Individualisierung
  gebunden (**vermutet**: challenge-artig, gerätegebunden; **belegt**: AES-Ableitung aus SC-Daten,
  kein Klartext-Schlüssel im Image).
* **Folge:** Aus dem Dump allein lässt sich kein gültiges `dbg_unlock`-Geheimnis gewinnen. Das ist
  der VAG/Delphi-Werksschlüssel. Ein Brute-Force scheitert an der 3-Versuche-Grenze.

## 3. Entwickler- vs. Serien-Unit: OTP (belegt)

`OTP_readRadioUnitType` (in `SysInfo`, `SWaPOTP::readOTPStd`, `InstallationManager*`):

```
OTP_readRadioUnitType(). OTP not locked. Development Unit
OTP_readRadioUnitType(). OTP locked.     Production Unit
SWaPOTP::readOTPStd - Development board / Production board
```

* Der **OTP-Lock-Status** ist eine **einmalig programmierbare Fuse im AP-SoC** (DRA74). „Nicht
  gesperrt" = Entwickler-Unit. **Unumkehrbar**: Einmal gesperrt, lässt sich eine Unit nicht per
  Software zurück in den Dev-Zustand bringen.
* Beim Hochlauf legt `SysInfo -c` entsprechend `/dev/shmem/developer` **oder** `/dev/shmem/production`
  an (belegt im STDF-`/ffs/etc/rc`). Daniels Gerät: `/tmp/developer` vorhanden → **Entwickler-Unit**.
* Zusätzlich liest die OTP den **Root Public Key** (`OTP_readRootPublicKey`), der die
  Signaturprüfung der Firmware-Container trägt (SWaP/FEC). Dev-Units können über die Exception-List
  bzw. inaktive Signaturprüfung Pakete ohne gültige Signatur annehmen (belegt: „unit on the exception
  list", „InsecureSecurityKey").

### Die vier ausgelesenen AP-Register (0x4AE0C200…) sind nicht der Schlüssel (belegt)

Daniel hat am AP per `MemTool` gelesen:

| Adresse | Wert | Register (DRA7xx Control Module Wakeup) |
|---|---|---|
| `0x4AE0C200` | `1401200F` | `CTRL_WKUP_STD_FUSE_DIE_ID_0` (LSB) |
| `0x4AE0C204` | *(nicht gelesen)* | `ID_CODE` (JTAG-Device-ID) |
| `0x4AE0C208` | `015A7F31` | `CTRL_WKUP_STD_FUSE_DIE_ID_1` |
| `0x4AE0C20C` | `054E0F00` | `CTRL_WKUP_STD_FUSE_DIE_ID_2` |
| `0x4AE0C210` | `6CCC00A1` | `CTRL_WKUP_STD_FUSE_DIE_ID_3` (MSB) |

* Das ist die **Die-ID / Chip-Seriennummer** des DRA74 (zusammengesetzt MSB zuerst:
  `6CCC00A1-054E0F00-015A7F31-1401200F`). Read-only eFuse, keine geheime Eingabe.
  Registernamen/Offsets bestätigt über omapconf (`DRA7_CONTROL_STD_FUSE_DIE_ID_0..3` an exakt
  diesen Adressen) und TI-E2E (TRM-Name `CTRL_WKUP_STD_FUSE_DIE_ID_n`, Control-Module-Kapitel).
* **Sie sind nicht der `dbg_unlock`-Schlüssel und fließen in der Firmware nicht in die Prüfung ein:**
  Die Prüfung läuft auf dem **VIP** (Code ab 0x80000000) gegen einen AES-Wert aus den VIP-SC-Daten;
  die VIP-Firmware referenziert den AP-Peripheriebereich `0x4AE0xxxx` **kein einziges Mal** (0 Treffer
  im kompletten Dekompilat). Der VIP kann diese Register gar nicht lesen. (**Vermutet:** VAG *könnte*
  AP-seitig eine Die-ID in irgendeine Werks-Schlüsselableitung einrechnen; dieser Pfad und sein
  Masterschlüssel liegen aber nicht in diesem Dump und sind aus den vier Werten nicht gewinnbar.)

### Wichtig: AP-Dev-Status ≠ VIP-Debug-Eingang automatisch offen

Das sind **zwei verschiedene Prozessoren**. Die OTP-Dev-Eigenschaft gilt für den AP. Der
VIP-Debug-Eingang hängt an der **VIP-eigenen** Diebstahlschutz-Entscheidung (Punkt 1). Ein Gerät kann
AP-seitig „developer" sein und der VIP trotzdem seinen Diebstahlschutz aktiv haben — dann ignoriert
der VIP `VIPCmd` still. Das ist die wahrscheinlichste Erklärung dafür, dass `VIPCmd tdev r 4` am
Gerät nichts bewirkt hat (**vermutet**; der lesende Test in
[risiko-und-naechste-schritte.md](risiko-und-naechste-schritte.md) klärt es).

## 4. Wege über Diagnose (belegt, mit Grenzen)

* **UDS SID 0x27 SecurityAccess** existiert im VIP-Diagnoseserver (Tabelle 0x801E066C, „nicht in
  Default-Session"), aber `uds …` führt den Request **nur lokal** im VIP aus — **kein CAN-Versand**,
  keine Tester-Rolle. Es ist kein Fernweg zur Freischaltung.
* **HiSIP THEFT (AID 0x08)** ist der echte Pfad: Decoder `FUN_8011A978`.
  * FID `0x1E`, Länge 0x14 (= 4 Header + 16 Byte) → Unlock-Code vom AP/HKP → `FUN_800E5A5E`/`…5B04`
    → setzt den Code und ruft die Freischaltung.
  * FID `0x22`, Länge 0x14 → Lock-Code.
  * Codes von „unbekanntem Prozessor" werden abgewiesen („Theft Debug unlock code command from
    unknown processor").
  So reicht der AP-Theft-Dienst (gespeist aus dem Entwickler-/Werkzeug-Kontext) das 16-Byte-Geheimnis
  an den VIP; die eigentliche Prüfung macht der VIP wie in Punkt 2.
* **GEM/Developer-Mode-Codierung** (Forum): schaltet AP-seitig Entwicklerfunktionen/Telnet frei
  (5F-Adaption per Tester). Das ist **nicht** dasselbe wie der VIP-Debug-Eingang; es verändert nicht
  das VIP-SC-Byte.

## 5. Funktions-Zuordnung (Set / Unlock / Manufacturing)

Zuordnung der von Daniel gefundenen Symbolnamen zu den Dump-Funktionen — **nach Verhalten und
Trace-Strings** (die Namen stehen nicht als Symbole im Image; die Zuordnung ist belegt über das, was
die Funktion tut, nicht über eine Symboltabelle). Alle Adressen = Ladeadresse (Dateioffset =
Adresse − 0x80000000 + 0x594).

| Symbolname (Daniel) | Funktion | Verhalten (belegt) | AES-Schlüssel? | Versuchszähler? |
|---|---|---|---|---|
| `theft_Process_Debug_Unlock_Request` | `FUN_800E64F8` (Wrapper `FUN_800E6690`, `FUN_800E65D4`) | 16-Byte-AES-Vergleich gegen SC-Wert; bei Treffer SC-Byte=0xDE | **ja** | **ja (max. 3)** |
| `theft_Process_Mfg_Debug_Unlock_Request` | `FUN_800E6044` → `FUN_800E5FD0` → `FUN_800A0BE8` | **schreibt/setzt** das erwartete 16-Byte-Geheimnis in die SC-Daten (Werks-Provisionierung) | nein (Vergleich nur, um unnötiges Schreiben zu vermeiden) | **nein** |
| `theft_Set_Debug_Input_Status` | `FUN_800E62C4` (FID 0x14), `FUN_800E6434` (FID 0x15) | setzt den Status direkt: `param==0` → SC-Byte=0xDE (frei) via `FUN_800A0B50`, sonst sperren via `FUN_800E5690` | **nein** | **nein** |
| `theft_Process_Mfg_Get_Uarts_Ps_State` | `FUN_800E60F2` → `FUN_800E607C` | liest SC-Byte (0xDE→„unlocked", 0xFF→„locked", sonst „pending") und meldet/persistiert den Status | — | — |
| `Send_Mfg_Get_Uarts_Ps_State_Response` | `FUN_800E61F8` (→ HiSIP-Encoder `FUN_80112EEE`; „Recording uart command") | sendet die UART-/Debug-Status-Antwort zurück | — | — |

**Wichtige, ehrliche Einordnung zum Mfg-/Set-Pfad:**
* `theft_Process_Mfg_Debug_Unlock_Request` ist **kein keyless Unlock**: Es *programmiert* das Geheimnis
  (schreibt es in die AES-geschützten SC-Daten), öffnet den Eingang aber nicht selbst. Danach gilt der
  normale `dbg_unlock`-Pfad mit genau diesem Geheimnis.
* `theft_Set_Debug_Input_Status` setzt den Zustand dagegen **ohne** AES und **ohne** Zähler direkt auf
  „frei" (SC-Byte 0xDE).
* **Aber:** Beide sind nur über die **THEFT-Task-Events** erreichbar (`THEFT_EV_SET_UNLOCK_DEBUG_INPUT_REQ`,
  die `THEFT_EV_MD_*`-Manufacturing-Events), die über den HiSIP-THEFT-Kanal (AID 0x08) vom
  **AP-Theft-/Manufacturing-Diagnose-Dienst** kommen. **Ob und wie ein normaler Tester diese Events am
  AP überhaupt auslösen kann, ist auf der AP-Seite nicht nachverfolgt** (vermutet: nur im
  Manufacturing-/Entwicklermodus). Solange dieser AP-seitige Pfad nicht offen und nachgewiesen ist, ist
  das **kein belegter Umgehungsweg** — es zeigt nur, dass die VIP-Primitive existieren. Ausführen/Testen
  nur mit Daniels ausdrücklicher Freigabe; Schutzmechanismen werden nicht manipuliert.

## Zusammenfassung Freischaltung

| Frage | Antwort | Beleg |
|---|---|---|
| Wo liegt der Zustand? | SC-Byte [0x0F] in VIP-Persistenz (0xDE=offen) | belegt |
| Fuse/Flash? | Dev/Prod = OTP-Fuse im AP (unumkehrbar); Debug-Eingang = Persistenz-Byte | belegt |
| 16-Byte-Prüfung? | AES-Abgleich gegen aus SC/VIN abgeleiteten Wert, max. 3 Versuche | belegt |
| Fester Schlüssel im Image? | nein, gerätegebunden abgeleitet | belegt (kein Klartext), Ableitung vermutet |
| Diagnose-Weg? | HiSIP THEFT 0x08/0x1E; UDS 0x27 nur lokal | belegt |
