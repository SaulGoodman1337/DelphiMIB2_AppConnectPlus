package aatouch;

import aahmi.Log;
import de.vw.mib.asl.framework.api.dsiproxy.DSIProxy;
import de.vw.mib.asl.framework.api.dsiproxy.DSIProxyFactory;
import de.vw.mib.asl.framework.api.dsiproxy.DSIProxyInterceptor;
import de.vw.mib.asl.framework.api.framework.ASLFrameworkFactory;
import de.vw.mib.asl.framework.internal.framework.ServiceManager;
import de.vw.mib.asl.framework.internal.framework.dsi.util.Utils;
import de.vw.mib.asl.internal.androidauto.target.AndroidAutoTarget;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import org.dsi.ifc.androidauto2.TouchEvent;
import org.dsi.ifc.base.DSIBase;
import org.dsi.ifc.keypanel.DSIKeyPanel;

/**
 * aatouch (thread "Touch-Latenz evaluieren und optimieren", 08.12.2026, levers H0 + H1 of
 * reverse-engineering/docs/android-auto/touch-latenz-aa.md).
 *
 * H0, measuring (read only, no OEM delivery changed):
 *  - listener interceptor on DSIKeyPanelListener: every updateGesture2 of the front touch
 *    screen (kbd 13) is stamped on the JDSI pool thread, the earliest Java point
 *    (G line: time, gesture code, x, y, ABT time = argument 9 * 10 as in TouchInputDeviceImpl$1);
 *  - service interceptor on DSIAndroidAuto2: every postTouchEvent the OEM GestureHandler sends
 *    after ASL thread -> GUI thread -> ASL thread (P line: time, action, pointers). The matching
 *    gesture (same x/y, newest unmatched within 1.5 s) gives q = time through the three HMI queues;
 *  - genericSettingResponse: ABT settings 101..115 read once per start (A lines).
 * Every 10 s with activity an S line: counts, q avg/p90/max, drag events per second, and how far the
 * arrival spacing differs from the ABT time spacing (jitter in front of the HMI).
 *
 * H1 (abt=1 in mods/config/aatouch.cfg): while Android Auto is in front (phone connected and
 * video focus PROJECTED) the ABT settings get the values from aatouch.cfg (default drag step and
 * multi click time at 50 %), when AA leaves the screen the read values are written back (W/R lines).
 * Runtime only (DSIKeyPanel.setGenericSetting -> SysServices -> HiSIP -> ABT), no file, no flash.
 * DSI service calls run on the ASL thread (ThreadSwitchingTarget), like the OEM does.
 *
 * Wunsch 6 (beep=1, 09.12.2026): every touch-down (action 0) that goes to Android Auto plays the OEM
 * key click (ASLSoundServices.createBeep(beep_tone) -> event 4000038 -> sound wave player, the path of
 * the VW sensor keys and the PTT beep). Phones send no InputFeedback (0x8004) for touch screens
 * (trace 09.12.: no message phone->radio on the input channel), so the radio decides itself.
 *
 * Log: <card>/mods/log/aatouch.log (2 MB cap). Off: mods/config/schalter/HMI_OFF_aatouch.Component.
 */
public final class Component implements Runnable {
    static final int KBD_TS = 13;
    static final int SETTING_FIRST = Config.FIRST, SETTING_N = Config.N;
    static final int READ_FROM = 101, READ_TO = 115;
    static final long LOG_LIMIT = 2L * 1024 * 1024, STAT_MS = 10000, MATCH_MS = 1500;

    static volatile Config cfg = new Config();
    static final GestureTap GESTURES = new GestureTap();
    static final PostTap POSTS = new PostTap();

    /* raw events, filled on DSI threads, drained by the component thread */
    static final int EV = 1024;
    static final int E_G = 1, E_P = 2, E_RESP = 3;
    private static final int[] eType = new int[EV], eA = new int[EV], eB = new int[EV], eC = new int[EV], eD = new int[EV], eE = new int[EV];
    private static final long[] eT = new long[EV];
    private static int head, tail, dropped;

    /* settings: read values and what we wrote */
    static final int[] read = new int[SETTING_N];
    static final boolean[] readOk = new boolean[SETTING_N];
    static final int[] written = new int[SETTING_N];
    static final boolean[] changed = new boolean[SETTING_N];

    private static DSIProxy proxy;
    private static DSIKeyPanel panel;
    private static AndroidAutoTarget target;
    private static Object startup, props;
    private static Method mConnected, mFocus;
    private static int fails;
    private static long logSize = -1;
    private static final StringBuffer out = new StringBuffer();

    public void run() {
        Log.i("aatouch v1 running (H0 Messung, H1 ABT-Einstellungen)");
        cfg = load();
        install();
        long lastCfg = System.currentTimeMillis(), lastFg = 0;
        boolean fg = false;
        boolean asked = false;
        Stats st = new Stats();
        line(cat("# aatouch v1: G t g x y abt fg | P t a i n x y q ql | A id=v | W id old->new | R id=v | F fg | S stats", "", ""));
        line(cat("cfg log=", cfg.log ? "1" : "0", cat(" abt=", cfg.abt ? "1" : "0", "")));
        for (;;) {
            try {
                Thread.sleep(250);
                long now = System.currentTimeMillis();
                if (!asked && panel() != null) {
                    asked = true;
                    requestAll();
                }
                if (now - lastCfg >= 10000) {
                    Config n = load();
                    if (!n.text.equals(cfg.text)) {
                        boolean wasAbt = cfg.abt;
                        cfg = n;
                        line(cat("cfg reloaded log=", n.log ? "1" : "0", cat(" abt=", n.abt ? "1" : "0", "")));
                        if (fg && wasAbt) restore("cfg");
                        if (fg && n.abt) apply();
                    }
                    lastCfg = now;
                }
                boolean f = foreground();
                if (f != fg) {
                    fg = f;
                    line(cat("F ", String.valueOf(now), f ? " 1" : " 0"));
                    if (f && cfg.abt) {
                        /* Logs 09.12.: the read at HMI start got no answer for 101..108 (only the HMI's own
                         * 109=255 came back), so apply() never wrote anything. Ask again while AA comes to
                         * the front (at most 3 times per start) and apply once the answers are in. */
                        if (!readKey() && readRetries < 3) {
                            readRetries++;
                            line(cat("read retry ", String.valueOf(readRetries), " (102/105 not answered yet)"));
                            requestAll();
                            applyAt = now + 1500;
                        } else apply();
                    }
                    if (!f) { applyAt = 0; restore("aa weg"); }
                }
                if (applyAt != 0 && now >= applyAt) {
                    applyAt = 0;
                    if (fg && cfg.abt) {
                        if (!readKey()) line(cat("no ABT answer for 102/105: H1 not applied", "", ""));
                        apply();
                    }
                }
                drain(st, fg);
                if (now - st.t0 >= STAT_MS) {
                    if (st.g > 0 || st.p > 0) line(st.text(now));
                    st.reset(now);
                }
                if (now - lastFg >= 2000) {
                    flush();
                    lastFg = now;
                }
            } catch (Throwable e) {
                fail("loop", e);
            }
        }
    }

    static Config load() {
        String p = Log.configPath("aatouch.cfg");
        return Config.parse(p == null ? null : aamedia.Component.read(p));
    }

    // ---- install ------------------------------------------------------

    private static void install() {
        for (int tries = 0; proxy == null && tries < 60; tries++) {
            try {
                proxy = DSIProxyFactory.getDSIProxyAPI().getDSIProxy();
            } catch (Throwable e) {
            }
            if (proxy == null) try { Thread.sleep(2000); } catch (Throwable e) { }
        }
        if (proxy == null) {
            line("no DSIProxy, aatouch off");
            return;
        }
        try {
            Class k = Class.forName("org.dsi.ifc.keypanel.DSIKeyPanelListener");
            int t = Utils.getTypeIndex(k);
            for (int m = 0; m < 64; m++) {
                String n = Utils.getRuntimeListenerMethodName(t, m);
                if (n == null) continue;
                if (n.equals("updateGesture2")) GESTURES.gestureMethod = m;
                else if (n.equals("genericSettingResponse")) GESTURES.respMethod = m;
            }
            proxy.addListenerInterceptor(k, GESTURES);
            line(cat("gesture tap on, updateGesture2=#", String.valueOf(GESTURES.gestureMethod), cat(" genericSettingResponse=#", String.valueOf(GESTURES.respMethod), "")));
        } catch (Throwable e) {
            fail("gesture tap", e);
        }
        try {
            proxy.addServiceInterceptor(Class.forName("org.dsi.ifc.androidauto2.DSIAndroidAuto2"), POSTS);
            line("post tap on (DSIAndroidAuto2)");
        } catch (Throwable e) {
            fail("post tap", e);
        }
    }

    private static synchronized DSIKeyPanel panel() {
        if (panel != null || proxy == null) return panel;
        try {
            int inst = ServiceManager.configManagerDiag.getSystemKeyPanelInstance();
            DSIBase s = proxy.getService(null, DSIKeyPanel.class, inst);
            if (s instanceof DSIKeyPanel) {
                panel = (DSIKeyPanel) s;
                line(cat("DSIKeyPanel instance ", String.valueOf(inst), ""));
            }
        } catch (Throwable e) {
            fail("panel", e);
        }
        return panel;
    }

    // ---- ABT settings (H1) --------------------------------------------

    /** Runs r on the ASL thread (DSI service calls belong there). */
    private static void asl(Runnable r) {
        try {
            ASLFrameworkFactory.getASLFrameworkAPI().getServices().getASLThreadSwitch().enqueue(r);
        } catch (Throwable e) {
            fail("asl enqueue", e);
            try { r.run(); } catch (Throwable x) { fail("asl direct", x); }
        }
    }

    private static void requestAll() {
        asl(new Runnable() {
            public void run() {
                DSIKeyPanel p = panel;
                if (p == null) return;
                for (int id = READ_FROM; id <= READ_TO; id++) {
                    try {
                        p.requestGenericSetting(KBD_TS, id);
                    } catch (Throwable e) {
                        fail("request", e);
                    }
                }
            }
        });
        line(cat("read request 101..115 sent", "", ""));
    }

    /** AA came to the front: write the configured values (only settings that were read). */
    static void apply() {
        final Config c = cfg;
        final int[] ids = new int[SETTING_N], vals = new int[SETTING_N];
        int n = 0;
        synchronized (read) {
            for (int i = 0; i < SETTING_N; i++) {
                if (!readOk[i]) continue;
                int v = c.target(SETTING_FIRST + i, read[i]);
                if (v < 0) continue;
                ids[n] = SETTING_FIRST + i;
                vals[n] = v;
                changed[i] = true;
                written[i] = v;
                n++;
                line(cat("W ", String.valueOf(SETTING_FIRST + i), cat(" ", String.valueOf(read[i]), cat("->", String.valueOf(v), ""))));
            }
        }
        if (n == 0) return;
        final int cnt = n;
        asl(new Runnable() {
            public void run() {
                DSIKeyPanel p = panel;
                if (p == null) return;
                for (int i = 0; i < cnt; i++) {
                    try {
                        p.setGenericSetting(KBD_TS, ids[i], vals[i]);
                        p.requestGenericSetting(KBD_TS, ids[i]);   /* read back -> A line */
                    } catch (Throwable e) {
                        fail("set", e);
                    }
                }
            }
        });
    }

    /** AA left the screen (or cfg changed): write the read values back. */
    static void restore(String why) {
        final int[] ids = new int[SETTING_N], vals = new int[SETTING_N];
        int n = 0;
        synchronized (read) {
            for (int i = 0; i < SETTING_N; i++) {
                if (!changed[i]) continue;
                changed[i] = false;
                ids[n] = SETTING_FIRST + i;
                vals[n] = read[i];
                n++;
                line(cat("R ", String.valueOf(SETTING_FIRST + i), cat("=", String.valueOf(read[i]), cat(" (", why, ")"))));
            }
        }
        if (n == 0) return;
        final int cnt = n;
        asl(new Runnable() {
            public void run() {
                DSIKeyPanel p = panel;
                if (p == null) return;
                for (int i = 0; i < cnt; i++) {
                    try {
                        p.setGenericSetting(KBD_TS, ids[i], vals[i]);
                    } catch (Throwable e) {
                        fail("restore", e);
                    }
                }
            }
        });
    }

    static int readRetries;
    static long applyAt;

    /** true once DRAGSTEP (102) and MCLICKTIME (105), the two H1 settings, have answered. */
    static boolean readKey() {
        synchronized (read) {
            return readOk[102 - SETTING_FIRST] && readOk[105 - SETTING_FIRST];
        }
    }

    /** genericSettingResponse(kbd, id, value), DSI thread. The first answer per id is the original. */
    static void response(int kbd, int id, int v) {
        if (kbd != KBD_TS) {   /* logged for diagnosis (09.12.: only 109 seen), not used */
            push(E_RESP, System.currentTimeMillis(), kbd, id, v, 0, 0);
            return;
        }
        int i = id - SETTING_FIRST;
        if (i < 0 || i >= SETTING_N) return;
        synchronized (read) {
            if (!readOk[i]) {
                readOk[i] = true;
                read[i] = v;
            }
        }
        push(E_RESP, System.currentTimeMillis(), kbd, id, v, 0, 0);
    }

    // ---- AA in front --------------------------------------------------

    private static synchronized AndroidAutoTarget aa() {
        if (target != null) return target;
        try {
            Object t = ASLFrameworkFactory.getASLFrameworkAPI().getServices().getGenericEvents()
                .getEventDispatcher().getTarget(1590002);   /* ASL_ANDROIDAUTO_TARGET_FIRST */
            if (t instanceof AndroidAutoTarget) {
                target = (AndroidAutoTarget) t;
                startup = field(t, "startupHandler");
                props = field(t, "properties");
                if (startup != null) {
                    mConnected = startup.getClass().getMethod("isDeviceConnected", new Class[0]);
                    mConnected.setAccessible(true);
                }
                if (props != null) {
                    mFocus = props.getClass().getMethod("getVideoFocusState", new Class[0]);
                    mFocus.setAccessible(true);
                }
                line(cat("AA target found, startup=", String.valueOf(startup != null), cat(" props=", String.valueOf(props != null), "")));
            }
        } catch (Throwable e) {
            fail("aa target", e);
        }
        return target;
    }

    private static Object field(Object o, String name) {
        try {
            Field f = AndroidAutoTarget.class.getDeclaredField(name);
            f.setAccessible(true);
            return f.get(o);
        } catch (Throwable e) {
            fail(cat("field ", name, ""), e);
            return null;
        }
    }

    /** Phone connected and video focus PROJECTED (1, AndroidAutoConstants.VIDEOFOCUS_STATE). */
    static boolean foreground() {
        if (aa() == null || mConnected == null || mFocus == null) return false;
        try {
            boolean c = ((Boolean) mConnected.invoke(startup, new Object[0])).booleanValue();
            int f = ((Integer) mFocus.invoke(props, new Object[0])).intValue();
            return c && f == 1;
        } catch (Throwable e) {
            fail("foreground", e);
            return false;
        }
    }

    // ---- event ring ---------------------------------------------------

    static void push(int type, long t, int a, int b, int c, int d, int e) {
        synchronized (eT) {
            int n = (head + 1) % EV;
            if (n == tail) {
                dropped++;
                return;
            }
            eType[head] = type; eT[head] = t; eA[head] = a; eB[head] = b; eC[head] = c; eD[head] = d; eE[head] = e;
            head = n;
        }
    }

    /* recent gestures for matching (component thread only) */
    static final int GM = 128;
    static final long[] gT = new long[GM];
    static final int[] gX = new int[GM], gY = new int[GM], gCode = new int[GM];
    static final boolean[] gUsed = new boolean[GM];
    static int gHead, gCount;
    static long lastArr = -1, lastAbt = -1;

    private static void drain(Stats st, boolean fg) {
        for (;;) {
            int type, a, b, c, d, e;
            long t;
            synchronized (eT) {
                if (tail == head) {
                    if (dropped > 0) {
                        line(cat("dropped ", String.valueOf(dropped), ""));
                        dropped = 0;
                    }
                    return;
                }
                type = eType[tail]; t = eT[tail]; a = eA[tail]; b = eB[tail]; c = eC[tail]; d = eD[tail]; e = eE[tail];
                tail = (tail + 1) % EV;
            }
            if (type == E_G) gesture(st, fg, t, a, b, c, d);
            else if (type == E_P) post(st, t, a, b, c, d, e);
            else if (type == E_RESP) {
                if (a == KBD_TS) line(cat("A ", String.valueOf(b), cat("=", String.valueOf(c), "")));
                else line(cat("A kbd=", String.valueOf(a), cat(" ", String.valueOf(b), cat("=", String.valueOf(c), ""))));
            }
        }
    }

    /** a = gesture code, b = x, c = y, d = ABT time (raw, HMI scales * 10). */
    static void gesture(Stats st, boolean fg, long t, int code, int x, int y, int abt) {
        st.g++;
        if (code == 5 || code == 9) st.drag(t);
        long abtMs = (long) abt * 10;
        if (lastArr >= 0 && code != 4 && code != 8) {   /* spacing inside a stroke only */
            long da = t - lastArr, dt = abtMs - lastAbt;
            if (dt >= 0 && dt < 2000) {
                long j = da - dt;
                if (j < 0) j = -j;
                st.jit(j);
            }
        }
        lastArr = t;
        lastAbt = abtMs;
        int i = gHead;
        gT[i] = t; gX[i] = x; gY[i] = y; gCode[i] = code; gUsed[i] = false;
        gHead = (gHead + 1) % GM;
        if (gCount < GM) gCount++;
        if (cfg.log) {
            StringBuffer s = new StringBuffer("G ");
            s.append(t); s.append(" g="); s.append(code); s.append(" x="); s.append(x); s.append(" y="); s.append(y);
            s.append(" abt="); s.append(abtMs); s.append(fg ? " fg=1" : " fg=0");
            line(s.toString());
        }
    }

    /** a = action, b = index, c = pointers, d/e = x/y of pointer 0. */
    static void post(Stats st, long t, int action, int idx, int n, int x, int y) {
        st.p++;
        long q = -1, ql = -1;
        int best = -1, bestD = 3;
        for (int k = 1; k <= gCount; k++) {
            int i = (gHead - k + GM) % GM;
            if (t - gT[i] > MATCH_MS) break;
            if (ql < 0) ql = t - gT[i];
            if (gUsed[i] || gT[i] > t) continue;
            int dx = gX[i] - x, dy = gY[i] - y;
            if (dx < 0) dx = -dx;
            if (dy < 0) dy = -dy;
            if (dx + dy <= bestD) {          /* closest wins, on a tie the older one (walking back in time) */
                best = i;
                bestD = dx + dy;
            }
        }
        if (best >= 0) {
            gUsed[best] = true;
            q = t - gT[best];
            st.q(q);
        } else {
            st.nomatch++;
        }
        if (cfg.log) {
            StringBuffer s = new StringBuffer("P ");
            s.append(t); s.append(" a="); s.append(action); s.append(" i="); s.append(idx); s.append(" n="); s.append(n);
            s.append(" x="); s.append(x); s.append(" y="); s.append(y); s.append(" q="); s.append(q); s.append(" ql="); s.append(ql);
            line(s.toString());
        }
    }

    // ---- interceptors -------------------------------------------------

    /** Passive: always true, the OEM delivery is never changed. */
    static final class GestureTap implements DSIProxyInterceptor {
        volatile int gestureMethod = -1, respMethod = -1;

        public boolean before(String type, int instance, int method, Object[] args) {
            try {
                if (args == null) return true;
                if (method == gestureMethod || (gestureMethod < 0 && args.length == 10 && args[3] instanceof Boolean)) {
                    if (args.length < 10) return true;
                    int kbd = ((Integer) args[0]).intValue();
                    if (kbd != KBD_TS) return true;
                    push(E_G, System.currentTimeMillis(), ((Integer) args[1]).intValue(),
                         ((Integer) args[4]).intValue(), ((Integer) args[5]).intValue(), ((Integer) args[8]).intValue(), 0);
                } else if (method == respMethod && args.length == 3) {
                    response(((Integer) args[0]).intValue(), ((Integer) args[1]).intValue(), ((Integer) args[2]).intValue());
                }
            } catch (Throwable e) {
                /* never disturb the OEM delivery */
            }
            return true;
        }

        public void after(String type, int instance, int method, Object[] args) {
        }
    }

    private static long lastBeep;
    private static de.vw.mib.asl.internal.sound.api.impl.ASLSoundServices sound;
    static int beeps, beepFails;

    /** Wunsch 6: OEM click for a touch-down towards Android Auto (ASL thread, only queues an event). */
    static void beep(long now) {
        Config c = cfg;
        if (!c.beep || now - lastBeep < c.beepMs && now >= lastBeep) return;
        lastBeep = now;
        try {
            if (sound == null) sound = new de.vw.mib.asl.internal.sound.api.impl.ASLSoundServices();
            sound.createBeep(c.beepTone);
            beeps++;
        } catch (Throwable e) {
            if (beepFails++ < 5) Log.w("aatouch beep", e);
        }
    }

    /** Passive on DSIAndroidAuto2 service calls: postTouchEvent(int, TouchEvent[], int, int). */
    static final class PostTap implements DSIProxyInterceptor {
        public boolean before(String type, int instance, int method, Object[] args) {
            try {
                if (args != null && args.length == 4 && args[1] instanceof TouchEvent[]) {
                    TouchEvent[] ev = (TouchEvent[]) args[1];
                    int x = -1, y = -1;
                    if (ev.length > 0 && ev[0] != null) { x = ev[0].x; y = ev[0].y; }
                    long now = System.currentTimeMillis();
                    int action = ((Integer) args[2]).intValue();
                    push(E_P, now, action, ((Integer) args[3]).intValue(), ev.length, x, y);
                    if (action == 0) beep(now);
                }
            } catch (Throwable e) {
            }
            return true;
        }

        public void after(String type, int instance, int method, Object[] args) {
        }
    }

    // ---- statistics ---------------------------------------------------

    static final class Stats {
        long t0 = System.currentTimeMillis();
        int g, p, nomatch, qn, drags, dragMax, jn;
        long qsum, qmax, jmax, jsum, dragSec = -1;
        final long[] qs = new long[256];

        void q(long v) {
            if (qn < qs.length) qs[qn] = v;
            qn++;
            qsum += v;
            if (v > qmax) qmax = v;
        }

        void jit(long v) {
            jn++;
            jsum += v;
            if (v > jmax) jmax = v;
        }

        void drag(long t) {
            long s = t / 1000;
            if (s != dragSec) {
                dragSec = s;
                drags = 0;
            }
            drags++;
            if (drags > dragMax) dragMax = drags;
        }

        void reset(long now) {
            t0 = now; g = 0; p = 0; nomatch = 0; qn = 0; qsum = 0; qmax = 0; jn = 0; jsum = 0; jmax = 0; dragMax = 0; drags = 0; dragSec = -1;
        }

        long p90() {
            int n = qn < qs.length ? qn : qs.length;
            if (n == 0) return -1;
            long[] c = new long[n];
            System.arraycopy(qs, 0, c, 0, n);
            for (int i = 1; i < n; i++) {             /* insertion sort, n <= 256 */
                long v = c[i];
                int j = i - 1;
                while (j >= 0 && c[j] > v) { c[j + 1] = c[j]; j--; }
                c[j + 1] = v;
            }
            return c[(n * 9) / 10 >= n ? n - 1 : (n * 9) / 10];
        }

        String text(long now) {
            StringBuffer s = new StringBuffer("S ");
            s.append(now); s.append(" g="); s.append(g); s.append(" p="); s.append(p);
            s.append(" q_n="); s.append(qn);
            s.append(" q_avg="); s.append(qn > 0 ? qsum / qn : -1);
            s.append(" q_p90="); s.append(p90());
            s.append(" q_max="); s.append(qn > 0 ? qmax : -1);
            s.append(" nomatch="); s.append(nomatch);
            s.append(" drag_hz_max="); s.append(dragMax);
            s.append(" jit_avg="); s.append(jn > 0 ? jsum / jn : -1);
            s.append(" jit_max="); s.append(jn > 0 ? jmax : -1);
            s.append(" beeps="); s.append(beeps);
            return s.toString();
        }
    }

    // ---- log ----------------------------------------------------------

    static void line(String m) {
        synchronized (out) {
            if (out.length() > 256 * 1024) return;
            out.append(m);
            out.append('\n');
        }
    }

    static void fail(String where, Throwable e) {
        if (fails++ < 30) line(cat("W ", where, cat(": ", String.valueOf(e), "")));
    }

    private static void flush() {
        String chunk;
        synchronized (out) {
            if (out.length() == 0) return;
            chunk = out.toString();
            out.setLength(0);
        }
        String r = Log.cardRoot();
        if (r == null) return;
        String p = cat(r, "/mods/log/aatouch.log", "");
        if (logSize < 0) logSize = new File(p).length();
        if (logSize > LOG_LIMIT) return;
        FileOutputStream o = null;
        try {
            byte[] b = chunk.getBytes("UTF-8");
            o = new FileOutputStream(p, true);
            o.write(b);
            logSize += b.length;
        } catch (Throwable e) {
        } finally {
            try { if (o != null) o.close(); } catch (Throwable e) { }
        }
    }

    static String cat(String a, String b, String c) {
        StringBuffer s = new StringBuffer(a);
        s.append(b);
        s.append(c);
        return s.toString();
    }
}
