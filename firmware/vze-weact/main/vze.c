/*
 * VZE-Kamera-Responder (BAP LSG 0x21) fuer den Golf 7 (Kombi mit VZE-Codierung, Byte 5 Bit 2).
 *
 * Aufgabe: Fehlermeldung "Dynamic Road Sign Display" verhindern und, solange keine echten Schilddaten kommen,
 * ein Platzhalterschild melden (Standard: leere Schildliste = 120 Nullbytes, am Auto getestet).
 *
 * 1. Antworten: Get/SetGet des Kombis (0x17332101) auf 02 BAP_Config, 03 FunctionList, 04 HeartBeat,
 *    01 GetAll (TLV), 0D..13 sofort beantworten (Format wie AppConnect+ 1.0.23, am Auto bestaetigt).
 *    Set auf 0D (VZA ein/aus) und 11 wird uebernommen und als Status bestaetigt.
 * 2. Zyklisch, solange "aktiv": HeartbeatStatus (Op 3, Fkt 04, 0A) jede Sekunde, RoadSigns (Fkt 10)
 *    bei Aenderung und alle sign_rep_s Sekunden.
 * 3. Vorrang fuer echte Daten: Jeder EMPFANGENE Frame mit der Kamera-ID 0x17332110 stammt von einem anderen
 *    Sender (TWAI empfaengt die eigenen Frames nicht), also von der App ueber MX+ und Gateway-Regel 0.
 *    Dann sendet das Board nichts mehr, auch keine Antworten, und bricht einen laufenden Mehrteiler ab.
 *    holdoff_s nach dem letzten fremden Frame uebernimmt es wieder und sendet sofort den Platzhalter,
 *    damit kein veraltetes App-Schild stehen bleibt.
 * 4. "aktiv" je nach Versorgung:
 *    PWR_KL15 (Standard, Versorgung ueber Klemme 15): immer aktiv, solange versorgt.
 *    PWR_KL30: aktiv, wenn Klemmen_Status_01 (0x3C0, ZAS_Kl_15 = Byte 2 Bit 1) Klemme 15 meldet; ohne
 *    0x3C0 auf dem Bus, solange die letzte Kombi-Anfrage juenger als idle_min ist oder die Bordspannung
 *    >= 13,0 V (Motor laeuft).
 * 5. Schlafender Bus: Ohne Quittung zaehlt der TWAI-Sendefehlerzaehler hoch. Bei error passive bzw. bus off
 *    ohne Empfang wird die Sendewarteschlange geleert und der Treiber neu aufgesetzt (Fehlerzaehler 0).
 *    Danach wird nicht mehr zyklisch gesendet, bis wieder ein Frame empfangen wird (PWR_KL15: neuer
 *    Versuch nach 5 s). So weckt das Board einen schlafenden Bus nicht durch Wiederholungen.
 * 6. Testmodus (Einstellung test=1): Schild 0 durchlaeuft Typ test_from..test_to mit Wert test_val,
 *    je test_step_s Sekunden; jeder Schritt steht im Log.
 */
#include "vze.h"
#include "bap.h"
#include "cfg.h"
#include "vlog.h"
#include "board.h"
#include <stdio.h>
#include <string.h>
#include "freertos/FreeRTOS.h"
#include "freertos/task.h"
#include "freertos/queue.h"
#include "esp_timer.h"
#include "driver/twai.h"

#define ID_KLEMMEN 0x3C0
#define HB_MS 1000
#define FRAME_GAP_MS 2
#define RETRY_DEAD_MS 5000

typedef struct { uint8_t op, fct, len; uint8_t data[6]; } req_t;

static QueueHandle_t q_req;
static volatile bool can_ok;
static volatile int64_t t_rx_any, t_foreign, t_kombi, t_klemmen;
static volatile bool kl15;
static volatile uint32_t n_req, n_tx, n_tx_fail, n_foreign, n_abort;
static volatile bool bus_dead;
static int64_t t_dead;
static bool yielded_prev;
static volatile bool sign_dirty = true;
static bap_props_t props;
static volatile uint8_t manual[3];
static volatile bool manual_on;
static uint8_t test_type;
static int64_t t_test;
static char last_kombi[48] = "-";

static int64_t now_ms(void) { return esp_timer_get_time() / 1000; }

static bool yielded(void)
{
    return t_foreign && (now_ms() - t_foreign) < (int64_t)g_cfg.holdoff_s * 1000;
}

/* ------------------------------------------------------------------ CAN */

static bool can_install(void)
{
    twai_general_config_t g = TWAI_GENERAL_CONFIG_DEFAULT(PIN_CAN_TX, PIN_CAN_RX, TWAI_MODE_NORMAL);
    g.tx_queue_len = 32;
    g.rx_queue_len = 64;
    g.alerts_enabled = TWAI_ALERT_BUS_OFF | TWAI_ALERT_ERR_PASS | TWAI_ALERT_BUS_RECOVERED |
                       TWAI_ALERT_RX_QUEUE_FULL;
    twai_timing_config_t t = TWAI_TIMING_CONFIG_500KBITS();
    twai_filter_config_t f = TWAI_FILTER_CONFIG_ACCEPT_ALL();
    if (twai_driver_install(&g, &t, &f) != ESP_OK) return false;
    if (twai_start() != ESP_OK) { twai_driver_uninstall(); return false; }
    return true;
}

static void can_reset(const char *why)
{
    can_ok = false;                        /* rx_task verlaesst twai_receive binnen 100 ms */
    vTaskDelay(pdMS_TO_TICKS(150));
    twai_clear_transmit_queue();
    twai_stop();
    twai_driver_uninstall();
    can_ok = can_install();
    vlog("CAN neu aufgesetzt (%s), ok=%d", why, can_ok);
}

void vze_stop_can(void)
{
    if (!can_ok) return;
    can_ok = false;
    vTaskDelay(pdMS_TO_TICKS(150));
    twai_stop();
    twai_driver_uninstall();
}

static void tx(const bap_frame_t *fr)
{
    twai_message_t m = {0};
    m.extd = 1;
    m.identifier = BAP_ID_CAM;
    m.data_length_code = fr->n;
    memcpy(m.data, fr->d, fr->n);
    if (can_ok && twai_transmit(&m, pdMS_TO_TICKS(30)) == ESP_OK) n_tx++;
    else n_tx_fail++;
}

/* Nachricht senden; bricht ab, sobald ein fremder Kamera-Sender auftaucht */
static void send(uint8_t op, uint8_t fct, const uint8_t *d, uint16_t len)
{
    static bap_frame_t fr[BAP_MAX_FRAMES];
    int k = bap_segment(op, BAP_LSG_VZA, fct, d, len, fr, BAP_MAX_FRAMES);
    for (int i = 0; i < k; i++) {
        if (yielded() || bus_dead) {
            if (i) { n_abort++; vlog("Mehrteiler Fkt %02X nach %d/%d Frames abgebrochen (App sendet)", fct, i, k); }
            return;
        }
        if (i) vTaskDelay(pdMS_TO_TICKS(FRAME_GAP_MS));
        tx(&fr[i]);
    }
}

/* ------------------------------------------------------------- Schild */

static void update_sign(void)
{
    uint8_t t, v, e;
    if (manual_on) { t = manual[0]; v = manual[1]; e = manual[2]; }
    else if (g_cfg.test) { t = test_type; v = g_cfg.test_val; e = 0; }
    else { t = g_cfg.ph[0]; v = g_cfg.ph[1]; e = g_cfg.ph[2]; }
    bap_set_sign(&props, t, v, e);
}

static void send_sign(const char *why)
{
    update_sign();
    send(BAP_STATUS, 0x10, props.signs, BAP_SIGNS_LEN);
    vlog("Status RoadSigns %02X %02X %02X (%s)", props.signs[0], props.signs[1], props.signs[2], why);
}

static void answer(const req_t *r)
{
    static uint8_t buf[160];
    if (r->op == BAP_SET || r->op == BAP_SETGET) {
        if (bap_apply_set(&props, r->fct, r->data, r->len)) {
            vlog("Kombi setzt Fkt %02X = %02X", r->fct, r->data[0]);
            uint16_t l = bap_prop(&props, r->fct, buf);
            send(BAP_STATUS, r->fct, buf, l);
        } else {
            vlog("Kombi Set auf Fkt %02X nicht unterstuetzt", r->fct);
        }
        return;
    }
    switch (r->fct) {
    case 0x02: send(BAP_STATUS, 0x02, BAP_CONFIG, 6); break;
    case 0x03: send(BAP_STATUS, 0x03, BAP_FLIST, 8); break;
    case 0x04: { uint8_t hb = 0x0A; send(BAP_STATUS, 0x04, &hb, 1); break; }
    case 0x01: {
        update_sign();
        uint16_t n = bap_getall(&props, buf);
        send(BAP_STATUS, 0x01, buf, n);
        sign_dirty = false;
        break;
    }
    default: {
        if (r->fct == 0x10) update_sign();
        uint16_t l = bap_prop(&props, r->fct, buf);
        if (l) send(BAP_STATUS, r->fct, buf, l);
        else vlog("Get Fkt %02X unbekannt", r->fct);
        if (r->fct == 0x10) sign_dirty = false;
    }
    }
}

/* ------------------------------------------------------------ Empfang */

static void on_rx(const twai_message_t *m)
{
    int64_t t = now_ms();
    t_rx_any = t;
    if (bus_dead) { bus_dead = false; vlog("Bus wieder wach (Empfang ID %lX)", (unsigned long)m->identifier); }
    if (!m->extd) {
        if (m->identifier == ID_KLEMMEN && m->data_length_code >= 3) {
            bool k = (m->data[2] >> 1) & 1;
            if (!t_klemmen || k != kl15) vlog("Klemme 15 %s (0x3C0)", k ? "an" : "aus");
            kl15 = k;
            t_klemmen = t;
        }
        return;
    }
    if ((m->identifier & 0x1FFFFF00u) == 0x17332100u && g_cfg.trace) {
        char h[30]; int p = 0;
        for (int i = 0; i < m->data_length_code; i++) p += snprintf(h + p, sizeof(h) - p, "%02X ", m->data[i]);
        vlog("RX %08lX %s", (unsigned long)m->identifier, h);
    }
    if (m->identifier == BAP_ID_CAM) {
        if (!yielded()) vlog("Fremder Kamera-Sender (App ueber MX+) erkannt -> Board schweigt");
        t_foreign = t;
        n_foreign++;
        return;
    }
    if (m->identifier != BAP_ID_KOMBI || m->data_length_code < 2) return;
    bap_msg_t b;
    if (!bap_parse(m->data, m->data_length_code, &b) || b.multi || b.lsg != BAP_LSG_VZA) return;
    t_kombi = t;
    n_req++;
    snprintf(last_kombi, sizeof(last_kombi), "op%u fkt%02X", b.op, b.fct);
    if (b.op == BAP_GET || b.op == BAP_SET || b.op == BAP_SETGET) {
        req_t r = {.op = b.op, .fct = b.fct, .len = b.len > 6 ? 6 : b.len};
        memcpy(r.data, b.data, r.len);
        xQueueSend(q_req, &r, 0);
    }
}

static void rx_task(void *a)
{
    twai_message_t m;
    for (;;) {
        if (!can_ok) { vTaskDelay(pdMS_TO_TICKS(100)); continue; }
        if (twai_receive(&m, pdMS_TO_TICKS(100)) == ESP_OK) on_rx(&m);
    }
}

/* -------------------------------------------------------------- Ablauf */

static bool power_active(void)
{
    if (g_cfg.pwr == PWR_KL15) return true;
    int64_t t = now_ms();
    if (t_klemmen && t - t_klemmen < 2000) return kl15;
    if (t_kombi && t - t_kombi < (int64_t)g_cfg.idle_min * 60000) return true;
    return board_volt_mv() >= 13000;
}

static bool active(void)
{
    return g_cfg.enabled && can_ok && !bus_dead && !yielded() && power_active();
}

static void check_bus(void)
{
    if (!can_ok) return;
    uint32_t al;
    if (twai_read_alerts(&al, 0) == ESP_OK && (al & TWAI_ALERT_BUS_RECOVERED)) {
        twai_start();
        vlog("CAN nach Bus-off wieder gestartet");
    }
    twai_status_info_t s;
    if (twai_get_status_info(&s) != ESP_OK) return;
    bool quiet = now_ms() - t_rx_any > 500;
    if (s.state == TWAI_STATE_BUS_OFF) {
        if (quiet) {
            bus_dead = true; t_dead = now_ms();
            can_reset("bus off, keine Quittung");
        } else {
            twai_initiate_recovery();
        }
        return;
    }
    if (s.tx_error_counter >= 128 && quiet && !bus_dead) {
        bus_dead = true; t_dead = now_ms();
        vlog("Keine Quittung (TEC %lu), Bus schlaeft -> still", (unsigned long)s.tx_error_counter);
        can_reset("error passive");
    }
}

static void vze_task(void *a)
{
    int64_t t_hb = 0, t_sign = 0;
    uint32_t n_dead_retry = 0;
    for (;;) {
        req_t r;
        if (xQueueReceive(q_req, &r, pdMS_TO_TICKS(20)) == pdTRUE) {
            if (g_cfg.enabled && !yielded()) answer(&r);
            continue;
        }
        check_bus();
        int64_t t = now_ms();

        bool y = yielded();
        if (yielded_prev && !y) {
            vlog("App sendet seit %u s nicht mehr -> Board uebernimmt", g_cfg.holdoff_s);
            sign_dirty = true;
        }
        yielded_prev = y;

        if (bus_dead && g_cfg.pwr == PWR_KL15 && t - t_dead > RETRY_DEAD_MS) {
            bus_dead = false;          /* versorgt = Zuendung an: neuer Versuch */
            if (++n_dead_retry <= 5 || n_dead_retry % 60 == 0) vlog("neuer Sendeversuch (%lu)", (unsigned long)n_dead_retry);
        }

        if (g_cfg.test && !manual_on && t - t_test > (int64_t)g_cfg.test_step_s * 1000) {
            uint8_t from = g_cfg.test_from, to = g_cfg.test_to < g_cfg.test_from ? g_cfg.test_from : g_cfg.test_to;
            test_type = (test_type < from || test_type >= to) ? from : test_type + 1;
            t_test = t;
            sign_dirty = true;
            vlog("TEST: Schild Typ %02X Wert %u (dez) -> bitte MFA-Anzeige notieren", test_type, g_cfg.test_val);
        }

        if (!active()) continue;
        if (t - t_hb >= HB_MS) {
            uint8_t hb = 0x0A;
            send(BAP_HB, 0x04, &hb, 1);
            t_hb = t;
        }
        if (sign_dirty || (g_cfg.sign_rep_s && t - t_sign >= (int64_t)g_cfg.sign_rep_s * 1000)) {
            bool d = sign_dirty;
            sign_dirty = false;
            t_sign = t;
            if (d) send_sign("neu");
            else { update_sign(); send(BAP_STATUS, 0x10, props.signs, BAP_SIGNS_LEN); }
        }
    }
}

/* ------------------------------------------------------- Schnittstelle */

void vze_sign_changed(void) { sign_dirty = true; t_test = 0; }

void vze_manual_sign(uint8_t type, uint8_t val, uint8_t extra)
{
    if (type == 255) { manual_on = false; vlog("manuelles Schild aus"); }
    else {
        manual[0] = type; manual[1] = val; manual[2] = extra; manual_on = true;
        vlog("manuelles Schild %02X %02X %02X", type, val, extra);
    }
    sign_dirty = true;
}

bool vze_can_ok(void) { return can_ok; }

uint32_t vze_rx_idle_ms(void)
{
    if (!t_rx_any) return UINT32_MAX;
    int64_t d = now_ms() - t_rx_any;
    return d > 0x7FFFFFFF ? 0x7FFFFFFF : (uint32_t)d;
}

static long ago(int64_t t) { return t ? (long)((now_ms() - t) / 1000) : -1; }

int vze_json(char *o, int n)
{
    twai_status_info_t s = {0};
    if (can_ok) twai_get_status_info(&s);
    const char *st = !can_ok ? "aus" : s.state == TWAI_STATE_RUNNING ? "laeuft" :
                     s.state == TWAI_STATE_BUS_OFF ? "bus-off" : s.state == TWAI_STATE_RECOVERING ? "erholt" : "gestoppt";
    return snprintf(o, n,
        "{\"aktiv\":%d,\"app_sendet\":%d,\"app_vor_s\":%ld,\"bus_schlaeft\":%d,\"can\":\"%s\",\"tec\":%lu,\"rec\":%lu,"
        "\"kombi_anfragen\":%lu,\"kombi_vor_s\":%ld,\"kombi_letzte\":\"%s\",\"tx\":%lu,\"tx_fehler\":%lu,"
        "\"fremd_frames\":%lu,\"abbrueche\":%lu,\"rx_vor_ms\":%ld,\"kl15\":%d,\"kl15_quelle\":\"%s\","
        "\"schild\":\"%02X %02X %02X\",\"test\":%d,\"manuell\":%d,\"vza_ein\":%u}",
        active(), yielded(), ago(t_foreign), bus_dead, st, (unsigned long)s.tx_error_counter,
        (unsigned long)s.rx_error_counter, (unsigned long)n_req, ago(t_kombi), last_kombi,
        (unsigned long)n_tx, (unsigned long)n_tx_fail, (unsigned long)n_foreign, (unsigned long)n_abort,
        t_rx_any ? (long)(now_ms() - t_rx_any) : -1L,
        (t_klemmen && now_ms() - t_klemmen < 2000) ? (int)kl15 : -1,
        (t_klemmen && now_ms() - t_klemmen < 2000) ? "0x3C0" : "unbekannt",
        props.signs[0], props.signs[1], props.signs[2], g_cfg.test, manual_on, props.vza_on);
}

void vze_start(void)
{
    bap_props_default(&props);
    update_sign();
    q_req = xQueueCreate(16, sizeof(req_t));
    can_ok = can_install();
    vlog("CAN 500 kbit/s TX%d RX%d: %s; Kamera 0x%08lX, Kombi 0x%08lX, Versorgung %s, Platzhalter %02X %02X %02X%s",
         PIN_CAN_TX, PIN_CAN_RX, can_ok ? "ok" : "FEHLER", (unsigned long)BAP_ID_CAM, (unsigned long)BAP_ID_KOMBI,
         g_cfg.pwr == PWR_KL15 ? "Kl.15" : "Kl.30", g_cfg.ph[0], g_cfg.ph[1], g_cfg.ph[2], g_cfg.test ? ", TESTMODUS" : "");
    xTaskCreatePinnedToCore(rx_task, "can_rx", 4096, NULL, 10, NULL, 1);
    xTaskCreatePinnedToCore(vze_task, "vze", 4096, NULL, 9, NULL, 1);
}
