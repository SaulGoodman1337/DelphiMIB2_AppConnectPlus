#pragma once
#include <stdbool.h>
/* BLE-Peripheral "VZE-Kamera": Dienst 0xFFF0, Schreiben 0xFFF2, Antwort per Notify 0xFFF1
 * (gleiche UUIDs wie der WiCAN, damit die App beide Geraete gleich anspricht). */
void ble_cmd_init(void);
bool ble_cmd_connected(void);
