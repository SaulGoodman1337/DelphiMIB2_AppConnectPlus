#include "board.h"
#include "cfg.h"
#include "vlog.h"
#include <string.h>
#include "freertos/FreeRTOS.h"
#include "freertos/semphr.h"
#include "esp_timer.h"
#include "driver/gpio.h"
#include "driver/sdspi_host.h"
#include "driver/spi_common.h"
#include "esp_vfs_fat.h"
#include "sdmmc_cmd.h"
#include "esp_adc/adc_oneshot.h"
#include "esp_adc/adc_cali.h"
#include "esp_adc/adc_cali_scheme.h"

static bool sd_ok;
static adc_oneshot_unit_handle_t adc;
static adc_cali_handle_t cali;
static bool cali_ok;

static void sd_init(void)
{
    spi_bus_config_t bus = {
        .mosi_io_num = PIN_SD_MOSI, .miso_io_num = PIN_SD_MISO, .sclk_io_num = PIN_SD_SCK,
        .quadwp_io_num = -1, .quadhd_io_num = -1, .max_transfer_sz = 4096,
    };
    if (spi_bus_initialize(SPI2_HOST, &bus, SPI_DMA_CH_AUTO) != ESP_OK) return;
    sdmmc_host_t host = SDSPI_HOST_DEFAULT();
    host.slot = SPI2_HOST;
    sdspi_device_config_t slot = SDSPI_DEVICE_CONFIG_DEFAULT();
    slot.gpio_cs = PIN_SD_CS;
    slot.host_id = SPI2_HOST;
    esp_vfs_fat_sdmmc_mount_config_t mc = {
        .format_if_mount_failed = false, .max_files = 3, .allocation_unit_size = 16 * 1024,
    };
    sdmmc_card_t *card;
    sd_ok = esp_vfs_fat_sdspi_mount(SD_MOUNT, &host, &slot, &mc, &card) == ESP_OK;
}

static void adc_init(void)
{
    adc_oneshot_unit_init_cfg_t u = {.unit_id = ADC_UNIT_1};
    if (adc_oneshot_new_unit(&u, &adc) != ESP_OK) { adc = NULL; return; }
    adc_oneshot_chan_cfg_t c = {.atten = ADC_ATTEN_DB_12, .bitwidth = ADC_BITWIDTH_DEFAULT};
    adc_oneshot_config_channel(adc, ADC_CHANNEL_0, &c);
#if ADC_CALI_SCHEME_LINE_FITTING_SUPPORTED
    adc_cali_line_fitting_config_t lc = {.unit_id = ADC_UNIT_1, .atten = ADC_ATTEN_DB_12,
                                         .bitwidth = ADC_BITWIDTH_DEFAULT};
    cali_ok = adc_cali_create_scheme_line_fitting(&lc, &cali) == ESP_OK;
#endif
}

void board_init(void)
{
    gpio_config_t b = {.pin_bit_mask = 1ULL << PIN_BTN, .mode = GPIO_MODE_INPUT,
                       .pull_up_en = GPIO_PULLUP_ENABLE};
    gpio_config(&b);
    sd_init();
    adc_init();
}

bool board_sd_ok(void) { return sd_ok; }

/* Messung hoechstens alle 500 ms, unter Sperre: adc_oneshot_read ist nicht fuer gleichzeitige Aufrufe
 * aus mehreren Tasks gedacht (CAN-Task bei Kl.30, Webserver, Hauptschleife). */
uint32_t board_volt_mv(void)
{
    static SemaphoreHandle_t mtx;
    static uint32_t last_mv;
    static int64_t last_us;
    if (!adc) return 0;
    if (!mtx) mtx = xSemaphoreCreateMutex();
    if (!mtx || xSemaphoreTake(mtx, pdMS_TO_TICKS(50)) != pdTRUE) return last_mv;
    int64_t now = esp_timer_get_time();
    if (!last_us || now - last_us > 500000) {
        int raw = 0, sum = 0, ok = 1;
        for (int i = 0; i < 8; i++) {
            if (adc_oneshot_read(adc, ADC_CHANNEL_0, &raw) != ESP_OK) { ok = 0; break; }
            sum += raw;
        }
        if (ok) {
            raw = sum / 8;
            int mv = 0;
            if (!cali_ok || adc_cali_raw_to_voltage(cali, raw, &mv) != ESP_OK) mv = raw * 3300 / 4095;
            last_mv = (uint32_t)mv * g_cfg.vdiv_milli / 1000;
        }
        last_us = now;
    }
    xSemaphoreGive(mtx);
    return last_mv;
}

bool board_btn(void) { return gpio_get_level(PIN_BTN) == 0; }
