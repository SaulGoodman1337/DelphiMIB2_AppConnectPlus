# Releases

| Tag-Präfix | Inhalt |
|---|---|
| `sd-<name>-<datum>` | SD-Karten-Paket als `.zip` im Kartenformat. Der Release-Text enthält `Kanal: stabil` oder `Kanal: test`. Die App listet alle `sd-*`, neueste zuerst |
| `app-v<version>` | APK. Die App aktualisiert sich darüber selbst |
| `app-dev` | Vorab-Release der Entwicklungsstände (Pre-release) |

Ein neues SD-Paket entsteht über Actions → `build-sd` → Run workflow (Tag, z. B. `sd-gesamttest-rc59-20261206`, und Kanal). Im Repo liegen keine Release-Dateien.

`build-sd` hängt an `VERSION.txt` der Karte die Zeile `Release: <tag>` an (erste Zeile bleibt der Freitext). Daran erkennt die App beim Tunnel-Aufbau, ob ein neueres SD-Image vorliegt. Deshalb muss jeder SD-Tag mit dem Datum `yyyyMMdd` enden.

---
