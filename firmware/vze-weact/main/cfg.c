#include "cfg.h"
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include "nvs.h"
#include "esp_mac.h"

cfg_t g_cfg;

void cfg_defaults(cfg_t *c)
{
    memset(c, 0, sizeof(*c));
    c->magic = CFG_MAGIC;
    c->enabled = 1;
    c->pwr = PWR_KL15;
    c->wifi = WIFI_ALWAYS;
    c->trace = 0;
    c->holdoff_s = 8;          /* App sendet den Heartbeat jede Sekunde, das Schild alle 6 s */
    c->sign_rep_s = 6;
    c->idle_min = 10;
    c->ph[0] = 0;              /* kein Schild (120 Nullbytes), am Auto getestet */
    c->test = 0;
    c->test_from = 1; c->test_to = 8; c->test_val = 50; c->test_step_s = 10;
    c->vdiv_milli = 12000;
    uint8_t mac[6] = {0};
    esp_read_mac(mac, ESP_MAC_WIFI_SOFTAP);
    snprintf(c->ssid, sizeof(c->ssid), "VZE-Kamera-%02X%02X", mac[4], mac[5]);
    strcpy(c->pass, "golf7vze");
}

void cfg_load(void)
{
    cfg_t c;
    size_t n = sizeof(c);
    nvs_handle_t h;
    cfg_defaults(&g_cfg);
    if (nvs_open("vze", NVS_READONLY, &h) != ESP_OK) return;
    if (nvs_get_blob(h, "cfg", &c, &n) == ESP_OK && n == sizeof(c) && c.magic == CFG_MAGIC) {
        c.ssid[32] = 0; c.pass[64] = 0;
        g_cfg = c;
    }
    nvs_close(h);
}

bool cfg_save(void)
{
    nvs_handle_t h;
    if (nvs_open("vze", NVS_READWRITE, &h) != ESP_OK) return false;
    bool ok = nvs_set_blob(h, "cfg", &g_cfg, sizeof(g_cfg)) == ESP_OK && nvs_commit(h) == ESP_OK;
    nvs_close(h);
    return ok;
}

static bool num(const char *v, long lo, long hi, long *out)
{
    char *e;
    long x = strtol(v, &e, 0);
    if (e == v || *e || x < lo || x > hi) return false;
    *out = x;
    return true;
}

bool cfg_set(const char *k, const char *v)
{
    long x;
    if (!strcmp(k, "enabled") && num(v, 0, 1, &x)) g_cfg.enabled = x;
    else if (!strcmp(k, "pwr") && num(v, 0, 1, &x)) g_cfg.pwr = x;
    else if (!strcmp(k, "wifi") && num(v, 0, 2, &x)) g_cfg.wifi = x;
    else if (!strcmp(k, "trace") && num(v, 0, 1, &x)) g_cfg.trace = x;
    else if (!strcmp(k, "holdoff_s") && num(v, 2, 600, &x)) g_cfg.holdoff_s = x;
    else if (!strcmp(k, "sign_rep_s") && num(v, 0, 600, &x)) g_cfg.sign_rep_s = x;
    else if (!strcmp(k, "idle_min") && num(v, 1, 240, &x)) g_cfg.idle_min = x;
    else if (!strcmp(k, "ph_type") && num(v, 0, 255, &x)) g_cfg.ph[0] = x;
    else if (!strcmp(k, "ph_val") && num(v, 0, 255, &x)) g_cfg.ph[1] = x;
    else if (!strcmp(k, "ph_extra") && num(v, 0, 255, &x)) g_cfg.ph[2] = x;
    else if (!strcmp(k, "test") && num(v, 0, 1, &x)) g_cfg.test = x;
    else if (!strcmp(k, "test_from") && num(v, 0, 255, &x)) g_cfg.test_from = x;
    else if (!strcmp(k, "test_to") && num(v, 0, 255, &x)) g_cfg.test_to = x;
    else if (!strcmp(k, "test_val") && num(v, 0, 255, &x)) g_cfg.test_val = x;
    else if (!strcmp(k, "test_step_s") && num(v, 2, 600, &x)) g_cfg.test_step_s = x;
    else if (!strcmp(k, "vdiv_milli") && num(v, 1000, 50000, &x)) g_cfg.vdiv_milli = x;
    else if (!strcmp(k, "ssid") && strlen(v) >= 1 && strlen(v) <= 32) strcpy(g_cfg.ssid, v);
    else if (!strcmp(k, "pass") && strlen(v) >= 8 && strlen(v) <= 63) strcpy(g_cfg.pass, v);
    else return false;
    return true;
}

int cfg_json(char *o, int n)
{
    return snprintf(o, n,
        "{\"enabled\":%u,\"pwr\":%u,\"wifi\":%u,\"trace\":%u,\"holdoff_s\":%u,\"sign_rep_s\":%u,"
        "\"idle_min\":%u,\"ph_type\":%u,\"ph_val\":%u,\"ph_extra\":%u,\"test\":%u,\"test_from\":%u,"
        "\"test_to\":%u,\"test_val\":%u,\"test_step_s\":%u,\"vdiv_milli\":%u,\"ssid\":\"%s\"}",
        g_cfg.enabled, g_cfg.pwr, g_cfg.wifi, g_cfg.trace, g_cfg.holdoff_s, g_cfg.sign_rep_s,
        g_cfg.idle_min, g_cfg.ph[0], g_cfg.ph[1], g_cfg.ph[2], g_cfg.test, g_cfg.test_from,
        g_cfg.test_to, g_cfg.test_val, g_cfg.test_step_s, g_cfg.vdiv_milli, g_cfg.ssid);
}
