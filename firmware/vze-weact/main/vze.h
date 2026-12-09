/* VZE-Kamera-Responder am CAN (TWAI) - siehe vze.c */
#pragma once
#include <stdbool.h>
#include <stdint.h>
#include <stddef.h>

void vze_start(void);
/* true, sobald der TWAI-Treiber laeuft (Bedingung fuer die OTA-Bestaetigung) */
bool vze_can_ok(void);
/* Zeit seit dem letzten empfangenen CAN-Frame in ms (UINT32_MAX = noch nie) */
uint32_t vze_rx_idle_ms(void);
/* Leichtschlaf vorbereiten: CAN aus */
void vze_stop_can(void);
/* Status als JSON */
int vze_json(char *out, int n);
/* Schild sofort neu senden (nach Einstellungsaenderung) */
void vze_sign_changed(void);
/* Manuelles Schild fuer Versuche: Typ/Wert/Zusatz, bis zum naechsten Neustart oder Typ 255 = aus */
void vze_manual_sign(uint8_t type, uint8_t val, uint8_t extra);
