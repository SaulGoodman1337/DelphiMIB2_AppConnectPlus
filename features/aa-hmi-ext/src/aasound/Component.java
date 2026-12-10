package aasound;

import aahmi.Log;
import de.vw.mib.asl.framework.api.framework.ASLFrameworkFactory;
import de.vw.mib.asl.framework.internal.framework.ServiceManager;
import de.vw.mib.genericevents.EventGeneric;
import de.vw.mib.genericevents.GenericEvents;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;

/**
 * Sound menu of the radio for the Android Auto app (AppConnect+ page "Sound").
 *
 * Reading: every second (only while on=1 and while the app polled within the last
 * 30 s, see {@link #touch()}) /ramdisk/sdmods/aaapp/sound.txt is written with the values
 * the OEM sound menu shows itself: the ASL datapool entries that HsmSoundDPHandling
 * writes on every DSISound update (ids below), the slider ranges from the OEM list
 * collectors (GenericASLList row 0, fields *_min / *_max), touchscreen tone from
 * SharedSystemCommonPersistence and "no navigation announcements during calls" from
 * the navigation guidance setup. Nothing is subscribed or polled at DSI level.
 *
 * Writing: "snd ..." commands arrive through aaapp (cmd.txt, see aaapp.Component) and
 * are turned into exactly the HMI events the OEM sound screens fire (SoundActivity ->
 * ServiceRegister.triggerObserver), so HsmSoundSetterHandling / HsmSoundWaveplayerHandling /
 * navigation HsmTargetSetup do the DSI calls, persistence and datapool updates as if the
 * user had touched the VW menu. No DSISound call of our own. Event ids and argument
 * meaning: reverse-engineering docs/radio-hmi/vw-soundmenue.md (MIBHMI.jar P0879D).
 *
 * mods/config/aasound.cfg: on=1 (values + commands), set=1 (commands allowed), log=1.
 * Off completely: mods/config/schalter/HMI_OFF_aasound.Component (GEM page "AA Sound").
 */
public final class Component implements Runnable {
    static final String DIR = "/ramdisk/sdmods/aaapp";
    static final String FILE = "sound.txt";

    /* HMI events (generated.de.vw.mib.asl.internal.sound.ASLSoundSetter / ASLSoundServiceConstants) */
    static final int EV_SET_VOLUME = 0x40000504;           /* P0 source (1 nav,2 phone,3 TA,4 on-volume,5 SDS,6 ring), P1 value */
    static final int EV_TONE = 1073743107;                 /* P0 tone (1 treble,2 mid,3 bass,4 bal,5 fader,6 GALA,7 sub), P1 value */
    static final int EV_AUX_LEVEL = 1073743100;            /* P0 0 quiet,1 medium,2 loud */
    static final int EV_CHAR_PRESET = 1073744222;          /* P0 0 authentic,1 soft,2 dynamic,3 speech */
    static final int EV_CHAR_MODE = 1073744459;            /* P0 0 custom,1 preset */
    static final int EV_FOCUS_PRESET = 1073744223;         /* P0 0 FL,1 FR,2 all,3 rear */
    static final int EV_FOCUS_MODE = 1073744486;           /* P0 0 custom,1 preset (both reset balance/fader to 0) */
    static final int EV_BAL_FADER = 1073744349;            /* P0 balance, P1 fader */
    static final int EV_TOUCH_TONE = 1073743082;           /* P0 0 on,1 off */
    static final int EV_NAV_IN_CALL = 1073743106;          /* toggle, no args (navigation setup) */
    static final int EV_NAV_ENT_LOWER = 1075541836;        /* P0 value */

    /* key, datapool id (HsmSoundDPHandling / HsmSoundSetterHandling), range list id (0 = none) */
    static final String[] KEYS = { "vol", "nav", "ta", "sds", "phone", "onvol", "gala", "aux", "bass", "mid", "treble", "sub",
        "bal", "fad", "char", "charmode", "focus", "focusmode", "navlow" };
    static final int[] DP = { 1493, 1496, 1503, 1502, 1500, 1499, 1488, 1471, 1486, 1489, 1492, 1491,
        1485, 1487, 3423, 3420, 3422, 3421, 1810037 };
    static final int[] LIST = { 1522, 1524, 1532, 1530, 1527, 1526, 1518, 0, 1516, 1519, 1521, 1520,
        1514, 1517, 0, 0, 0, 0, 1810035 };

    static volatile boolean running, on = true, set = true, log = true;
    static volatile long lastPoll;
    private static Object datapool;
    private static java.lang.reflect.Method dpGet;
    private String last = "";
    private long lastWrite;

    public void run() {
        running = true;
        Log.i("aasound v1 running");
        long lastCfg = -100000;
        for (;;) {
            try {
                Thread.sleep(1000);
                long now = System.currentTimeMillis();
                if (now - lastCfg >= 10000) {
                    config();
                    lastCfg = now;
                }
                if (!on || now - lastPoll > 30000) continue;
                String s = snapshot();
                if (!s.equals(last) || now - lastWrite > 5000) {
                    write(FILE, s);
                    if (log && !s.equals(last)) Log.i2("aasound ", s.replace('\n', ' '));
                    last = s;
                    lastWrite = now;
                }
            } catch (Throwable e) {
                Log.w("aasound", e);
                try { Thread.sleep(5000); } catch (Throwable x) { }
            }
        }
    }

    /** Called by aaapp whenever the app sent a command or read values: keeps sound.txt fresh. */
    public static void touch() {
        lastPoll = System.currentTimeMillis();
    }

    private static void config() {
        String path = Log.configPath("aasound.cfg");
        String cfg = path == null ? null : aamedia.Component.read(path);
        on = aaapp.Component.flag(cfg, "on", true);
        set = aaapp.Component.flag(cfg, "set", true);
        log = aaapp.Component.flag(cfg, "log", true);
    }

    /* ---------- reading ---------- */

    static String snapshot() {
        StringBuffer s = new StringBuffer();
        line(s, "snd.ok", "1");
        for (int i = 0; i < KEYS.length; i++) {
            int v = dp(DP[i]);
            if (v != Integer.MIN_VALUE) line(s, c("snd.", KEYS[i], ""), String.valueOf(v));
            if (LIST[i] != 0) {
                int[] r = range(LIST[i]);
                if (r != null) line(s, c("snd.", KEYS[i], ".r"), c(String.valueOf(r[0]), " ", String.valueOf(r[1])));
            }
        }
        try {
            boolean t = de.vw.mib.asl.api.system.ASLSystemFactory.getSystemApi().getSharedSystemCommonPersistence().isAcousticTouchscreenFeedback();
            line(s, "snd.touch", t ? "1" : "0");
        } catch (Throwable e) {
        }
        try {
            /* true = announcements DURING calls on; the VW checkbox "no announcements during calls" is the inverse */
            boolean a = de.vw.mib.asl.api.navigation.guidance.ASLNavigationGuidanceFactory.getNavigationGuidanceApi()
                .getGuidanceSetup().getDpVoiceAnnouncementsBoolean();
            line(s, "snd.navcall", a ? "1" : "0");
        } catch (Throwable e) {
        }
        line(s, "snd.set", set ? "1" : "0");
        return s.toString();
    }

    /** ASL datapool integer (what the OEM screens display), MIN_VALUE when unknown. */
    static int dp(int id) {
        try {
            if (dpGet == null) {
                Object pm = ServiceManager.aslPropertyManager;
                Class k = Class.forName("de.vw.mib.datapool.ASLDatapool");
                for (Class c = pm.getClass(); c != null && datapool == null; c = c.getSuperclass()) {
                    Field[] f = c.getDeclaredFields();
                    for (int i = 0; i < f.length; i++) {
                        if (!k.isAssignableFrom(f[i].getType())) continue;
                        f[i].setAccessible(true);
                        datapool = f[i].get(pm);
                        if (datapool != null) break;
                    }
                }
                if (datapool == null) return Integer.MIN_VALUE;
                dpGet = k.getMethod("getInteger", new Class[] { Integer.TYPE, Integer.TYPE });
            }
            Object r = dpGet.invoke(datapool, new Object[] { new Integer(id), new Integer(Integer.MIN_VALUE) });
            return ((Integer) r).intValue();
        } catch (Throwable e) {
            return Integer.MIN_VALUE;
        }
    }

    /** Slider range from an OEM limit collector (row 0 of the ASL list), or null. */
    static int[] range(int list) {
        try {
            Object row = generated.de.vw.mib.asl.internal.ListManager.getGenericASLList(list).getRowItem(0);
            return minMax(row);
        } catch (Throwable e) {
            return null;
        }
    }

    /** Public int fields "*_min" / "*_max" (not "*_popup"). */
    static int[] minMax(Object row) throws Exception {
        if (row == null) return null;
        Field[] f = row.getClass().getFields();
        int min = Integer.MIN_VALUE, max = Integer.MIN_VALUE;
        for (int i = 0; i < f.length; i++) {
            String n = f[i].getName();
            if (f[i].getType() != Integer.TYPE || n.endsWith("_popup")) continue;
            if (n.endsWith("_min")) min = f[i].getInt(row);
            else if (n.endsWith("_max")) max = f[i].getInt(row);
        }
        return min == Integer.MIN_VALUE || max == Integer.MIN_VALUE || max <= min ? null : new int[] { min, max };
    }

    /* ---------- writing ---------- */

    /**
     * "snd <what> [a] [b]" from the app; returns "OK ..." / "ERR ...".
     */
    public static String command(String args) {
        touch();
        /* "get" erst nach der Pruefung (10.12.): sonst meldet die App "OK", obwohl nie eine Wertedatei entsteht */
        if (!running) return "ERR aasound aus (Schalter HMI_OFF_aasound.Component)";
        if (!on) return "ERR aasound on=0 in aasound.cfg";
        if (args.equals("get")) return "OK";
        if (!set) return "ERR Aendern gesperrt (set=0 in aasound.cfg)";
        int[] ev = plan(args);
        if (ev == null) return c("ERR unbekannt: ", args, "");
        try {
            GenericEvents ge = ASLFrameworkFactory.getASLFrameworkAPI().getServices().getGenericEvents();
            /* plan(): [eventId, argc, a0, a1] repeated */
            for (int p = 0; p < ev.length; p += 4) {
                EventGeneric e = ge.getEventFactory().newEvent();
                for (int k = 0; k < ev[p + 1]; k++) e.setInt(k, ev[p + 2 + k]);
                boolean ok = ge.getServiceRegister().triggerObserver(ev[p], e);
                if (!ok) return c("ERR kein Empfaenger fuer Event ", String.valueOf(ev[p]), "");
            }
            if (log) Log.i2("aasound set ", args);
            return c("OK ", args, "");
        } catch (Throwable e) {
            Log.w("aasound set", e);
            return c("ERR ", String.valueOf(e), "");
        }
    }

    /** Pure mapping command -> HMI events (host-tested). null = not allowed. */
    static int[] plan(String args) {
        String[] a = split(args);
        if (a.length == 0) return null;
        String k = a[0];
        int v = a.length > 1 ? num(a[1]) : Integer.MIN_VALUE;
        int w = a.length > 2 ? num(a[2]) : Integer.MIN_VALUE;
        if (k.equals("navcall")) return a.length == 1 ? new int[] { EV_NAV_IN_CALL, 0, 0, 0 } : null;
        if (v == Integer.MIN_VALUE || v < -100 || v > 100) return null;
        if (k.equals("nav")) return ev1(EV_SET_VOLUME, 1, v, 0, 63);
        if (k.equals("phone")) return ev1(EV_SET_VOLUME, 2, v, 0, 63);
        if (k.equals("ta")) return ev1(EV_SET_VOLUME, 3, v, 0, 63);
        if (k.equals("onvol")) return ev1(EV_SET_VOLUME, 4, v, 0, 63);
        if (k.equals("sds")) return ev1(EV_SET_VOLUME, 5, v, 0, 63);
        if (k.equals("treble")) return ev1(EV_TONE, 1, v, -9, 9);
        if (k.equals("mid")) return ev1(EV_TONE, 2, v, -9, 9);
        if (k.equals("bass")) return ev1(EV_TONE, 3, v, -9, 9);
        if (k.equals("gala")) return ev1(EV_TONE, 6, v, 0, 9);
        if (k.equals("sub")) return ev1(EV_TONE, 7, v, -9, 9);
        if (k.equals("aux")) return v >= 0 && v <= 2 ? new int[] { EV_AUX_LEVEL, 1, v, 0 } : null;
        if (k.equals("char")) return v >= 0 && v <= 3 ? new int[] { EV_CHAR_PRESET, 1, v, 0 } : null;
        if (k.equals("charmode")) return v >= 0 && v <= 1 ? new int[] { EV_CHAR_MODE, 1, v, 0 } : null;
        if (k.equals("focus")) return v >= 0 && v <= 3 ? new int[] { EV_FOCUS_PRESET, 1, v, 0 } : null;
        if (k.equals("focusmode")) return v >= 0 && v <= 1 ? new int[] { EV_FOCUS_MODE, 1, v, 0 } : null;
        if (k.equals("touch")) return v >= 0 && v <= 1 ? new int[] { EV_TOUCH_TONE, 1, v == 1 ? 0 : 1, 0 } : null;
        if (k.equals("navlow")) return v >= 0 && v <= 10 ? new int[] { EV_NAV_ENT_LOWER, 1, v, 0 } : null;
        if (k.equals("balfad")) {
            if (w == Integer.MIN_VALUE || v < -9 || v > 9 || w < -9 || w > 9) return null;
            return new int[] { EV_BAL_FADER, 2, v, w };
        }
        return null;
    }

    private static int[] ev1(int ev, int sel, int v, int min, int max) {
        return v < min || v > max ? null : new int[] { ev, 2, sel, v };
    }

    static String[] split(String s) {
        java.util.Vector r = new java.util.Vector();
        int p = 0, n = s.length();
        while (p < n) {
            while (p < n && s.charAt(p) == ' ') p++;
            int e = p;
            while (e < n && s.charAt(e) != ' ') e++;
            if (e > p) r.addElement(s.substring(p, e));
            p = e;
        }
        String[] a = new String[r.size()];
        r.copyInto(a);
        return a;
    }

    static int num(String s) {
        try {
            return Integer.parseInt(s);
        } catch (Throwable e) {
            return Integer.MIN_VALUE;
        }
    }

    static String c(String a, String b, String d) {
        StringBuffer s = new StringBuffer(a);
        s.append(b);
        s.append(d);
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
}
