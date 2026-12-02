# DCAN2-Lesen — passiver Erst-Test (nur lesen)

Stand 30.11.2026. Ziel (Daniel): „Erstmal gucken, was überhaupt auf dem DCAN2
abgeht." Dieses Mod liest beim Start **read-only** die Statusregister des
gemeinsamen DCAN2-Controllers und legt einen Bericht in `mods/log/dcan.log` ab.
**Es schreibt kein einziges DCAN-Register, der VIP bleibt unberührt.**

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

## Ausführung

**Nichts läuft, bevor Daniel es selbst startet** (Flag per GEM setzen bzw.
Binary am Gerät aufrufen). Der Bericht landet in `mods/log/dcan.log`.
