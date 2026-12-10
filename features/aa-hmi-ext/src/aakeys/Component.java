package aakeys;

import aahmi.Log;
import de.vw.mib.asl.framework.api.dsiproxy.DSIProxy;
import de.vw.mib.asl.framework.api.dsiproxy.DSIProxyFactory;
import de.vw.mib.asl.framework.api.framework.ASLFrameworkFactory;
import de.vw.mib.asl.framework.internal.framework.dsi.util.Utils;
import de.vw.mib.asl.internal.androidauto.target.AndroidAutoTarget;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import de.vw.mib.asl.api.carplay.ASLCarPlayFactory;
import de.vw.mib.asl.internal.carplay.target.HsmTarget;
import org.dsi.ifc.androidauto2.DSIAndroidAuto2;
import org.dsi.ifc.carplay.DSICarplay;

/**
 * aakeys: remaps radio and steering-wheel keys (mods/config/aakeys.cfg).
 * Step 1 (always unless log=0): logs every key the HMI gets with keyboard,
 * key and state ids to mods/log/aakeys.log. Step 2 (remap=1): rules.
 * Rules only apply while Android Auto is connected. Uses only public OEM
 * APIs (DSIProxy listener interceptors) plus read access to the AA target;
 * no OEM class is replaced, no AP-protected file is touched.
 */
public final class Component implements Runnable {
    static final int AA_TARGET = 1590002;     /* ASLAndroidAutoTargetIds.ASL_ANDROIDAUTO_TARGET_FIRST */
    static final int CP_TARGET = 1570002;     /* carplay HsmTarget */
    static final int VOICE_KEY = 84;          /* KEYCODE_SEARCH, OEM PTT path */
    static final int CALL_KEY = 5;            /* KEYCODE_CALL: AA opens the phone app */
    static final long LOG_LIMIT = 1024L * 1024;

    static final KeyTap KEYS = new KeyTap();
    static final AaState AA = new AaState();
    private static final String[] RING = new String[256];
    private static int head, tail, dropped, fails;
    private static long logSize = -1;
    private static AndroidAutoTarget target;
    private static HsmTarget cpTarget;
    private static final Worker WORKER = new Worker();
    private static Object startup, speech;
    private static Method mConnected, mVoice;
    private static Field fConnected;
    private static boolean warnedConnected;

    public void run() {
        Log.i("aakeys v4.5 running (radio, long press, MEDIA home, sound, setup, radiosetup, launch)");
        Config c = load();
        KEYS.cfg = c;
        install();
        long lastCfg = System.currentTimeMillis();
        for (;;) {
            try {
                Thread.sleep(1000);
                long now = System.currentTimeMillis();
                if (now - lastCfg >= 10000) {
                    Config n = load();
                    if (!n.text.equals(KEYS.cfg.text)) {
                        KEYS.cfg = n;
                        note(cat("cfg reloaded, rules=", String.valueOf(n.n), n.remap ? " remap=1" : " remap=0"));
                    }
                    lastCfg = now;
                }
                if (Launch.sess != -1 && !connected()) Launch.reset();
                flush();
            } catch (Throwable e) {
                fail("loop", e);
            }
        }
    }

    private static Config load() {
        String r = Log.cardRoot();
        return Config.parse(r == null ? null : aamedia.Component.read(aahmi.Log.configPath("aakeys.cfg")));
    }

    private void install() {
        DSIProxy proxy = null;
        for (int tries = 0; proxy == null && tries < 60; tries++) {
            try {
                proxy = DSIProxyFactory.getDSIProxyAPI().getDSIProxy();
            } catch (Throwable e) {
            }
            if (proxy == null) try { Thread.sleep(2000); } catch (Throwable e) { }
        }
        if (proxy == null) {
            note("no DSIProxy, aakeys off");
            return;
        }
        try {
            Class k = Class.forName("org.dsi.ifc.keypanel.DSIKeyPanelListener");
            resolve(k);
            proxy.addListenerInterceptor(k, KEYS);
            note(cat("key tap on, updateKey2=#", String.valueOf(KEYS.keyMethod), cat(" updateEncoder2=#", String.valueOf(KEYS.encMethod), "")));
        } catch (Throwable e) {
            fail("key tap", e);
        }
        try {
            proxy.addListenerInterceptor(Class.forName("org.dsi.ifc.androidauto2.DSIAndroidAuto2Listener"), AA);
            note("aa tap on");
        } catch (Throwable e) {
            fail("aa tap", e);
        }
        try {
            proxy.addServiceInterceptor(Class.forName("org.dsi.ifc.androidauto2.DSIAndroidAuto2"), Launch.TAP);
            note("touch tap on (launch learning)");
        } catch (Throwable e) {
            fail("touch tap", e);
        }
    }

    /** aaapp command "sess ..." from the phone app (v4.5): car-app session state, see Launch. */
    public static String sess(String args) {
        return Launch.command(args, System.currentTimeMillis());
    }

    static AndroidAutoTarget aaTarget() {
        return aa();
    }

    /** Finds the DSI method indexes of updateKey2/updateEncoder2 by name. */
    private static void resolve(Class k) {
        try {
            int t = Utils.getTypeIndex(k);
            for (int m = 0; m < 64; m++) {
                String n = Utils.getRuntimeListenerMethodName(t, m);
                if (n == null) continue;
                if (n.equals("updateKey2")) KEYS.keyMethod = m;
                else if (n.equals("updateEncoder2")) KEYS.encMethod = m;
            }
        } catch (Throwable e) {
            fail("resolve", e);
        }
    }

    // ---- AA side ------------------------------------------------------

    private static synchronized AndroidAutoTarget aa() {
        if (target != null) return target;
        try {
            Object t = ASLFrameworkFactory.getASLFrameworkAPI().getServices().getGenericEvents()
                .getEventDispatcher().getTarget(AA_TARGET);
            if (t instanceof AndroidAutoTarget) {
                target = (AndroidAutoTarget) t;
                startup = field(t, "startupHandler");
                speech = field(t, "speechHandler");
                /* StartupHandler is package-private: without setAccessible the public
                   method throws IllegalAccessException (device log v1). */
                if (startup != null) {
                    mConnected = startup.getClass().getMethod("isDeviceConnected", new Class[0]);
                    mConnected.setAccessible(true);
                    try {
                        fConnected = startup.getClass().getDeclaredField("isDeviceConnected");
                        fConnected.setAccessible(true);
                    } catch (Throwable e) {
                        fail("field isDeviceConnected", e);
                    }
                }
                if (speech != null) {
                    mVoice = speech.getClass().getMethod("checkAndStartGALSpeech", new Class[0]);
                    mVoice.setAccessible(true);
                }
                note(cat("AA target found, startup=", String.valueOf(startup != null), cat(" speech=", String.valueOf(speech != null), "")));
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

    /** AA phone connected (also with AA in the background). */
    static boolean connected() {
        if (aa() != null) {
            try {
                if (mConnected != null) return ((Boolean) mConnected.invoke(startup, new Object[0])).booleanValue();
            } catch (Throwable e) {
                if (!warnedConnected) fail("connected method", e);
            }
            try {
                if (fConnected != null) return fConnected.getBoolean(startup);
            } catch (Throwable e) {
                if (!warnedConnected) fail("connected field", e);
            }
            warnedConnected = true;
        }
        return AA.videoSeen && AA.video;
    }

    static boolean cpActive() {
        try {
            return ASLCarPlayFactory.getCarPlayApi().getServices().isCarPlayActive();
        } catch (Throwable e) {
            fail("cp active", e);
            return false;
        }
    }

    private static synchronized HsmTarget cp() {
        if (cpTarget != null) return cpTarget;
        try {
            Object t = ASLFrameworkFactory.getASLFrameworkAPI().getServices().getGenericEvents()
                .getEventDispatcher().getTarget(CP_TARGET);
            if (t instanceof HsmTarget) cpTarget = (HsmTarget) t;
        } catch (Throwable e) {
            fail("cp target", e);
        }
        return cpTarget;
    }

    /**
     * Rule applies now? (on press, DSI thread). CarPlay running: only rules
     * with screen, phone or aus and without voice/radio (aa: parts skipped); AA connected: all rules.
     */
    static boolean gate(Config c, int r) {
        if (c.noCall[r] && AA.calls > 0) return false;
        if (cpActive()) {
            if (c.noCall[r] && cpCalls()) return false;
            if (!c.has(r, Config.A_SCREEN) && !c.has(r, Config.A_PHONE) && !c.has(r, Config.A_OFF)) return false;
            return !c.has(r, Config.A_VOICE) && !c.has(r, Config.A_RADIO) && !c.has(r, Config.A_SOUND) && !c.has(r, Config.A_SETUP) && !c.has(r, Config.A_RSETUP);   /* aa: parts are skipped with CarPlay */
        }
        return connected();
    }

    private static boolean cpCalls() {
        try {
            Object[] s = ASLCarPlayFactory.getCarPlayApi().getServices().getCarPlayCallStates();
            return s != null && s.length > 0;
        } catch (Throwable e) {
            return false;
        }
    }

    /** Runs the actions of rule r. state: DSI key state, first: the press that took the key. */
    static void act(Config c, int r, int state, boolean first) {
        boolean release = state == KeyTap.KST_RELEASED;
        boolean cp = first && !release ? cpActive() : false;
        for (int i = 0; i < c.na[r]; i++) {
            int a = c.act[r][i];
            try {
                if (a == Config.A_AA) {
                    if (first == release) continue;          /* only the press that took it, and the release */
                    if (!connected()) continue;              /* CarPlay: screen/phone only, no AA key */
                    AndroidAutoTarget t = aa();
                    if (t != null) t.getDSIAndroidAuto2().postButtonEvent(c.p1[r][i], release ? 1 : 0);
                    continue;
                }
                if (!first || release) continue;              /* other actions: once per press */
                if (a == Config.A_SCREEN) {
                    if (cp) cpUi(DSICarplay.UI_UNKNOWN);
                    else aaScreen();
                } else if (a == Config.A_PHONE) {
                    if (cp) cpUi(DSICarplay.UI_PHONE);
                    else {
                        aaScreen();
                        AndroidAutoTarget t = aa();
                        if (t != null) {
                            DSIAndroidAuto2 d = t.getDSIAndroidAuto2();
                            d.postButtonEvent(CALL_KEY, 0);
                            d.postButtonEvent(CALL_KEY, 1);
                        }
                    }
                } else if (a == Config.A_RADIO) {
                    aaScreen();
                    radio();
                } else if (a == Config.A_SOUND) {
                    boolean front = Launch.front(aa());
                    aaScreen();
                    openApp("sound");
                    Launch.request(c, "sound", front);
                } else if (a == Config.A_SETUP) {
                    boolean front = Launch.front(aa());
                    aaScreen();
                    openApp("setup");
                    Launch.request(c, "setup", front);
                } else if (a == Config.A_RSETUP) {
                    boolean front = Launch.front(aa());
                    aaScreen();
                    openApp("setupradio");
                    Launch.request(c, "setupradio", front);
                } else if (a == Config.A_VOICE) {
                    aaScreen();
                    WORKER.later(c.voiceDelay);
                }
                note(cat("action ", String.valueOf(a), cat(cp ? " cp" : " aa", " thread=", Thread.currentThread().getName())));
            } catch (Throwable e) {
                fail("act", e);
            }
        }
    }

    static final String RADIO_REQ = "/ramdisk/sdmods/aa_radio.req";

    /** Asks aaradio (same HMI jar) to switch the VW source to the tuner, last AA station. */
    private static void radio() {
        FileOutputStream o = null;
        try {
            String line = cat("key", String.valueOf(System.currentTimeMillis()), " play 0\n");
            File part = new File(cat(RADIO_REQ, ".part", ""));
            o = new FileOutputStream(part);
            o.write(line.getBytes("ISO-8859-1"));
            o.close();
            o = null;
            File dst = new File(RADIO_REQ);
            if (!part.renameTo(dst)) {
                dst.delete();
                part.renameTo(dst);
            }
            note("radio: aa_radio.req play 0");
        } catch (Throwable e) {
            fail("radio", e);
        } finally {
            try { if (o != null) o.close(); } catch (Throwable e) { }
        }
    }

    static final String OPEN_REQ = "/ramdisk/sdmods/aaapp/open.txt";

    /**
     * Asks the phone app AppConnect+ to open one of its pages in Android Auto (v4.2, Daniel 09.12.:
     * SOUND key -> sound page). The app reads ram/aaapp/open.txt through the tunnel ("<ms> <page>")
     * and brings its car screen to the front (CarContext.startCarApp); AA itself has no key code for that.
     */
    private static void openApp(String page) {
        FileOutputStream o = null;
        try {
            new File("/ramdisk/sdmods/aaapp").mkdirs();
            String line = cat(String.valueOf(System.currentTimeMillis()), " ", cat(page, "\n", ""));
            File part = new File(cat(OPEN_REQ, ".part", ""));
            o = new FileOutputStream(part);
            o.write(line.getBytes("ISO-8859-1"));
            o.close();
            o = null;
            File dst = new File(OPEN_REQ);
            if (!part.renameTo(dst)) {
                dst.delete();
                part.renameTo(dst);
            }
            note(cat("open app page ", page, ""));
        } catch (Throwable e) {
            fail("open", e);
        } finally {
            try { if (o != null) o.close(); } catch (Throwable e) { }
        }
    }

    private static void aaScreen() {
        AndroidAutoTarget t = aa();
        if (t != null) t.getRequestHandler().performVideoFocusRequestNotification(1);
    }

    private static void cpUi(int ui) {
        HsmTarget t = cp();
        if (t != null && t.getDSICarPlay() != null) t.getDSICarPlay().requestUI(ui);
    }

    /** Starts the AA voice assistant (OEM speech path, fallback KEYCODE_SEARCH). */
    static void voice() {
        try {
            AndroidAutoTarget t = aa();
            if (t == null) return;
            if (mVoice != null) {
                mVoice.invoke(speech, new Object[0]);
                note("voice: checkAndStartGALSpeech");
            } else {
                DSIAndroidAuto2 d = t.getDSIAndroidAuto2();
                d.postButtonEvent(VOICE_KEY, 0);
                d.postButtonEvent(VOICE_KEY, 1);
                note("voice: KEYCODE_SEARCH");
            }
        } catch (Throwable e) {
            fail("voice", e);
        }
    }

    /** One daemon thread for delayed actions (voice after the screen switch). */
    static final class Worker implements Runnable {
        private long due = -1;
        private Thread thread;

        synchronized void later(int ms) {
            due = System.currentTimeMillis() + ms;
            if (thread == null) {
                thread = new Thread(this, "aakeys.worker");
                thread.setDaemon(true);
                thread.start();
            }
            notifyAll();
        }

        public void run() {
            for (;;) {
                try {
                    synchronized (this) {
                        while (due < 0) wait();
                        long w = due - System.currentTimeMillis();
                        if (w > 0) {
                            wait(w);
                            continue;
                        }
                        due = -1;
                    }
                    voice();
                } catch (Throwable e) {
                    fail("worker", e);
                }
            }
        }
    }

    // ---- logging ------------------------------------------------------

    static void key(int kbd, int key, int st, Object[] args, int rule, Config c) {
        StringBuffer s = new StringBuffer("KEY kbd=");
        s.append(kbd);
        s.append(" key=");
        s.append(key);
        s.append(" st=");
        s.append(st);
        s.append(" x=");
        s.append(args[3]);
        s.append(' ');
        s.append(args[4]);
        if (rule >= 0) {
            s.append(" -> rule ");
            s.append(rule + 1);
        }
        s.append(" aa=");
        s.append(target == null ? "?" : (connected() ? "1" : "0"));
        push(s.toString());
    }

    static void raw(int method, Object[] args) {
        StringBuffer s = new StringBuffer("DSI #");
        s.append(method);
        for (int i = 0; i < args.length; i++) {
            s.append(' ');
            s.append(args[i]);
        }
        push(s.toString());
    }

    static void note(String m) {
        push(m);
    }

    static void fail(String where, Throwable e) {
        if (fails++ < 30) push(cat("W ", where, cat(": ", String.valueOf(e), "")));
    }

    private static synchronized void push(String m) {
        int n = (head + 1) % RING.length;
        if (n == tail) {
            dropped++;
            return;
        }
        RING[head] = m;
        head = n;
    }

    private static void flush() {
        String r = Log.cardRoot();
        StringBuffer out = new StringBuffer();
        synchronized (Component.class) {
            if (head == tail) return;
            long t = System.currentTimeMillis() / 1000;
            while (tail != head) {
                out.append(t);
                out.append(' ');
                out.append(RING[tail]);
                out.append('\n');
                RING[tail] = null;
                tail = (tail + 1) % RING.length;
            }
            if (dropped > 0) {
                out.append("dropped ");
                out.append(dropped);
                out.append('\n');
                dropped = 0;
            }
        }
        if (r == null) return;
        String p = cat(r, "/mods/log/aakeys.log", "");
        if (logSize < 0) logSize = new File(p).length();
        if (logSize > LOG_LIMIT) return;
        FileOutputStream o = null;
        try {
            byte[] b = out.toString().getBytes("UTF-8");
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
