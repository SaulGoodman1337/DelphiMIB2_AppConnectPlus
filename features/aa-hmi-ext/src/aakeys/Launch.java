package aakeys;

import aahmi.Log;
import de.vw.mib.asl.framework.api.dsiproxy.DSIProxyInterceptor;
import de.vw.mib.asl.framework.api.framework.ASLFrameworkFactory;
import de.vw.mib.asl.internal.androidauto.target.AndroidAutoTarget;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import org.dsi.ifc.androidauto2.TouchEvent;

/**
 * aakeys v4.5 "Autostart der AA-App" (Daniel 10.12.2026: "Einmal pro Fahrt die App im AA-Launcher
 * oeffnen ... inakzeptabel"). Background: the phone app can bring its car screen to the front only
 * with CarContext.startCarApp, and a CarContext exists only inside a running car-app session.
 * Android Auto creates that session only when the user starts the app in the AA launcher (or taps a
 * CarAppExtender notification). There is no AA key code for a third-party app (PHONE works because
 * KEYCODE_CALL opens Gearhead's own dialer).
 *
 * The radio is the head unit: it delivers every touch to the phone through
 * DSIAndroidAuto2.postTouchEvent(1, TouchEvent[], action, index) (OEM GestureHandler, screen pixels
 * 800x480). So when a CAR/SETUP/SOUND key wants an app page and the app reports "no session", aakeys
 * does what the driver does: open the AA launcher, wait, tap the app icon. AA starts the session, the
 * app routes to the requested page (open.txt is written as before). The launcher is opened with
 * KEYCODE_HOME (Gearhead 18.3 HardwareKeyReceiver: HOME/APP_SWITCH -> GhAppLauncherService, see
 * reverse-engineering docs/android-auto/aa-app-autostart-tasten.md); launch_home=0 taps the learned
 * launcher button instead.
 *
 * Positions: learned automatically. The app reports every session start with how it was started
 * ("sess 1 launcher setup" = from the AA launcher, app "Fahrzeug-Einstellungen"). The last two
 * touch-downs the driver made before (within LEARN_MS) are the launcher button and the icon; they are
 * stored in mods/config/aakeys-launch.txt (survives reboots and package flashes do not ship it).
 * aakeys.cfg can fix them (launch_btn=x,y, launch_setup=x,y, launch_acp=x,y) and switch it off (launch=0).
 *
 * Safety: only while AA is connected, no call, positions known, at most one sequence per 4 s; the
 * injected taps are not learned. Everything is logged in aakeys.log ("launch ..." lines).
 */
final class Launch implements DSIProxyInterceptor {
    static final long LEARN_MS = 12000, MIN_GAP_MS = 4000;
    static final String FILE = "aakeys-launch.txt";
    static final int APP_SETUP = 0, APP_ACP = 1;

    /* session state reported by the app: -1 unknown (old app / new connection), 0 none, 1 running */
    static volatile int sess = -1;
    static volatile long sessAt;

    /* learned / configured positions, -1 = unknown */
    static int btnX = -1, btnY = -1;
    static final int[] iconX = { -1, -1 }, iconY = { -1, -1 };
    static boolean loaded;

    /* last touch-downs of the driver (not injected), ring of 4 */
    static final long[] dT = new long[4];
    static final int[] dX = new int[4], dY = new int[4];
    static int dHead;
    static volatile long injectUntil;
    static long lastRun;

    static final Launch TAP = new Launch();
    static final Seq SEQ = new Seq();

    // ---- touch tap (passive, never changes the OEM delivery) ----------

    public boolean before(String type, int instance, int method, Object[] args) {
        try {
            if (args != null && args.length == 4 && args[1] instanceof TouchEvent[] && ((Integer) args[2]).intValue() == 0) {
                long now = System.currentTimeMillis();
                if (now < injectUntil) return true;
                TouchEvent[] ev = (TouchEvent[]) args[1];
                if (ev.length > 0 && ev[0] != null) down(now, ev[0].x, ev[0].y);
            }
        } catch (Throwable e) {
        }
        return true;
    }

    public void after(String type, int instance, int method, Object[] args) {
    }

    static synchronized void down(long t, int x, int y) {
        dHead = (dHead + 1) % dT.length;
        dT[dHead] = t;
        dX[dHead] = x;
        dY[dHead] = y;
    }

    // ---- app report: "sess <0|1> [launcher|intent] [setup|acp]" ------------

    static String command(String args, long now) {
        String[] p = split(args);
        if (p.length < 1) return "ERR sess <0|1> [launcher|intent] [setup|acp]";
        if (p[0].equals("0")) {
            sess = 0;
            sessAt = now;
            Component.note("launch: app meldet keine Sitzung");
            return "OK sess 0";
        }
        if (!p[0].equals("1")) return "ERR sess <0|1>";
        sess = 1;
        sessAt = now;
        boolean fromLauncher = p.length > 1 && p[1].equals("launcher");
        String name = p.length > 2 ? p[2] : "";
        int app = name.equals("acp") ? APP_ACP : name.equals("setup") ? APP_SETUP : -1;   /* "dash": not learned */
        Component.note(Component.cat("launch: app meldet Sitzung, Start ", fromLauncher ? "Launcher " : "anders ", p.length > 2 ? p[2] : "?"));
        if (fromLauncher && app >= 0 && now >= injectUntil + 1500) {
            if (learn(app, now)) save();
        }
        return fromLauncher ? Component.cat("OK sess 1 ", posText(), "") : "OK sess 1";
    }

    /** Takes the last two driver touch-downs before now as launcher button and icon. */
    static synchronized boolean learn(int app, long now) {
        int i = dHead, j = (dHead + dT.length - 1) % dT.length;
        if (dT[i] == 0 || now - dT[i] > LEARN_MS) {
            Component.note("launch: nichts gelernt (kein Tipp kurz vor dem Start)");
            return false;
        }
        iconX[app] = dX[i];
        iconY[app] = dY[i];
        if (dT[j] != 0 && dT[i] - dT[j] <= LEARN_MS && dT[j] < dT[i] && far(dX[i], dY[i], dX[j], dY[j])) {
            btnX = dX[j];
            btnY = dY[j];
        }
        Component.note(Component.cat("launch: gelernt ", posText(), ""));
        return true;
    }

    static boolean far(int x1, int y1, int x2, int y2) {
        int dx = x1 - x2, dy = y1 - y2;
        return dx * dx + dy * dy > 30 * 30;
    }

    static String posText() {
        StringBuffer s = new StringBuffer("btn=");
        s.append(btnX); s.append(','); s.append(btnY);
        s.append(" setup="); s.append(iconX[APP_SETUP]); s.append(','); s.append(iconY[APP_SETUP]);
        s.append(" acp="); s.append(iconX[APP_ACP]); s.append(','); s.append(iconY[APP_ACP]);
        return s.toString();
    }

    // ---- request from a key -------------------------------------------

    /**
     * Key wants app page; returns true if a launcher sequence was started. page "setup"/"setupradio"
     * -> icon of "Fahrzeug-Einstellungen", else AppConnect+; the other icon is the fallback (the app
     * then routes with startCarApp to the right service).
     */
    static boolean request(Config c, String page, boolean aaFront) {
        if (!c.launch) return false;
        long now = System.currentTimeMillis();
        if (sess == 1) return false;                  /* app has a session: startCarApp works */
        if (Component.AA.calls > 0) { Component.note("launch: Anruf aktiv, kein Antippen"); return false; }
        if (now - lastRun < MIN_GAP_MS) return false;
        load(c);
        int app = page.startsWith("setup") ? APP_SETUP : APP_ACP;
        int x = iconX[app], y = iconY[app];
        if (x < 0) { x = iconX[1 - app]; y = iconY[1 - app]; }
        if (x < 0 || (!c.launchHome && btnX < 0)) {
            Component.note(Component.cat("launch: Position unbekannt (", posText(), ") - App einmal im AA-Launcher oeffnen, dann lernt aakeys sie"));
            return false;
        }
        lastRun = now;
        SEQ.start(aaFront ? c.launchWait : c.launchWait + c.launchScreenWait, c.launchWait, x, y, c.launchHome);
        Component.note(Component.cat("launch: ", page, Component.cat(" sess=", String.valueOf(sess), Component.cat(" front=", aaFront ? "1 " : "0 ", posText()))));
        return true;
    }

    /** New AA connection or AA gone: session state unknown again. */
    static void reset() {
        if (sess != -1) Component.note("launch: AA getrennt, Sitzung unbekannt");
        sess = -1;
    }

    // ---- persistence ----------------------------------------------------

    static synchronized void load(Config c) {
        if (!loaded) {
            loaded = true;
            String r = Log.cardRoot();
            String s = r == null ? null : aamedia.Component.read(Log.configPath(FILE));
            if (s != null) parse(s);
        }
        /* aakeys.cfg wins over learned values */
        if (c.lBtnX >= 0) { btnX = c.lBtnX; btnY = c.lBtnY; }
        if (c.lSetupX >= 0) { iconX[APP_SETUP] = c.lSetupX; iconY[APP_SETUP] = c.lSetupY; }
        if (c.lAcpX >= 0) { iconX[APP_ACP] = c.lAcpX; iconY[APP_ACP] = c.lAcpY; }
    }

    static void parse(String s) {
        int pos = 0, len = s.length();
        while (pos < len) {
            int e = s.indexOf('\n', pos);
            if (e < 0) e = len;
            String line = s.substring(pos, e).trim();
            pos = e + 1;
            int eq = line.indexOf('=');
            if (eq <= 0) continue;
            int[] v = Config.xy(line.substring(eq + 1).trim());
            if (v == null) continue;
            String k = line.substring(0, eq).trim();
            if (k.equals("btn")) { btnX = v[0]; btnY = v[1]; }
            else if (k.equals("setup")) { iconX[APP_SETUP] = v[0]; iconY[APP_SETUP] = v[1]; }
            else if (k.equals("acp")) { iconX[APP_ACP] = v[0]; iconY[APP_ACP] = v[1]; }
        }
    }

    static String fileText() {
        StringBuffer s = new StringBuffer("# aakeys: gelernte Positionen im AA-Launcher (Pixel 800x480), automatisch geschrieben\n");
        if (btnX >= 0) { s.append("btn="); s.append(btnX); s.append(','); s.append(btnY); s.append('\n'); }
        for (int a = 0; a < 2; a++) {
            if (iconX[a] < 0) continue;
            s.append(a == APP_SETUP ? "setup=" : "acp=");
            s.append(iconX[a]); s.append(','); s.append(iconY[a]); s.append('\n');
        }
        return s.toString();
    }

    static void save() {
        loaded = true;
        String r = Log.cardRoot();
        if (r == null) return;
        FileOutputStream o = null;
        try {
            o = new FileOutputStream(Log.configPath(FILE));
            o.write(fileText().getBytes("ISO-8859-1"));
        } catch (Throwable e) {
            Component.fail("launch save", e);
        } finally {
            try { if (o != null) o.close(); } catch (Throwable e) { }
        }
    }

    static String[] split(String s) {
        String t = s == null ? "" : s.trim();
        if (t.length() == 0) return new String[0];
        java.util.Vector v = new java.util.Vector();
        int pos = 0;
        while (pos < t.length()) {
            int sp = t.indexOf(' ', pos);
            if (sp < 0) sp = t.length();
            if (sp > pos) v.addElement(t.substring(pos, sp));
            pos = sp + 1;
        }
        String[] r = new String[v.size()];
        v.copyInto(r);
        return r;
    }

    // ---- AA video focus -----------------------------------------------

    private static Object props;
    private static Method mFocus;

    /** Video focus PROJECTED (AA picture on the screen right now). */
    static boolean front(AndroidAutoTarget t) {
        try {
            if (t == null) return false;
            if (mFocus == null) {
                Field f = AndroidAutoTarget.class.getDeclaredField("properties");
                f.setAccessible(true);
                props = f.get(t);
                mFocus = props.getClass().getMethod("getVideoFocusState", new Class[0]);
                mFocus.setAccessible(true);
            }
            return ((Integer) mFocus.invoke(props, new Object[0])).intValue() == 1;
        } catch (Throwable e) {
            Component.fail("launch front", e);
            return false;
        }
    }

    // ---- the tap sequence (own daemon thread, taps on the ASL thread) ----

    static final class Seq implements Runnable {
        private int wait1, wait2, x, y;
        private boolean due, home;
        private Thread thread;

        synchronized void start(int w1, int w2, int ix, int iy, boolean h) {
            wait1 = w1; wait2 = w2; x = ix; y = iy; home = h;
            due = true;
            injectUntil = System.currentTimeMillis() + w1 + w2 + 1500;
            if (thread == null) {
                thread = new Thread(this, "aakeys.launch");
                thread.setDaemon(true);
                thread.start();
            }
            notifyAll();
        }

        public void run() {
            for (;;) {
                try {
                    int w1, w2, ix, iy;
                    boolean h;
                    synchronized (this) {
                        while (!due) wait();
                        due = false;
                        w1 = wait1; w2 = wait2; ix = x; iy = y; h = home;
                    }
                    Thread.sleep(w1);
                    if (sess == 1) { Component.note("launch: Sitzung kam schon, kein Antippen"); continue; }
                    if (h) homeKey();
                    else tap(btnX, btnY);
                    Thread.sleep(w2);
                    if (sess == 1) { Component.note("launch: Sitzung nach Launcher-Tipp schon da"); continue; }
                    tap(ix, iy);
                    Thread.sleep(4000);
                    Component.note(sess == 1 ? "launch: ok, Sitzung gestartet" : "launch: keine Sitzung 4 s nach dem Tipp (Position falsch? App meldet nicht?)");
                } catch (Throwable e) {
                    Component.fail("launch seq", e);
                }
            }
        }
    }

    /** One tap like GestureHandler (down, 80 ms, up), each call on the ASL thread. */
    static void tap(int x, int y) throws InterruptedException {
        AndroidAutoTarget t = Component.aaTarget();
        if (t == null || !Component.connected()) return;
        injectUntil = Math.max(injectUntil, System.currentTimeMillis() + 1500);
        asl(new Post(t, x, y, 0));
        Thread.sleep(80);
        asl(new Post(t, x, y, 1));
        Component.note(Component.cat("launch: tippe ", String.valueOf(x), Component.cat(",", String.valueOf(y), "")));
    }

    /**
     * KEYCODE_HOME to the phone: Gearhead 18.3 HardwareKeyReceiver (yum.java) opens GhAppLauncherService,
     * the AA app launcher, on HOME (3) and APP_SWITCH (187). No position needed for the launcher.
     */
    static void homeKey() throws InterruptedException {
        AndroidAutoTarget t = Component.aaTarget();
        if (t == null || !Component.connected()) return;
        asl(new Key(t, 3, 0));
        Thread.sleep(80);
        asl(new Key(t, 3, 1));
        Component.note("launch: HOME -> AA-Launcher");
    }

    static final class Key implements Runnable {
        final AndroidAutoTarget t;
        final int code, state;

        Key(AndroidAutoTarget t, int code, int state) {
            this.t = t; this.code = code; this.state = state;
        }

        public void run() {
            try {
                t.getDSIAndroidAuto2().postButtonEvent(code, state);
            } catch (Throwable e) {
                Component.fail("launch key", e);
            }
        }
    }

    static void asl(Runnable r) {
        try {
            ASLFrameworkFactory.getASLFrameworkAPI().getServices().getASLThreadSwitch().enqueue(r);
        } catch (Throwable e) {
            Component.fail("launch enqueue", e);
            r.run();
        }
    }

    static final class Post implements Runnable {
        final AndroidAutoTarget t;
        final int x, y, action;

        Post(AndroidAutoTarget t, int x, int y, int action) {
            this.t = t; this.x = x; this.y = y; this.action = action;
        }

        public void run() {
            try {
                t.getDSIAndroidAuto2().postTouchEvent(1, new TouchEvent[] { new TouchEvent(x, y, 0) }, action, 0);
            } catch (Throwable e) {
                Component.fail("launch tap", e);
            }
        }
    }
}
