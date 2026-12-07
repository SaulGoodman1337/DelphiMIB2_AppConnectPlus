/* RC26 audio focus. The music on the phone stopped by itself 1-2 s after
 * connecting (media.log: state 3 -> 2 in every session, 2026-11-30): Android
 * apps pause for good when the head unit reports AUDIO_FOCUS_STATE_LOSS (3),
 * but only pause and resume on the next GAIN for LOSS_TRANSIENT (5).
 *
 * - bl Controller::setAudioFocus (PLT 0x104b0c) at 0x120dfc -> af_set: logs
 *   every focus state AA sends to the phone ("A focus=.. unsol=.. sent=..",
 *   media.log when media=1, event ring 'A' always). afocus=1 sends LOSS as
 *   LOSS_TRANSIENT, so the phone resumes as soon as the radio gives AA the
 *   audio back (connect handshake, return from FM/announcements).
 * - IControllerCallbacks::audioFocusRequestCallback of AA (vtable 0x175f28 ->
 *   0x134700) -> af_req: logs the phone's request ("A req=..": 1 gain,
 *   2 gain transient, 3 may duck, 4 release), then the OEM code.
 * RC27: see af_vw below. All ARM code. */
#ifndef PIPE_HOST_TEST
#define OEM_SET_AFOCUS ((void (*)(void *, int, int))0x104b0c)
#define AF_LOSS 3
#define AF_LOSS_TRANSIENT 5
#define AF_LOSS_CAN_DUCK 4
static const char f_afset[] = "A focus=%d unsol=%d sent=%d\n";

/* RC56 guidduck: Daniel 05.12.: "Spotify stops at every nav prompt". The
 * prompt is the guidance sink (0x175de4 data callback -> rx_guid_data ->
 * gd_mark). While guidance data arrived in the last GD_WIN_US, a LOSS (3) or
 * LOSS_TRANSIENT (5) that the VW side gives AA is sent to the phone as
 * LOSS_TRANSIENT_CAN_DUCK (4): Android apps keep playing (ducked) instead of
 * pausing. Every prompt start (first guidance data after > GD_GAP_US) is a
 * line "G on n=.. gap_ms=.." in media.log, so a pause can be matched to a
 * prompt. now_us() is a u32 microsecond clock; differences wrap correctly. */
#define GD_WIN_US 2500000u
#define GD_GAP_US 1500000u
static const char f_gd[] = "G on n=%d gap_ms~%u\n";

__attribute__((used, noinline)) void gd_mark(void)
{
    struct cfg *c = cfg_get();
    u32 t = now_us(), last = c->gd_last;
    c->gd_last = t | 1u;
    if (last && t - last <= GD_GAP_US) return;
    ++c->gd_n;
    EV('G', (u32)c->gd_n, last ? t - last : 0, 0, 0);
    if (media && media->log) LOG3(media->log, f_gd, (int)c->gd_n, last ? (int)((t - last) >> 10) : 0, 0);   /* ~ms (>>10, no divider in the blob) */
}

static int gd_active(void)
{
    u32 last = cfg_get()->gd_last;
    return last && now_us() - last < GD_WIN_US;
}

__attribute__((used)) void af_set(void *ctrl, int state, int unsol)
{
    int sent = state;
    unsol &= 0xff;                                  /* bool */
    /* RC58: only an UNSOLICITED loss is a prompt-over-music case. A solicited answer (unsol=0) is
     * VW reacting to the phone's own focus request, e.g. the phone releases focus after the
     * dialing prompt and VW gives LOSS for the starting call (drive 05.12. evening 419.6 s:
     * "A focus=3 unsol=0 sent=4" -> no call audio). That one must reach the phone unchanged. */
    if ((state == AF_LOSS || state == AF_LOSS_TRANSIENT) && unsol && cfg_get()->num[K_GDUCK] && gd_active())
        sent = AF_LOSS_CAN_DUCK;                    /* RC56, RC58: unsolicited only */
    else if (state == AF_LOSS && (cfg_get()->num[K_AFOCUS] & 1)) sent = AF_LOSS_TRANSIENT;
    EV('A', (u32)state, (u32)unsol, (u32)sent, 0);
    if (media && media->log) LOG3(media->log, f_afset, state, unsol, sent);
    OEM_SET_AFOCUS(ctrl, sent, unsol);
}

/* RC27: the focus states the VW audio manager gives AA go through
 * Server::setAudioFocusToPhone (0x11976c, called once at 0x1135bc after the
 * VW -> AA state mapping). The OEM drops a state silently when the AA sink
 * does not exist yet (server+0xdc) or is not started (sink+0xf4), e.g. when
 * the radio switches the source to AA before the phone session is up. When the
 * phone then asks for focus, the VW side considers AA active and does not
 * answer again: the phone gets no focus and stops playback after ~1.5 s.
 * af_vw logs and remembers every VW state; with afocus=2/3 af_req answers a
 * phone request (gain types 1..3) at once with the remembered VW gain. */
#define OEM_SET_TO_PHONE ((void (*)(void *, int, int))0x11976c)
#define OEM_SERVER       ((void *(*)(void))0x1189e0)
#define OEM_AF_REQ       ((void (*)(void *, int))0x134700)
static const char f_afvw[] = "A vw=%d unsol=%d ready=%d\n";
static const char f_afreq2[] = "A req=%d vw=%d ready=%d drop=%d\n";
static const char f_afrep[] = "A reply=%d\n";

static int af_ready(void *srv)
{
    unsigned char *s = (unsigned char *)srv, *sink;
    if (!s || !s[0xdc]) return 0;
    sink = *(unsigned char **)(s + 0xd8);
    return sink && sink[0xf4];
}

static int af_gain(int st) { return st == 1 || st == 2 || st == 6 || st == 7; }

__attribute__((used)) void af_vw(void *srv, int state, int unsol)
{
    crash_state *c = crash;
    int ready = af_ready(srv);
    unsol &= 0xff;
    if (c) { c->af_vw = state; if (!ready) ++c->af_drop; }
    EV('V', (u32)state, (u32)unsol, (u32)ready, 0);
    if (media && media->log) LOG3(media->log, f_afvw, state, unsol, ready);
    OEM_SET_TO_PHONE(srv, state, unsol);
}

__attribute__((used)) void af_req(void *self, int type)
{
    crash_state *c = crash;
    void *srv = OEM_SERVER();
    int vw = c ? c->af_vw : 0, ready = af_ready(srv);
    EV('a', (u32)type, (u32)vw, (u32)ready, 0);
    if (media && media->log) logf6(media->log, f_afreq2, type, vw, ready, c ? c->af_drop : 0, 0, 0, 0);
    OEM_AF_REQ(self, type);
    if ((cfg_get()->num[K_AFOCUS] & 2) && type >= 1 && type <= 3 && af_gain(vw) && ready) {
        EV('Y', (u32)vw, 0, 0, 0);
        if (media && media->log) LOG1(media->log, f_afrep, vw);
        OEM_SET_TO_PHONE(srv, vw, 0);
    }
}
#endif
