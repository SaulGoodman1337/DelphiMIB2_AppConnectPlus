/* Einstellungen im NVS (Namensraum "vze", Blob "cfg"), aenderbar ueber die Weboberflaeche */
#pragma once
#include <stdint.h>
#include <stdbool.h>

enum { PWR_KL15 = 0, PWR_KL30 = 1 };
enum { WIFI_OFF = 0, WIFI_ALWAYS = 1, WIFI_BOOT15 = 2 };

typedef struct {
    uint16_t magic;          /* CFG_MAGIC, sonst Standardwerte */
    uint8_t  enabled;        /* 1 = Kamera spielen */
    uint8_t  pwr;            /* PWR_KL15: aktiv solange versorgt; PWR_KL30: Klemmenstatus/Spannung + Schlaf */
    uint8_t  wifi;           /* WIFI_* */
    uint8_t  trace;          /* 1 = alle 0x173321xx-Frames ins Log */
    uint16_t holdoff_s;      /* so lange nach dem letzten App-Frame (0x17332110 fremd) still bleiben */
    uint16_t sign_rep_s;     /* RoadSigns zyklisch wiederholen, 0 = nur bei Aenderung */
    uint16_t idle_min;       /* PWR_KL30 ohne Klemmenstatus: aktiv bis so lange nach der letzten Kombi-Anfrage */
    uint8_t  ph[3];          /* Platzhalter Schild 0: Typ, Wert, Zusatz; Typ 0 = leere Liste */
    uint8_t  test;           /* 1 = Testmodus: Schildtypen test_from..test_to nacheinander */
    uint8_t  test_from, test_to, test_val;
    uint16_t test_step_s;
    uint16_t vdiv_milli;     /* Spannungsteiler x1000 (WeAct: 1:12 -> 12000) */
    char     ssid[33];
    char     pass[65];
} cfg_t;

#define CFG_MAGIC 0x5A02

extern cfg_t g_cfg;

void cfg_defaults(cfg_t *c);
void cfg_load(void);
bool cfg_save(void);
/* key=value setzen (Web/Befehl); false = unbekannter Schluessel oder ungueltiger Wert */
bool cfg_set(const char *key, const char *val);
/* Einstellungen als JSON-Objekt */
int cfg_json(char *out, int n);
