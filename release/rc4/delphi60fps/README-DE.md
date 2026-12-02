# RC4 – SD/Telnet-Installer-Kandidat (Delphi 08xx)

**Nur isolierter Prüfstand. P0 AP Protection / EMB weiterhin offen. Keine Installationsfreigabe.** RC3 funktionierte laut Eigentümer nach Radio-Neustart. RC4 mit Desktop-Headunit-Kennung wurde noch nicht am Radio geprüft. Die lokale Fahrzustandslogik bleibt unverändert; eine veränderte Sicherheitsentscheidung des Smartphones ist nicht ausgeschlossen. Nicht in einem Fahrzeug nutzen. Die Alternative RC3-4Credits behält die OEM-Identifikation und untersucht separat die WLAN-ACK-Laufzeit.

## Dateien und Rückweg

Den Inhalt des Ordners `delphi60fps` auf die bestehende SD-Struktur übernehmen. **Vorhandene AndroidAuto.backup unbedingt behalten, nicht den alten Ordner komplett löschen.** Die Datei wird vorausgesetzt und nie überschrieben. Vor jeder Freigabe Live-Binary, Backup und Kandidat am PC gegen das Manifest prüfen; auf diesem Delphi fehlen cmp und cksum. Der Installer meldet den fehlenden Vergleich. Kein automatischer Neustart, keine Remounts und keine Änderung von OEM-Hashlisten. Installation ausschließlich nach geklärter P0-Freigabe, vollständigem Backup und unabhängig bestätigter Recovery. Ein erfolgreicher Dateiaustausch ist keine Boot-Freigabe.

Historischer Aufrufaufbau für einen später freigegebenen isolierten Prüfstand: `ksh /sdc1/delphi60fps/install.sh aa` (RC4) oder `ksh /sdc1/delphi60fps/install.sh aa4` (OEM-Kennung, 4 Credits). Rückweg: `ksh /sdc1/delphi60fps/uninstall.sh rc3` zur bisherigen RC3; `ksh /sdc1/delphi60fps/uninstall.sh aa` zur OEM-Sicherung. SD2: /sdc2. Kein Neustart bei Fehler. P0 und tatsächliche Schutzkompatibilität sind nicht nachgewiesen. Bestehende Geräte nicht auf Verdacht neu starten.

Nur lokale Host-Tests; QNX-Laufzeit und physische FPS nicht verifiziert. Die Identitätsänderung ist keine Garantie für Developer-Erkennung oder 60 FPS über AAWireless. Kein Sicherheits- oder Fahrzeugdatenpatch enthalten.
