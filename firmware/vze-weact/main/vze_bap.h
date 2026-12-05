/*
 * VZE-Kamera (BAP LSG 0x21) direkt am Kombi-CAN, Kern aus der WiCAN-Pro-Firmware
 * (SaulGoodman1337/wican-fw, main/vze_cam.c), angepasst an den Kombi-CAN:
 * Dort laeuft im Wachzustand staendig Verkehr, das ersetzt Nachlauf-Timer und Motorerkennung.
 */
#pragma once
#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

void vze_init(void);
/* jeden empfangenen Frame melden (auch fremde: zaehlt als Busaktivitaet) */
void vze_on_rx(uint32_t id, bool extd, const uint8_t *d, uint8_t n);
void vze_set_speed(uint8_t kmh);
bool vze_online(void);
/* Zeit seit dem letzten empfangenen Frame in ms */
uint32_t vze_bus_idle_ms(void);
/* Textbefehl "VZE ..." wie beim WiCAN; Antwort mit \r\n */
bool vze_command(const uint8_t *line, int len, char *reply, size_t reply_len);
void vze_log(const char *fmt, ...) __attribute__((format(printf, 1, 2)));
void vze_log_flush(void);
