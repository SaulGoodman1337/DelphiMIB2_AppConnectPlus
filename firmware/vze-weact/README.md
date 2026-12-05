# VZE-Kamera auf dem WeAct CAN485 (Kombi-CAN)

ESP-IDF-6.0.2-Projekt für das WeAct CAN485 DevBoard V1 (ESP32, isolierter Transceiver CA-IS2062A, 5–36 V). Das Board
hängt direkt am Kombi-CAN und spielt dem Kombi eine VZE-Frontkamera vor (BAP LSG 0x21). Die Gateway-Regeln 0/1 sind
dafür nicht nötig. **Nie gleichzeitig mit dem WiCAN antworten lassen** (dort `VZE OFF`).

Bauen: `idf.py set-target esp32 && idf.py build` (oder Pipeline `.github/workflows/fw-vze-weact.yml`, Releases `fw-vze-weact-*`).

Anschluss: 12 V und Masse an die Versorgungsklemme, CAN-H/CAN-L an die CAN-Klemme, **120-Ω-Abschluss offen lassen**.
Befehle per BLE (Gerät „VZE-Kamera“, Dienst FFF0, schreiben FFF2, Antwort-Notify FFF1, gleich wie WiCAN):
`VZE <km/h>`, `VZE ?`, `VZE ON|OFF`, `VZE TTL <min>`. Log `vze.log` auf der microSD.

Verhalten: online ab der ersten Kombi-Anfrage; offline nach 2 s ohne fremden Frame oder ohne Quittung (dann wird
nichts gesendet). Nach 30 s Busruhe Leichtschlaf, Wecken über RX-Low bei Busaktivität, dann Neustart.
Doku und Befunde: Repo `Mib2DelphiAppconnect60fpsmod`, `docs/analysis/vze-weact-kombi-can.md`.
