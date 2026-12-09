/*
 * WeAct CAN485 DevBoard V1 (ESP32-D0WD-V3, CH343P, CA-IS2062A isoliert, 5-36 V).
 * Pins laut Boarddoku (Zephyr weact/can485dbv1), am Board zu bestaetigen:
 *   CAN TX GPIO27, RX GPIO26 (Transceiver ohne Standby-Pin)
 *   microSD (SPI): CS 13, SCK 14, MOSI 15, MISO 2
 *   Bordspannung: ADC1 Kanal 0 = GPIO36, Teiler 1:12
 *   Taster BOOT GPIO0
 */
#pragma once
#include <stdbool.h>
#include <stdint.h>

#define PIN_CAN_TX 27
#define PIN_CAN_RX 26
#define PIN_SD_CS 13
#define PIN_SD_SCK 14
#define PIN_SD_MOSI 15
#define PIN_SD_MISO 2
#define PIN_BTN 0

#define SD_MOUNT "/sd"
#define SD_LOG SD_MOUNT "/vze.log"
#define SD_LOG_OLD SD_MOUNT "/vze_old.log"

void board_init(void);
bool board_sd_ok(void);
/* Bordspannung in mV (0 = nicht messbar) */
uint32_t board_volt_mv(void);
/* true, solange BOOT gedrueckt ist */
bool board_btn(void);
