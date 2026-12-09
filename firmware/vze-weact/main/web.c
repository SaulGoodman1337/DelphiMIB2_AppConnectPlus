/*
 * WLAN-AP (WPA2, SSID/Passwort aus den Einstellungen, 192.168.4.1) und HTTP-Server.
 *
 * API (fuer Browser und AppConnect+):
 *   GET  /                Bedienseite
 *   GET  /api/status      JSON: Firmware, Partition, OTA-Zustand, Spannung, SD, CAN/BAP-Zustand
 *   GET  /api/config      JSON der Einstellungen (ohne Passwort)
 *   POST /api/config      key=value&key=value (application/x-www-form-urlencoded), speichert ins NVS
 *   GET  /api/log         RAM-Log (letzte 16 KiB)
 *   GET  /api/sdlog       vze.log von der microSD (?old=1: vze_old.log)
 *   POST /api/ota         App-Image (vze-weact.bin) als Rohdaten; ?reboot=0 = erst beim naechsten Start
 *   POST /api/cmd         reboot | rollback | sign <typ> <wert> [<zusatz>] | sign off | defaults
 * OTA: geschrieben wird in die freie App-Partition. esp_ota_end prueft Image und SHA-256, zusaetzlich muss
 * der Projektname im Image "vze-weact" sein. Das neue Image startet "pending verify" und wird erst nach
 * 30 s fehlerfreiem Lauf mit laufendem CAN bestaetigt (main.c); sonst stellt der Bootloader das alte her.
 */
#include "web.h"
#include "cfg.h"
#include "vlog.h"
#include "vze.h"
#include "board.h"
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <ctype.h>
#include "freertos/FreeRTOS.h"
#include "freertos/task.h"
#include "esp_wifi.h"
#include "esp_netif.h"
#include "esp_event.h"
#include "esp_http_server.h"
#include "esp_ota_ops.h"
#include "esp_app_desc.h"
#include "esp_image_format.h"
#include "esp_system.h"
#include "esp_timer.h"

static httpd_handle_t srv;
static bool wifi_on;
static volatile int clients;
static volatile bool ota_busy;
static esp_netif_t *ap_netif;

static const char PAGE[] =
"<!DOCTYPE html><html><head><meta charset='utf-8'><meta name='viewport' content='width=device-width'>"
"<title>VZE-Kamera</title><style>body{font-family:sans-serif;margin:12px;max-width:640px}"
"pre{background:#eee;padding:6px;white-space:pre-wrap;font-size:12px}label{display:block;margin:4px 0}"
"input{width:110px}button{margin:4px 4px 4px 0;padding:6px 10px}</style></head><body>"
"<h2>VZE-Kamera (WeAct CAN485)</h2><pre id=s>...</pre>"
"<h3>Einstellungen</h3><form id=f></form><button onclick=save()>Speichern</button>"
"<h3>Firmware-Update</h3><input type=file id=fw style='width:auto'><br>"
"<label><input type=checkbox id=rb checked style='width:auto'> sofort neu starten</label>"
"<button onclick=ota()>Aufspielen</button><span id=o></span><br>"
"<button onclick=\"cmd('rollback')\">Auf vorige Firmware zurueck</button>"
"<button onclick=\"cmd('reboot')\">Neustart</button>"
"<h3>Versuch: Schild setzen</h3>Typ <input id=t value=1> Wert <input id=v value=50>"
"<button onclick=\"cmd('sign '+t.value+' '+v.value)\">Senden</button><button onclick=\"cmd('sign off')\">Aus</button>"
"<h3>Log</h3><button onclick=lg()>Neu laden</button> <a href=/api/sdlog>vze.log (SD)</a><pre id=l></pre>"
"<script>"
"const K=['enabled','pwr','wifi','trace','holdoff_s','sign_rep_s','idle_min','ph_type','ph_val','ph_extra',"
"'test','test_from','test_to','test_val','test_step_s','vdiv_milli','ssid','pass'];"
"async function st(){s.textContent=JSON.stringify(await (await fetch('/api/status')).json(),null,1)}"
"async function cf(){const c=await (await fetch('/api/config')).json();f.innerHTML=K.map(k=>"
"`<label>${k} <input name=${k} value='${c[k]==null?'':c[k]}'></label>`).join('')}"
"async function save(){const p=new URLSearchParams();for(const e of f.elements){if(e.name=='pass'&&!e.value)continue;p.append(e.name,e.value)}"
"alert(await (await fetch('/api/config',{method:'POST',body:p})).text());cf();st()}"
"async function cmd(c){alert(await (await fetch('/api/cmd',{method:'POST',body:c})).text());st()}"
"async function ota(){const x=fw.files[0];if(!x)return;o.textContent=' laeuft...';"
"const r=await fetch('/api/ota?reboot='+(rb.checked?1:0),{method:'POST',body:x});o.textContent=' '+await r.text()}"
"async function lg(){l.textContent=await (await fetch('/api/log')).text()}"
"st();cf();lg();setInterval(st,3000)</script></body></html>";

static esp_err_t h_root(httpd_req_t *r)
{
    httpd_resp_set_type(r, "text/html");
    return httpd_resp_send(r, PAGE, sizeof(PAGE) - 1);
}

static const char *ota_state_name(const esp_partition_t *p)
{
    esp_ota_img_states_t s;
    if (esp_ota_get_state_partition(p, &s) != ESP_OK) return "unbekannt";
    switch (s) {
    case ESP_OTA_IMG_NEW: return "neu";
    case ESP_OTA_IMG_PENDING_VERIFY: return "wird geprueft";
    case ESP_OTA_IMG_VALID: return "gueltig";
    case ESP_OTA_IMG_INVALID: return "ungueltig";
    case ESP_OTA_IMG_ABORTED: return "abgebrochen";
    default: return "unbestimmt";
    }
}

static esp_err_t h_status(httpd_req_t *r)
{
    static char b[1400];
    const esp_app_desc_t *d = esp_app_get_description();
    const esp_partition_t *run = esp_ota_get_running_partition();
    const esp_partition_t *oth = esp_ota_get_next_update_partition(NULL);
    esp_app_desc_t od;
    bool oth_ok = oth && esp_ota_get_partition_description(oth, &od) == ESP_OK;
    int n = snprintf(b, sizeof(b),
        "{\"firmware\":\"%s\",\"version\":\"%s\",\"gebaut\":\"%s %s\",\"idf\":\"%s\",\"partition\":\"%s\","
        "\"ota_zustand\":\"%s\",\"andere_partition\":\"%s\",\"laufzeit_s\":%lld,\"reset\":%d,"
        "\"spannung_mv\":%lu,\"sd\":%d,\"wlan_geraete\":%d,\"vze\":",
        d->project_name, d->version, d->date, d->time, d->idf_ver, run ? run->label : "?",
        run ? ota_state_name(run) : "?", oth_ok ? od.version : "-", esp_timer_get_time() / 1000000,
        (int)esp_reset_reason(), (unsigned long)board_volt_mv(), board_sd_ok(), clients);
    n += vze_json(b + n, sizeof(b) - n - 2);
    if (n > (int)sizeof(b) - 2) n = sizeof(b) - 2;
    b[n++] = '}';
    httpd_resp_set_type(r, "application/json");
    return httpd_resp_send(r, b, n);
}

static esp_err_t h_config_get(httpd_req_t *r)
{
    char b[600];
    int n = cfg_json(b, sizeof(b));
    httpd_resp_set_type(r, "application/json");
    return httpd_resp_send(r, b, n);
}

static void urldecode(char *s)
{
    char *o = s;
    for (; *s; s++) {
        if (*s == '+') *o++ = ' ';
        else if (*s == '%' && isxdigit((unsigned char)s[1]) && isxdigit((unsigned char)s[2])) {
            char h[3] = {s[1], s[2], 0};
            *o++ = (char)strtol(h, NULL, 16);
            s += 2;
        } else *o++ = *s;
    }
    *o = 0;
}

static int recv_all(httpd_req_t *r, char *b, int max)
{
    int len = r->content_len, got = 0;
    if (len >= max) return -1;
    while (got < len) {
        int k = httpd_req_recv(r, b + got, len - got);
        if (k == HTTPD_SOCK_ERR_TIMEOUT) continue;
        if (k <= 0) return -1;
        got += k;
    }
    b[got] = 0;
    return got;
}

static esp_err_t h_config_post(httpd_req_t *r)
{
    static char b[1024];
    if (recv_all(r, b, sizeof(b)) < 0) return httpd_resp_send_err(r, HTTPD_400_BAD_REQUEST, "zu lang");
    char reply[300]; int rn = 0;
    bool wifi_changed = false;
    cfg_t old = g_cfg;
    char *save = NULL;
    for (char *kv = strtok_r(b, "&", &save); kv; kv = strtok_r(NULL, "&", &save)) {
        char *eq = strchr(kv, '=');
        if (!eq) continue;
        *eq = 0;
        urldecode(kv); urldecode(eq + 1);
        if (!cfg_set(kv, eq + 1)) rn += snprintf(reply + rn, sizeof(reply) - rn, "ungueltig: %s\n", kv);
    }
    if (strcmp(old.ssid, g_cfg.ssid) || strcmp(old.pass, g_cfg.pass)) wifi_changed = true;
    bool ok = cfg_save();
    vlog("Einstellungen geaendert (%s)", ok ? "gespeichert" : "SPEICHERN FEHLGESCHLAGEN");
    vze_sign_changed();
    rn += snprintf(reply + rn, sizeof(reply) - rn, ok ? "gespeichert%s\n" : "Fehler beim Speichern%s\n",
                   wifi_changed ? ", WLAN-Daten gelten nach Neustart" : "");
    httpd_resp_set_type(r, "text/plain");
    return httpd_resp_send(r, reply, rn);
}

static esp_err_t h_log(httpd_req_t *r)
{
    static char b[16384];
    size_t n = vlog_dump(b, sizeof(b));
    httpd_resp_set_type(r, "text/plain; charset=utf-8");
    return httpd_resp_send(r, b, n);
}

static esp_err_t h_sdlog(httpd_req_t *r)
{
    char q[16] = {0}, v[4] = {0};
    bool old = httpd_req_get_url_query_str(r, q, sizeof(q)) == ESP_OK &&
               httpd_query_key_value(q, "old", v, sizeof(v)) == ESP_OK && v[0] == '1';
    if (!board_sd_ok()) return httpd_resp_send_err(r, HTTPD_404_NOT_FOUND, "keine microSD");
    vlog_flush();
    FILE *f = fopen(old ? SD_LOG_OLD : SD_LOG, "r");
    if (!f) return httpd_resp_send_err(r, HTTPD_404_NOT_FOUND, "keine Logdatei");
    httpd_resp_set_type(r, "text/plain; charset=utf-8");
    static char b[2048];
    size_t k;
    while ((k = fread(b, 1, sizeof(b), f)) > 0)
        if (httpd_resp_send_chunk(r, b, k) != ESP_OK) break;
    fclose(f);
    return httpd_resp_send_chunk(r, NULL, 0);
}

static void reboot_task(void *a)
{
    vTaskDelay(pdMS_TO_TICKS(1500));
    vlog_flush();
    esp_restart();
}

static void reboot_later(void)
{
    xTaskCreate(reboot_task, "reboot", 3072, NULL, 5, NULL);
}

static esp_err_t ota_fail(httpd_req_t *r, esp_ota_handle_t h, bool begun, const char *why)
{
    if (begun) esp_ota_abort(h);
    ota_busy = false;
    vlog("OTA abgebrochen: %s", why);
    httpd_resp_set_status(r, "400 Bad Request");
    httpd_resp_set_type(r, "text/plain");
    return httpd_resp_sendstr(r, why);
}

static esp_err_t h_ota(httpd_req_t *r)
{
    static char buf[4096];
    char q[24] = {0}, v[4] = {0};
    bool reboot = !(httpd_req_get_url_query_str(r, q, sizeof(q)) == ESP_OK &&
                    httpd_query_key_value(q, "reboot", v, sizeof(v)) == ESP_OK && v[0] == '0');
    const esp_partition_t *p = esp_ota_get_next_update_partition(NULL);
    esp_ota_handle_t h = 0;
    if (ota_busy) return httpd_resp_send_err(r, HTTPD_400_BAD_REQUEST, "Update laeuft bereits");
    if (!p) return httpd_resp_send_err(r, HTTPD_500_INTERNAL_SERVER_ERROR, "keine OTA-Partition");
    if (r->content_len < 1024 || r->content_len > p->size) return httpd_resp_send_err(r, HTTPD_400_BAD_REQUEST, "Groesse passt nicht");
    ota_busy = true;
    vlog("OTA: %d Byte nach %s", r->content_len, p->label);
    int left = r->content_len;
    bool begun = false, first = true;
    while (left > 0) {
        int k = httpd_req_recv(r, buf, left < (int)sizeof(buf) ? left : (int)sizeof(buf));
        if (k == HTTPD_SOCK_ERR_TIMEOUT) continue;
        if (k <= 0) return ota_fail(r, h, begun, "Verbindung abgebrochen");
        if (first) {
            first = false;
            size_t off = sizeof(esp_image_header_t) + sizeof(esp_image_segment_header_t);
            if (k < (int)(off + sizeof(esp_app_desc_t)) || (uint8_t)buf[0] != ESP_IMAGE_HEADER_MAGIC)
                return ota_fail(r, h, begun, "kein ESP32-App-Image (bitte *-app-0x10000.bin, nicht komplett-0x0)");
            esp_app_desc_t nd;
            memcpy(&nd, buf + off, sizeof(nd));
            if (nd.magic_word != ESP_APP_DESC_MAGIC_WORD || strncmp(nd.project_name, "vze-weact", sizeof(nd.project_name)))
                return ota_fail(r, h, begun, "Image ist keine vze-weact-Firmware");
            vlog("OTA: neue Version %s", nd.version);
            if (esp_ota_begin(p, OTA_WITH_SEQUENTIAL_WRITES, &h) != ESP_OK)
                return ota_fail(r, h, false, "esp_ota_begin fehlgeschlagen");
            begun = true;
        }
        if (esp_ota_write(h, buf, k) != ESP_OK) return ota_fail(r, h, begun, "Schreiben fehlgeschlagen");
        left -= k;
    }
    if (esp_ota_end(h) != ESP_OK) { ota_busy = false; vlog("OTA: Image ungueltig (Pruefsumme)"); return httpd_resp_send_err(r, HTTPD_400_BAD_REQUEST, "Image ungueltig (Pruefsumme)"); }
    if (esp_ota_set_boot_partition(p) != ESP_OK) { ota_busy = false; return httpd_resp_send_err(r, HTTPD_500_INTERNAL_SERVER_ERROR, "Boot-Partition nicht gesetzt"); }
    ota_busy = false;
    vlog("OTA fertig, startet von %s %s", p->label, reboot ? "jetzt" : "beim naechsten Einschalten");
    vlog_flush();
    httpd_resp_set_type(r, "text/plain");
    httpd_resp_sendstr(r, reboot ? "OK, Neustart" : "OK, aktiv ab dem naechsten Einschalten");
    if (reboot) reboot_later();
    return ESP_OK;
}

static esp_err_t h_cmd(httpd_req_t *r)
{
    char b[96];
    if (recv_all(r, b, sizeof(b)) < 0) return httpd_resp_send_err(r, HTTPD_400_BAD_REQUEST, "zu lang");
    for (char *p = b; *p; p++) if (*p == '\r' || *p == '\n') *p = 0;
    httpd_resp_set_type(r, "text/plain");
    vlog("Befehl: %s", b);
    if (!strcmp(b, "reboot")) { httpd_resp_sendstr(r, "Neustart"); reboot_later(); return ESP_OK; }
    if (!strcmp(b, "rollback")) {
        const esp_partition_t *oth = esp_ota_get_next_update_partition(NULL);
        esp_app_desc_t od;
        if (!oth || esp_ota_get_partition_description(oth, &od) != ESP_OK)
            return httpd_resp_sendstr(r, "keine vorige Firmware vorhanden");
        esp_ota_img_states_t s;
        if (esp_ota_get_state_partition(oth, &s) == ESP_OK && (s == ESP_OTA_IMG_INVALID || s == ESP_OTA_IMG_ABORTED))
            return httpd_resp_sendstr(r, "vorige Firmware ist als ungueltig markiert");
        if (esp_ota_set_boot_partition(oth) != ESP_OK) return httpd_resp_sendstr(r, "Umschalten fehlgeschlagen");
        httpd_resp_sendstr(r, "zurueck auf vorige Firmware, Neustart");
        vlog("Rollback auf %s (%s)", oth->label, od.version);
        reboot_later();
        return ESP_OK;
    }
    if (!strcmp(b, "defaults")) {
        cfg_defaults(&g_cfg); cfg_save(); vze_sign_changed();
        return httpd_resp_sendstr(r, "Standardwerte gespeichert (WLAN-Daten nach Neustart)");
    }
    if (!strncmp(b, "sign", 4)) {
        if (strstr(b, "off")) { vze_manual_sign(255, 0, 0); return httpd_resp_sendstr(r, "manuelles Schild aus"); }
        unsigned t = 0, v = 0, e = 0;
        if (sscanf(b + 4, "%u %u %u", &t, &v, &e) < 2 || t > 254 || v > 255 || e > 255)
            return httpd_resp_sendstr(r, "sign <typ> <wert> [<zusatz>] (dezimal)");
        vze_manual_sign(t, v, e);
        return httpd_resp_sendstr(r, "gesetzt");
    }
    return httpd_resp_sendstr(r, "unbekannt: reboot | rollback | defaults | sign <typ> <wert> [<zusatz>] | sign off");
}

static void on_wifi(void *a, esp_event_base_t base, int32_t id, void *data)
{
    if (id == WIFI_EVENT_AP_STACONNECTED) { clients++; vlog("WLAN: Geraet verbunden (%d)", clients); }
    else if (id == WIFI_EVENT_AP_STADISCONNECTED) { if (clients > 0) clients--; vlog("WLAN: Geraet getrennt (%d)", clients); }
}

static void http_start(void)
{
    httpd_config_t c = HTTPD_DEFAULT_CONFIG();
    c.stack_size = 8192;
    c.max_uri_handlers = 12;
    c.recv_wait_timeout = 15;
    c.send_wait_timeout = 15;
    if (httpd_start(&srv, &c) != ESP_OK) { srv = NULL; vlog("HTTP-Server startet nicht"); return; }
    const httpd_uri_t u[] = {
        {.uri = "/", .method = HTTP_GET, .handler = h_root},
        {.uri = "/api/status", .method = HTTP_GET, .handler = h_status},
        {.uri = "/api/config", .method = HTTP_GET, .handler = h_config_get},
        {.uri = "/api/config", .method = HTTP_POST, .handler = h_config_post},
        {.uri = "/api/log", .method = HTTP_GET, .handler = h_log},
        {.uri = "/api/sdlog", .method = HTTP_GET, .handler = h_sdlog},
        {.uri = "/api/ota", .method = HTTP_POST, .handler = h_ota},
        {.uri = "/api/cmd", .method = HTTP_POST, .handler = h_cmd},
    };
    for (size_t i = 0; i < sizeof(u) / sizeof(u[0]); i++) httpd_register_uri_handler(srv, &u[i]);
}

void web_start(void)
{
    static bool inited;
    if (wifi_on) return;
    if (!inited) {
        esp_netif_init();
        esp_event_loop_create_default();
        ap_netif = esp_netif_create_default_wifi_ap();
        wifi_init_config_t ic = WIFI_INIT_CONFIG_DEFAULT();
        if (esp_wifi_init(&ic) != ESP_OK) { vlog("WLAN-Init fehlgeschlagen"); return; }
        esp_event_handler_register(WIFI_EVENT, ESP_EVENT_ANY_ID, on_wifi, NULL);
        inited = true;
    }
    wifi_config_t w = {0};
    strncpy((char *)w.ap.ssid, g_cfg.ssid, sizeof(w.ap.ssid));
    w.ap.ssid_len = strlen(g_cfg.ssid);
    strncpy((char *)w.ap.password, g_cfg.pass, sizeof(w.ap.password));
    w.ap.channel = 6;
    w.ap.max_connection = 3;
    w.ap.authmode = WIFI_AUTH_WPA2_PSK;
    esp_wifi_set_mode(WIFI_MODE_AP);
    esp_wifi_set_config(WIFI_IF_AP, &w);
    if (esp_wifi_start() != ESP_OK) { vlog("WLAN-Start fehlgeschlagen"); return; }
    wifi_on = true;
    http_start();
    vlog("WLAN-AP \"%s\" an, http://192.168.4.1/", g_cfg.ssid);
}

void web_stop(void)
{
    if (!wifi_on) return;
    if (srv) { httpd_stop(srv); srv = NULL; }
    esp_wifi_stop();
    wifi_on = false;
    clients = 0;
    vlog("WLAN-AP aus");
}

bool web_running(void) { return wifi_on; }
int web_clients(void) { return clients; }
bool web_ota_busy(void) { return ota_busy; }
