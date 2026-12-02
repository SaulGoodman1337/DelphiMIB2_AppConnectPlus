# AP-Protection: der Prüfpunkt um 0x80046747 im VIP

Stand 30.11.2026, statisch aus VIP1.bin. Anlass: Frage nach „was prüft der VIP an Stelle 0x46747?".
Dies ist **kein** Teil des Debug-Eingangs – es ist der **AP-Protection-Prüfpunkt** und damit ein
Schutzmechanismus, den wir laut Projektregeln **nicht deaktivieren oder manipulieren** (bereits in
PR #47 / `docs/analysis/ap-protection-ausloeser.md` beschrieben; hier nur die genaue Codestelle).

## Zwei Lesarten von „0x46747"

Code-Basis: Dateioffset 0x594 = Ladeadresse 0x80000000, Thumb-2.

* **Als Adresse `0x80046747`** (ungerade → Thumb-Zeiger auf `0x80046746`): liegt in **`FUN_800466FC`**,
  dem **AP-Protection-Prüfurteil** (`theft_sc_fsm.c`). Genau dort steht der „Prüfsummen stimmen NICHT
  überein"-Zweig:
  ```
  80046740  movs r1, #2
  80046742  bl   FUN_80132724        ; Log "Checksums not matching - failed..."
  80046746  bl   FUN_800456D8        ; <- 0x80046747 zeigt hierhin (Fehlerreaktion)
  8004674a  bl   FUN_800457FC
  ```
* **Als Dateioffset `0x46747`** (= Adresse 0x800461B3): liegt im Ausrichtungs-Padding (`mov r8,r8`,
  NOP) hinter `FUN_80046184`. Diese Funktion **speichert** nur ein Prüfsummen-Paar („new_checksums")
  und prüft nichts. Für eine echte Prüfung ist die Adress-Lesart die richtige.

## Was geprüft wird (belegt, `FUN_800465B0`)

Der VIP vergleicht zwei CRC32-Werte, die der **AP (SystemManager)** über die geschützten Dateien
berechnet und per HiSIP schickt, gegen die in der **VIP-Persistenz** gespeicherten Werte:

* Log-Strings: „PS checksums (SWDL=%08x, App=%08x)" und „Received checksums (SWDL=%08x, App=%08x)".
* Ablauf in `FUN_800465B0`: PS-Werte „non-initial"? → Vergleich `FUN_800464E8(ps, received)`.
  * **gleich** → Rückgabe 2 → „Checksums matching – positive".
  * **ungleich** → Rückgabe 1 → der Zweig oben (`FUN_800456D8`/`FUN_800457FC`), die Fehlerreaktion,
    die nach mehrfacher Abweichung in den Notmodus (EMB) zwingt.

## Einordnung

Das ist die VIP-Seite der AP-Protection aus PR #47 (CRC32 über 11 feste Dateien, Abgleich gegen die
Persistenzwerte). Mit dem Debug-Eingang/`dbg_unlock` hat diese Stelle **nichts** zu tun – getrennter
Pfad, getrennte Daten. Hier nur dokumentiert, nicht verändert.

Relevante Funktionen zum Nachlesen: `FUN_800466FC` (Urteil), `FUN_800465B0` (Vergleich),
`FUN_80046184` (Speichern der Prüfsummen).
