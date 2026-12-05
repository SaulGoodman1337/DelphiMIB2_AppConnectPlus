/*
 * VZE-Kamera-Emulator für WiCAN – siehe vze_cam.h.
 *
 * BAP über 29-Bit-CAN, 500 kbit/s:
 *   Kombi (ASG) -> 0x17332101, Kamera (FSG) -> 0x17332110
 *   Header 16 Bit: 0 | Opcode(3) | LSG(6) | Fkt(6); Opcode 1 Get, 3 HeartbeatStatus, 4 Status
 *   <= 6 Nutzbytes: ein Frame [Header, Daten]
 *   sonst: Start 0x80|len>>8, len&0xFF, Header(2), 4 Daten; Folgeframes 0xC0|seq(4 Bit), 7 Daten
 * Antworten (Kamera-FW 5Q0 980 653 G SW 0060, FD_1DATA 0x9AC8; am Auto bestätigt):
 *   02 BAP_Config   03 00 21 00 03 04
 *   03 FunctionList 78 07 F0 00 00 00 00 00   (Fkt 01-04, 0D-13)
 *   04 HeartBeat    0A (= 1 s)
 *   01 GetAll       je Eigenschaft 0D..13: <Fkt> <Länge> <Daten>   (bestätigt 1.0.23)
 *   10 RoadSigns    120 Byte = 3 x 40 [Typ 01 = Tempolimit, km/h, Zusatz 00, 37 x 00]
 */
#include "vze_cam.h"
#include <string.h>
#include "freertos/FreeRTOS.h"
#include "freertos/task.h"
#include "freertos/queue.h"
#include "esp_log.h"
#include "esp_timer.h"
#include "rom/ets_sys.h"
#include "can.h"

#define TAG "vze_cam"
#define ID_KOMBI  0x17332101u
#define ID_CAM    0x17332110u
#define LSG       0x21
#define FRAME_GAP_US 1500        /* Abstand der Mehrteiler-Frames */
#define SIGN_REPEAT_MS 6000      /* Schild zyklisch wiederholen */
#define IDLE_MS 30000            /* so lange ohne Kombi-Frame -> still */

static QueueHandle_t q_req;
static volatile uint8_t speed_kmh = 0;
static volatile uint8_t speed_dirty = 1;
static volatile int64_t last_rx_us = 0;

static const uint8_t CFG[6]   = {0x03, 0x00, 0x21, 0x00, 0x03, 0x04};
static const uint8_t FLIST[8] = {0x78, 0x07, 0xF0, 0x00, 0x00, 0x00, 0x00, 0x00};

static void tx_frame(const uint8_t *d, uint8_t n)
{
    twai_message_t m = {0};
    m.extd = 1;
    m.identifier = ID_CAM;
    m.data_length_code = n;
    memcpy(m.data, d, n);
    if (can_send(&m, pdMS_TO_TICKS(50)) != ESP_OK)
        ESP_LOGW(TAG, "TX fehlgeschlagen");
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
        ets_delay_us(FRAME_GAP_US);
        f[0] = 0xC0 | (seq++ & 0x0F);
        memcpy(&f[1], &data[i], n);
        tx_frame(f, 1 + n);
        i += n;
    }
}

static void road_signs(uint8_t out[120])
{
    memset(out, 0, 120);
    if (speed_kmh) { out[0] = 0x01; out[1] = speed_kmh; out[2] = 0x00; }
}

/* Eigenschaften 0D..13: Länge und Wert */
static uint16_t prop(uint8_t fct, uint8_t *out)
{
    switch (fct) {
    case 0x0D: out[0] = 0x01; return 1;          /* VZA ein (Annahme, Wert wie 1.0.23) */
    case 0x0E: out[0] = 0x00; return 1;          /* FSG_Setup */
    case 0x0F: out[0] = 0x00; return 1;          /* FSG_OperationState normal */
    case 0x10: road_signs(out); return 120;      /* RoadSigns */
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
        bap_send(4, 0x01, buf, n);          /* 141 Byte */
        speed_dirty = 0;
        break;
    }
    default: {
        uint16_t l = prop(fct, buf);
        if (l) bap_send(4, fct, buf, l);
        else ESP_LOGI(TAG, "Get Fkt %02X unbekannt", fct);
        if (fct == 0x10) speed_dirty = 0;
    }
    }
}

static void vze_task(void *arg)
{
    int64_t last_hb = 0, last_sign = 0;
    bool online = false;
    uint8_t buf[120];
    for (;;) {
        uint8_t fct;
        if (xQueueReceive(q_req, &fct, pdMS_TO_TICKS(50)) == pdTRUE) {
            if (fct == 0x02) online = true;
            answer(fct);
            continue;
        }
        int64_t now = esp_timer_get_time();
        if (online && (now - last_rx_us) > (int64_t)IDLE_MS * 1000) {
            online = false;                 /* Kombi schläft */
            ESP_LOGI(TAG, "Kombi still -> Pause");
        }
        if (!online) continue;
        if (now - last_hb > 1000000) {
            uint8_t hb = 0x0A;
            bap_send(3, 0x04, &hb, 1);      /* HeartbeatStatus */
            last_hb = now;
        }
        if (speed_dirty || now - last_sign > (int64_t)SIGN_REPEAT_MS * 1000) {
            road_signs(buf);
            bap_send(4, 0x10, buf, 120);    /* Status RoadSigns */
            speed_dirty = 0;
            last_sign = now;
        }
    }
}

void vze_cam_on_rx(const twai_message_t *m)
{
    if (!m->extd || m->identifier != ID_KOMBI || m->data_length_code < 2) return;
    last_rx_us = esp_timer_get_time();
    if (m->data[0] & 0x80) return;          /* Mehrteiler vom Kombi: nicht erwartet */
    uint16_t h = (m->data[0] << 8) | m->data[1];
    uint8_t op = (h >> 12) & 7, lsg = (h >> 6) & 0x3F, fct = h & 0x3F;
    if (lsg != LSG) return;
    if (op == 1 || op == 2) xQueueSend(q_req, &fct, 0);
}

void vze_cam_set_speed(uint8_t kmh)
{
    if (kmh != 0 && (kmh < 5 || kmh > 250)) return;
    if (kmh != speed_kmh) { speed_kmh = kmh; speed_dirty = 1; }
}

uint8_t vze_cam_get_speed(void) { return speed_kmh; }

void vze_cam_init(void)
{
    q_req = xQueueCreate(16, sizeof(uint8_t));
    xTaskCreate(vze_task, "vze_cam", 4096, NULL, 6, NULL);
    ESP_LOGI(TAG, "VZE-Kamera-Emulator aktiv (LSG 0x21, 0x17332110)");
}
