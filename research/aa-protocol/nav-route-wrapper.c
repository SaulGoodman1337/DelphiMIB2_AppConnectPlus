/* Vorschlag fuer nav.c (RC-Nav-Trace): routeMessage-Slot des eigenen Nav-Endpoints
 * umbiegen. Bekannte Legacy-IDs (0x8003 Status, 0x8004 NextTurn, 0x8005 Distance)
 * gehen unveraendert an libautoreceiver (lib + 0x805f4). Alle anderen IDs, also die,
 * die das Telefon erst ab 1.6/1.7 schickt, werden mit Rohdaten in nav.log
 * geschrieben und mit 0 (= verarbeitet) quittiert. Damit ruft MessageRouter
 * (0x7f874) kein sendUnexpectedMessage mehr auf.
 *
 * Signatur laut libautoreceiver 0x805f4:
 *   int routeMessage(ep, uint8 channel, uint16 type, shared_ptr<IoBuffer> const *sp)
 *   IoBuffer *b = ((u32 *)sp)[1];  Nutzdaten = b[0] + b[2] + 2, Laenge = b[3] - b[2] - 2
 *   (die 2 Typ-Bytes sind schon abgezogen, genau wie in 0x80608..0x80624).
 * Laeuft im Receiver-Thread: nur formatieren und in den Ring, wie die anderen Callbacks.
 */
static const char f_unk[] = "U type=%x len=%u hex=%s\n";
#define NAV_UNK_MAX 96            /* 2*96 Hex + Kopf < NAV_LINE (256) */

static int nav_route(nav_ep *ep, unsigned char ch, unsigned short type, const u32 *sp)
{
    nav_state *n = nav;
    if (type >= 0x8003 && type <= 0x8005)
        return ((int (*)(nav_ep *, unsigned char, unsigned short, const u32 *))
                (n->lib + LIB_NAV_ROUTE))(ep, ch, type, sp);
    {
        char hex[2 * NAV_UNK_MAX + 1];
        const u32 *b = sp ? (const u32 *)sp[1] : 0;
        const unsigned char *p = 0;
        u32 len = 0, i, k;
        if (b && b[3] >= b[2] + 2) {
            p = (const unsigned char *)(b[0] + b[2] + 2);
            len = b[3] - b[2] - 2;
        }
        k = len < NAV_UNK_MAX ? len : NAV_UNK_MAX;
        for (i = 0; i < k; ++i) {
            hex[2 * i] = hexdig[p[i] >> 4];
            hex[2 * i + 1] = hexdig[p[i] & 15];
        }
        hex[2 * k] = 0;
        LOG3(n, f_unk, (int)type, (int)len, (int)hex);
    }
    return 0;
}

/* in nav_register() nach dem Kopieren der vtable:
 *     n->vt[VT_ROUTE] = (u32)nav_route;
 * (Die vtable-Pruefung davor bleibt unveraendert: ov[VT_ROUTE] == lib + LIB_NAV_ROUTE.)
 * LOG3 uebergibt hex als 3. vararg; %s liest genau dieses Argument (ARM32, int == Zeiger). */
