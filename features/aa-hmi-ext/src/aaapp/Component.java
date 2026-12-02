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
 * The phone app never talks to the car. It talks over WLAN to aaappd, a tiny
 * native HTTP server started from the SD card on the WLAN network stack. The
 * Java HMI cannot open sockets there (separate io-pkt stack), so aaappd and
 * this component exchange plain files in /ramdisk/sdmods/aaapp:
 *
 *   values.txt  written here every second: key=value lines (vehicle values
 *               from aacar, tyre monitor state, sound values seen passively)
 *   cmd.txt     written by aaappd: "<id> <command>"; picked up here within
 *               250 ms, renamed to cmd.work, executed
 *   res.txt     written here: "<id> OK|ERR <text>"; aaappd returns it to the app
 *
 * Commands (v1): ping, rdk_set (tyre pressure monitor "SET", the same DSI
 * call DSICarComfort.setRDKPressureChanged() the OEM car menu sends; only when
 * rdk=1 in mods/aaapp.cfg). Everything else is answered with ERR.
 *
 * Only active when the SD switch <card>/mods/ENABLE_AAAPP exists or
 * <card>/mods/aaapp.cfg has on=1 (GEM page "AA-Fahrzeug-App"). Reads only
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
    /* DSIBluetooth.SERVICETYPE_PAN_NAP / _PAN_USER */
    static final int PAN_NAP = 262144, PAN_USER = 1048576;
    static final String[] EXPORT = { "oil", "cool", "out", "gbx", "volt", "gear", "brake", "cons", "range", "tank",
        "tfl", "tfr", "trl", "trr", "rpm", "boost", "kw", "nm", "latg", "longg" };
    static final int[] TARGETS = { 1540002, 1540003 };

    private final Tap[] taps = new Tap[LISTENERS.length];
    private final int[] typeIdx = new int[LISTENERS.length];
    private final String[][] names = new String[LISTENERS.length][Tap.MAX];
    private final String[][] logged = new String[LISTENERS.length][Tap.MAX];
    private DSIProxy proxy;
    private boolean on, log, rdk, pan;
    private String panAddr = "";
    private int panRole, panEvery = 60;
    private long lastPanTry;
    private String panLast = "-";
    private String lastRdk = "-";
    private long t0 = System.currentTimeMillis();
    private int fails;

    public void run() {
        Log.i("aaapp v3 running");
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
                if (pan && now - lastPanTry >= panEvery * 1000L) {
                    lastPanTry = now;
                    if (!panUp()) panConnect("auto");
                }
                if (now - lastValues >= 1000) {
                    values(now);
                    lastValues = now;
                }
            } catch (Throwable e) {
                if (fails++ < 20) Log.w("aaapp", e);
            }
        }
    }

    private void config() {
        String root = Log.cardRoot();
        String cfg = root == null ? null : aamedia.Component.read(c(root, "/mods/aaapp.cfg", ""));
        on = flag(cfg, "on", false) || (root != null && new File(c(root, "/mods/ENABLE_AAAPP", "")).exists());
        log = flag(cfg, "log", true);
        rdk = flag(cfg, "rdk", true);
        pan = flag(cfg, "pan", false);
        panAddr = str(cfg, "pan_addr", "");
        panRole = num(cfg, "pan_role", 0);
        panEvery = Math.max(20, num(cfg, "pan_every", 60));
    }

    /** key=text in a cfg text, def when missing. */
    static String str(String cfg, String key, String def) {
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

    static int num(String cfg, String key, int def) {
        try {
            String v = str(cfg, key, null);
            return v == null || v.length() == 0 ? def : Integer.parseInt(v);
        } catch (Throwable e) {
            return def;
        }
    }

    /** key=0/1 in a cfg text (comments with #). */
    static boolean flag(String cfg, String key, boolean def) {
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
        line(s, "aacar", aacar.Component.value("oil") == null ? "0" : "1");
        for (int i = 0; i < EXPORT.length; i++) {
            String v = aacar.Component.value(EXPORT[i]);
            line(s, c("v.", EXPORT[i], ""), v == null ? "--" : v);
        }
        line(s, "rdk.cmd", rdk ? "1" : "0");
        line(s, "rdk.last", lastRdk);
        line(s, "pan.cfg", pan ? "1" : "0");
        line(s, "pan.up", panUp() ? "1" : "0");
        line(s, "pan.last", panLast);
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
    static String describeAll(Object[] a) {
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

    /** cmd.txt from aaappd: "<id> <cmd>", answered in res.txt. */
    private void command() {
        File cmd = new File(DIR, "cmd.txt");
        if (!cmd.exists()) return;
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
        else if (what.equals("pan_connect")) res = panConnect("cmd");
        else if (what.equals("bt_info")) res = c("OK ", btInfo(), "");
        else if (what.equals("bt_reconf")) res = btReconf();
        else res = "ERR unbekannter Befehl";
        Log.i(c("aaapp cmd ", what, c(" -> ", res, "")));
        write("res.txt", c(id, " ", c(res, "\n", "")));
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

    /** pan0 has an address (written by aaapp.sh, which watches the WLAN/BT stack). */
    static boolean panUp() {
        return new File(DIR, "pan.up").exists();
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

    /** Phone for PAN: pan_addr, else the trusted device with an active service (HFP), else a prio device. */
    String panTarget() {
        if (panAddr.length() > 0) return panAddr;
        Object[] d = trusted();
        if (d == null) return null;
        String prio = null;
        for (int i = 0; i < d.length; i++) {
            if (!(d[i] instanceof org.dsi.ifc.bluetooth.TrustedDevice)) continue;
            org.dsi.ifc.bluetooth.TrustedDevice x = (org.dsi.ifc.bluetooth.TrustedDevice) d[i];
            if (x.deviceAddress == null) continue;
            if (x.activeServiceTypes != 0) return x.deviceAddress;
            if (x.deviceRole == 1 && prio == null) prio = x.deviceAddress;
        }
        return prio;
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

    /** Plain-language hint for GEM/app when Bluetooth on the radio blocks PAN, else null. */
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
            s.append("Radio-Profile=").append(prof).append(bits >= 0 && (bits & PAN_USER) == 0 ? " (KEIN PANU im Radio codiert!)" : (bits >= 0 ? " (PANU ok)" : "")).append("; ");
        }
        String resp = btLast("responseConnectService");
        if (resp != null) s.append("letzte Verbindungsantwort=").append(resp).append("; ");
        String sreq = btLast("updateServiceRequestState");
        if (sreq != null) s.append("ServiceRequest=").append(sreq).append("; ");
        Object[] d = trusted();
        if (d == null) {
            s.append(panAddr.length() > 0 ? c("keine Geraeteliste, nutze pan_addr=", panAddr, "")
                : "keine Geraeteliste (pan_addr in mods/aaapp.cfg setzen)");
            return s.toString();
        }
        for (int i = 0; i < d.length; i++) {
            if (!(d[i] instanceof org.dsi.ifc.bluetooth.TrustedDevice)) continue;
            org.dsi.ifc.bluetooth.TrustedDevice x = (org.dsi.ifc.bluetooth.TrustedDevice) d[i];
            s.append(x.deviceName).append(' ').append(x.deviceAddress).append(" aktiv=").append(x.activeServiceTypes)
                .append(" bietet=").append(x.offeredServiceTypes).append((x.offeredServiceTypes & PAN_NAP) != 0 ? " (NAP!)" : "")
                .append("; ");
            if (x.activeServiceTypes != 0 && (x.offeredServiceTypes & PAN_NAP) == 0)
                s.append("kein NAP: am Telefon Bluetooth-Tethering einschalten, dann erneut verbinden; ");
        }
        return s.toString();
    }

    /**
     * Radio as PAN user (PANU) to the phone's Bluetooth tethering (NAP), the
     * same DSIBluetooth.requestConnectService call the OEM phone HSM uses for
     * other profiles. IP then appears on pan0 (WLAN/BT io-pkt stack), where
     * aaappd already listens. Nothing persistent; the phone must have
     * "Bluetooth tethering" switched on.
     */
    String panConnect(String why) {
        if (proxy == null) return "ERR kein DSIProxy";
        int st = btState();
        if (st >= 1) {
            panLast = c(why, ": Bluetooth ", btStateName(st));
            return c("ERR ", btHintFor(st, true), "");
        }
        int prof = btProfiles();
        if (prof >= 0 && (prof & (PAN_USER | PAN_NAP)) == 0) {
            panLast = c(why, ": Radio ohne PAN-Profil (", c(String.valueOf(prof), ")", ""));
            return c("ERR Radio-Bluetooth bietet kein PAN (Profile=", String.valueOf(prof), ", nur HFP/A2DP) - PAN-Weg so nicht moeglich");
        }
        String addr = panTarget();
        if (addr == null) {
            panLast = c(why, ": kein Telefon gefunden", "");
            return "ERR kein gekoppeltes Telefon gefunden (pan_addr setzen)";
        }
        for (int i = 0; i < TARGETS.length; i++) {
            try {
                Target t = ASLFrameworkFactory.getASLFrameworkAPI().getServices().getGenericEvents()
                    .getEventDispatcher().getTarget(TARGETS[i]);
                if (t == null) continue;
                DSIBase s = proxy.getService(t, Class.forName("org.dsi.ifc.bluetooth.DSIBluetooth"));
                if (s instanceof org.dsi.ifc.bluetooth.DSIBluetooth) {
                    ((org.dsi.ifc.bluetooth.DSIBluetooth) s).requestConnectService(addr, PAN_NAP, panRole);
                    panLast = c(why, c(" ", addr, " "), String.valueOf((System.currentTimeMillis() - t0) / 1000));
                    write("pan.req", addr);
                    Log.i(c("aaapp PAN connect ", addr, c(" role ", String.valueOf(panRole), "")));
                    return c("OK PAN-Verbindung zu ", addr, " angefragt (Antwort in hmi-ext.log)");
                }
            } catch (Throwable e) {
                Log.w("aaapp pan", e);
            }
        }
        return "ERR kein DSIBluetooth";
    }

    /** DSIBluetooth service of the OEM HMI targets, or null. */
    private org.dsi.ifc.bluetooth.DSIBluetooth bluetooth() {
        if (proxy == null) return null;
        for (int i = 0; i < TARGETS.length; i++) {
            try {
                Target t = ASLFrameworkFactory.getASLFrameworkAPI().getServices().getGenericEvents()
                    .getEventDispatcher().getTarget(TARGETS[i]);
                if (t == null) continue;
                DSIBase s = proxy.getService(t, Class.forName("org.dsi.ifc.bluetooth.DSIBluetooth"));
                if (s instanceof org.dsi.ifc.bluetooth.DSIBluetooth) return (org.dsi.ifc.bluetooth.DSIBluetooth) s;
            } catch (Throwable e) {
                Log.w("aaapp bt", e);
            }
        }
        return null;
    }

    /**
     * After pspatch (PhoneServer RAM patch): let PhoneServer send its Bluetooth
     * service configuration again, now including PANU. Same call the OEM
     * setup menu makes for "Bluetooth audio (A2DP)", with the unchanged current
     * value, so the user setting stays as it is.
     */
    String btReconf() {
        org.dsi.ifc.bluetooth.DSIBluetooth b = bluetooth();
        if (b == null) return "ERR kein DSIBluetooth";
        boolean a2dp = true;
        String cur = btLast("updateA2DPUserSetting");
        if (cur != null && cur.startsWith("false")) a2dp = false;
        try {
            b.requestSetA2DPUserSetting(a2dp);
        } catch (Throwable e) {
            Log.w("aaapp reconf", e);
            return "ERR requestSetA2DPUserSetting";
        }
        Log.i(c("aaapp bt_reconf a2dp=", a2dp ? "true" : "false", ""));
        return c("OK Bluetooth-Dienste neu angefragt (A2DP bleibt ", a2dp ? "an" : "aus", "), Profile siehe bt_info");
    }

    private static void line(StringBuffer s, String k, String v) {
        s.append(k).append('=').append(v).append('\n');
    }

    private static void write(String name, String text) {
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
