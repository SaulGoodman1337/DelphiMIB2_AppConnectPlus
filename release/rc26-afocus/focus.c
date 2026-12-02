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
 * All ARM code. */
#ifndef PIPE_HOST_TEST
#define OEM_SET_AFOCUS ((void (*)(void *, int, int))0x104b0c)
#define AF_LOSS 3
#define AF_LOSS_TRANSIENT 5
static const char f_afset[] = "A focus=%d unsol=%d sent=%d\n";
static const char f_afreq[] = "A req=%d\n";

__attribute__((used)) void af_set(void *ctrl, int state, int unsol)
{
    int sent = state;
    unsol &= 0xff;                                  /* bool */
    if (state == AF_LOSS && cfg_get()->num[K_AFOCUS]) sent = AF_LOSS_TRANSIENT;
    EV('A', (u32)state, (u32)unsol, (u32)sent, 0);
    if (media && media->log) LOG3(media->log, f_afset, state, unsol, sent);
    OEM_SET_AFOCUS(ctrl, sent, unsol);
}

__attribute__((used, noinline)) void af_req_log(void *self, int type)
{
    (void)self;
    EV('a', (u32)type, 0, 0, 0);
    if (media && media->log) LOG1(media->log, f_afreq, type);
}

__attribute__((naked, used)) void af_req(void)
{
    __asm__ volatile("push {r0, r1, r2, r3, r12, lr}\n\tbl af_req_log\n\tpop {r0, r1, r2, r3, r12, lr}\n\t"
                     "movw r12, #:lower16:0x134700\n\tmovt r12, #:upper16:0x134700\n\tbx r12\n");
}
#endif
