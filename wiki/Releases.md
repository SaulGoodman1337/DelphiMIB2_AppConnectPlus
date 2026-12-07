# Releases

| Tag-Präfix | Inhalt |
|---|---|
| `sd-<n>-<datum>` | SD-Karten-Paket **SD-<n>** als `.zip` im Kartenformat (z. B. `sd-64-20261207`). Der Release-Text enthält `Kanal:`, `Paket:` und `AA-Variante:`. Die App listet alle `sd-*`, neueste zuerst. Ältere Tags `sd-gesamttest-rc<n>-<datum>` zählen als Paket SD-<n> |
| `app-v<version>` | APK. Die App aktualisiert sich darüber selbst |
| `app-dev` | Vorab-Release der Entwicklungsstände (Pre-release) |

Ein neues SD-Paket entsteht über Actions → `build-sd` → Run workflow (Eingaben `nummer`, leer = nächste freie Paketnummer, und `kanal`). Tag und Titel bildet der Workflow selbst: Tag `sd-<n>-<yyyyMMdd>`, Titel `SD-<n> (<datum>, <kanal>, AA <variante>)`. Im Repo liegen keine Release-Dateien.

## Zwei getrennte Zählungen (seit 07.12.2026)

| Kürzel | Bedeutung | Beispiel | Wo sichtbar |
|---|---|---|---|
| `SD-<n>` | **Paketstand**: ein gebautes SD-Karten-Paket (Release) | `SD-64` | `VERSION.txt` (`Paket:`), boot.log-Startzeile, GEM-Status „Paketstand“, App „Karte“ |
| `RC<n>-AA..` | **AA-Variante**: das AndroidAuto-Binary, das auf dem Radio läuft (eigene Zählung der RC-Linie) | `RC58-AA7C` | `VERSION.txt` (`AA-Variante:`), boot.log „laufende AA-Variante“, GEM-Status „AA-Variante“, App „Karte“ |

Ein Paket enthält meist mehrere AA-Varianten (Standard plus Rückfall). Das Kürzel „rc“ gehört allein der AA-Variante. Anlass: Paket `sd-gesamttest-rc63-20261206` zeigte im Radio nur „laufende Variante: RC58-AA7C“, das sah wie ein falsches Paket aus.

`build-sd` schreibt an den Anfang von `VERSION.txt` die Zeilen

```
Paketstand SD-64 vom 07.12.2026 (Kanal test), AA-Standardvariante RC58-AA7C
Paket: SD-64
AA-Variante: RC58-AA7C
Release: sd-64-20261207
```

danach folgt die Inhaltszeile aus `sd-karte/VERSION.txt`. Die App vergleicht `Release:` mit dem neuesten `sd-…`-Release (zuerst Liste, sonst Paketnummer, sonst Datum). Deshalb endet jeder SD-Tag mit `yyyyMMdd`.

---
