# Touch-Latenz im VW-Radiomenü (Issue #30), Befund 30.11.2026

Firmware MST2_EU_VW_P0879D, HMI H29.319.115. Quellen: `EXTBIN_APPS.bin` (tar.gz) aus dem Update-Paket,
Dateien unter `extbin/apps.tmp/`. "Belegt" = aus Datei/Strings gelesen, "Vermutung" = nicht am Gerät geprüft.

## 1. Weg eines Fingertipps (belegt aus Strings)

1. **Touch-Controller im Display (ABT, DUV610)** erkennt die Geste selbst. Er schickt fertige
   Gesten-Nachrichten (8 Byte "Gesture-Event", 7 Byte "Gesture2-Event"): Press, Tap/Click, Released,
   Drag, Flick, 2-Finger-Zoom/Rotate/Rightclick, RAW2 usw.
2. **SysServices** (`bin/SysServices`, nativ) nimmt sie an (`Extract_Key_Information`,
   `ExecuteTSGestureEvent`, `ExecuteTSGesture2Event`) und meldet sie per DSI an die HMI
   (`setNotification(): ATTR_GESTURE2`). Die HMI setzt dort die Gesten-Maske
   (`TS-GestureControlBits`, Start mit `-Dde.vw.mib.asl.internal.util.SystemKeyUtil.abtMaskSetting=255`)
   und Touch-Bereiche (`setTouchSensitiveArea`).
3. **VW-HMI in J9** (`/ifs2/j9 ... de.vw.mib.MIBMain`, Klassen aus `/ifs1/MIBHMI.jxe`) verarbeitet das
   Ereignis im UI-Thread und zeichnet neu.

Folgerung: Ein "Tap/Click" wird erst gemeldet, wenn der Controller die Geste entschieden hat (nach dem
Loslassen bzw. nach Ausschluss von Drag/Doppel-/2-Finger-Geste). Dieser Anteil steckt in der
ABT-Firmware und ist vom Radio aus nicht änderbar (ABT-Update = Flashen, tabu).

## 2. Java-VM der HMI (belegt, `hmi/HMI/runHMI.sh`, AP-geschützt, nicht änderbar)

| Einstellung | Wert |
|---|---|
| Start | `on -Xaps=System /ifs2/j9` (APS-Partition "System") |
| Heap | `-Xmca256k -Xmco128k -Xmo44m -Xmoi0 -Xmn2048k -Xmx46m` (max. 46 MB, GC-Pausen wahrscheinlich) |
| JIT | `-Xmjit:code=4096,singlecache` (Micro-JIT, 4 MB Code-Cache) |
| Prioritäten | `-Dde.vw.mib.main.thread.prio=6`, `JDSI_POOL_THREAD_PRIO=7`, `JDSI_NOTIFIER_THREAD_PRIO=16` |
| Ereignisse | `GenericEvents.queueOverloadThreshold=400`, Event-Pool 2048 |
| Zeichnen | Debug-Optionen `de.vw.mib.animation.frequency` / `de.vw.mib.repaint.frequency` nur auskommentiert |
| Sonstiges | `-Dsystem.properties=$MIBCFG/system.properties` (Datei existiert in der Firmware nicht) |

Alle JVM-Optionen stehen in `runHMI.sh`. Die Datei ist AP-geschützt, also bleiben Heap, JIT und
Zeichenfrequenz unangetastet. Offen: ob die HMI `system.properties` als Systemeigenschaften lädt
(dann wären `repaint.frequency` o. ä. ohne `runHMI.sh` setzbar). Klärung über MIBHMI-Dekompilierung.

`hmi/HMI/config/threads.properties` (nicht AP-geschützt, aber dauerhaft in `/extbin`): Timer-Thread 9,
UI-Thread 8 (Watchdog 2 s, beendet die HMI bei Zeitüberschreitung), HSM_Task 8, DynamicImageLoader 6.
`logging.properties` ist die `_true`-Variante (Konsolen-Logging an).

## 3. CPU-Takt (belegt, `bin/ThermalManager`, `cfg/dvfs_*_j6.conf`)

- DRA74x, DVFS-Tabelle 1000/920/880/800/520 MHz, alle bei 1,06 V (OPP_NOM), keine Übertaktung möglich/nötig.
- ThermalManager startet `dvfsmgr-j6`, setzt über `/dev/dvfs_client_1` **Semi-Auto** und **PX
  (höchste Stufe)** und senkt nur bei Thermik-Status HIGH/CRITICAL (`echo PU` beim Zurückgehen).
- Erwartung: bei normaler Temperatur läuft die CPU fest auf 1 GHz, Takt ist dann nicht die Ursache.
  Die Messung (`mods/hmilat`) liest den Takt jede Sekunde über einen eigenen, nur lesenden DVFS-Client.

## 4. PrioWatchdog (belegt, `bin/PrioWatchdog`)

Überwacht Prioritätsstufen. Ist eine Stufe N Sekunden blockiert: `slay -12 SystemManager` bzw.
`slay -12 j9` (HMI-Neustart). Prioritäten über die HMI zu heben ist deshalb riskant.

## 5. Hypothesen

- **H1 (wahrscheinlichste, prüfbar):** Mit verbundenem Android Auto läuft unser Render-Thread mit
  `prio=21` und 60 fps weiter, auch wenn das Radiomenü vorne ist, und nimmt der HMI CPU weg.
  Test: Messung ohne Telefon gegen Messung mit Telefon (Radiomenü vorne). Wenn bestätigt: AA-Priorität
  nur bei AA im Vordergrund heben bzw. `prio` im Menü auf 15/OEM.
- **H2:** GC-Pausen der J9 (46 MB Heap). Sichtbar als kurze Lastspitzen von j9 in `hogs`.
- **H3:** Gestenerkennung im ABT (Abschnitt 1), nicht änderbar.
- **H4:** Takt durch Thermik gesenkt (nur bei Hitze), Messung zeigt das direkt.

## 6. Messwerkzeug

`release/hmilat/hmilat.sh` (SD: `mods/hmilat`), im GEM unter AA-Mods → Touch-Messung, Schalter
`HMI_LAT` in `boot.sh`. Nur lesend. Ergebnis `mods/log/hmilat-last.txt` und `mods/log/hmilat.log`.
Mock-Test: `release/hmilat/mock_test.sh`.

## 7. Auswertung 02.12.2026: noch keine Messdaten

Geprüft: alle Log-Kopien unter `/mnt/project-files/sd-write/logs-20261201-*` (Stand 01.12., 20:28 bis 22:28)
und `/mnt/project-files/*.log`. `boot.log` zeigt bei jedem Start `HMI_LAT: Messung startet in 120s, Dauer 90s`
(18 Starts), aber es gibt **keine** `hmilat.log`, `hmilat-last.txt` oder `hmilat.old.log`.

Gründe (belegt bzw. Verdacht):
- Die meisten Starts liefen zu kurz. Die Messung endet frühestens etwa 225 s nach `boot.sh`
  (120 s warten, bis 10 s DVFS-Client, 90 s Messung). Laut Diagnose-Logs (`b*-mon.log`) liefen nur zwei
  Sitzungen länger (b1: 7 min, b4: 12 min).
- Verdacht für die langen Sitzungen: `cat /dev/dvfs_client_N` liefert kein Dateiende, dann hängt die
  Messung schon bei der ersten Sekunde und schreibt nie ihr Log. Nicht belegt, weil die Karte (E:\mods)
  beim Auswerten nicht erreichbar war und die Kopien keine Prozessliste nach 120 s enthalten.

Änderungen (Commit siehe Branch `claude/project-thread-ltr83q`):
- DVFS-Status mit Zeitlimit lesen (`cat` im Hintergrund, nach 1 s beenden, max. 24 Zeilen auswerten).
- Sofort beim Start ein Lebenszeichen in `hmilat.log`, alle 10 s Zwischenstand in `mods/log/hmilat-live.txt`.
- Start schon 45 s nach `boot.sh` (Standard), `lsusb` nur alle 5 s.
- Eigenen DVFS-Client auch beenden, wenn er sich per `procmgr_daemon` abkoppelt (max. 9 Clients),
  den Client des ThermalManager nie.
- Auf der Karte steht in `mods/HMI_LAT` noch `120 90`: muss auf `45 90` (oder leer).

## 8. Einschätzung Kern-Aufteilung (AA und Touch auf einen A15-Kern, VW-HMI auf den anderen)

Ohne Messdaten nur aus Architektur und Daniels Aussage (Menü war schon vor jedem AA-Mod träge):
- Gegen die Grundträgheit ohne Telefon hilft die Aufteilung **nicht**. Ohne AA gibt es keinen
  Konkurrenten, den man wegsperren kann, und die VW-HMI hängt an im Wesentlichen einem UI-Thread.
  Ein fest zugewiesener Kern macht einen einzelnen Thread nicht schneller.
- Mit laufendem AA kann sie helfen, wenn AA (Render-Thread prio 21) die HMI verdrängt. Das wäre an
  `j9ready > 0` in Sekunden mit `aa=1` zu sehen.
- SysServices (Touch-Weg) **nicht** auf den AA-Kern legen. Dort konkurriert der Touch-Thread mit dem
  AA-Render-Thread (prio 21) und kommt später dran. Touch gehört zur HMI oder bleibt frei auf beiden Kernen.
- Eine Runmask ändert keine Priorität, der PrioWatchdog ist damit nicht direkt betroffen. Eine Stufe
  kann aber auf einem einzelnen Kern länger blockiert sein. Darum vorsichtig und abschaltbar bauen.
