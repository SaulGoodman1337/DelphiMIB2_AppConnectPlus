/*
 * VZE-Kamera-Emulator auf dem WeAct CAN485 (ESP32) direkt am Kombi-CAN eines Golf 7 (MQB).
 * Spielt dem Kombi 5G1 920 757 A eine Frontkamera mit Verkehrszeichenerkennung vor (BAP LSG 0x21).
 * Tempo kommt per BLE von AppConnect+ ("VZE <km/h>"). Log: vze.log auf der microSD.
 * Schlaf: 30 s ohne Busverkehr -> Leichtschlaf, Wecken bei CAN-Aktivitaet (RX low) -> Neustart.
 * Doku: Repo SaulGoodman1337/Mib2DelphiAppconnect60fpsmod, docs/analysis/vze-weact-kombi-can.md
 */
#include "freertos/FreeRTOS.h"
#include "freertos/task.h"
#include "driver/twai.h"
#include "esp_log.h"
#include "esp_timer.h"
#include "board.h"
#include "vze_bap.h"
#include "ble_cmd.h"

#define SLEEP_AFTER_QUIET_MS 30000

static void rx_task(void *arg)
{
    twai_message_t m;
    for (;;) {
        if (twai_receive(&m, pdMS_TO_TICKS(100)) == ESP_OK)
            vze_on_rx(m.identifier, m.extd, m.data, m.data_length_code);
    }
}

void app_main(void)
{
    board_init();
    vze_init();
    ble_cmd_init();
    xTaskCreate(rx_task, "can_rx", 4096, NULL, 7, NULL);

    int64_t last_flush = 0;
    for (;;) {
        vTaskDelay(pdMS_TO_TICKS(500));
        int64_t now = esp_timer_get_time();
        if (now - last_flush > 10000000LL) { vze_log_flush(); last_flush = now; }
        if (!vze_online() && !ble_cmd_connected() && vze_bus_idle_ms() > SLEEP_AFTER_QUIET_MS) {
            vze_log("Bus %lu s still -> Schlaf bis CAN-Aktivitaet, U=%.1f V",
                    (unsigned long)(vze_bus_idle_ms() / 1000), board_voltage());
            vze_log_flush();
            board_sleep_until_can();
        }
    }
}
