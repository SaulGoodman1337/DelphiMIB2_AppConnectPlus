# Regeln und Sicherheit

Vollständig in [`AGENTS.md`](AGENTS.md). Kurz:
- **AP-Schutz nie auslösen:** die in `AGENTS.md` genannten geschützten Pfade nie ändern oder überlagern; `/extbin/apps/bin/AudioManager` und `/proc/boot/ConsoleManager` nie anlegen. Sicher sind AndroidAuto, CarPlay, `iv`, `starter` und `/ramdisk`.
- Neue Funktionen sind im Gesamttest standardmäßig an und im GEM-Menü schaltbar; Logs gehen direkt auf die SD-Karte.
- Diagnose und Hardwarezugriffe sind nur lesend (Backup, Chip-ID, DCAN, OBD-Lesedienste).
- Nie in dieses Repo: Logs mit persönlichen Daten, Gerätedumps, Persistenz-Datenbanken, Secrets (aa-proxy-Export, Schlüssel, Tokens).
- Änderungen gehen als normale Commits auf `main`; SD-Paket und APK entstehen nur über Actions.
