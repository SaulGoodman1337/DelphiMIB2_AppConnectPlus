# RC1 — P0 HOLD / AP Protection

**NICHT INSTALLIEREN. AP Protection darf niemals ausgelöst werden.** Siehe [AGENTS.md](../../../AGENTS.md). Alle Geräte-Schreiboperationen wurden aus der aktuellen installer.sh entfernt. Install und rollback geben unmittelbar P0_HOLD zurück. Auch --confirm-recovery ist keine Freigabe. Check ist reine Inventarisierung, keine Installationsfreigabe. Die früher heruntergeladenen ZIPs enthalten noch den alten Installer und sind nicht verwendbar.

OEM hashes.txt enthält AndroidAuto und CarPlay. PackageUpdate enthält Referenzen auf hashes.txt und Pre-/Post-Checksum-Validierung; STDF enthält EMB-Recovery-Meldungen. Eine Prüfung der beiden Binaries durch AP Protection beim normalen Boot und die konkrete EMB-Umschaltbedingung sind noch nicht nachgewiesen. Die rohe SHA-1 von AndroidAuto stimmt mit der OEM-CheckSum überein; die rohe SHA-1 von CarPlay stimmt mit keinem der zwei hinterlegten Werte überein.

Die historischen Linux-Mock-Tests und die bytegenauen Rückwandlungen des RC1-Kandidaten sind keine AP-Protection-Freigabe. Die ursprüngliche Installationsanleitung ist zurückgezogen. Keine Änderung von OEM-Dateien, Hashlisten, Signaturen, Schutzmechanismen oder Boot-/Recovery-Verhalten. Keine experimentellen Neustarts mit modifizierter Firmware.

## Zulässige Arbeiten

Offline-Analyse, lokale Kandidaten, dokumentierte lesende Inventarisierung und SDK-Beschaffung. Bei bereits verändertem Gerät keine automatisierte Rücksicherung und keinen Neustart auf Verdacht; Zustand und unabhängigen Recovery-Zugang zuerst klären.

Die Original- und Patchdateien im alten ZIP sind nur noch Offline-Referenz. Das ZIP wurde nicht in GitHub übertragen. Keine Geräteinstallation ohne separate dokumentierte Freigabe nach Nachweis der OEM-Integritätskompatibilität und unabhängiger Recovery.
