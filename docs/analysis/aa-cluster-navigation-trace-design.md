# AA-Navigation (#5): Entwurf Nav-Trace-Build

Stand 30.11.2026. Eigentümerfreigabe per Entscheidungskarte: Ein Trace-Build darf dem Telefon den NavigationStatusService ankündigen. Er schreibt nur ins SD-Log und **nichts ins Kombi**, und er lässt sich per `aa.cfg` abschalten. **Gebaut am 30.11.2026 als RC10-NavTrace** (`release/rc10-navtrace/`, AndroidAuto sha a0267481…1575), weil der Eigentümer das Nav-Log direkt im neuen SD-Image haben wollte. Die offenen Punkte unten sind dort gelöst: Hook vor `GalReceiver::start` (0x11eb94), Service-ID = erste freie ab 9 (AA vergibt 1..8 über den Zähler bei sp+0x1ff), Felder aus dem Basis-Konstruktor 0x1208fc, statischer Refcount, Bibliotheksbasis über den GLOB_DAT-Slot 0x176520 statt über den lazy gebundenen registerService-JUMP_SLOT. Startnachricht 0x8001 schickt der Logger-Thread nach dem Öffnen des Kanals.

Basis: RC9-Profiler (Branch `claude/project-thread-2fj3kr`, `release/rc9-profiler/`). Dort liegt der Code in einem angehängten R+X-Segment bei VA 0x200000, Config aus `aa.cfg` und SD-Log-Logger-Thread. ELF-Hashes: AndroidAuto 797264de…81e0, libautoreceiver.so.1 e14aa58d…c92d (beide aus `EXTBIN_APPS.bin` 4241058e…346c).

## Idee: echten OEM-Endpoint instanziieren statt nachbauen

`AndroidAuto` legt `NavigationStatusEndpoint` nie an (PR #41), aber die Klasse ist in `libautoreceiver` vollständig vorhanden. Der Trace-Build legt **ein Objekt dieser OEM-Klasse** an und hängt ein **eigenes Callback-Objekt** an. Damit erledigt OEM-Code Parsing, Discovery und Start/Stop, und unser Code bekommt genau die Callback-Werte aus der vierten Analyse.

| Baustein | Beleg (ELF-VA, nicht Ghidra) |
|---|---|
| libautoreceiver-Basis zur Laufzeit | GOT-Slot `0x176338` in AndroidAuto (`R_ARM_JUMP_SLOT GalReceiver::registerService`) enthält nach dem Binden `Basis + 0x76fac`. Keine neue Importe nötig |
| vtable NavigationStatusEndpoint | `Basis + 0x117168`, Adresspunkt +8. Slots: 0 D1, 1 D0, 2 onChannelClosed, 3 mayOpenChannel, 4 onChannelOpened, 5 routeMessage (`0x805f4`), 6 handleRawMessage, 7 addDiscoveryInfo (`0x7fef8`). Relocations aus `.data.rel.ro` gelesen |
| Basisklasse | onChannelOpened setzt +5 = Kanal, +4 = 1. mayOpenChannel liefert `!(+4)`. onChannelClosed löscht +4. Router liest Service-ID-Byte +0xc (0xff = ungültig, belegte Slots werden abgelehnt) |
| Endpoint-Felder | +8 MessageRouter*, +0xc Service-/Kanal-ID, +0x14 minimum_interval_ms, +0x18/+0x1c/+0x20 ImageOptions (nur bei type 1), +0x24 type, +0x28/+0x2c shared_ptr<Callback> (Refcount-Block / Objekt) |
| Registrierung | `GalReceiver::registerService(this=GalReceiver*, ep)` über die vorhandene PLT `0x104df4`. Die Setup-Funktionen in AndroidAuto holen GalReceiver* aus `setup+4` (`FUN_00122708`) |
| Allokation | `operator new` PLT `0x10513c` (vorhanden) |

Callback-Objekt (eigener Code im Segment): vtable mit +0 / +4 Destruktoren (No-op, das Objekt ist statisch), +8 `status(int)`, +0xc `turn(const string& road, int side, int event, const string& image, int angle, int number)`, +0x10 `distance(int m, int s, int e3, int unit)`. Jede Methode schreibt nur in einen Ringpuffer. Der vorhandene Logger-Thread schreibt den Puffer pro Sekunde ins Log. Die Straße wird auf 64 Byte gekürzt und als Hex geschrieben, damit keine Steuerzeichen ins Log gelangen. Das Bild wird nur mit seiner Länge geloggt.

Ankündigung: `type = 2` (Enum-Manöver, keine Bilder), damit das Telefon keine Bilddaten schickt. `minimum_interval_ms` konservativ, zum Beispiel 500. Die Werte für `type` folgen dem AOSP-Abgleich und sind am OEM-Code noch zu bestätigen. Bei `type ≠ 1` schreibt `addDiscoveryInfo` keine ImageOptions (siehe vierte Analyse).

Log-Format (Vorschlag), angehängt an das Profiler-Log oder als eigene Datei `nav.log`:
```
# aa-nav v1: t kind fields
12.345 S 1
12.501 T side=2 ev=4 ang=-1 num=-1 img=0 road=48617570747374722e
12.502 D m=250 s=12 e3=250000 u=1
```

## Noch zu klären vor dem Bau

1. Wo genau die bestehenden `registerService`-Aufrufe in AndroidAuto stattfinden und an welcher Stelle ein zusätzlicher Aufruf vor der Service Discovery sicher ist. Kandidat: nach der Sensor-Registrierung (Ghidra 0x12f70c-Funktion), mit demselben GalReceiver*.
2. Initialisierung der übrigen Endpoint-Felder (+0x10 und Padding) und die Objektgröße. Der Konstruktor ist inline und muss aus einem anderen Endpoint-Konstruktor in AndroidAuto rekonstruiert werden.
3. Eine freie Service-ID: Belegte IDs aus den Registrierungen in AndroidAuto ablesen.
4. shared_ptr-Refcount-Block-Layout (Dinkum, `atomic_sub_value` im Destruktor). Der Block muss statisch sein und darf nie auf 0 fallen, sonst ruft der Destruktor `delete`.
5. Abschaltung: Bei `navtrace=0` (Standard) gibt es keine Registrierung und keine Ankündigung, also exakt RC9-Verhalten.

Die Kombi-Anbindung (`ClusterArbiter`/`ClusterSink`) ist ausdrücklich **nicht** Teil dieses Builds.
