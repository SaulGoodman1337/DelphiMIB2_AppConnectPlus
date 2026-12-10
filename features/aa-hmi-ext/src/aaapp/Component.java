package aaapp;

import aahmi.Log;
import de.vw.mib.asl.framework.api.dsiproxy.DSIProxy;
import de.vw.mib.asl.framework.api.dsiproxy.DSIProxyFactory;
import de.vw.mib.asl.framework.api.framework.ASLFrameworkFactory;
import de.vw.mib.asl.framework.internal.framework.dsi.util.Utils;
import de.vw.mib.genericevents.Target;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import org.dsi.ifc.base.DSIBase;
import org.dsi.ifc.carcomfort.DSICarComfort;

/**
 * Radio side of the Android Auto vehicle app ("AA-Fahrzeug", phone APK).
 *
 * The phone app reaches the radio through the AA tunnel (link=1, AndroidAuto RC +
 * mib2link hook); the old WLAN/BT-PAN server aaappd is gone (SD layout 03.12.).
 * The tunnel end and this component exchange plain files in /ramdisk/sdmods/aaapp:
 *
 *   values.txt  written here every second: key=value lines (vehicle values
 *               from aacar, tyre monitor state, sound values seen passively)
 *   cmd.txt     written by the tunnel end: "<id> <command>"; picked up here within
 *               250 ms, renamed to cmd.work, executed
 *   res.txt     written here: "<id> OK|ERR <text>", returned to the app
 *
 * Commands: ping, snd <...> (sound menu, forwarded to aasound.Component, v5), car <...> (vehicle settings, aasetup.Component, v6), rad <...> (radio page, aaradio.App, v7), sess <0|1> [launcher|intent] [setup|acp] (car-app session state for the key autostart, aakeys.Launch, v9), rdk_set (tyre pressure monitor "SET", the same DSI
 * call DSICarComfort.setRDKPressureChanged() the OEM car menu sends; only when
 * rdk=1 in mods/config/aaapp.cfg), bt_info. Everything else is answered with ERR.
 *
 * On by default; on=0 in mods/config/aaapp.cfg switches it off. Reads only
 * what the OEM HMI already receives (passive interceptors, no subscriptions).
 */
public final class Component implements Runnable {
    static final String DIR = "/ramdisk/sdmods/aaapp";
    static final String[][] LISTENERS = {
        { "org.dsi.ifc.carcomfort.DSICarComfortListener", "CarComfort" },
        { "org.dsi.ifc.audio.DSISoundListener", "Sound" },
        { "org.dsi.ifc.bluetooth.DSIBluetoothListener", "Bluetooth" },
    };
    static final String[] PREFIX = { "car.", "snd.", "bt." };
    static final String[] EXPORT = { "oil", "cool", "out", "gbx", "volt", "gear", "brake", "cons", "range", "tank",
        "tfl", "tfr", "trl", "trr", "rpm", "boost", "kw", "nm", "latg", "longg" };
    static final int[] TARGETS = { 1540002, 1540003 };

    private final Tap[] taps = new Tap[LISTENERS.length];
    private final int[] typeIdx = new int[LISTENERS.length];
    private final String[][] names = new String[LISTENERS.length][Tap.MAX];
    private final String[][] logged = new String[LISTENERS.length][Tap.MAX];
    private DSIProxy proxy;
    private boolean on, log, rdk;
    private String lastRdk = "-";
    private long t0 = System.currentTimeMillis();
    private int fails;

    public void run() {
        Log.i("aaapp v9 running (snd -> aasound, car -> aasetup, rad -> aaradio, sess -> aakeys)");
        for (int i = 0; i < typeIdx.length; i++) typeIdx[i] = -1;
        long lastCfg = -100000, lastValues = 0;
        /*
         * Passive taps go in at bundle start, independent of on=: the OEM gets
         * updateBTState / updateTrustedDevices only once at startup, a tap
         * installed later (after switching on in GEM) never sees them. The taps
         * only copy references and always pass the call through.
         */
        install();
        boolean installed = true;
        for (;;) {
            try {
                Thread.sleep(250);
                long now = System.currentTimeMillis();
                if (now - lastCfg >= 10000) {
                    config();
                    lastCfg = now;
                }
                if (!on) continue;
                if (!installed) {
                    install();
                    installed = true;
                }
                command();
                if (now - lastValues >= 1000) {
                    values(now);
                    lastValues = now;
                }
            } catch (Throwable e) {
                if (fails++ < 20) Log.w("aaapp", e);
            }
        }
    }

    /**
     * SD layout 03.12.: mods/config/aaapp.cfg and mods/config/schalter/ENABLE_AAAPP, old places
     * mods/aaapp.cfg and mods/ENABLE_AAAPP as fallback. On by default (the app reads values.txt
     * through the AA tunnel); on=0 switches off. The BT-PAN/WLAN path (aaappd) is gone.
     */
    private void config() {
        String root = Log.cardRoot();
        String path = Log.configPath("aaapp.cfg");
        String cfg = path == null ? null : aamedia.Component.read(path);
        boolean enable = root != null && (new File(c(root, "/mods/config/schalter/ENABLE_AAAPP", "")).exists()
            || new File(c(root, "/mods/ENABLE_AAAPP", "")).exists());
        on = enable || flag(cfg, "on", true);
        log = flag(cfg, "log", true);
        rdk = flag(cfg, "rdk", true);
    }

    /** key=text in a cfg text, def when missing. */
    public static String str(String cfg, String key, String def) {
        if (cfg == null) return def;
        int p = 0;
        while (p < cfg.length()) {
            int e = cfg.indexOf('\n', p);
            if (e < 0) e = cfg.length();
            String l = cfg.substring(p, e).trim();
            p = e + 1;
            if (l.startsWith("#")) continue;
            int eq = l.indexOf('=');
            if (eq > 0 && l.substring(0, eq).trim().equals(key)) {
                String v = l.substring(eq + 1).trim();
                int h = v.indexOf('#');
                return (h >= 0 ? v.substring(0, h) : v).trim();
            }
        }
        return def;
    }

    public static int num(String cfg, String key, int def) {
        try {
            String v = str(cfg, key, null);
            return v == null || v.length() == 0 ? def : Integer.parseInt(v);
        } catch (Throwable e) {
            return def;
        }
    }

    /** key=0/1 in a cfg text (comments with #). */
    public static boolean flag(String cfg, String key, boolean def) {
        if (cfg == null) return def;
        int p = 0;
        while (p < cfg.length()) {
            int e = cfg.indexOf('\n', p);
            if (e < 0) e = cfg.length();
            String l = cfg.substring(p, e).trim();
            p = e + 1;
            if (l.startsWith("#")) continue;
            int eq = l.indexOf('=');
            if (eq <= 0 || !l.substring(0, eq).trim().equals(key)) continue;
            String v = l.substring(eq + 1).trim();
            return v.startsWith("1") || v.startsWith("on") || v.startsWith("ja");
        }
        return def;
    }

    private void install() {
        new File(DIR).mkdirs();
        for (int tries = 0; proxy == null && tries < 30; tries++) {
            try {
                proxy = DSIProxyFactory.getDSIProxyAPI().getDSIProxy();
            } catch (Throwable e) {
            }
            if (proxy == null) try { Thread.sleep(2000); } catch (Throwable e) { }
        }
        if (proxy == null) {
            Log.i("aaapp: no DSIProxy");
            return;
        }
        for (int i = 0; i < LISTENERS.length; i++) {
            try {
                Class k = Class.forName(LISTENERS[i][0]);
                Tap t = new Tap(LISTENERS[i][1]);
                proxy.addListenerInterceptor(k, t);
                taps[i] = t;
                try { typeIdx[i] = Utils.getTypeIndex(k); } catch (Throwable e) { }
                Log.i(c("aaapp tap on ", LISTENERS[i][1], ""));
            } catch (Throwable e) {
                Log.w(c("aaapp tap ", LISTENERS[i][1], ""), e);
            }
        }
    }

    private String name(int i, int m) {
        String n = names[i][m];
        if (n != null) return n;
        try {
            if (typeIdx[i] >= 0) {
                String r = Utils.getRuntimeListenerMethodName(typeIdx[i], m);
                if (r != null && !r.equals("unknown")) return names[i][m] = r;
            }
        } catch (Throwable e) {
        }
        return c(LISTENERS[i][1], "#", String.valueOf(m));
    }

    /** values.txt: vehicle values, tyre monitor and sound state (atomic rename). */
    private void values(long now) {
        StringBuffer s = new StringBuffer();
        line(s, "ts", String.valueOf((now - t0) / 1000));
        /* v8: radio clock, so the app can tell a fresh open.txt request from an old one at connect */
        line(s, "ms", String.valueOf(now));
        line(s, "aacar", aacar.Component.value("oil") == null ? "0" : "1");
        for (int i = 0; i < EXPORT.length; i++) {
            String v = aacar.Component.value(EXPORT[i]);
            line(s, c("v.", EXPORT[i], ""), v == null ? "--" : v);
        }
        line(s, "rdk.cmd", rdk ? "1" : "0");
        line(s, "rdk.last", lastRdk);
        line(s, "bt.radio", btStateText());
        line(s, "bt.profiles", String.valueOf(btProfiles()));
        String hint = btHint();
        if (hint != null) line(s, "bt.hint", hint);
        for (int i = 0; i < taps.length; i++) {
            Tap t = taps[i];
            if (t == null) continue;
            if (typeIdx[i] < 0 && t.typeName != null) {
                try { typeIdx[i] = Utils.getTypeIndex(Class.forName(t.typeName)); } catch (Throwable e) { }
            }
            String pre = PREFIX[i];
            for (int m = 0; m < Tap.MAX; m++) {
                if (t.count[m] == 0) continue;
                String n = name(i, m);
                String v = i == 2 ? describeAll(t.all[m]) : describe(t.first[m], t.second[m]);
                line(s, c(pre, n, ""), v);
                if (log && !v.equals(logged[i][m])) {
                    logged[i][m] = v;
                    Log.i(c("aaapp ", LISTENERS[i][1], c(" ", n, c(" ", v, ""))));
                }
            }
        }
        write("values.txt", s.toString());
    }

    /** All arguments of a call (Bluetooth responses carry the result code at the end). */
    public static String describeAll(Object[] a) {
        if (a == null) return "";
        StringBuffer s = new StringBuffer();
        for (int k = 0; k < a.length; k++) {
            if (k > 0) s.append(' ');
            one(s, a[k]);
        }
        String r = s.toString();
        return r.length() > 400 ? r.substring(0, 400) : r;
    }

    /** Last value of a Bluetooth listener method by name, or null. */
    private String btLast(String method) {
        Tap t = taps.length > 2 ? taps[2] : null;
        if (t == null) return null;
        for (int m = 0; m < Tap.MAX; m++)
            if (t.count[m] > 0 && method.equals(name(2, m))) return describeAll(t.all[m]);
        return null;
    }

    /** Short text of a DSI value: primitives as is, structs as field=value list. */
    static String describe(Object a, Object b) {
        StringBuffer s = new StringBuffer();
        one(s, a);
        if (b != null) {
            s.append(' ');
            one(s, b);
        }
        String r = s.toString();
        return r.length() > 400 ? r.substring(0, 400) : r;
    }

    private static void one(StringBuffer s, Object o) {
        if (o == null) {
            s.append("null");
            return;
        }
        if (o instanceof Number || o instanceof Boolean || o instanceof String) {
            s.append(clean(String.valueOf(o)));
            return;
        }
        if (o instanceof Object[]) {
            Object[] a = (Object[]) o;
            s.append('[').append(a.length).append(']');
            return;
        }
        Field[] f = o.getClass().getFields();
        s.append('{');
        for (int i = 0; i < f.length && i < 16; i++) {
            if (java.lang.reflect.Modifier.isStatic(f[i].getModifiers())) continue;
            try {
                Object v = f[i].get(o);
                if (s.length() > 1) s.append(',');
                s.append(f[i].getName()).append(':');
                s.append(v instanceof Object[] ? "[]" : clean(String.valueOf(v)));
            } catch (Throwable e) {
            }
        }
        s.append('}');
    }

    private static String clean(String v) {
        return v.replace('\n', ' ').replace('\r', ' ').replace('=', ':');
    }

    /** cmd.txt from the tunnel end: "<id> <cmd>", answered in res.txt. */
    private void command() {
        File cmd = new File(DIR, "cmd.txt");
        if (!cmd.exists()) return;
        /*
         * v8 (logs 10.12. 09:06, hmi-ext.log "aaapp cmd  -> ERR unbekannter Befehl" with an empty command, 4x):
         * the tunnel end creates cmd.txt empty (OPENW) and writes the line afterwards; renaming it in between
         * moved the empty file to cmd.work and the WRITE landed there too late. Only take a complete line
         * (ends with \n); an empty or partial file older than 5 s is dropped.
         */
        String peek = aamedia.Component.read(cmd.getPath());
        if (peek == null || peek.length() == 0 || peek.charAt(peek.length() - 1) != '\n') {
            if (System.currentTimeMillis() - cmd.lastModified() > 5000) {
                Log.i(c("aaapp cmd unvollstaendig verworfen: ", peek == null ? "" : peek.trim(), ""));
                cmd.delete();
            }
            return;
        }
        File work = new File(DIR, "cmd.work");
        work.delete();
        if (!cmd.renameTo(work)) return;
        String text = aamedia.Component.read(work.getPath());
        if (text == null) return;
        text = text.trim();
        int sp = text.indexOf(' ');
        String id = sp > 0 ? text.substring(0, sp) : text;
        String what = sp > 0 ? text.substring(sp + 1).trim() : "";
        String res;
        if (what.equals("ping")) res = "OK pong";
        else if (what.equals("rdk_set")) res = rdkSet();
        else if (what.equals("bt_info")) res = c("OK ", btInfo(), "");
        else if (what.startsWith("snd ")) res = sound(what.substring(4).trim());
        else if (what.startsWith("car ")) res = setup(what.substring(4).trim());
        else if (what.startsWith("rad ")) res = radio(what.substring(4).trim());
        else if (what.startsWith("sess ")) res = session(what.substring(5).trim());
        else res = "ERR unbekannter Befehl";
        Log.i(c("aaapp cmd ", what, c(" -> ", res, "")));
        write("res.txt", c(id, " ", c(res, "\n", "")));
    }

    /** Sound menu commands for the app page "Sound" (component aasound, mods/config/aasound.cfg). */
    private static String sound(String args) {
        try {
            return aasound.Component.command(args);
        } catch (Throwable e) {
            return "ERR aasound fehlt im HMI-Jar";
        }
    }

    /** Vehicle settings commands for the app page "Fahrzeug-Einstellungen" (component aasetup, mods/config/aasetup.cfg). */
    private static String setup(String args) {
        try {
            return aasetup.Component.command(args);
        } catch (Throwable e) {
            return "ERR aasetup fehlt im HMI-Jar";
        }
    }

    /** v9: car-app session state of the app for the key autostart (aakeys v4.5 Launch). */
    private static String session(String args) {
        try {
            return aakeys.Component.sess(args);
        } catch (Throwable e) {
            return "ERR aakeys v4.5 fehlt im HMI-Jar";
        }
    }

    /** Radio page of the app (v7): tune, play/pause, presets store/delete/rename/move (component aaradio v4, App.java). */
    private static String radio(String args) {
        try {
            return aaradio.App.command(args);
        } catch (Throwable e) {
            return "ERR aaradio v4 fehlt im HMI-Jar";
        }
    }

    private String rdkSet() {
        if (!rdk) return "ERR rdk=0 in aaapp.cfg";
        if (proxy == null) return "ERR kein DSIProxy";
        for (int i = 0; i < TARGETS.length; i++) {
            try {
                Target t = ASLFrameworkFactory.getASLFrameworkAPI().getServices().getGenericEvents()
                    .getEventDispatcher().getTarget(TARGETS[i]);
                if (t == null) continue;
                DSIBase s = proxy.getService(t, Class.forName("org.dsi.ifc.carcomfort.DSICarComfort"));
                if (s instanceof DSICarComfort) {
                    ((DSICarComfort) s).setRDKPressureChanged();
                    lastRdk = String.valueOf((System.currentTimeMillis() - t0) / 1000);
                    return "OK Reifendruck SET gesendet";
                }
            } catch (Throwable e) {
                Log.w("aaapp rdk", e);
            }
        }
        return "ERR kein DSICarComfort";
    }

    /** Trusted devices as seen by the OEM HMI (passive tap), or null. */
    private Object[] trusted() {
        Tap t = taps.length > 2 ? taps[2] : null;
        if (t == null) return null;
        for (int m = 0; m < Tap.MAX; m++) {
            if (t.count[m] > 0 && t.first[m] instanceof Object[] && "updateTrustedDevices".equals(name(2, m)))
                return (Object[]) t.first[m];
        }
        return null;
    }

    /** Radio profile bitmask from updateSupportedBTProfiles (SERVICETYPE_*), -1 = not seen. */
    int btProfiles() {
        Tap t = taps.length > 2 ? taps[2] : null;
        if (t == null) return -1;
        for (int m = 0; m < Tap.MAX; m++) {
            if (t.count[m] > 0 && t.first[m] instanceof Integer && "updateSupportedBTProfiles".equals(name(2, m)))
                return ((Integer) t.first[m]).intValue();
        }
        return -1;
    }

    /** Last DSIBluetoothListener.updateBTState state (DSIBluetooth.BTSTATE_*), -1 = not seen. */
    int btState() {
        Tap t = taps.length > 2 ? taps[2] : null;
        if (t == null) return -1;
        for (int m = 0; m < Tap.MAX; m++) {
            if (t.count[m] > 0 && t.first[m] instanceof Integer && "updateBTState".equals(name(2, m)))
                return ((Integer) t.first[m]).intValue();
        }
        return -1;
    }

    static String btStateName(int st) {
        switch (st) {
            case 0: return "an";
            case 1: return "AUS";
            case 2: return "nicht bereit (Zuendung aus?)";
            case 3: return "schaltet ein";
            case 4: return "schaltet aus";
            case 5: return "gesperrt (Diagnose)";
            case -1: return "unbekannt";
            default: return c("Zustand ", String.valueOf(st), "");
        }
    }

    String btStateText() {
        return btStateName(btState());
    }

    /** Plain-language hint when Bluetooth on the radio is not ready, else null. */
    String btHint() {
        return btHintFor(btState(), trusted() != null);
    }

    static String btHintFor(int st, boolean list) {
        if (st == 1) return "Bluetooth am Radio ist AUS: Zuendung an, Telefon-Taste > Bluetooth einschalten";
        if (st == 2 || st == 5) return "Bluetooth am Radio nicht bereit: Zuendung einschalten";
        if (st == 3 || st == 4) return "Bluetooth am Radio schaltet gerade, kurz warten";
        if (st == -1 && !list) return "Bluetooth-Zustand noch nicht gesehen: Zuendung an, Telefon-Menue einmal oeffnen";
        return null;
    }

    String btInfo() {
        StringBuffer s = new StringBuffer();
        String hint = btHint();
        if (hint != null) s.append(hint).append("; ");
        String prof = btLast("updateSupportedBTProfiles");
        if (prof != null) {
            int bits = -1;
            try { bits = Integer.parseInt(prof.substring(0, prof.indexOf(' ') < 0 ? prof.length() : prof.indexOf(' '))); } catch (Throwable e) { }
            s.append("Radio-Profile=").append(prof).append("; ");
        }
        String resp = btLast("responseConnectService");
        if (resp != null) s.append("letzte Verbindungsantwort=").append(resp).append("; ");
        String sreq = btLast("updateServiceRequestState");
        if (sreq != null) s.append("ServiceRequest=").append(sreq).append("; ");
        Object[] d = trusted();
        if (d == null) {
            s.append("keine Geraeteliste");
            return s.toString();
        }
        for (int i = 0; i < d.length; i++) {
            if (!(d[i] instanceof org.dsi.ifc.bluetooth.TrustedDevice)) continue;
            org.dsi.ifc.bluetooth.TrustedDevice x = (org.dsi.ifc.bluetooth.TrustedDevice) d[i];
            s.append(x.deviceName).append(' ').append(x.deviceAddress).append(" aktiv=").append(x.activeServiceTypes)
                .append(" bietet=").append(x.offeredServiceTypes).append("; ");
        }
        return s.toString();
    }

    private static void line(StringBuffer s, String k, String v) {
        s.append(k).append('=').append(v).append('\n');
    }

    private static void write(String name, String text) {
        new File(DIR).mkdirs();
        File tmp = new File(DIR, c(name, ".tmp", ""));
        FileOutputStream out = null;
        try {
            out = new FileOutputStream(tmp);
            out.write(text.getBytes("UTF-8"));
            out.close();
            out = null;
            File dst = new File(DIR, name);
            dst.delete();
            tmp.renameTo(dst);
        } catch (Throwable e) {
        } finally {
            try { if (out != null) out.close(); } catch (Throwable e) { }
        }
    }

    static String c(String a, String b, String d) {
        StringBuffer s = new StringBuffer(a);
        s.append(b);
        s.append(d);
        return s.toString();
    }
}
