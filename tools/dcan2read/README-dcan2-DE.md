# DCAN2-Lesen — passiver Erst-Test (nur lesen)

> **v2, 02.12.2026:** Die Version v1 (Log vom 01.12.) las TXRQ/NWDAT/INTPND/MSGVAL
> an falschen Offsets (0x54–0xA0) und ging von 128 Message-Objects aus. Die Zeilen
> „Belegte Message-Objects: 0 von 128" und die Aktivitätstabelle aus v1 sind daher
> **ungültig**. v2 nutzt das D_CAN-Layout aus Linux `c_can` (`reg_map_d_can`, gilt
> für `ti,dra7-d-can`): TXRQ12 0x88, NWDAT12 0x9C, INTPND12 0xB0, MSGVAL12 0xC4,
> 64 MOs, dekodiert CTL/BTR/TEST und dumpt 0x00–0xFC. Auswertung des v1-Logs:
> `docs/reverse-engineering/DCAN_LIVE_READ_2026-12-01.md`. Aufruf weiterhin nur
> manuell aus dem GEM, nie im Boot-Pfad. Default jetzt 40 Samples × 50 ms.

Stand 30.11.2026, **Sicherheits-Korrektur 01.12.2026**. Ziel (Daniel):
„Erstmal gucken, was überhaupt auf dem DCAN2 abgeht." Dieses Programm liest
**read-only** die Statusregister der gemeinsamen DCAN-Controller.
**Es schreibt kein einziges DCAN-Register, der VIP bleibt unberührt.**

> ⚠️ **NICHT im Boot-Pfad ausführen.** Ein physischer Register-Zugriff beim
> Start (das CHIPID-Werkzeug) hat Daniels Radio am 01.12. komplett aufgehängt
> (AA tot, lauffähig nur ohne SD). Lesen allein kann schaden, wenn das
> L4-Peripheral nicht getaktet ist — der Interconnect hängt dann und reißt das
> ganze AP mit, nicht nur den Leser. **dcan2read darf NICHT automatisch beim
> Boot laufen.** Ausführung nur **von Hand aus einer Shell nach dem Boot**
> (UART3-ksh oder SSH), damit ein Hänger keine Boot-Schleife erzeugt. Der
> frühere boot.sh-Autostart (`boot-snippet.sh`) ist damit obsolet und darf
> nicht eingebaut werden.

**Korrektur 30.11.2026 (Basisadresse):** Der ursprüngliche Wert `0x481D0000`
war falsch (das ist eine AM335x-Adresse; im VIP-Image taucht sie nur als
*unausgerichtete* Byte-Überlappung zweier fremder Wörter auf — kein echter
Pointer). Gegen die VIP-Firmware verifiziert: die echte, wortausgerichtete
DCAN-Basistabelle liegt bei Adresse `0x801E6370` und enthält **beide**
DRA74x-DCAN-Basen nebeneinander — **DCAN2 = `0x48480000`** (L4_PER) und
**DCAN1 = `0x4AE3C000`** (L4_WKUP). Beide werden vom VIP referenziert; **welcher
der Fahrzeug-CAN ist, ist statisch nicht geklärt.** Der Reader liest darum
**beide** Controller nacheinander, damit sichtbar wird, welcher aktiv/belegt ist.

Hintergrund und Risikobewertung: `docs/debug-unit/dcan-ap-zugriff.md`.

## Was gelesen wird (alles nebenwirkungsfrei)

* **CTL** — Control; zeigt v. a. das **Init-Bit** (wird nur angezeigt, nie gesetzt).
* **ERRC** — Fehlerzähler TEC/REC (Bus-Gesundheit, ohne Nebenwirkung).
* **BTR** — Bit-Timing (Rückschluss auf Bitrate).
* **MSGVAL** (4 Gruppen, 128 Bit) — welche Message-Objects der VIP belegt
  → **gibt es freie MOs?** Kernfrage für alles Weitere.
* **TXRQ / NEWDAT / INTPND** — über mehrere Samples, zeigt Aktivität.

## Was bewusst NICHT gelesen wird

* **ES (0x04)** — hat read-to-clear-Anteile (quittiert einen Status-Interrupt).
  Standardmäßig **übersprungen**, damit dem VIP keine Status-Meldung entgeht.
  Nur mit Argument `es` einschaltbar.
* **IF-Command-Register (IF1/IF2/IF3, ab 0x100)** — der **Inhalt** eines MO
  (CAN-ID, Maske, Daten) ist nur über ein IF-Command lesbar, und ein IF-Command
  ist ein **Schreibzugriff** → Kontention mit dem VIP. **Es gibt keinen rein
  passiven Weg, die CAN-IDs zu sehen.** Darum hier weggelassen. Ein IF-basierter
  Lesezugriff (eigenes/ungenutztes IF-Set) kommt erst nach Daniels ausdrücklicher
  Freigabe und erst, wenn ein freies IF-Set nachgewiesen ist.

## Bauen

QNX-6.5-SDK, **ARM, nicht Thumb**:

```
ntoarmv7-gcc -marm -O2 -o dcan2read dcan2read.c
```

Ergebnis muss `ELF … ARM … interpreter /usr/lib/ldqnx.so.2` sein (wie
`mods/chipid/chipid`). Kein „Thumb".

## Einbau (Overlay-Thread)

* `mods/dcan2/dcan2read` — das gebaute Binary.
* `mods/DCAN2` — leere Flag-Datei, per GEM-Menü an/aus (Default **AUS**).
* `boot.sh` — Block aus `boot-snippet.sh` (spiegelt den CHIPID-Block:
  nach `$RUN` kopieren, starten, Ausgabe an `mods/log/dcan.log`).
* GEM-Eintrag: siehe `GEM-entry.txt`.

## Register-Offsets — vor Scharf-Lauf verifizieren

Die Offsets im Quelltext stammen aus dem TI-DCAN-(D_CAN)-Register-Layout
(DRA7xx-TRM SPRUIE9D / AM335x-TRM, gleicher Core). Sie sind **vor dem ersten
Lauf gegen die TRM zu prüfen**. Zur Absicherung gibt das Programm zusätzlich das
**rohe Registerfenster 0x00–0xA0** (ES übersprungen) mit Offsets aus — so lässt
sich MSGVAL auch dann sicher identifizieren, wenn eine Offset-Konstante um einen
Slot abweicht.

## Aufruf-Argumente

`dcan2read [samples] [ms] [es|-] [1|2]` — `samples`/`ms` steuern Anzahl und
Abstand der Aktivitäts-Messungen; `es` liest zusätzlich das ES-Register
(Platzhalter `-` lässt es aus); `1`/`2` liest nur DCAN1 bzw. nur DCAN2.
`boot.sh` ruft jeden Controller als **eigenen Prozess** auf (`… - 2`, dann
`… - 1`) und schreibt `(DCANn rc=..)` ins Log — so geht bei einem Busfehler auf
einem Controller nicht die gesamte Ausgabe und der zweite Lauf verloren (stdout
ist in die Logdatei voll gepuffert).

## Ausführung

**Nichts läuft, bevor Daniel es selbst startet** (Flag per GEM setzen bzw.
Binary am Gerät aufrufen). Der Bericht landet in `mods/log/dcan.log`.
