/* RC20 media metadata (issues #4/#9): announce the OEM
 * MediaPlaybackStatusEndpoint of libautoreceiver to the phone and publish
 * what it sends (title, artist, album, playlist, duration, playback state,
 * position, source app, cover art) as files in RAM for the HMI side.
 * Nothing is written to DSI, BAP, the datapool or the phone.
 *
 * Same scheme as the nav/phone traces: one object of the OEM class with our
 * static callback object, registered from nav_gal_start (hook 0x11eb94),
 * first free service id from 9. AndroidAuto itself never creates this
 * endpoint (PR #41).
 *
 * Config: media=0 (default) does nothing: no allocation, thread, file or
 * registration. media=1 announces the service. media_log= log name or path
 * (default media.log in <card>/mods/log).
 *
 * Output (RAM, written by our thread, never by the receiver thread):
 *   /ramdisk/sdmods/media/now.txt   key=value lines, UTF-8, ends with "end=<seq>"
 *   /ramdisk/sdmods/media/cover0|1  raw album art bytes as sent (JPEG/PNG),
 *                                   alternating, now.txt names the current one
 * There is no rename() import in AndroidAuto, so a reader must accept now.txt
 * only when the first line "seq=N" and the last line "end=N" match, and must
 * read the cover file named by the matching now.txt.
 *
 * Layout evidence (libautoreceiver SHA-256 e14aa58d...c92d, ELF VAs):
 *   vtable 0x1170d8 (same slot order as NavigationStatusEndpoint),
 *   D1 0x7e3d0, routeMessage 0x7e258 (0x8001 status, 0x8003 metadata),
 *   addDiscoveryInfo 0x7d64c (reads only the service id +0xc, empty
 *   MediaPlaybackStatusService). Object 0x1c bytes: ProtocolEndpointBase
 *   +0..+0x10, +0x14 refcount*, +0x18 callback* (destructors 0x7e3d0/0x7e470).
 *   handleMediaPlaybackMetadata 0x7d734 calls callback vtable +0xc with
 *   {string song +0, album +0x1c, artist +0x38, album_art +0x54,
 *    playlist +0x70, int duration_s +0x8c, int rating +0x90}
 *   (proto fields 1 song +4, 2 artist +8, 3 album +0xc, 4 art +0x10,
 *    5 playlist +0x14, 6 duration +0x18, 7 rating +0x1c, Serialize 0xbbed8).
 *   handleMediaPlaybackStatus 0x7de0c calls callback vtable +8 with
 *   {int state +0, string source +4, u32 seconds +0x20, u8 shuffle +0x24,
 *    repeat +0x25, repeat_one +0x26}; state 1 stopped, 2 playing, 3 paused.
 *   The temporaries are destroyed after the call: copy, never keep pointers.
 */

#define LIB_MEDIA_VTABLE 0x1170d8u
#define LIB_MEDIA_D1     0x7e3d0u
#define LIB_MEDIA_ROUTE  0x7e258u
#define LIB_MEDIA_DISC   0x7d64cu
#define MEDIA_EP_SIZE    0x1c

#ifndef MEDIA_HOST_TEST
#define oem_malloc  ((void *(*)(u32))0x104a34)
#define oem_mkdir   ((int (*)(const char *, int))0x104a28)
#endif
#define QNX_TRUNC_FLAGS (0x1 | 0x100 | 0x200)   /* O_WRONLY | O_CREAT | O_TRUNC */

#define MEDIA_TXT 256           /* per text field incl. NUL */
#define MEDIA_ART_MAX (512u * 1024u)

typedef struct {
    char title[MEDIA_TXT], artist[MEDIA_TXT], album[MEDIA_TXT], playlist[MEDIA_TXT], app[MEDIA_TXT];
    int duration, rating;
    int state, seconds, shuffle, repeat, repeat_one;
    int conn;                   /* 1 while the channel is open */
    u32 art_len, art_gen;       /* art_gen counts metadata messages with art */
} media_snap;

typedef struct {
    const void *callback_vt;    /* callback object = &callback_vt */
    nav_state *log;             /* ring + log file (nav.c helpers) */
    volatile int lock;
    volatile u32 gen;           /* changes of cur */
    media_snap cur;             /* written by the receiver thread under lock */
    unsigned char *art;         /* MEDIA_ART_MAX, under lock */
    media_snap out;             /* writer copy */
    unsigned char *art_out;
    u32 written_gen, written_art_gen, seq, cover_idx;
    int last_state;
    char line[2048];
} media_state;

extern media_state *media;      /* aa.ld: in the zc slack (RC20) */

static const char media_default_log[] = "media.log";
static const char media_dir[] = "/ramdisk/sdmods/media";
static const char media_now[] = "/ramdisk/sdmods/media/now.txt";
static const char media_cover0[] = "/ramdisk/sdmods/media/cover0";
static const char media_cover1[] = "/ramdisk/sdmods/media/cover1";
static const char media_head[] = "# aa-media v1: s.ms kind fields (RC20 media metadata)\n";
static const char f_mbegin[] = "B lib=%x gal=%x\n";
static const char f_mmeta[] = "M dur=%d rating=%d art=%u %.0d%.0d%.0dtitle=%s\n";
static const char f_mstate[] = "S state=%d pos=%d shuffle=%d repeat=%d one=%d\n";
static const char f_mbig[] = "W art too large: %u bytes, dropped\n";
static const char f_mbusy[] = "W busy, update dropped\n";
static const char f_now_fmt[] =
    "seq=%u\nconn=%d\nstate=%d\npos=%d\ndur=%d\nshuffle=%d\nrepeat=%d\nrepeat_one=%d\nrating=%d\n";
static const char f_now_cover[] = "cover=%s\ncoverlen=%u\ncovergen=%u\n";
static const char f_now_end[] = "end=%u\n";
static const char k_title[] = "title=";
static const char k_artist[] = "artist=";
static const char k_album[] = "album=";
static const char k_playlist[] = "playlist=";
static const char k_app[] = "app=";
static const char k_nl[] = "\n";

static media_state *media_of(void *self)
{
    return (media_state *)self;   /* callback_vt is the first member */
}

/* Bounded wait: the receiver thread may wait a few ms, never forever. */
static int media_lock(media_state *m)
{
    int i;
    for (i = 0; i < 20; ++i) {
        if (__atomic_exchange_n(&m->lock, 1, __ATOMIC_ACQUIRE) == 0) return 1;
        oem_delay(1);
    }
    return 0;
}

static void media_unlock(media_state *m)
{
    __atomic_store_n(&m->lock, 0, __ATOMIC_RELEASE);
}

/* Copy a std::string into a fixed field; control characters become spaces. */
static void media_str(char *dst, const void *s)
{
    u32 len, i;
    const unsigned char *p = str_data(s, &len);
    if (len > MEDIA_TXT - 1) len = MEDIA_TXT - 1;
    /* do not cut a UTF-8 sequence in half */
    while (len > 0 && len < MEDIA_TXT && p && (p[len] & 0xc0) == 0x80 && len == MEDIA_TXT - 1) --len;
    for (i = 0; i < len; ++i) {
        unsigned char ch = p[i];
        dst[i] = (char)(ch < 0x20 || ch == 0x7f ? ' ' : ch);
    }
    dst[len] = 0;
}

static void mcb_dtor(void *self) { (void)self; }   /* static object, never freed */

static void mcb_status(void *self, const char *st)
{
    media_state *m = media_of(self);
    if (!media_lock(m)) { LOG0(m->log, f_mbusy); return; }
    m->cur.state = *(const int *)st;
    media_str(m->cur.app, st + 4);
    m->cur.seconds = *(const int *)(st + 0x20);
    m->cur.shuffle = (unsigned char)st[0x24];
    m->cur.repeat = (unsigned char)st[0x25];
    m->cur.repeat_one = (unsigned char)st[0x26];
    m->cur.conn = 1;
    ++m->gen;
    media_unlock(m);
}

static void mcb_meta(void *self, const char *md)
{
    media_state *m = media_of(self);
    u32 alen;
    const unsigned char *art = str_data(md + 0x54, &alen);
    if (alen > MEDIA_ART_MAX) {
        LOG1(m->log, f_mbig, (int)alen);
        alen = 0;
    }
    if (!media_lock(m)) { LOG0(m->log, f_mbusy); return; }
    media_str(m->cur.title, md);
    media_str(m->cur.album, md + 0x1c);
    media_str(m->cur.artist, md + 0x38);
    media_str(m->cur.playlist, md + 0x70);
    m->cur.duration = *(const int *)(md + 0x8c);
    m->cur.rating = *(const int *)(md + 0x90);
    if (alen) oem_memcpy(m->art, art, alen);
    m->cur.art_len = alen;
    ++m->cur.art_gen;
    m->cur.conn = 1;
    ++m->gen;
    media_unlock(m);
}

/* +0 / +4 destructors, +8 status, +0xc metadata */
static const void *const media_cb_vtable[] = {
    (const void *)mcb_dtor, (const void *)mcb_dtor, (const void *)mcb_status, (const void *)mcb_meta,
};

/* ---- wrapped endpoint slots ---- */

static void media_opened(void *ep, unsigned char ch)
{
    media_state *m = media;
    ((void (*)(void *, unsigned char))(m->log->lib + LIB_EP_OPENED))(ep, ch);
    LOG1(m->log, f_open, ch);
    if (media_lock(m)) { m->cur.conn = 1; ++m->gen; media_unlock(m); }
}

/* Session end: forget everything so the HMI never shows a stale title. */
static int media_closed(void *ep, unsigned char ch)
{
    media_state *m = media;
    u32 i;
    LOG1(m->log, f_close, ch);
    if (media_lock(m)) {
        u32 g = m->cur.art_gen;
        for (i = 0; i < sizeof(media_snap); ++i) ((char *)&m->cur)[i] = 0;
        m->cur.art_gen = g + 1;
        ++m->gen;
        media_unlock(m);
    }
    return ((int (*)(void *, unsigned char))(m->log->lib + LIB_EP_CLOSED))(ep, ch);
}

/* routeMessage wrapper (crash under protocol 1.7 + cover, 2026-11-30).
 * 0x8001 status and 0x8003 metadata go unchanged to lib+0x7e258; each 0x8003
 * is logged with its length first, so a crash inside the library shows up
 * right after its "P" line. Any other type (the library would return -253
 * and MessageRouter would call sendUnexpectedMessage) is written to
 * media.log with up to 96 payload bytes and acknowledged with 0.
 * Buffer layout as in nav_route: sp = shared_ptr<IoBuffer>* {ctrl, IoBuffer*},
 * IoBuffer {data, ?, start, end}, payload = data + start + 2.
 * Runs in the receiver thread: format into the ring only. */
static const char f_mpkt[] = "P type=%x len=%u\n";
static const char f_munk[] = "U type=%x len=%u hex=%s\n";
#define MEDIA_UNK_MAX 96

static int media_route(void *ep, unsigned char ch, unsigned short type, const u32 *sp)
{
    media_state *m = media;
    const u32 *b = sp ? (const u32 *)sp[1] : 0;
    const unsigned char *p = 0;
    u32 len = 0;
    if (b && b[3] >= b[2] + 2) {
        p = (const unsigned char *)(b[0] + b[2] + 2);
        len = b[3] - b[2] - 2;
    }
    if (type == 0x8001 || type == 0x8003) {
        if (type == 0x8003) LOG3(m->log, f_mpkt, (int)type, (int)len, 0);
        return ((int (*)(void *, unsigned char, unsigned short, const u32 *))
                (m->log->lib + LIB_MEDIA_ROUTE))(ep, ch, type, sp);
    }
    {
        char hex[2 * MEDIA_UNK_MAX + 1];
        u32 i, k = len < MEDIA_UNK_MAX ? len : MEDIA_UNK_MAX;
        for (i = 0; i < k; ++i) {
            hex[2 * i] = hexdig[p[i] >> 4];
            hex[2 * i + 1] = hexdig[p[i] & 15];
        }
        hex[2 * k] = 0;
        LOG3(m->log, f_munk, (int)type, (int)len, (int)hex);
    }
    return 0;
}

/* ---- writer thread ---- */

static u32 media_put(char *buf, u32 pos, const char *s)
{
    while (*s && pos < sizeof(((media_state *)0)->line) - 1) buf[pos++] = *s++;
    return pos;
}

static u32 media_kv(char *buf, u32 pos, const char *k, const char *v)
{
    pos = media_put(buf, pos, k);
    pos = media_put(buf, pos, v);
    return media_put(buf, pos, k_nl);
}

static void media_write_file(const char *path, const void *data, u32 len)
{
    int fd = OEM_OPEN(path, QNX_TRUNC_FLAGS, 0644);
    if (fd < 0) return;
    if (len) oem_write(fd, data, len);
    OEM_CLOSE(fd);
}

static void media_publish(media_state *m)
{
    media_snap *o = &m->out;
    const char *cover = m->cover_idx ? media_cover1 : media_cover0;
    u32 pos;
    int t;
    if (o->art_gen != m->written_art_gen) {
        /* new art: write it to the other file, then point now.txt at it */
        m->cover_idx ^= 1;
        cover = m->cover_idx ? media_cover1 : media_cover0;
        media_write_file(cover, m->art_out, o->art_len);
        m->written_art_gen = o->art_gen;
    }
    ++m->seq;
    t = oem_snprintf(m->line, sizeof m->line, f_now_fmt, m->seq, o->conn, o->state, o->seconds,
                     o->duration, o->shuffle, o->repeat, o->repeat_one, o->rating);
    pos = t > 0 && t < (int)sizeof m->line ? (u32)t : 0;
    pos = media_kv(m->line, pos, k_title, o->title);
    pos = media_kv(m->line, pos, k_artist, o->artist);
    pos = media_kv(m->line, pos, k_album, o->album);
    pos = media_kv(m->line, pos, k_playlist, o->playlist);
    pos = media_kv(m->line, pos, k_app, o->app);
    t = oem_snprintf(m->line + pos, sizeof m->line - pos, f_now_cover,
                     o->art_len ? cover + sizeof media_dir : "", o->art_len, o->art_gen);
    if (t > 0 && pos + t < sizeof m->line) pos += t;
    t = oem_snprintf(m->line + pos, sizeof m->line - pos, f_now_end, m->seq);
    if (t > 0 && pos + t < sizeof m->line) pos += t;
    media_write_file(media_now, m->line, pos);
    if (o->state != m->last_state) {
        logf6(m->log, f_mstate, o->state, o->seconds, o->shuffle, o->repeat, o->repeat_one, 0, 0);
        m->last_state = o->state;
    }
}

static void media_flush_log(nav_state *n)
{
    u32 dropped = __atomic_exchange_n(&n->dropped, 0, __ATOMIC_RELAXED);
    if (dropped) LOG1(n, f_drop, (int)dropped);
    for (;;) {
        u32 len;
        if (!try_lock(n)) break;
        if (n->tail == n->head) { unlock(n); break; }
        {
            const char *src = n->slot[n->tail & (NAV_SLOTS - 1)];
            for (len = 0; src[len]; ++len) n->out[len] = src[len];
        }
        ++n->tail;
        unlock(n);
        oem_write(n->fd, n->out, len);
    }
}

THREAD_ENTRY static void *media_main(void *arg)
{
    media_state *m = (media_state *)arg;
    oem_write(m->log->fd, media_head, sizeof media_head - 1);
    oem_mkdir(media_dir, 0755);
    media_publish(m);             /* conn=0, empty: the HMI side sees "no data" */
    for (;;) {
        u32 g;
        oem_delay(200);
        g = __atomic_load_n(&m->gen, __ATOMIC_ACQUIRE);
        if (g != m->written_gen && media_lock(m)) {
            u32 old_art = m->out.art_gen;
            oem_memcpy(&m->out, &m->cur, sizeof(media_snap));
            if (m->out.art_gen != old_art && m->out.art_len)
                oem_memcpy(m->art_out, m->art, m->out.art_len);
            m->written_gen = m->gen;
            media_unlock(m);
            if (m->out.art_gen != old_art) {
                /* log the title of each new metadata message (media_str
                 * always terminates it; no stack copy: default thread stack) */
                logf6(m->log, f_mmeta, m->out.duration, m->out.rating, (int)m->out.art_len, 0, 0, 0,
                      m->out.title);
            }
            media_publish(m);
        }
        media_flush_log(m->log);
    }
    return 0;
}

/* ---- setup ---- */

static media_state *media_init(const struct cfg *c)
{
    media_state *m = (media_state *)OEM_NEW(sizeof(media_state));
    nav_state *n = (nav_state *)OEM_NEW(sizeof(nav_state));
    qnx_timespec ts;
    u32 i, tid;
    if (!m || !n) return 0;
    for (i = 0; i < sizeof(media_state); ++i) ((char *)m)[i] = 0;
    for (i = 0; i < sizeof(nav_state); ++i) ((char *)n)[i] = 0;
    m->art = (unsigned char *)oem_malloc(MEDIA_ART_MAX);
    m->art_out = (unsigned char *)oem_malloc(MEDIA_ART_MAX);
    if (!m->art || !m->art_out) return 0;
    m->callback_vt = media_cb_vtable;
    m->log = n;
    m->last_state = -1;
    n->refcount = 0x10000000;     /* never reaches 0: nothing ever deletes */
    if (oem_clock_gettime(QNX_CLOCK_MONOTONIC, &ts) == 0) n->sec0 = ts.sec;
    n->fd = log_open(c->str[S_MEDIA_LOG], media_default_log);
    if (n->fd < 0) return 0;      /* no log, no announcement */
    if (oem_pthread_create(&tid, 0, media_main, m) != 0) return 0;
    return m;
}

static void media_register(media_state *m, void *gal)
{
    nav_state *p = m->log;
    u32 lib = *(volatile u32 *)GOT_BT_VTABLE - LIB_BT_VTABLE;
    const u32 *ov = (const u32 *)(lib + LIB_MEDIA_VTABLE);
    u32 *ep, i, id;
    int ok = 0;
    LOG3(p, f_mbegin, (int)lib, (int)gal, 0);
    if (!(*(volatile u32 *)GOT_BT_VTABLE) || ov[2] != lib + LIB_MEDIA_D1 ||
        ov[VT_ROUTE] != lib + LIB_MEDIA_ROUTE || ov[VT_DISC] != lib + LIB_MEDIA_DISC ||
        !ep_slot_ok(ov[VT_OPENED], lib + LIB_EP_OPENED, AA_EP_OPENED) ||
        !ep_slot_ok(ov[VT_CLOSED], lib + LIB_EP_CLOSED, AA_EP_CLOSED)) {
        LOG0(p, f_vt);
        return;
    }
    ep = (u32 *)OEM_NEW(MEDIA_EP_SIZE);
    if (!ep) return;
    p->lib = lib;
    for (i = 0; i < VT_WORDS; ++i) p->vt[i] = ov[i];
    p->vt[VT_OPENED] = (u32)media_opened;
    p->vt[VT_CLOSED] = (u32)media_closed;
    p->vt[VT_ROUTE] = (u32)media_route;  /* unknown types -> log, ack 0 */
    for (i = 0; i < MEDIA_EP_SIZE / 4; ++i) ep[i] = 0;
    ep[0] = (u32)(p->vt + 2);     /* vtable copy, address point */
    ep[2] = (u32)gal;             /* +8 MessageRouter* = GalReceiver* */
    ep[5] = (u32)&p->refcount;    /* +0x14 */
    ep[6] = (u32)&m->callback_vt; /* +0x18 callback object */
    for (id = NAV_FIRST_ID; id <= NAV_LAST_ID && !ok; ++id) {
        ep[3] = id;
        ok = OEM_REGISTER(gal, ep) != 0;
    }
    if (!ok) ep[3] = 0;
    LOG3(p, f_reg, (int)(ok ? ep[3] : 0), ok, 0);
    if (ok) {
        p->gal = gal;
        p->ep = (nav_ep *)ep;
    }
}

static void media_gal(const struct cfg *c, void *gal)
{
    if (!c->num[K_MEDIA]) return;
    if (!media) media = media_init(c);
    if (media && media->log->gal != gal) media_register(media, gal);
}
