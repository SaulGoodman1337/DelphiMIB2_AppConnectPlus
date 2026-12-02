# MIB2 Delphi 08xx – 60 FPS RC1 (Prüfstand)

**Binärkandidaten fertig, Installation nicht freigegeben.** Kein SWDL-Update, keine SD-Autorun-Datei, kein Flash-Installer. Nicht auf ein fahrendes Fahrzeug anwenden. Nur exakt die Originalversion aus EXTBIN_APPS.bin (SHA-256 im Manifest). Die tatsächliche Laufzeitversion ist noch nicht geprüft.

## Inhalt
- `test-60fps/AndroidAuto.candidate` und `CarPlay.candidate`: je exakt ein geändertes Byte; 60 FPS Anmeldung, AA maxUnacked bleibt 4. Keine Änderungen an MCP, Screen, Prioritäten oder Sicherheitsfunktionen.
- `rollback/*.original`: unveränderte OEM-Dateien aus deiner hochgeladenen Firmware, nicht vom laufenden Gerät. Vollständige Prüfsummen in manifest.json. Vor einem realen Test müssen die auf dem Gerät vorhandenen Originale separat gesichert und verglichen werden.
- `build_bench_bundle.py`: lokaler Generator und ZIP-Prüfer. Keine Geräteverbindung.
- `preflight.sh`: ausschließlich lesende Bestandsaufnahme; optional vom Eigentümer im vorhandenen lokalen Wartungszugang ausführen. Kein Autorun. Die Ausgabe enthält Mounts und Prozessnamen; vor Weitergabe private Angaben prüfen.

## Reihenfolge
1. ZIP lokal speichern und nicht als Update auf SD flashen. Prüfen: `python build_bench_bundle.py verify <Pfad-zur-ZIP>` (Python 3).
2. Stehendes Fahrzeug/Prüfstand mit stabiler Stromversorgung. Vor jeder Änderung unabhängige Recovery-Möglichkeit sowie vollständige, geprüfte Gerätebackups sicherstellen. Telnet allein kann bei einem Startfehler ausfallen. Live-Originale sichern und SHA-256 mit Manifest abgleichen. Keine unbekannte Version patchen.
3. Lesende Bestandsaufnahme: `preflight.sh` in vorhandener QNX-Wartungsshell manuell ausführen bzw. Inhalt als Befehle eingeben. Keine zusätzlichen Dienste starten. Falls sha256sum fehlt, Originaldateien über den vorhandenen autorisierten Zugang auf den PC kopieren und dort prüfen.
4. Erst eine bestätigte temporäre Start-/Overlay-Möglichkeit mit Rückweg festlegen. Diese ist derzeit nicht nachgewiesen; keine zweite Instanz starten, keine procman-Konfiguration oder OEM-Dateien ersetzen, nicht remounten. Dieses Paket installiert absichtlich nichts.
5. OEM 30 FPS messen. Dann AA und CP einzeln testen, AA-Credits 4 belassen. Bildrate bei Bewegung, Frame-Pacing, Audio-Synchronität, Decoderfehler, Temperatur, OEM-Anzeigen und Rückkehr zur Originaloberfläche prüfen. Bei Fehler abbrechen, nicht fahren.

## Rückweg
- Lokal geprüft: beide Kandidaten lassen sich exakt auf die Originaldatei zurückführen; die OEM-Kopien sind bereits enthalten. Dies beweist nur Dateireversibilität, keine Wiederherstellung eines abgestürzten Radios.
- Bei einer zukünftig verifizierten rein temporären Testmethode: Testmechanismus deaktivieren/entfernen und den dokumentierten OEM-Start wiederherstellen. Erst nach geprüfter Recovery-Route testen. Neustart allein ist derzeit kein nachgewiesener Rückweg.
- Falls OEM-Dateien unerwartet verändert wurden, keine blinden Kopier-, Flash- oder Remount-Befehle ausführen. Die gesicherten Live-Originale, Metadaten und den unabhängig bestätigten Recovery-Weg verwenden. Keine automatische Rücksicherung im Paket.

Profiler und Zero-Copy bleiben getrennt. QNX-SDK und passende Screen-Header fehlen weiterhin; keine ARM/QNX-Laufzeitprüfung durchgeführt.
