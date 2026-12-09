#include "vlog.h"
#include "board.h"
#include <stdarg.h>
#include <stdio.h>
#include <string.h>
#include <time.h>
#include <sys/stat.h>
#include "freertos/FreeRTOS.h"
#include "freertos/semphr.h"
#include "esp_log.h"
#include "esp_timer.h"

#define RING 16384
#define LOG_MAX_BYTES (1024 * 1024)

static char ring[RING];
static size_t total;          /* je geschriebenes Byte +1 */
static size_t flushed;        /* bis hier auf der Karte */
static SemaphoreHandle_t mtx;

void vlog_init(void)
{
    mtx = xSemaphoreCreateMutex();
}

void vlog(const char *fmt, ...)
{
    char line[256];
    int64_t ms = esp_timer_get_time() / 1000;
    int p = snprintf(line, sizeof(line), "%lld.%03lld ", (long long)(ms / 1000), (long long)(ms % 1000));
    va_list ap;
    va_start(ap, fmt);
    vsnprintf(line + p, sizeof(line) - p - 1, fmt, ap);
    va_end(ap);
    ESP_LOGI("vze", "%s", line + p);
    size_t l = strlen(line);
    line[l++] = '\n';
    if (!mtx || xSemaphoreTake(mtx, pdMS_TO_TICKS(50)) != pdTRUE) return;
    for (size_t i = 0; i < l; i++) ring[(total + i) % RING] = line[i];
    total += l;
    xSemaphoreGive(mtx);
}

size_t vlog_dump(char *out, size_t n)
{
    if (xSemaphoreTake(mtx, pdMS_TO_TICKS(200)) != pdTRUE) return 0;
    size_t have = total < RING ? total : RING;
    if (have > n) have = n;
    size_t start = total - have;
    for (size_t i = 0; i < have; i++) out[i] = ring[(start + i) % RING];
    xSemaphoreGive(mtx);
    return have;
}

void vlog_flush(void)
{
    static char tmp[RING];
    if (!board_sd_ok()) return;
    if (xSemaphoreTake(mtx, pdMS_TO_TICKS(200)) != pdTRUE) return;
    if (total - flushed > RING) flushed = total - RING;   /* Ueberlauf: Rest ist verloren */
    size_t n = total - flushed;
    for (size_t i = 0; i < n; i++) tmp[i] = ring[(flushed + i) % RING];
    flushed = total;
    xSemaphoreGive(mtx);
    if (!n) return;
    struct stat st;
    if (stat(SD_LOG, &st) == 0 && st.st_size > LOG_MAX_BYTES) {
        remove(SD_LOG_OLD);
        rename(SD_LOG, SD_LOG_OLD);
    }
    FILE *f = fopen(SD_LOG, "a");
    if (!f) return;
    fwrite(tmp, 1, n, f);
    fclose(f);
}
