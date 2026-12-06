package aacar;

import aahmi.Log;
import de.vw.mib.asl.framework.api.dsiproxy.DSIProxy;
import de.vw.mib.asl.framework.api.dsiproxy.DSIProxyFactory;
import de.vw.mib.asl.framework.internal.framework.dsi.util.RuntimeGeneratedConstants;
import de.vw.mib.asl.framework.internal.framework.dsi.util.Utils;
import java.io.File;
import java.io.FileOutputStream;
import java.util.Hashtable;

/**
 * Vehicle values in the MFA (FISCON-like page on the audio display).
 *
 * Step 1, logger (always, unless log=0): a passive DSI listener interceptor
 * on DSICarVehicleStatesListener, DSICarKombiListener and
 * DSIGeneralVehicleStatesListener records every value the OEM HMI receives.
 * Nothing is subscribed, nothing is sent to the car: we only see what the OEM
 * itself asked for. mods/log/aacar.log gets each value when it changes
 * (at most every log_ms) and a rate summary every 60 s.
 *
 * Step 2, display (show=1/2 in mods/config/aacar.cfg): the configured page text
 * replaces the audio text in the cluster through aamedia.ClusterHook
 * (BAP AudioSD CurrentStationInfo, 4 strings, BAPString keeps max. 70 bytes).
 */
public final class Component implements Runnable {
    static final String[][] LISTENERS = {
        { "org.dsi.ifc.carvehiclestates.DSICarVehicleStatesListener", "VehicleStates" },
        { "org.dsi.ifc.carkombi.DSICarKombiListener", "CarKombi" },
        { "org.dsi.ifc.generalvehiclestates.DSIGeneralVehicleStatesListener", "GeneralVehicleStates" },
        /* speed limit: VZA = factory nav map data (native nav, subscribed by the OEM HsmTargetVZA
           unconditionally), VZE = camera signs (only with a front camera). Android Auto itself
           sends no speed limit (checked 728 nav messages, protocol 1.3 and 1.7). */
        { "org.dsi.ifc.trafficregulation.DSITrafficRegulationListener", "TrafficRegulation" },
        { "org.dsi.ifc.cardriverassistance.DSICarDriverAssistanceListener", "DriverAssistance" },
        /* reversing camera state for the dynamic lines (rvc): vis comes from GeneralVehicleStates
           updateReverseGear; these two are logged on every change for further findings */
        { "org.dsi.ifc.carparkingsystem.DSICarParkingSystemListener", "CarParking" },
        { "org.dsi.ifc.displaymanagement.DSIDisplayManagementListener", "DisplayMgmt" },
    };
    static final int FIRST_RVC_LISTENER = 5, GENERAL = 2;
    static final long LOG_LIMIT = 4L * 1024 * 1024;

    private final Tap[] taps = new Tap[LISTENERS.length];
    private final int[] typeIdx = new int[LISTENERS.length];
    private final String[][] names = new String[LISTENERS.length][Tap.MAX];
    private final String[][] lastText = new String[LISTENERS.length][Tap.MAX];
    private final long[][] lastLog = new long[LISTENERS.length][Tap.MAX];
    private final int[][] lastCount = new int[LISTENERS.length][Tap.MAX];
    private final Values values = new Values();
    private Config cfg = new Config();
    private String[] shown;
    private final PhoneList phone = new PhoneList();
    private boolean phoneOn;
    private long phoneTry, phoneSent;
    private Object[] phoneList;
    private String phoneLogged;
    private long logSize = -1;
    private int fails;

    private static volatile Values shared;

    /**
     * Read access for other components (aaapp, the AA vehicle app): evaluates
     * one placeholder such as "gbx" or "raw:Method.field*0.1#1" against the
     * latest values, "--" when not delivered, null when aacar is not running
     * or the key is unknown.
     */
    public static String value(String key) {
        Values v = shared;
        if (v == null || key == null) return null;
        try {
            return v.eval(key);
        } catch (Throwable e) {
            return null;
        }
    }

    /** Known placeholder names, comma separated with leading/trailing comma. */
    public static String keys() {
        return Values.KEYS;
    }

    public void run() {
        shared = values;
        Log.i("aacar v3 running (rvc, reverse gear, log 60 s for Mid/HighFrequent)");
        for (int i = 0; i < typeIdx.length; i++) typeIdx[i] = -1;
        install();
        Rvc.start(this);
        long t0 = System.currentTimeMillis(), lastCfg = 0, lastSummary = t0;
        for (;;) {
            try {
                for (int w = 0; w < 10 && !PhoneList.dirty; w++) Thread.sleep(100);
                PhoneList.dirty = false;
                long now = System.currentTimeMillis();
                if (now - lastCfg >= 10000) {
                    cfg = Config.parse(aamedia.Component.read(aahmi.Log.configPath("aacar.cfg")));
                    lastCfg = now;
                }
                collect(now);
                appLimit(now);
                aaBattery(now);
                feed(now);
                flushLog(now);
                if (now - lastSummary >= 60000) {
                    summary();
                    lastSummary = now;
                }
                display(now - t0);
                phone(now);
            } catch (Throwable e) {
                if (fails++ < 20) Log.w("aacar", e);
            }
        }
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
            Log.i("aacar: no DSIProxy, logger off");
            return;
        }
        for (int i = 0; i < LISTENERS.length; i++) {
            try {
                Class c = Class.forName(LISTENERS[i][0]);
                Tap t = new Tap(LISTENERS[i][1]);
                proxy.addListenerInterceptor(c, t);
                taps[i] = t;
                try {
                    typeIdx[i] = Utils.getTypeIndex(c);
                } catch (Throwable e) {
                }
                Log.i2("aacar tap on ", LISTENERS[i][1]);
            } catch (Throwable e) {
                Log.w(Str.c("aacar tap ", LISTENERS[i][1]), e);
            }
        }
    }

    /** Copies the latest values (logger thread, 1 Hz) and logs changes. */
    private void collect(long now) {
        for (int i = 0; i < taps.length; i++) {
            Tap t = taps[i];
            if (t == null) continue;
            if (typeIdx[i] < 0 && t.typeName != null) typeIdx[i] = findType(t.typeName);
            for (int m = 0; m < Tap.MAX; m++) {
                if (t.count[m] == 0) continue;
                Object v = t.value[m];
                int valid = t.valid[m];
                String name = names[i][m];
                if (name == null && typeIdx[i] >= 0) {
                    try {
                        String r = Utils.getRuntimeListenerMethodName(typeIdx[i], m);
                        if (r != null && !r.equals("unknown")) names[i][m] = name = r;
                    } catch (Throwable e) {
                    }
                }
                String key = name != null ? name : Str.c(t.listener, "#", String.valueOf(m));
                values.put(key, v, valid);
                if (!cfg.log) continue;
                String text = Str.c("v=", String.valueOf(valid), " ", String.valueOf(v));
                long min = i >= FIRST_RVC_LISTENER || Rvc.REVERSE.equals(key) ? 0
                    : key.indexOf("HighFrequent") >= 0 || key.indexOf("MidFrequent") >= 0 ? Math.max(cfg.logMs, 60000) : cfg.logMs;
                if (text.equals(lastText[i][m]) || now - lastLog[i][m] < min) continue;
                lastText[i][m] = text;
                lastLog[i][m] = now;
                write(Str.c(t.listener, " ", key, Str.c(" ", text)));
            }
        }
    }

    /**
     * Speed limit from the AA vehicle app (phone GPS + OpenStreetMap maxspeed), written by
     * aaappd to /ramdisk/sdmods/aaapp/limit.txt: first word = km/h, "frei" or "--".
     * Only used while the file is fresh (radio clock, file mtime, max. APP_LIMIT_MS old).
     */
    static final String APP_LIMIT = "/ramdisk/sdmods/aaapp/limit.txt";
    static final long APP_LIMIT_MS = 15000;
    private String appLogged;

    private void appLimit(long now) {
        String v = null;
        try {
            File f = new File(APP_LIMIT);
            long m = f.lastModified();
            if (m > 0 && now - m <= APP_LIMIT_MS && now - m >= -5000) v = Values.appLimit(aamedia.Component.read(APP_LIMIT));
        } catch (Throwable e) {
        }
        if (v == null) values.value.remove(Values.APP_LIMIT);
        else values.put(Values.APP_LIMIT, v, 1);
        String t = v == null ? "--" : v;
        if (cfg.log && !t.equals(appLogged)) {
            appLogged = t;
            write(Str.c("app limit ", t));
        }
    }

    /**
     * Phone battery from Android Auto: AndroidAuto RC31+ (bye=1) writes
     * /ramdisk/sdmods/aa_battery when the phone sends BatteryStatus (control
     * message 23), only on a percent change; the file stays after AA ends, so
     * it is used only while younger than AA_BATT_MS.
     */
    static final String AA_BATT = "/ramdisk/sdmods/aa_battery";
    static final long AA_BATT_MS = 15L * 60 * 1000;
    private String battLogged;

    /**
     * Vehicle values for the phone (RC40): /ramdisk/sdmods/aa_car, written as
     * .part and renamed, once per second while feed=1 (default). Logged when
     * the set of names changes and once a minute.
     */
    static final String AA_CAR = "/ramdisk/sdmods/aa_car";
    private String feedKeys;
    private long feedLogged;
    private int feedFails;

    private void feed(long now) {
        if (!cfg.feed) return;
        String text = CarFeed.build(values);
        File dir = new File("/ramdisk/sdmods");
        if (!dir.isDirectory()) return;
        FileOutputStream out = null;
        try {
            File part = new File(Str.c(AA_CAR, ".part"));
            out = new FileOutputStream(part);
            out.write(text.getBytes("UTF-8"));
            out.close();
            out = null;
            File dst = new File(AA_CAR);
            if (!part.renameTo(dst)) {
                dst.delete();
                if (!part.renameTo(dst) && feedFails++ < 5) write("feed: rename failed");
            }
        } catch (Throwable e) {
            if (feedFails++ < 5) write(Str.c("feed: ", String.valueOf(e)));
        } finally {
            try { if (out != null) out.close(); } catch (Throwable e) { }
        }
        if (!cfg.log) return;
        StringBuffer k = new StringBuffer();
        int i = 0, n = text.length();
        while (i < n) {
            int eq = text.indexOf('=', i), nl = text.indexOf('\n', i);
            if (eq < 0 || nl < 0) break;
            k.append(text.substring(i, eq)).append(' ');
            i = nl + 1;
        }
        String keys = k.toString();
        if (!keys.equals(feedKeys) || now - feedLogged >= 60000) {
            feedKeys = keys;
            feedLogged = now;
            write(Str.c("feed: ", text.replace('\n', ' ')));
        }
    }

    private void aaBattery(long now) {
        String v = null;
        try {
            File f = new File(AA_BATT);
            long m = f.lastModified();
            if (m > 0 && now - m <= AA_BATT_MS && now - m >= -5000) v = Values.aaBattery(aamedia.Component.read(AA_BATT));
        } catch (Throwable e) {
        }
        if (v == null) values.value.remove(Values.AA_BATT);
        else values.put(Values.AA_BATT, v, 1);
        String t = v == null ? "--" : v;
        if (cfg.log && !t.equals(battLogged)) {
            battLogged = t;
            write(Str.c("aa battery ", t));
        }
    }

    private void summary() {
        if (!cfg.log) return;
        StringBuffer s = new StringBuffer("rate/min");
        for (int i = 0; i < taps.length; i++) {
            Tap t = taps[i];
            if (t == null) continue;
            for (int m = 0; m < Tap.MAX; m++) {
                int c = t.count[m], d = c - lastCount[i][m];
                lastCount[i][m] = c;
                if (d == 0) continue;
                s.append(' ');
                s.append(names[i][m] != null ? names[i][m] : Str.c(t.listener, "#", String.valueOf(m)));
                s.append('=');
                s.append(d);
            }
            if (t.overflow > 0) s.append(Str.c(" overflow=", String.valueOf(t.overflow)));
        }
        write(s.toString());
        String a = PhoneList.asked();
        if (a != null) write(a);
    }

    private void display(long uptimeMs) {
        String[] lines = screen(cfg, values, uptimeMs);
        if (same(lines, shown)) return;
        shown = lines;
        aamedia.ClusterHook.override = lines;
        aamedia.ClusterHook.overrideType = cfg.piType;
        aamedia.Component.kick();
        if (cfg.log) write(lines == null ? "mfa: normal" : Str.c("mfa: ", join(lines)));
    }

    /** Value list in the cluster phone menu (phone=1). Wrapper only installed when used. */
    private void phone(long now) {
        PhoneList.cfg = cfg;
        PresetElement.icon = cfg.phoneIcon;
        if (cfg.phone == 1 && !phoneOn && now - phoneTry >= 5000) {
            phoneTry = now;
            phoneOn = PhoneList.install();
            if (phoneOn && cfg.log) write("phone: list active");
        }
        if (!phoneOn) return;
        Object[] list = null;
        if (cfg.phone == 1) {
            if (phoneList == null || now - phoneSent >= cfg.phoneMs || PhoneList.dirtyMenu) {
                phoneList = PhoneList.menu.build(cfg, values, now);
                phoneSent = now;
                PhoneList.dirtyMenu = false;
            }
            list = phoneList;
        } else phoneList = null;
        phone.update(list, cfg.phoneIn);
        boolean on = cfg.phone == 1;
        phone.home(on && cfg.phoneNet != null ? values.render(cfg.phoneNet) : null,
            on && cfg.phoneDev != null ? values.render(cfg.phoneDev) : null);
        String sel = PhoneList.lastSelection;
        if (sel != null && cfg.log && !sel.equals(phoneLogged)) {
            phoneLogged = sel;
            write(Str.c("phone: select ", sel));
        }
    }

    /** What the MFA should show now; null = normal audio text. Pure, host-tested. */
    static String[] screen(Config c, Values v, long uptimeMs) {
        if (c.test == 1) return new String[] {
            "1234567890123456789012345678901234567890",
            "2........10........20........30........40",
            "3---5----10---15---20---25---30---35---40",
            "4abcdefghijklmnopqrstuvwxyz0123456789" };
        if (c.test == 2) return new String[] { "Oel 95°C Wasser 90°C", "ÄÖÜ äöü ß", "14.2 V  1.85 bar", "+-/:%() Gang 6" };
        if (c.show == 0) return null;
        long s = uptimeMs / 1000;
        if (c.show == 2 && s % (c.altOn + c.altOff) >= c.altOn) return null;
        String[] pages = c.activePages();
        String page = pages[(int) ((s / c.rotate) % pages.length)];
        String[] out = new String[4];
        int i = 0, from = 0;
        while (i < 4) {
            int bar = page.indexOf('|', from);
            String part = bar < 0 ? page.substring(from) : page.substring(from, bar);
            out[i++] = v.render(part.trim());
            if (bar < 0) break;
            from = bar + 1;
        }
        for (; i < 4; i++) out[i] = "";
        return out;
    }

    static boolean same(String[] a, String[] b) {
        if (a == null || b == null) return a == b;
        if (a.length != b.length) return false;
        for (int i = 0; i < a.length; i++) if (!a[i].equals(b[i])) return false;
        return true;
    }

    static String join(String[] l) {
        StringBuffer s = new StringBuffer();
        for (int i = 0; i < l.length; i++) {
            if (i > 0) s.append(" | ");
            s.append(l[i]);
        }
        return s.toString();
    }

    static int findType(String name) {
        try {
            String[] ns = RuntimeGeneratedConstants.LISTENER_TS_NS;
            for (int i = 0; i < ns.length; i++) if (name.equals(ns[i])) return i;
        } catch (Throwable e) {
        }
        return -1;
    }

    static String path(String rel) {
        String r = Log.cardRoot();
        return r == null ? null : Str.c(r, rel);
    }

    /*
     * aacar.log: lines are collected and appended in one batch at most every
     * LOG_FLUSH_MS or from LOG_FLUSH_BYTES on (aacar's own thread, but one
     * card write per batch instead of one per line: slow SD cards).
     */
    static final long LOG_FLUSH_MS = 5000;
    static final int LOG_FLUSH_BYTES = 16384;
    private final StringBuffer logBuf = new StringBuffer();
    private long logFlushed;

    /** Also called from the rvc thread, hence one synchronized append per line. */
    void write(String msg) {
        if (logSize > LOG_LIMIT) return;
        StringBuffer l = new StringBuffer();
        l.append(System.currentTimeMillis() / 1000);
        l.append(' ');
        l.append(msg);
        l.append('\n');
        logBuf.append(l.toString());
    }

    /* accessors for the rvc thread (Rvc) */
    boolean rvcOn() {
        return cfg.rvc;
    }

    Tap vehicleTap() {
        return taps[0];
    }

    Tap generalTap() {
        return taps[GENERAL];
    }

    Object rawValue(String method) {
        return values.valid(method);
    }

    /** Method index of a listener method by name once collect() has resolved it, else -1. */
    int methodIndex(int listener, String method) {
        String[] n = names[listener];
        for (int m = 0; m < n.length; m++) if (method.equals(n[m])) return m;
        return -1;
    }

    /** Called once per loop: writes the collected lines when due. */
    private void flushLog(long now) {
        if (logBuf.length() == 0) return;
        if (logBuf.length() < LOG_FLUSH_BYTES && now - logFlushed < LOG_FLUSH_MS) return;
        logFlushed = now;
        String p = path("/mods/log/aacar.log");
        String chunk;
        synchronized (logBuf) {
            chunk = logBuf.toString();
            logBuf.setLength(0);
        }
        if (p == null) return;
        if (logSize < 0) logSize = new File(p).length();
        if (logSize > LOG_LIMIT) return;
        FileOutputStream out = null;
        try {
            out = new FileOutputStream(p, true);
            byte[] b = chunk.getBytes("UTF-8");
            out.write(b);
            logSize += b.length;
        } catch (Throwable e) {
        } finally {
            try { if (out != null) out.close(); } catch (Throwable e) { }
        }
    }

}
