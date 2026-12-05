#include "board.h"
#include <stdio.h>
#include <string.h>
#include <sys/stat.h>
#include "freertos/FreeRTOS.h"
#include "freertos/task.h"
#include "driver/twai.h"
#include "driver/gpio.h"
#include "esp_adc/adc_oneshot.h"
#include "esp_adc/adc_cali.h"
#include "esp_adc/adc_cali_scheme.h"
#include "esp_vfs_fat.h"
#include "sdmmc_cmd.h"
#include "driver/sdspi_host.h"
#include "esp_sleep.h"
#include "esp_system.h"
#include "esp_log.h"
#include "nvs_flash.h"
#include "esp_bt.h"

#define TAG "board"
#define SD_MOUNT "/sd"
#define LOG_PATH SD_MOUNT "/vze.log"
#define LOG_OLD  SD_MOUNT "/vze_old.log"
#define LOG_MAX  (1024 * 1024)

static adc_oneshot_unit_handle_t adc;
static adc_cali_handle_t cali;
static bool cali_ok = false;
static bool sd_ok = false;
static bool can_on = false;

static void adc_init(void)
{
    adc_oneshot_unit_init_cfg_t u = { .unit_id = ADC_UNIT_1 };
    if (adc_oneshot_new_unit(&u, &adc) != ESP_OK) { adc = NULL; return; }
    adc_oneshot_chan_cfg_t c = { .atten = ADC_ATTEN_DB_12, .bitwidth = ADC_BITWIDTH_DEFAULT };
    adc_oneshot_config_channel(adc, ADC_CHANNEL_0, &c);
#if ADC_CALI_SCHEME_LINE_FITTING_SUPPORTED
    adc_cali_line_fitting_config_t lc = { .unit_id = ADC_UNIT_1, .atten = ADC_ATTEN_DB_12,
                                          .bitwidth = ADC_BITWIDTH_DEFAULT };
    cali_ok = adc_cali_create_scheme_line_fitting(&lc, &cali) == ESP_OK;
#endif
}

float board_voltage(void)
{
    if (!adc) return -1;
    int raw = 0, mv = 0;
    if (adc_oneshot_read(adc, ADC_CHANNEL_0, &raw) != ESP_OK) return -1;
    if (cali_ok) adc_cali_raw_to_voltage(cali, raw, &mv);
    else mv = raw * 3100 / 4095;
    return mv * 12.0f / 1000.0f;
}

static void sd_init(void)
{
    sdmmc_host_t host = SDSPI_HOST_DEFAULT();
    spi_bus_config_t bus = {
        .mosi_io_num = PIN_SD_MOSI, .miso_io_num = PIN_SD_MISO, .sclk_io_num = PIN_SD_SCK,
        .quadwp_io_num = -1, .quadhd_io_num = -1, .max_transfer_sz = 4000,
    };
    if (spi_bus_initialize(host.slot, &bus, SDSPI_DEFAULT_DMA) != ESP_OK) return;
    sdspi_device_config_t dev = SDSPI_DEVICE_CONFIG_DEFAULT();
    dev.gpio_cs = PIN_SD_CS;
    dev.host_id = host.slot;
    esp_vfs_fat_sdmmc_mount_config_t mc = { .format_if_mount_failed = false, .max_files = 3,
                                            .allocation_unit_size = 16 * 1024 };
    sdmmc_card_t *card;
    sd_ok = esp_vfs_fat_sdspi_mount(SD_MOUNT, &host, &dev, &mc, &card) == ESP_OK;
    ESP_LOGI(TAG, "SD-Karte %s", sd_ok ? "eingehaengt" : "fehlt");
}

bool board_sd_ok(void) { return sd_ok; }

void board_log_write(const char *buf, int n)
{
    if (!sd_ok || n <= 0) return;
    struct stat st;
    if (stat(LOG_PATH, &st) == 0 && st.st_size > LOG_MAX) {
        remove(LOG_OLD);
        rename(LOG_PATH, LOG_OLD);
    }
    FILE *f = fopen(LOG_PATH, "a");
    if (!f) return;
    fwrite(buf, 1, n, f);
    fclose(f);
}

esp_err_t board_can_start(void)
{
    if (can_on) return ESP_OK;
    twai_general_config_t g = TWAI_GENERAL_CONFIG_DEFAULT(PIN_CAN_TX, PIN_CAN_RX, TWAI_MODE_NORMAL);
    g.tx_queue_len = 64;
    g.rx_queue_len = 64;
    twai_timing_config_t t = TWAI_TIMING_CONFIG_500KBITS();
    /* Nur 29-Bit-IDs 0x173321xx annehmen waere moeglich; fuer die Busaktivitaet brauchen wir aber alle Frames. */
    twai_filter_config_t f = TWAI_FILTER_CONFIG_ACCEPT_ALL();
    esp_err_t e = twai_driver_install(&g, &t, &f);
    if (e == ESP_OK) e = twai_start();
    can_on = (e == ESP_OK);
    return e;
}

void board_can_stop(void)
{
    if (!can_on) return;
    twai_stop();
    twai_driver_uninstall();
    can_on = false;
}

esp_err_t board_can_tx(uint32_t id, const uint8_t *d, uint8_t n)
{
    if (!can_on) return ESP_ERR_INVALID_STATE;
    twai_message_t m = { 0 };
    m.extd = 1;
    m.identifier = id;
    m.data_length_code = n;
    memcpy(m.data, d, n);
    return twai_transmit(&m, pdMS_TO_TICKS(20));
}

bool board_can_dead(void)
{
    twai_status_info_t s;
    if (!can_on || twai_get_status_info(&s) != ESP_OK) return false;
    return s.state == TWAI_STATE_BUS_OFF || s.tx_error_counter >= 128;
}

void board_can_recover(void)
{
    if (!can_on) return;
    twai_clear_transmit_queue();
    twai_status_info_t s;
    if (twai_get_status_info(&s) == ESP_OK && s.state == TWAI_STATE_BUS_OFF) {
        board_can_stop();
        board_can_start();
    }
}

void board_sleep_until_can(void)
{
    board_can_stop();
    esp_bt_controller_disable();        /* BLE aus; nach dem Wecken folgt ohnehin ein Neustart */
    gpio_reset_pin(PIN_CAN_RX);
    gpio_set_direction(PIN_CAN_RX, GPIO_MODE_INPUT);
    gpio_set_pull_mode(PIN_CAN_RX, GPIO_PULLUP_ONLY);
    gpio_wakeup_enable(PIN_CAN_RX, GPIO_INTR_LOW_LEVEL);
    esp_sleep_enable_gpio_wakeup();
    for (;;) {
        if (gpio_get_level(PIN_CAN_RX) == 0) break;   /* Bus schon aktiv */
        esp_light_sleep_start();
        if (gpio_get_level(PIN_CAN_RX) == 0 ||
            (esp_sleep_get_wakeup_causes() & (1UL << ESP_SLEEP_WAKEUP_GPIO)))
            break;
    }
    esp_restart();
}

void board_init(void)
{
    esp_err_t e = nvs_flash_init();
    if (e == ESP_ERR_NVS_NO_FREE_PAGES || e == ESP_ERR_NVS_NEW_VERSION_FOUND) {
        nvs_flash_erase();
        nvs_flash_init();
    }
    adc_init();
    sd_init();
    if (board_can_start() != ESP_OK) ESP_LOGE(TAG, "TWAI-Start fehlgeschlagen");
}
