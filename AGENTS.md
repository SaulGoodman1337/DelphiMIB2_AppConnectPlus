# Projektregeln – DelphiMIB2 AppConnect+

Seit 03.12.2026 gilt (Daniel): **Dieses öffentliche Repo enthält nur, was zum Bauen des kompletten SD-Karten-Images
und der Android-App nötig ist.** Logs, Analysen, Dekompilate, Doku, Backlog und alle privaten Daten liegen im privaten
Begleit-Repo (Submodul `privat/`). Feste Regeln von Daniel:

- Alles wird dokumentiert und committet (Befunde und Doku im privaten Repo, Bau-relevantes hier): jede Dekompilierung, jeder Patch, jeder Befund, jede Entscheidung, jedes
  zurückgestellte Thema. Nichts darf nur in Threads oder Projektordnern liegen. Das Backlog (privat/docs/BACKLOG.md) bei jedem Statuswechsel pflegen.
- Patches als installierbare SD-Karten-Pakete; als Release `sd-<n>-<datum>` (Paketstand SD-<n>, getrennt von der AA-Variante RC<n>-..) mit `Kanal: dev|stabil` im Text (neu gebaut = dev, stabil nur per release-kanal.yml auf Daniels Anweisung), angelegt nur von build-sd.yml.
  Neue Funktionen im gesamttest standardmäßig an und im GEM-Menü schaltbar. Logs direkt auf die SD-Karte.
- Build-Bauteile (VW-Jars, OEM-Dateien, QNX-Toolchain) liegen öffentlich im Repo unter `build-deps/`; fertige Binaries liegen nicht im Repo, sie entstehen im Build aus `features/` (Entscheidung Daniel, 06.12.2026). Sie sind die Eingabe für `.github/workflows/build-sd.yml`.
- Nie ins Repo: aa-proxy-Config-Export, Schlüssel, Tokens, Gerätedumps (fs0.bin), Persistenz-Datenbanken, Full-Backups, Logs mit persönlichen Daten.
- Logs mit persönlichen Daten, Gerätedumps und Persistenz-DBs bleiben privat.

Die folgenden Abschnitte stammen aus dem alten Repo und gelten weiter, insbesondere die **AP-Protection-Regel**.

---

# Projektregeln – Delphi MIB2 AppConnect

Stand 29.11.2026; aktualisierte Eigentümerprioritäten.

## Reihenfolge

1. AppConnect, AndroidAuto, CarPlay, direkte/transitive Bibliotheken und relevante HMI-Consumer systematisch inventarisieren, dekompilieren und vollständig dokumentieren.
2. Rekonstruierbare Bibliotheken mit passendem QNX-ARM-SDK/ABI reproduzierbar kompilieren, sobald tatsächlich buildfähiger Quelltext und Abhängigkeiten vorliegen. Dekompilierung ist nicht Kompilierung.
3. Gewünschte und geeignete fehlende Funktionen für AA und CP entwickeln. Erstes Feature: Autostart, unter Nutzung des normalen OEM-Session- und HMI-Fokuspfads.
4. Erst danach weitere Performanceoptimierung; vorhandene 60-FPS-Mods als Baseline erhalten.

Verbindliche Meilensteine: docs/ROADMAP.md. Funktionskatalog: docs/CAPABILITIES.md.

## Evidenz und Arbeitsweise

- Originaldateien und Firmwareversion per SHA-256 identifizieren. Alle Pfade, Adressen, Abhängigkeiten, Funktionsabdeckung, Fehler, Annahmen und Grenzen dokumentieren. Unbekannte bzw. externe Funktionen nicht als dekompiliert zählen.
- Exporte für alle erkannten Funktionen; statische Analyse und Semantik getrennt. Ghidra-Pseudocode ist kein wiederhergestellter Originalquelltext und nicht ohne weiteres kompilierbar.
- Keine OEM-Programme ausführen; keine unbekannten Images mounten oder ungeprüft extrahieren. Gerätedumps und Persistenz-DBs nicht öffentlich veröffentlichen. Keine Veränderung der Original-Images. Firmware-Referenzrepos nicht in main verändern.
- Änderungen nachvollziehbar, reproduzierbar, mit versionierten Patches und Hosttests. Keine unbelegten Behauptungen über Hardwaretests, Protokollfunktionen oder FPS.
- AP Protection ist laut Eigentümer keine Entwicklungspriorität mehr; alte P0-Audits sind historische Befunde. Schutzmechanismen, Signaturen, Hashlisten, Watchdog, Bootloader und Fahrzeugzustände nicht deaktivieren oder manipulieren.
- **AP-Protection-Regel (Eigentümer 30.11.2026, gilt für jeden Patch, Installer und jedes SD-Image):** Der VIP prüft zur Laufzeit CRC32-Prüfsummen über 11 feste Dateien und schickt das Radio bei Abweichung in den EMB ([Details](docs/analysis/ap-protection-ausloeser.md)). Diese Pfade nie ändern, überlagern, per `ln -sP`/Union-Mount umbiegen oder ersetzen: `/etc/rc` (`/ffs/etc/rc`), `/etc/procman_core.cfg`, `/ffs/sbin/InstallationManager`, `/ffs/sbin/APUpdate`, `/ifs2/SWaP`, `/proc/boot/SystemManager`, `/extbin/apps/GEM/OnlineCoreServices.esd`, `/extbin/apps/GEM/OnlineServices.esd`, `/extbin/apps/hmi/HMI/runHMI.sh`. Nie anlegen: `/extbin/apps/bin/AudioManager`, `/proc/boot/ConsoleManager`. Jeder PR mit Systemänderung nennt die berührten Pfade und bestätigt, dass keiner davon betroffen ist. Der Komponentenschutz (CP) ist ein getrennter Mechanismus; ein abgeschalteter CP hebt diese Regel nicht auf.
- OEM-Consent, Geräteauswahl, Kamera/PDC, priorisierte Anzeigen, manuelles Verlassen, Fahrzustands-/Ablenkungsregeln, Authentisierung, Audio-/Video-Fokus und Fahrzeugfunktionen erhalten. Keine direkte Geräteaktion; Hardwaretests ausschließlich durch Eigentümer auf isoliertem Prüfstand nach Backup/Recovery-Prüfung. Keine automatischen Neustarts.
- Dev-Identitätsvarianten nur am isolierten Prüfstand; keine Behauptung, dass alle Telefon-Sicherheitsregeln gleich bleiben.
- Historische RC1–RC5 Installer und Forschung nicht löschen; im Archivindex kennzeichnen. Keine früheren Installer als neue Freigabe behandeln.
