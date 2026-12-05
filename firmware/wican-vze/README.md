# VZE-Kamera-Emulator für den WiCAN Pro

Modul für die offene WiCAN-Firmware (https://github.com/meatpiHQ/wican-fw, GPL-3.0, Zweig `wican-pro`,
Basis-Commit e66db4c vom 28.11.2026). Der WiCAN Pro steckt in der OBD-Buchse und spielt dem Kombi die Frontkamera
(LSG 0x21) vor – ab Zündung, ohne Handy. Das Handy (AppConnect+) schickt nur das Tempo.

Dateien:
- `vze_cam.c`, `vze_cam.h` – BAP-Kamera (Handshake, GetAll [Fkt][Länge][Daten], RoadSigns 120 Byte, Heartbeat 1 s,
  Schild alle 6 s und bei Änderung, Pause nach 30 s ohne Kombi). Daten wie AppConnect+ 1.0.23 (am Auto bestätigt).
- `wican-pro-vze.patch` – Einbindung in `main/main.c` (Empfang → `vze_cam_on_rx`, Init, Textbefehl `VZE <km/h>`
  über BLE/WLAN) und `main/CMakeLists.txt`.

Bauen (ESP-IDF 5.5, wie wican-fw):
```
git clone -b wican-pro https://github.com/meatpiHQ/wican-fw && cd wican-fw
cp <hier>/vze_cam.[ch] main/ && git apply <hier>/wican-pro-vze.patch
# CMakeLists.txt (Wurzel): set(HARDWARE_VER ${WICAN_PRO}) aktivieren
idf.py set-target esp32s3 && idf.py build
```
Aufspielen per OTA in der WiCAN-Weboberfläche; zurück jederzeit mit der Original-Firmware (OTA oder USB).

Einstellungen im WiCAN: Protokoll **RealDash** (aktiviert den CAN-Controller beim Start), CAN 500 kbit/s, nicht
„silent“. Gateway-Regeln 0/1 müssen gesetzt sein (sind es seit 03.12.2026).

Status: noch nicht übersetzt und nicht am Gerät getestet (Gerät bestellt 04.12.2026).
