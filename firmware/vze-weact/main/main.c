/*
 * VZE-Kamera-Responder fuer das WeAct CAN485 DevBoard V1 - Einstieg.
 * Ablauf: NVS, Einstellungen, Log, Board (SD, ADC, Taster), CAN-Responder (vze.c), WLAN/Web (web.c).
 * Hauptschleife: OTA-Bestaetigung, Log auf SD, Taster (5 s = WLAN-Standardwerte), WLAN-Zeitfenster,
 * Leichtschlaf bei Versorgung ueber Klemme 30.
 */
#include <stdio.h>
#include <string.h>
#include "freertos/FreeRTOS.h"
#include "freertos/task.h"
#include "nvs_flash.h"
#include "esp_ota_ops.h"
#include "esp_app_desc.h"
#include "esp_system.h"
#include "esp_sleep.h"
#include "esp_timer.h"
#include "driver/gpio.h"
#include "cfg.h"
#include "vlog.h"
#include "board.h"
#include "vze.h"
#include "web.h"

#define VERIFY_AFTER_S 30
#define SLEEP_QUIET_MS 30000
#define WIFI_BOOT_WINDOW_S (15 * 60)

static void light_sleep(void)
{
    vlog("Bus seit %d s still, Versorgung Kl.30 -> Leichtschlaf, Wecken ueber CAN-RX", SLEEP_QUIET_MS / 1000);
    vlog_flush();
    web_stop();
    vze_stop_can();
    gpio_reset_pin(PIN_CAN_RX);
    gpio_set_direction(PIN_CAN_RX, GPIO_MODE_INPUT);
    if (gpio_get_level(PIN_CAN_RX) == 0) {
        vlog("RX low (Bus dominant oder Transceiver ohne Versorgung) -> kein Schlaf, Neustart");
        vlog_flush();
        esp_restart();
    }
    gpio_wakeup_enable(PIN_CAN_RX, GPIO_INTR_LOW_LEVEL);
    esp_sleep_enable_gpio_wakeup();
    esp_light_sleep_start();
    esp_restart();          /* sauberer Neustart: CAN und WLAN frisch, erste Kombi-Anfrage kommt erneut */
}

void app_main(void)
{
    esp_err_t e = nvs_flash_init();
    if (e == ESP_ERR_NVS_NO_FREE_PAGES || e == ESP_ERR_NVS_NEW_VERSION_FOUND) {
        nvs_flash_erase();
        nvs_flash_init();
    }
    cfg_load();
    vlog_init();
    board_init();

    const esp_app_desc_t *d = esp_app_get_description();
    const esp_partition_t *run = esp_ota_get_running_partition();
    esp_ota_img_states_t st = ESP_OTA_IMG_UNDEFINED;
    esp_ota_get_state_partition(run, &st);
    bool pending = st == ESP_OTA_IMG_PENDING_VERIFY;
    vlog("==== Start %s %s, Partition %s%s, Reset-Grund %d, Spannung %lu mV, SD %s",
         d->project_name, d->version, run->label, pending ? " (neu, wird geprueft)" : "",
         (int)esp_reset_reason(), (unsigned long)board_volt_mv(), board_sd_ok() ? "ok" : "fehlt");

    vze_start();
    if (g_cfg.wifi != WIFI_OFF) web_start();

    int btn_ms = 0;
    int64_t last_flush = 0;
    for (;;) {
        vTaskDelay(pdMS_TO_TICKS(100));
        int64_t up_s = esp_timer_get_time() / 1000000;

        if (pending && up_s >= VERIFY_AFTER_S) {
            if (vze_can_ok()) {
                esp_ota_mark_app_valid_cancel_rollback();
                vlog("neue Firmware %s bestaetigt (30 s Lauf, CAN ok)", d->version);
                pending = false;
            } else if (up_s >= VERIFY_AFTER_S * 2) {
                vlog("neue Firmware: CAN laeuft nicht -> zurueck auf die vorige");
                vlog_flush();
                esp_ota_mark_app_invalid_rollback_and_reboot();
            }
        }

        if (esp_timer_get_time() / 1000 - last_flush > 10000) {
            last_flush = esp_timer_get_time() / 1000;
            vlog_flush();
        }

        if (board_btn()) {
            btn_ms += 100;
            if (btn_ms == 5000) {
                cfg_t def;
                cfg_defaults(&def);
                strcpy(g_cfg.ssid, def.ssid);
                strcpy(g_cfg.pass, def.pass);
                g_cfg.wifi = WIFI_ALWAYS;
                cfg_save();
                vlog("BOOT 5 s gehalten: WLAN auf Standard (%s / %s), Neustart", def.ssid, def.pass);
                vlog_flush();
                esp_restart();
            }
        } else btn_ms = 0;

        if (g_cfg.wifi == WIFI_BOOT15 && web_running() && up_s > WIFI_BOOT_WINDOW_S &&
            web_clients() == 0 && !web_ota_busy())
            web_stop();

        if (g_cfg.pwr == PWR_KL30 && up_s > 60 && vze_rx_idle_ms() > SLEEP_QUIET_MS &&
            web_clients() == 0 && !web_ota_busy() && !pending)
            light_sleep();
    }
}
