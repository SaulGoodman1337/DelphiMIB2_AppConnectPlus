/*
 * WeAct CAN485 DevBoard V1 (ESP32-D0WD-V3), Pinbelegung laut Zephyr-Boarddoku "weact/can485dbv1":
 *   CAN (TWAI)  TX GPIO27, RX GPIO26, Transceiver CA-IS2062A (isoliert, kein Standby-Pin)
 *   SD (SPI)    CS GPIO13, SCK GPIO14, MOSI GPIO15, MISO GPIO2
 *   Spannung    ADC1 CH0 = GPIO36, Teiler 1:12
 *   WS2812      GPIO4 (ungenutzt), Taster BOOT GPIO0, USB-UART CH343P (GPIO1/3)
 */
#pragma once
#include <stdbool.h>
#include <stdint.h>
#include "esp_err.h"

#define PIN_CAN_TX   27
#define PIN_CAN_RX   26
#define PIN_SD_CS    13
#define PIN_SD_SCK   14
#define PIN_SD_MOSI  15
#define PIN_SD_MISO  2
#define PIN_BOOT     0

void board_init(void);                 /* NVS, ADC, SD, TWAI */
esp_err_t board_can_start(void);
void board_can_stop(void);
esp_err_t board_can_tx(uint32_t id, const uint8_t *d, uint8_t n);
bool board_can_dead(void);             /* error passive / bus off: niemand quittiert */
void board_can_recover(void);
float board_voltage(void);             /* Bordspannung in V, <0 wenn unbekannt */
bool board_sd_ok(void);
void board_log_write(const char *buf, int n);   /* an vze.log anhaengen */
/* Leichtschlaf bis CAN-Aktivitaet (RX low), danach Neustart. Kehrt nicht zurueck. */
void board_sleep_until_can(void);
