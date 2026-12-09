/*
 * BAP fuer die Verkehrszeichenerkennung (VZA, LSG 0x21) - reine Logik ohne ESP-IDF, Hosttest in test/.
 *
 * Belegt am Auto (AppConnect+ 1.0.18..1.0.23 ueber MX+ und Gateway-Regel 0/1, 04.12.2026):
 *   Kombi (ASG) sendet auf 0x17332101, Kamera (FSG) antwortet auf 0x17332110, 29 Bit, 500 kbit/s.
 *   Header 16 Bit: 0 | Opcode(3) | LSG(6) | Fkt(6).
 *   Opcodes: 0 Set, 1 Get, 2 SetGet, 3 HeartbeatStatus, 4 Status, 5 StatusAck, 6 Ack, 7 Error.
 *   <= 6 Nutzbytes: ein Frame [Header(2), Daten].
 *   > 6: Start 0x80|len>>8, len&0xFF, Header(2), 4 Daten; Folge 0xC0|seq(4 Bit), bis 7 Daten.
 * Werte aus der Kamera-Firmware 5Q0 980 653 G SW 0060 (FD_1DATA 0x8F04 / 0x9AC8 / 0x9648):
 *   02 BAP_Config   03 00 21 00 03 04
 *   03 FunctionList 78 07 F0 00 00 00 00 00 (Fkt 01-04, 0D-13)
 *   04 HeartBeat    0A
 *   01 GetAll       je Eigenschaft 0D..13: <Fkt> <Laenge> <Daten>  (141 Byte)
 *   10 RoadSigns    120 Byte = 3 x 40 [Typ, Wert, Zusatz, 37 x 00]; Typ 01 = Tempolimit, Wert km/h
 */
#pragma once
#include <stdint.h>
#include <stddef.h>
#include <stdbool.h>

#define BAP_ID_KOMBI 0x17332101u
#define BAP_ID_CAM   0x17332110u
#define BAP_LSG_VZA  0x21

enum { BAP_SET = 0, BAP_GET = 1, BAP_SETGET = 2, BAP_HB = 3, BAP_STATUS = 4, BAP_ERROR = 7 };

#define BAP_SIGNS_LEN 120
#define BAP_MAX_FRAMES 24          /* 146 Byte GetAll -> 1 + ceil(142/7) = 22 Frames */

typedef struct {
    uint8_t vza_on;                /* 0D, setzbar */
    uint8_t setup;                 /* 0E */
    uint8_t opstate;               /* 0F, 00 = normal */
    uint8_t signs[BAP_SIGNS_LEN];  /* 10 */
    uint8_t p11[2];                /* 11, setzbar */
    uint8_t p12;                   /* 12 */
    uint8_t p13;                   /* 13 */
} bap_props_t;

typedef struct {
    uint8_t d[8];
    uint8_t n;
} bap_frame_t;

typedef struct {
    uint8_t op, lsg, fct;
    bool multi;                    /* Start- oder Folgeframe eines Mehrteilers */
    const uint8_t *data;
    uint8_t len;
} bap_msg_t;

extern const uint8_t BAP_CONFIG[6];
extern const uint8_t BAP_FLIST[8];

uint16_t bap_header(uint8_t op, uint8_t lsg, uint8_t fct);
/* Nachricht in CAN-Frames zerlegen; Rueckgabe Anzahl Frames (0 bei Fehler). */
int bap_segment(uint8_t op, uint8_t lsg, uint8_t fct, const uint8_t *data, uint16_t len,
                bap_frame_t *out, int max);
/* Einzelframe zerlegen; false, wenn zu kurz. */
bool bap_parse(const uint8_t *d, uint8_t n, bap_msg_t *m);

void bap_props_default(bap_props_t *p);
/* Schild 0 setzen (Typ 0 = leere Liste, alle 120 Byte 0). */
void bap_set_sign(bap_props_t *p, uint8_t type, uint8_t value, uint8_t extra);
/* Wert einer Eigenschaft 0D..13; Rueckgabe Laenge, 0 = unbekannt. */
uint16_t bap_prop(const bap_props_t *p, uint8_t fct, uint8_t *out);
/* GetAll-Antwort (TLV je 0D..13); out braucht >= 160 Byte. */
uint16_t bap_getall(const bap_props_t *p, uint8_t *out);
/* Set/SetGet vom Kombi auf eine setzbare Eigenschaft anwenden; true = uebernommen. */
bool bap_apply_set(bap_props_t *p, uint8_t fct, const uint8_t *data, uint8_t len);
