/*
 * BAP ueber 29-Bit-CAN, 500 kbit/s:
 *   Kombi (ASG) -> 0x17332101, Kamera (FSG) -> 0x17332110
 *   Header 16 Bit: 0 | Opcode(3) | LSG(6) | Fkt(6); Opcode 1/2 Get, 3 HeartbeatStatus, 4 Status
 *   <= 6 Nutzbytes: ein Frame; sonst Start 0x80|len>>8, len, Header(2), 4 Daten; Folge 0xC0|seq, 7 Daten
 * Antworten (Kamera-FW 5Q0 980 653 G SW 0060; am Auto bestaetigt mit AppConnect+ 1.0.21..1.0.23):
 *   02 BAP_Config 03 00 21 00 03 04 | 03 FunctionList 78 07 F0 00.. | 04 HeartBeat 0A
 *   01 GetAll [Fkt][Laenge][Daten] fuer 0D..13 (141 Byte) | 10 RoadSigns 3 x 40 Byte (Typ 01 = km/h)
 * Sitzung am Kombi-CAN:
 *   online ab der ersten Get-Anfrage; offline, sobald 2 s lang kein fremder Frame kam (Bus schlaeft)
 *   oder niemand quittiert (error passive). Offline wird nichts gesendet, damit wir den Bus nie wecken.
 */
#include "vze_bap.h"
#include <ctype.h>
#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include "freertos/FreeRTOS.h"
#include "freertos/task.h"
#include "freertos/queue.h"
#include "freertos/semphr.h"
#include "esp_log.h"
#include "esp_timer.h"
#include "nvs.h"
#include "board.h"

#define TAG "vze"
#define ID_KOMBI 0x17332101u
#define ID_CAM   0x17332110u
#define LSG      0x21
#define FRAME_GAP_MS   2
#define SIGN_REPEAT_MS 6000
#define HEARTBEAT_MS   1000
#define BUS_QUIET_MS   2000

static QueueHandle_t q_req;
static volatile uint8_t speed_kmh, speed_dirty = 1;
static volatile int64_t speed_set_us, last_bus_us;
static volatile bool online;
static volatile uint32_t n_req, n_tx, n_tx_fail;
static uint8_t cfg_enabled = 1;
static uint16_t cfg_ttl_min = 10;

static const uint8_t CFG[6]   = {0x03, 0x00, 0x21, 0x00, 0x03, 0x04};
static const uint8_t FLIST[8] = {0x78, 0x07, 0xF0, 0x00, 0x00, 0x00, 0x00, 0x00};

/* ---- Log: Puffer, alle 10 s auf die SD-Karte ---- */
static SemaphoreHandle_t log_mtx;
static char log_buf[4096];
static size_t log_len;

void vze_log(const char *fmt, ...)
{
    char line[200];
    int p = snprintf(line, sizeof(line), "+%lld ", (long long)(esp_timer_get_time() / 1000));
    va_list ap;
    va_start(ap, fmt);
    vsnprintf(line + p, sizeof(line) - p, fmt, ap);
    va_end(ap);
    ESP_LOGI(TAG, "%s", line + p);
    if (!log_mtx || xSemaphoreTake(log_mtx, pdMS_TO_TICKS(20)) != pdTRUE) return;
    size_t l = strlen(line);
    if (log_len + l + 1 < sizeof(log_buf)) {
        memcpy(&log_buf[log_len], line, l);
        log_len += l;
        log_buf[log_len++] = '\n';
    }
    xSemaphoreGive(log_mtx);
}

void vze_log_flush(void)
{
    static char tmp[sizeof(log_buf)];
    if (!log_mtx || xSemaphoreTake(log_mtx, pdMS_TO_TICKS(100)) != pdTRUE) return;
    size_t n = log_len;
    memcpy(tmp, log_buf, n);
    log_len = 0;
    xSemaphoreGive(log_mtx);
    board_log_write(tmp, (int)n);
}

/* ---- Einstellungen ---- */
static void cfg_load(void)
{
    nvs_handle_t h;
    if (nvs_open("vze", NVS_READONLY, &h) != ESP_OK) return;
    nvs_get_u8(h, "en", &cfg_enabled);
    nvs_get_u16(h, "ttl", &cfg_ttl_min);
    nvs_close(h);
}

static void cfg_save(void)
{
    nvs_handle_t h;
    if (nvs_open("vze", NVS_READWRITE, &h) != ESP_OK) return;
    nvs_set_u8(h, "en", cfg_enabled);
    nvs_set_u16(h, "ttl", cfg_ttl_min);
    nvs_commit(h);
    nvs_close(h);
}

/* ---- BAP ---- */
static void tx_frame(const uint8_t *d, uint8_t n)
{
    if (board_can_tx(ID_CAM, d, n) == ESP_OK) n_tx++;
    else n_tx_fail++;
}

static void bap_send(uint8_t op, uint8_t fct, const uint8_t *data, uint16_t len)
{
    uint16_t h = ((op & 7) << 12) | ((LSG & 0x3F) << 6) | (fct & 0x3F);
    uint8_t f[8];
    if (len <= 6) {
        f[0] = h >> 8; f[1] = h & 0xFF;
        memcpy(&f[2], data, len);
        tx_frame(f, 2 + len);
        return;
    }
    f[0] = 0x80 | ((len >> 8) & 0x0F); f[1] = len & 0xFF;
    f[2] = h >> 8; f[3] = h & 0xFF;
    memcpy(&f[4], data, 4);
    tx_frame(f, 8);
    uint16_t i = 4; uint8_t seq = 0;
    while (i < len) {
        uint16_t n = (len - i) > 7 ? 7 : (len - i);
        vTaskDelay(pdMS_TO_TICKS(FRAME_GAP_MS));
        f[0] = 0xC0 | (seq++ & 0x0F);
        memcpy(&f[1], &data[i], n);
        tx_frame(f, 1 + n);
        i += n;
    }
}

static void road_signs(uint8_t out[120])
{
    memset(out, 0, 120);
    if (speed_kmh) { out[0] = 0x01; out[1] = speed_kmh; }
}

static uint16_t prop(uint8_t fct, uint8_t *out)
{
    switch (fct) {
    case 0x0D: out[0] = 0x01; return 1;
    case 0x0E: out[0] = 0x00; return 1;
    case 0x0F: out[0] = 0x00; return 1;
    case 0x10: road_signs(out); return 120;
    case 0x11: out[0] = 0; out[1] = 0; return 2;
    case 0x12: out[0] = 0x00; return 1;
    case 0x13: out[0] = 0x00; return 1;
    default: return 0;
    }
}

static void answer(uint8_t fct)
{
    static uint8_t buf[160];
    switch (fct) {
    case 0x02: bap_send(4, 0x02, CFG, 6); break;
    case 0x03: bap_send(4, 0x03, FLIST, 8); break;
    case 0x04: { uint8_t hb = 0x0A; bap_send(4, 0x04, &hb, 1); break; }
    case 0x01: {
        uint16_t n = 0;
        for (uint8_t f = 0x0D; f <= 0x13; f++) {
            uint16_t l = prop(f, &buf[n + 2]);
            buf[n] = f; buf[n + 1] = (uint8_t)l;
            n += 2 + l;
        }
        bap_send(4, 0x01, buf, n);
        speed_dirty = 0;
        break;
    }
    default: {
        uint16_t l = prop(fct, buf);
        if (l) bap_send(4, fct, buf, l);
        else vze_log("Get Fkt %02X unbekannt", fct);
        if (fct == 0x10) speed_dirty = 0;
    }
    }
}

static void go_offline(const char *why)
{
    if (!online) return;
    online = false;
    board_can_recover();
    vze_log("offline (%s), Anfragen %lu, TX %lu, TX-Fehler %lu, U=%.1f V", why, (unsigned long)n_req,
            (unsigned long)n_tx, (unsigned long)n_tx_fail, board_voltage());
}

static void vze_task(void *arg)
{
    int64_t last_hb = 0, last_sign = 0;
    uint8_t buf[120];
    for (;;) {
        uint8_t fct;
        if (xQueueReceive(q_req, &fct, pdMS_TO_TICKS(50)) == pdTRUE) {
            if (!cfg_enabled) continue;
            if (!online) {
                online = true;
                vze_log("online (Fkt %02X, Schild %u, U=%.1f V)", fct, speed_kmh, board_voltage());
            }
            answer(fct);
            continue;
        }
        int64_t now = esp_timer_get_time();
        if (cfg_ttl_min && speed_kmh && (now - speed_set_us) > (int64_t)cfg_ttl_min * 60000000LL) {
            vze_log("Schild %u verfallen", speed_kmh);
            speed_kmh = 0;
            speed_dirty = 1;
        }
        if (!online) continue;
        if (!cfg_enabled) { go_offline("ausgeschaltet"); continue; }
        if (board_can_dead()) { go_offline("keine Quittung"); continue; }
        if (now - last_bus_us > BUS_QUIET_MS * 1000LL) { go_offline("Bus still"); continue; }
        if (now - last_hb > HEARTBEAT_MS * 1000LL) {
            uint8_t hb = 0x0A;
            bap_send(3, 0x04, &hb, 1);
            last_hb = now;
        }
        if (speed_dirty || now - last_sign > SIGN_REPEAT_MS * 1000LL) {
            road_signs(buf);
            bap_send(4, 0x10, buf, 120);
            speed_dirty = 0;
            last_sign = now;
        }
    }
}

void vze_on_rx(uint32_t id, bool extd, const uint8_t *d, uint8_t n)
{
    last_bus_us = esp_timer_get_time();
    if (!q_req || !extd || id != ID_KOMBI || n < 2) return;
    if (d[0] & 0x80) { vze_log("Kombi-Mehrteiler %02X %02X %02X %02X", d[0], d[1], d[2], d[3]); return; }
    uint16_t h = (d[0] << 8) | d[1];
    uint8_t op = (h >> 12) & 7, lsg = (h >> 6) & 0x3F, fct = h & 0x3F;
    if (lsg != LSG) return;
    n_req++;
    vze_log("Kombi op %u Fkt %02X (%u Byte)", op, fct, n);
    if (op == 1 || op == 2) xQueueSend(q_req, &fct, 0);
}

uint32_t vze_bus_idle_ms(void) { return (uint32_t)((esp_timer_get_time() - last_bus_us) / 1000); }
bool vze_online(void) { return online; }

void vze_set_speed(uint8_t kmh)
{
    if (kmh != 0 && (kmh < 5 || kmh > 250)) return;
    speed_set_us = esp_timer_get_time();
    if (kmh != speed_kmh) { speed_kmh = kmh; speed_dirty = 1; vze_log("Schild %u km/h", kmh); }
}

bool vze_command(const uint8_t *line, int len, char *reply, size_t reply_len)
{
    if (len < 3 || (line[0] | 0x20) != 'v' || (line[1] | 0x20) != 'z' || (line[2] | 0x20) != 'e') return false;
    char a[32] = {0};
    int n = len - 3;
    if (n > (int)sizeof(a) - 1) n = sizeof(a) - 1;
    memcpy(a, line + 3, n);
    for (int i = 0; a[i]; i++) {
        if (a[i] == '\r' || a[i] == '\n') { a[i] = 0; break; }
        a[i] = toupper((unsigned char)a[i]);
    }
    char *p = a;
    while (*p == ' ') p++;
    if (*p == 0 || *p == '?') {
    } else if (!strncmp(p, "ON", 2)) { cfg_enabled = 1; cfg_save(); vze_log("ein"); }
    else if (!strncmp(p, "OFF", 3)) { cfg_enabled = 0; cfg_save(); vze_log("aus"); }
    else if (!strncmp(p, "IDLE", 4)) { /* am Kombi-CAN ohne Bedeutung, nur fuer WiCAN-Kompatibilitaet */ }
    else if (!strncmp(p, "TTL", 3)) {
        int v = atoi(p + 3);
        if (v >= 0 && v <= 240) { cfg_ttl_min = v; cfg_save(); vze_log("Schild-TTL %d min", v); }
    } else if (isdigit((unsigned char)*p)) vze_set_speed((uint8_t)atoi(p));
    else { snprintf(reply, reply_len, "VZE ERR\r\n"); return true; }
    snprintf(reply, reply_len, "VZE %s online=%d kmh=%u ttl=%u req=%lu tx=%lu txerr=%lu U=%.1f sd=%d\r\n",
             cfg_enabled ? "ON" : "OFF", online ? 1 : 0, speed_kmh, cfg_ttl_min, (unsigned long)n_req,
             (unsigned long)n_tx, (unsigned long)n_tx_fail, board_voltage(), board_sd_ok() ? 1 : 0);
    return true;
}

void vze_init(void)
{
    log_mtx = xSemaphoreCreateMutex();
    cfg_load();
    last_bus_us = esp_timer_get_time();
    q_req = xQueueCreate(16, sizeof(uint8_t));
    xTaskCreate(vze_task, "vze", 4096, NULL, 6, NULL);
    vze_log("Start: VZE-Kamera (Kombi-CAN, WeAct CAN485) %s, TTL %u min, U=%.1f V, SD %s",
            cfg_enabled ? "ein" : "aus", cfg_ttl_min, board_voltage(), board_sd_ok() ? "ja" : "nein");
}
