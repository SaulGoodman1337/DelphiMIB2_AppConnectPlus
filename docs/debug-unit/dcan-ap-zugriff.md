# Kann der AP selbst am gemeinsamen DCAN mitlesen? (Machbarkeit, Risiken, sicherer Erst-Test)

Stand 30.11.2026, statische Bewertung. Frage: Statt „dem VIP eine Whitelist füttern" — kann der AP
(QNX, root) den DCAN-Controller selbst mappen und ein eigenes RX-Message-Object mit eigener ID/Maske
einrichten, ohne die VIP-Firmware zu ändern?

> **KORREKTUR 01.12.2026 — die unten getroffene Annahme „read-only ist elektrisch passiv und
> gefahrlos" ist am Gerät WIDERLEGT.** Ein physischer Register-Zugriff **im Boot-Pfad** (das
> CHIPID-Werkzeug, Die-ID-Register) hat Daniels Radio **komplett aufgehängt** (Android Auto tot,
> lauffähig nur ohne SD-Karte). Lesen allein kann also sehr wohl schaden: Zugriff auf ein nicht
> getaktetes/nicht freigegebenes L4-Peripheral kann den Interconnect hängen und reißt nicht nur den
> Leser, sondern das ganze AP mit. **Regel ab jetzt: KEINE physischen Register-Zugriffe im Boot-Pfad.**
> Solche Werkzeuge nur **auf Anforderung**, von Hand aus einer Shell (UART3-ksh/SSH) **nach dem Boot**,
> damit ein Hänger keine Boot-Schleife erzeugt und man ohne SD-Ziehen power-cyclen kann. chipid und
> dcan2read wurden aus allen SD-Paketen entfernt. Das Weitere unten gilt nur unter diesem Vorbehalt.

## Grundarchitektur (belegt)

AP (ARM Cortex-A15, QNX) und VIP (IPU Cortex-M4, SYS/BIOS) sind **zwei Kerne auf demselben
Jacinto-6-SoC (DRA74x)**, siehe [[vip-firmware]]. Der **DCAN-Controller ist ein gemeinsames
L4-Peripheral**. **Korrektur 30.11.2026 (Basisadressen):** Die zuerst genannte Basis `0x481D0000`
war falsch (AM335x-Adresse; im VIP-Image nur als *unausgerichtete* Byte-Überlappung, kein echter
Pointer). Gegen VIP1.bin verifiziert: die wortausgerichtete DCAN-Basistabelle bei **`0x801E6370`**
listet **beide** DRA74x-Basen nebeneinander — **DCAN2 `0x48480000`** (L4_PER) und **DCAN1
`0x4AE3C000`** (L4_WKUP). **Beide** werden vom VIP referenziert; welcher der Fahrzeug-CAN ist, ist
statisch **nicht** geklärt (nur live feststellbar — der Read-only-Test prüft darum beide). Weil der AP
kein separater Chip ist, kann QNX-Root diese Register grundsätzlich mit `mmap_device_memory()`
physisch einblenden. (Der genaue MO-/IF-Aufbau des VIP ließ sich **statisch
nicht** rekonstruieren — Treiberbereich als Daten/Literal-Pool, Ghidra kann ihn nicht auflösen; das ist
nur **live** lesbar.)

## 1. Read-only mappen und lesen — ja, mit einer Einschränkung

* **Unkritisch:** die direkt lesbaren Bit-/Statusregister, v. a. **MSGVALxx** (welche Message-Objects
  gültig/belegt sind). Reines Lesen dieser Register ist elektrisch passiv und stört den VIP nicht.
* **Schon heikel:** Den **Inhalt** eines Message-Objects (ID/Maske/Daten) liest DCAN **nur über die
  IF-Command-Interface-Register (IF1/IF2/IF3)**. Diese IF-Sets teilt sich der AP dann mit dem VIP —
  greift der VIP gerade über dasselbe IF-Set zu, kollidiert es. Der erste Test liest daher **nur**
  MSGVAL (kein IF).
* Vorsicht: das Error-&-Status-Register (ES) hat teilweise read-to-clear-Bits — im Erst-Test
  weglassen oder bewusst behandeln.

## 2. Eigenes RX-MO einrichten — möglich, aber riskant

* Ein MO konfiguriert man **zwingend über ein IF-Command-Interface** → **IF-Kontention mit dem VIP**
  ist der Kernkonflikt (verlorene Frames, falsch gesetzte VIP-MOs, Fahrzeug-DTCs).
* **IRQ gehört dem VIP (M4).** Der AP müsste sein MO **pollen** (NEWDAT-Bit), nicht per Interrupt — und
  dafür ein IF-Set nutzen, das der VIP nicht nutzt (ob es eins gibt: unbekannt, nur live prüfbar).
* Die MO-Nummer muss **nachweislich frei** sein, sonst überschreibt man einen VIP-Filter → eine
  Fahrzeugfunktion bricht.
* **Das Init-Bit (CCTL.Init) niemals setzen** — das legt den CAN des VIP lahm → Bus-off, Watchdog,
  Fahrzeugfehler. MO-Konfiguration braucht das Init-Bit nicht.
* **AP-Protection:** Register mappen berührt die 11 geschützten Dateien nicht, löst AP-Protection also
  nicht direkt aus; aber eine CAN-Störung kann Fahrzeug-Watchdogs/DTCs auslösen.

## 3. HiSIP-/Persistenz-Weg für zusätzliche RX-IDs — nein

Die RX-Tabelle ist const im VIP-Image, die Interaction-Layer-Zuordnung ist generiert, es gibt keinen
Persistenz-Weg (siehe [can-filter.md](can-filter.md)). „Dem VIP eine Whitelist füttern" geht **nicht**
ohne VIP-Firmware-Änderung — und die ist tabu.

## Fazit und sicherster erster Schritt

Der realistische Weg ist nicht „dem VIP eine Whitelist geben", sondern „der AP klemmt sich am
gemeinsamen DCAN2 mit an". Technisch plausibel, aber die IF-Interface-Teilung macht aktives
MO-Schreiben heikel und berührt ein sicherheitsrelevantes Fahrzeug-Subsystem.

**Erst-Test (nur lesen, nichts schreiben) — aber NICHT im Boot-Pfad (siehe Korrektur oben):** ein
kleines QNX-Root-Programm, das **DCAN2 `0x48480000`** und **DCAN1 `0x4AE3C000`** **read-only** mappt
und **nur die MSGVAL-Register** (plus TXRQ/NEWDAT/INTPND, ES bewusst ausgelassen) ausliest → zeigt,
welcher Controller aktiv ist, wie viele Message-Objects der VIP belegt und ob freie existieren.
Umgesetzt in `/mnt/project-files/dcan-read/dcan2read.c`. **Ausführung ausschließlich von Hand aus einer
Shell nach dem Boot** (UART3-ksh oder SSH), damit ein möglicher Interconnect-Hänger keine Boot-Schleife
erzeugt und man ohne SD-Ziehen power-cyclen kann — der frühere boot.sh-Autostart ist entfernt. Erst
wenn der Lauf gefahrlos durchläuft **und** freie MOs **und** ein ungenutztes IF-Set nachgewiesen sind,
überhaupt über ein eigenes RX-MO nachdenken.

**Pragmatische Alternative für das eigentliche Ziel:** Werte, die der VIP ohnehin dekodiert (Klima
usw.), erreichen den AP bereits über BAP_CM/DSI — das nutzen `aacar`/`hmi-ext`. Für genau diese Werte
ist der DSI-Weg sicher und ohne Registerzugriff.

Nichts hiervon wird ohne Daniels ausdrückliche Freigabe ausgeführt oder geschrieben.
