/* Hosttest fuer bap.c: gcc -I../main test_bap.c ../main/bap.c && ./a.out */
#include "bap.h"
#include <stdio.h>
#include <string.h>

static int fails = 0;
#define CHECK(c) do { if (!(c)) { printf("FEHLER %s:%d %s\n", __FILE__, __LINE__, #c); fails++; } } while (0)

int main(void)
{
    bap_frame_t f[BAP_MAX_FRAMES];
    /* BAP_Config-Antwort: am Auto angenommen als 48 42 03 00 21 00 03 04 */
    int k = bap_segment(BAP_STATUS, BAP_LSG_VZA, 0x02, BAP_CONFIG, 6, f, BAP_MAX_FRAMES);
    const uint8_t cfg[8] = {0x48, 0x42, 0x03, 0x00, 0x21, 0x00, 0x03, 0x04};
    CHECK(k == 1 && f[0].n == 8 && !memcmp(f[0].d, cfg, 8));

    /* Get BAP_Config vom Kombi: 18 42 */
    const uint8_t req[2] = {0x18, 0x42};
    bap_msg_t m;
    CHECK(bap_parse(req, 2, &m) && m.op == BAP_GET && m.lsg == 0x21 && m.fct == 0x02 && !m.multi);

    /* FunctionList (8 Byte) -> Mehrteiler 80 08 48 43 78 07 F0 00 | C0 00 00 00 00 */
    k = bap_segment(BAP_STATUS, BAP_LSG_VZA, 0x03, BAP_FLIST, 8, f, BAP_MAX_FRAMES);
    const uint8_t fl0[8] = {0x80, 0x08, 0x48, 0x43, 0x78, 0x07, 0xF0, 0x00};
    CHECK(k == 2 && !memcmp(f[0].d, fl0, 8) && f[1].d[0] == 0xC0 && f[1].n == 5);

    /* HeartbeatStatus 38 44 0A */
    uint8_t hb = 0x0A;
    k = bap_segment(BAP_HB, BAP_LSG_VZA, 0x04, &hb, 1, f, BAP_MAX_FRAMES);
    CHECK(k == 1 && f[0].n == 3 && f[0].d[0] == 0x38 && f[0].d[1] == 0x44 && f[0].d[2] == 0x0A);

    /* RoadSigns leer: 120 Nullbytes, 18 Frames, Header 48 50 */
    bap_props_t p;
    bap_props_default(&p);
    bap_set_sign(&p, 0, 0, 0);
    uint8_t buf[160];
    CHECK(bap_prop(&p, 0x10, buf) == 120);
    for (int i = 0; i < 120; i++) CHECK(buf[i] == 0);
    k = bap_segment(BAP_STATUS, BAP_LSG_VZA, 0x10, buf, 120, f, BAP_MAX_FRAMES);
    CHECK(k == 18 && f[0].d[0] == 0x80 && f[0].d[1] == 120 && f[0].d[2] == 0x48 && f[0].d[3] == 0x50);
    CHECK(f[17].d[0] == (0xC0 | (16 & 0x0F)) && f[17].n == 1 + (120 - 4 - 16 * 7));

    /* Tempolimit 50: 01 32 00 */
    bap_set_sign(&p, 1, 50, 0);
    bap_prop(&p, 0x10, buf);
    CHECK(buf[0] == 1 && buf[1] == 0x32 && buf[2] == 0 && buf[3] == 0);

    /* GetAll: TLV 0D..13 = 7*2 + 1+1+1+120+2+1+1 = 141 Byte */
    uint16_t n = bap_getall(&p, buf);
    CHECK(n == 141);
    CHECK(buf[0] == 0x0D && buf[1] == 1 && buf[2] == 1);
    CHECK(buf[9] == 0x10 && buf[10] == 120 && buf[11] == 1 && buf[12] == 50);
    k = bap_segment(BAP_STATUS, BAP_LSG_VZA, 0x01, buf, n, f, BAP_MAX_FRAMES);
    CHECK(k == 1 + (141 - 4 + 6) / 7);

    /* Set 0D = 00 vom Kombi */
    const uint8_t s0d[1] = {0};
    CHECK(bap_apply_set(&p, 0x0D, s0d, 1) && p.vza_on == 0);
    CHECK(!bap_apply_set(&p, 0x10, s0d, 1));

    /* Mehrteiler-Erkennung */
    const uint8_t mf[2] = {0x80, 0x10};
    CHECK(bap_parse(mf, 2, &m) && m.multi);

    printf(fails ? "%d Fehler\n" : "alle BAP-Tests gruen\n", fails);
    return fails != 0;
}
