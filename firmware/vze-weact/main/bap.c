/* BAP VZA - siehe bap.h */
#include "bap.h"
#include <string.h>

const uint8_t BAP_CONFIG[6] = {0x03, 0x00, 0x21, 0x00, 0x03, 0x04};
const uint8_t BAP_FLIST[8]  = {0x78, 0x07, 0xF0, 0x00, 0x00, 0x00, 0x00, 0x00};

uint16_t bap_header(uint8_t op, uint8_t lsg, uint8_t fct)
{
    return (uint16_t)(((op & 7u) << 12) | ((lsg & 0x3Fu) << 6) | (fct & 0x3Fu));
}

int bap_segment(uint8_t op, uint8_t lsg, uint8_t fct, const uint8_t *data, uint16_t len,
                bap_frame_t *out, int max)
{
    uint16_t h = bap_header(op, lsg, fct);
    if (max < 1 || len > 0x0FFF) return 0;
    if (len <= 6) {
        out[0].d[0] = h >> 8; out[0].d[1] = h & 0xFF;
        if (len) memcpy(&out[0].d[2], data, len);
        out[0].n = 2 + len;
        return 1;
    }
    int k = 0;
    out[k].d[0] = 0x80 | ((len >> 8) & 0x0F);
    out[k].d[1] = len & 0xFF;
    out[k].d[2] = h >> 8; out[k].d[3] = h & 0xFF;
    memcpy(&out[k].d[4], data, 4);
    out[k].n = 8;
    k++;
    uint16_t i = 4; uint8_t seq = 0;
    while (i < len) {
        if (k >= max) return 0;
        uint16_t n = (len - i) > 7 ? 7 : (len - i);
        out[k].d[0] = 0xC0 | (seq++ & 0x0F);
        memcpy(&out[k].d[1], &data[i], n);
        out[k].n = 1 + n;
        i += n; k++;
    }
    return k;
}

bool bap_parse(const uint8_t *d, uint8_t n, bap_msg_t *m)
{
    memset(m, 0, sizeof(*m));
    if (n < 1) return false;
    if (d[0] & 0x80) { m->multi = true; return true; }
    if (n < 2) return false;
    uint16_t h = (d[0] << 8) | d[1];
    m->op = (h >> 12) & 7; m->lsg = (h >> 6) & 0x3F; m->fct = h & 0x3F;
    m->data = &d[2]; m->len = n - 2;
    return true;
}

void bap_props_default(bap_props_t *p)
{
    memset(p, 0, sizeof(*p));
    p->vza_on = 0x01;     /* Werte wie App 1.0.23 (am Auto angenommen) */
}

void bap_set_sign(bap_props_t *p, uint8_t type, uint8_t value, uint8_t extra)
{
    memset(p->signs, 0, sizeof(p->signs));
    if (type == 0) return;
    p->signs[0] = type; p->signs[1] = value; p->signs[2] = extra;
}

uint16_t bap_prop(const bap_props_t *p, uint8_t fct, uint8_t *out)
{
    switch (fct) {
    case 0x0D: out[0] = p->vza_on; return 1;
    case 0x0E: out[0] = p->setup; return 1;
    case 0x0F: out[0] = p->opstate; return 1;
    case 0x10: memcpy(out, p->signs, BAP_SIGNS_LEN); return BAP_SIGNS_LEN;
    case 0x11: out[0] = p->p11[0]; out[1] = p->p11[1]; return 2;
    case 0x12: out[0] = p->p12; return 1;
    case 0x13: out[0] = p->p13; return 1;
    default: return 0;
    }
}

uint16_t bap_getall(const bap_props_t *p, uint8_t *out)
{
    uint16_t n = 0;
    for (uint8_t f = 0x0D; f <= 0x13; f++) {
        uint16_t l = bap_prop(p, f, &out[n + 2]);
        out[n] = f; out[n + 1] = (uint8_t)l;
        n += 2 + l;
    }
    return n;
}

bool bap_apply_set(bap_props_t *p, uint8_t fct, const uint8_t *data, uint8_t len)
{
    if (fct == 0x0D && len >= 1) { p->vza_on = data[0]; return true; }
    if (fct == 0x11 && len >= 2) { p->p11[0] = data[0]; p->p11[1] = data[1]; return true; }
    return false;
}
