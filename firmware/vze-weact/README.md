# vze-weact – VZE-Kamera-Responder für das WeAct CAN485

Spielt am Golf 7 (Kombi mit VZE-Codierung) die Verkehrszeichenkamera (BAP LSG 0x21): beantwortet die Kombi-Anfragen
sofort, damit „Dynamic Road Sign Display“ nicht kommt, meldet als Platzhalter „kein Schild“ und schweigt, solange die
App über MX+ echte Schilddaten sendet. Doku: `reverse-engineering/docs/kombi-vze-mfa/vze-weact-responder.md`.

| Datei | Inhalt |
|---|---|
| `main/bap.c` | BAP-Rahmen, Antworten, GetAll (reine Logik, Hosttest `test/test_bap.c`) |
| `main/vze.c` | CAN/TWAI, Responder, Vorrang für App-Daten, Bus-Schlaf, Testmodus |
| `main/web.c` | WLAN-AP, Weboberfläche, HTTP-API, OTA, Rollback |
| `main/cfg.c` | Einstellungen im NVS |
| `main/board.c` | Pins, microSD, Bordspannung, BOOT-Taster |
| `partitions.csv` | ota_0/ota_1 für Update mit Rollback |

Gebaut wird nur in GitHub Actions (`fw-vze-weact.yml`, ESP-IDF 6.0.2). Release `fw-vze-weact-<Datum>-<sha>` nur von main.

- Erstes Flashen per USB-C: `*-komplett-0x0.bin` an 0x0 (esptool-js im Browser oder `esptool --chip esp32 write-flash 0x0 …`).
- Danach im eingebauten Zustand: WLAN `VZE-Kamera-XXXX` / `golf7vze`, `http://192.168.4.1/`, `*-app-0x10000.bin` hochladen,
  oder AppConnect+ > Werkzeuge > VZE-Modul.
- Einbau: 120-Ω-Schalter OFF, Versorgung Klemme 15.
