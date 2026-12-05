/*
 * VZE-Kamera-Emulator für WiCAN (GPL-3.0, wie wican-fw).
 * Spielt gegenüber dem Kombi (Golf 7, LSG 0x21) die Frontkamera 5Q0 980 653:
 * BAP-Handshake + Verkehrszeichen (RoadSigns, Fkt 0x10). Daten am Fahrzeug
 * bestätigt mit AppConnect+ 1.0.23 (04.12.2026), siehe
 * Mib2DelphiAppconnect60fpsmod docs/analysis/gateway-nachladbares-routing.md.
 */
#pragma once
#include <stdint.h>
#include "driver/twai.h"

void vze_cam_init(void);
/* aus der CAN-Empfangsschleife für jeden Frame aufrufen (billig, nicht blockierend) */
void vze_cam_on_rx(const twai_message_t *msg);
/* km/h (5..250), 0 = kein Schild */
void vze_cam_set_speed(uint8_t kmh);
uint8_t vze_cam_get_speed(void);
