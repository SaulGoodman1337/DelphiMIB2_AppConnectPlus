/* RC48/RC49: is the AA picture on the display? -> /ramdisk/sdmods/aa_vis
 *
 * For overlay services that draw over the AA picture (aakompakt).
 *
 * RC49: the signal is the video focus the radio reports to the phone
 * (VideoFocusNotification 0x8008, six_vfocus: mode 1 = projected, AA has the
 * screen; 2 = native, radio menu/camera/standby). RC48 used the OEM
 * visibility handler 0x112e18 (visible, zorder); the device log of
 * 2026-12-03 22:33 shows that the HMI never calls it while AA is shown and
 * hidden twelve times (aa_vis stayed vis=0 z=0), so that hook is gone. Only
 * its z order call (bl 0x11d678 at 0x112eb0) is still recorded for the z=
 * line, in case the HMI ever uses it.
 *
 * File, rewritten on every change (single write of a truncated file; there is
 * no rename() import in AndroidAuto, so a reader must ignore a read without
 * the t_ms line):
 *   vis=<0|1>      1 = video focus is projected AND a picture was decoded
 *                  since the last decoder teardown
 *   z=<zorder>     last z order from the HMI handler (0 = never called)
 *   t_ms=<n>       CLOCK_MONOTONIC in ms at the time of writing
 * Written on: every video focus change, the first picture decoded after a
 * decoder start (vis_up), the decoder teardown (vis_down), and GalReceiver
 * start with vis=0 (a file left by a crashed process must not keep an
 * overlay up). State: three words in cfg_state (no RW tail left). */
static const char vis_file[] = "/ramdisk/sdmods/aa_vis";
static const char vis_fmt[] = "vis=%u\nz=%d\nt_ms=%u\n";
#define OEM_VIS_Z   ((int (*)(int))0x11d678)

static const char vis_log[] = "%u.%03u V vis=%d focus=%d video=%d z=%d why=%c\n";

/* why: F focus change, U first picture, D decoder teardown, S receiver start (aa6.log, V lines) */
static void vis_write(int why)
{
    int v = cfg_state.vis_hmi && cfg_state.vis_vid;
    six_state *s6 = six_get();
    if (s6) { SIX_T(s6); SIX_LOG(s6, vis_log, s_, ms_, v, cfg_state.vis_hmi, cfg_state.vis_vid, cfg_state.vis_z, why); }
    char b[64];
    qnx_timespec ts;
    u32 ms = 0;
    int n, fd;
    if (oem_clock_gettime(QNX_CLOCK_MONOTONIC, &ts) == 0)   /* nsec / 1e6 without a division helper */
        ms = ts.sec * 1000u + (u32)(((unsigned long long)(u32)ts.nsec * 4295u) >> 32);
    n = oem_snprintf(b, sizeof b, vis_fmt, (u32)(v != 0), cfg_state.vis_z, ms);
    if (n <= 0 || (u32)n >= sizeof b) return;
    fd = OEM_OPEN(vis_file, 0x1 | 0x100 | 0x200, 0644);   /* O_WRONLY|O_CREAT|O_TRUNC */
    if (fd < 0) return;
    oem_write_raw(fd, b, (u32)n);
    OEM_CLOSE_RAW(fd);
}

/* bl 0x11d678 at 0x112eb0 */
__attribute__((used)) int vis_z(int z)
{
    cfg_state.vis_z = z;
    return OEM_VIS_Z(z);
}

/* six_vfocus: the radio reports video focus `mode` to the phone */
static void vis_focus(int mode)
{
    int on = mode == 1;
    if (cfg_state.vis_hmi == on) return;
    __atomic_store_n(&cfg_state.vis_hmi, on, __ATOMIC_RELAXED);
    vis_write('F');
}

/* decode thread, after a picture went to the display */
static void vis_up(void)
{
    if (cfg_state.vis_vid) return;
    __atomic_store_n(&cfg_state.vis_vid, 1, __ATOMIC_RELAXED);
    vis_write('U');
}

/* video decoder torn down */
static void vis_down(void)
{
    if (!cfg_state.vis_vid) return;
    __atomic_store_n(&cfg_state.vis_vid, 0, __ATOMIC_RELAXED);
    vis_write('D');
}

/* GalReceiver start: no video yet */
static void vis_start(void)
{
    vk_session();                        /* RC61: new session starts visible, phone PROJECTED */
    if (!cfg_state.vis_vid) vis_write('S');
}
