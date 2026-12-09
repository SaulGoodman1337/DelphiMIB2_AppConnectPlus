/* WLAN-Zugangspunkt + Weboberflaeche/HTTP-API: Status, Einstellungen, Log, OTA-Update, Rollback */
#pragma once
#include <stdbool.h>
void web_start(void);
void web_stop(void);
bool web_running(void);
/* Anzahl verbundener WLAN-Geraete */
int web_clients(void);
/* true, waehrend ein OTA-Upload laeuft */
bool web_ota_busy(void);
