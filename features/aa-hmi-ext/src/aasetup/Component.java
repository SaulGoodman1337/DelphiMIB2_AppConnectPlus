package aasetup;

import aahmi.Log;
import de.vw.mib.asl.framework.api.framework.ASLFrameworkFactory;
import de.vw.mib.asl.framework.internal.framework.ServiceManager;
import de.vw.mib.asl.internal.car.ASLCarContainer;
import de.vw.mib.asl.internal.car.transformer.CarFunctionCollector;
import de.vw.mib.genericevents.EventGeneric;
import de.vw.mib.genericevents.GenericEvents;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;

/**
 * VW vehicle settings menu (CAR -> Setup) for the Android Auto app (AppConnect+ page
 * "Fahrzeug-Einstellungen"). Same pattern as aasound (VW sound menu):
 *
 * Reading: every second (only while on=1 and the app asked within the last 30 s, see
 * {@link #touch()}) /ramdisk/sdmods/aaapp/setup.txt gets the values the OEM car menu shows:
 * ASL datapool entries the OEM car targets write on every DSI update (HsmTargetCarOpenClose,
 * HsmTargetCarMirror, HsmTargetCarWipers, ASLCarLightHsmTarget, OPS StatePopupOff,
 * HsmTargetCarAssistants), rows of the OEM ASL lists (coming/leaving home 10143, MFA content
 * 10129, PDC tones 10162, service interval 10267/10268) and whether the function exists in
 * this car (ASLCarContainer.functionExistent[functionId], filled by HsmTargetCarViewOption
 * from the BAP view options of the ECUs) and is available right now
 * (ASLCarContainer.collector[functionId].functionAvailable).
 *
 * Writing: "car <key> <value>" commands from the app (through aaapp cmd.txt) become exactly
 * the HMI events the OEM car screens fire (CarActivity -> ServiceRegister.triggerObserver),
 * so the OEM targets do the DSI calls (DSICarComfort / DSICarLight / DSICarParkingSystem /
 * DSICarKombi) as if the user had touched the VW menu. No DSI call of our own. TOGGLE events
 * of the OEM flip the state the target knows, so a toggle is only sent when the current value
 * differs from the wanted one (and refused while the value is unknown).
 * Event ids, datapool ids and argument meaning: reverse-engineering docs/radio-hmi/vw-fahrzeugmenue.md.
 *
 * mods/config/aasetup.cfg: on=1 (values + commands), set=1 (commands allowed), log=1.
 * Off completely: mods/config/schalter/HMI_OFF_aasetup.Component (GEM page "AA Fahrzeug-Einstellungen").
 */
public final class Component implements Runnable {
    static final String DIR = "/ramdisk/sdmods/aaapp";
    static final String FILE = "setup.txt";

    /* kinds */
    static final char TOGGLE = 'T';  /* boolean datapool, TOGGLE event without args, value 0/1 */
    static final char VALUE = 'V';   /* int datapool, event P0 = value, MIN..MAX */
    static final char HOME = 'H';    /* coming/leaving home: list 10143 row ROW (Integer), event P0 value, P1 ROW */
    static final char MFA = 'M';     /* MFA content: list 10129 row ROW (Boolean), toggle event P0 ROW */
    static final char PDC = 'P';     /* PDC tones: list 10162 row ROW (int[]{v}), event P0 value, P1 ROW */
    static final char ACTION = 'A';  /* no value, event without args ("car <key>") */
    static final char ACTION1 = 'B'; /* no value, event with P0 = ROW (factory reset: 0 = all car settings) */
    static final char ITOGGLE = 'I'; /* int datapool 0/1, TOGGLE event without args (radio SETUP units, time format) */
    static final char STEP = 'S';    /* int datapool shown, "+1" fires EV, "-1" fires EV2 (radio SETUP time/date) */

    /* HMI events (generated.de.vw.mib.asl.internal.car.*.ASLCar*Setter), observed by the OEM targets named */
    static final int EV_COMING_LEAVING_HOME = 1073744871; /* ASLCarLightHsmTarget: P0 seconds, P1 0 coming / 1 leaving */
    static final int EV_COMFORT_BLINKING = 1073744873;    /* toggle */
    static final int EV_TOURIST_LIGHT = 1073744874;       /* P0 0 right-hand / 1 left-hand traffic */
    static final int EV_DAY_DRIVING_LIGHT = 1073744877;   /* toggle */
    static final int EV_AFS = 1073744878;                 /* toggle dynamic cornering light */
    static final int EV_AUTO_RAIN_LIGHT = 1073744879;     /* toggle */
    static final int EV_AUTO_LIGHT_SENS = 1073744880;     /* P0 0 early / 1 medium / 2 late */
    static final int EV_INSTRUMENT_LIGHT = 1073744881;    /* P0 0..100 */
    static final int EV_MDF = 1073744883;                 /* toggle light assist (masked high beam) */
    static final int EV_FOOTSPACE_LIGHT = 1073744888;     /* P0 0..100 */
    static final int EV_COMFORT_OPEN = 1073744917;        /* HsmTargetCarOpenClose: P0 0 all / 1 driver / 2 off */
    static final int EV_MANUAL_UNLOCK = 1073744918;       /* P0 0 all / 1 single door / 2 vehicle side */
    static final int EV_AUTO_LOCK = 1073744919;           /* toggle */
    static final int EV_AUTO_UNLOCK = 1073744920;         /* toggle */
    static final int EV_RAIN_CLOSING = 1073744924;        /* toggle */
    static final int EV_WINDOW_AUTO_CLOSE = 1073745184;   /* toggle */
    static final int EV_INTERIOR_SURV = 1073745185;       /* toggle */
    static final int EV_MIRROR_SYNC = 1073744925;         /* HsmTargetCarMirror: toggle */
    static final int EV_MIRROR_LOWERING = 1073744926;     /* toggle */
    static final int EV_MIRROR_FOLD = 1073744927;         /* toggle */
    static final int EV_MIRROR_HEATING = 1073744930;      /* toggle */
    static final int EV_MIRROR_DIMMING = 1073744931;      /* toggle */
    static final int EV_RAIN_SENSOR = 1073744928;         /* HsmTargetCarWipers: toggle */
    static final int EV_REAR_WIPING = 1073744929;         /* toggle */
    static final int EV_PDC_SETTINGS = 1073744898;        /* OPS StatePopupOff: P0 value 1..9, P1 0 vol front,1 freq front,2 vol rear,3 freq rear */
    static final int EV_PDC_ACTIVATION = 1073744896;      /* toggle automatic activation */
    static final int EV_AUTOHOLD = 1073744948;            /* HsmTargetCarAssistants: P0 0 always / 1 never / 2 last mode */
    static final int EV_KOMBI_DISPLAY = 1073745192;       /* ASLCarBordComputerHsmTarget: P0 MFA item (toggle); only __1 id is observed */
    static final int EV_RESET_BC_1 = 1073744867;          /* reset "since start" */
    static final int EV_RESET_BC_2 = 1073744868;          /* reset "long-term" */
    static final int EV_RESET_OIL = 1073744978;           /* HsmTargetCarService: dsiCarKombi.resetSIAValue(3) */
    static final int EV_RESET_FACTORY = 1073744866;       /* viewoption StateWork: P0 0 -> FactoryResetService.reset(CAR) */

    /* radio SETUP (ASLSystemSetter), receivers AslTargetSystemDate/Units/General, display management, proximity, clock manager */
    static final int EV_DISPLAY_BRIGHTNESS = 1073743164;  /* ASLDisplayManagementTarget: P0 0 (brightest) .. 4 */
    static final int EV_DAY_NIGHT_MODE = 1073743156;      /* P0 0 day / 1 night / 2 automatic */
    static final int EV_TOGGLE_PROXIMITY = 1073743194;    /* toggle approach sensor */
    static final int EV_TOGGLE_SHOW_CLOCK = 1073743198;   /* toggle clock in standby */
    static final int EV_INC_HOUR = 0x40000545, EV_DEC_HOUR = 1073743162;
    static final int EV_INC_MINUTE = 1073743174, EV_DEC_MINUTE = 1073743163;
    static final int EV_INC_DAY = 1073743170, EV_DEC_DAY = 1073743159;
    static final int EV_INC_MONTH = 1073743171, EV_DEC_MONTH = 1073743160;
    static final int EV_INC_YEAR = 0x40000544, EV_DEC_YEAR = 1073743161;
    static final int EV_TOGGLE_TIME_FORMAT = 1073743204;  /* DP 1643: 0 = 12 h, 1 = 24 h */
    static final int EV_DATE_FORMAT = 1073743155;         /* P0 0 DMY / 1 YMD / 2 MDY */
    static final int EV_TIME_MASTER = 1073743195;         /* P0 0 manual / 2 GPS (1 is not accepted by the receiver) */
    static final int EV_TIME_ZONE = 1073743196;           /* P0 index 0..34 (UTC-12 .. UTC+13) */
    static final int EV_TOGGLE_SUMMERTIME = 1073743201;
    static final int EV_TOGGLE_AUTO_SUMMERTIME = 1073743202;
    static final int EV_TOGGLE_DISTANCE_UNIT = 1073743197; /* DP 1584: 0 km / 1 mi */
    static final int EV_TOGGLE_SPEED_UNIT = 1073743199;   /* DP 1590: 0 km/h / 1 mph */
    static final int EV_TOGGLE_TEMP_UNIT = 1073743203;    /* DP 1592: 0 C / 1 F */
    static final int EV_VOLUME_UNIT = 1073743210;         /* P0 0 l / 1 gal US / 2 gal UK */
    static final int EV_PRESSURE_UNIT = 1073743182;       /* P0 0 kPa / 1 bar / 2 psi */
    static final int EV_PETROL_UNIT = 1073743181;         /* P0 0 l/100km / 1 km/l / 2 mpg US / 3 mpg UK */

    static final int LIST_HOME = 10143, LIST_MFA = 10129, LIST_PDC = 10162, LIST_SIA = 10267, LIST_OIL = 10268;

    /* item table: key, kind, function id (FunctionIds, -1 = none), datapool/list id, list row, event, min, max */
    static final String[] KEY = {
        "light.sens", "light.rain", "light.drl", "light.afs", "light.mdf", "light.blink", "light.tourist",
        "light.instr", "light.foot", "light.chome", "light.lhome",
        "sight.sync", "sight.lower", "sight.fold", "sight.heat", "sight.dim", "sight.rain", "sight.rear",
        "oc.comfort", "oc.unlock", "oc.autolock", "oc.autounlock", "oc.rain", "oc.winclose", "oc.interior",
        "pdc.auto", "pdc.volf", "pdc.freqf", "pdc.volr", "pdc.freqr",
        "as.autohold",
        "mfa.cons", "mfa.avg", "mfa.refuel", "mfa.eco", "mfa.tips", "mfa.time", "mfa.dist", "mfa.speed",
        "mfa.digital", "mfa.warn", "mfa.oil", "mfa.tow", "mfa.cool", "mfa.sign",
        "bc.reset1", "bc.reset2",
        "reset.oil", "reset.factory", "disp.bright", "disp.daynight", "disp.prox", "disp.clock", "time.h", "time.m", "date.d", "date.mo", "date.y", "time.fmt", "date.fmt", "time.src", "time.zone", "time.dst", "time.autodst", "unit.dist", "unit.speed", "unit.temp", "unit.vol", "unit.press", "unit.cons" };
    static final char[] KIND = {
        VALUE, TOGGLE, TOGGLE, TOGGLE, TOGGLE, TOGGLE, VALUE,
        VALUE, VALUE, HOME, HOME,
        TOGGLE, TOGGLE, TOGGLE, TOGGLE, TOGGLE, TOGGLE, TOGGLE,
        VALUE, VALUE, TOGGLE, TOGGLE, TOGGLE, TOGGLE, TOGGLE,
        TOGGLE, PDC, PDC, PDC, PDC,
        VALUE,
        MFA, MFA, MFA, MFA, MFA, MFA, MFA, MFA, MFA, MFA, MFA, MFA, MFA, MFA,
        ACTION, ACTION,
        ACTION, ACTION1, VALUE, VALUE, TOGGLE, TOGGLE, STEP, STEP, STEP, STEP, STEP, ITOGGLE, VALUE, VALUE, VALUE, TOGGLE, TOGGLE, ITOGGLE, ITOGGLE, ITOGGLE, VALUE, VALUE, VALUE };
    static final int[] FID = {
        50, 51, 53, 49, 56, 54, 55,
        57, 59, 60, 61,
        62, 63, 64, 145, 146, 65, 66,
        68, 70, 71, 72, 69, 209, 210,
        39, 40, 41, 42, 43,
        38,
        87, 88, 89, 90, 91, 92, 93, 94, 95, 96, 97, 215, 98, 99,
        100, 101,
        80, 112, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1 };
    static final int[] SRC = {
        10149, 10150, 10147, 10148, 10152, 10144, 10145,
        10151, 10155, LIST_HOME, LIST_HOME,
        10208, 10209, 10210, 10213, 10214, 10211, 10212,
        10199, 10200, 10202, 10203, 10207, 10589, 10591,
        10161, LIST_PDC, LIST_PDC, LIST_PDC, LIST_PDC,
        10230,
        LIST_MFA, LIST_MFA, LIST_MFA, LIST_MFA, LIST_MFA, LIST_MFA, LIST_MFA, LIST_MFA, LIST_MFA, LIST_MFA, LIST_MFA, LIST_MFA, LIST_MFA, LIST_MFA,
        0, 0,
        0, 0, 1605, 1602, 1684, 1693, 1640, 1641, 1598, 1599, 1600, 1643, 1601, 1593, 1594, 1631, 1648, 1584, 1590, 1592, 1596, 1588, 1587 };
    static final int[] ROW = {
        0, 0, 0, 0, 0, 0, 0,
        0, 0, 0, 1,
        0, 0, 0, 0, 0, 0, 0,
        0, 0, 0, 0, 0, 0, 0,
        0, 0, 1, 2, 3,
        0,
        0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13,
        0, 0,
        0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0 };
    static final int[] EV = {
        EV_AUTO_LIGHT_SENS, EV_AUTO_RAIN_LIGHT, EV_DAY_DRIVING_LIGHT, EV_AFS, EV_MDF, EV_COMFORT_BLINKING, EV_TOURIST_LIGHT,
        EV_INSTRUMENT_LIGHT, EV_FOOTSPACE_LIGHT, EV_COMING_LEAVING_HOME, EV_COMING_LEAVING_HOME,
        EV_MIRROR_SYNC, EV_MIRROR_LOWERING, EV_MIRROR_FOLD, EV_MIRROR_HEATING, EV_MIRROR_DIMMING, EV_RAIN_SENSOR, EV_REAR_WIPING,
        EV_COMFORT_OPEN, EV_MANUAL_UNLOCK, EV_AUTO_LOCK, EV_AUTO_UNLOCK, EV_RAIN_CLOSING, EV_WINDOW_AUTO_CLOSE, EV_INTERIOR_SURV,
        EV_PDC_ACTIVATION, EV_PDC_SETTINGS, EV_PDC_SETTINGS, EV_PDC_SETTINGS, EV_PDC_SETTINGS,
        EV_AUTOHOLD,
        EV_KOMBI_DISPLAY, EV_KOMBI_DISPLAY, EV_KOMBI_DISPLAY, EV_KOMBI_DISPLAY, EV_KOMBI_DISPLAY, EV_KOMBI_DISPLAY, EV_KOMBI_DISPLAY,
        EV_KOMBI_DISPLAY, EV_KOMBI_DISPLAY, EV_KOMBI_DISPLAY, EV_KOMBI_DISPLAY, EV_KOMBI_DISPLAY, EV_KOMBI_DISPLAY, EV_KOMBI_DISPLAY,
        EV_RESET_BC_1, EV_RESET_BC_2,
        EV_RESET_OIL, EV_RESET_FACTORY, EV_DISPLAY_BRIGHTNESS, EV_DAY_NIGHT_MODE, EV_TOGGLE_PROXIMITY, EV_TOGGLE_SHOW_CLOCK, EV_INC_HOUR, EV_INC_MINUTE, EV_INC_DAY, EV_INC_MONTH, EV_INC_YEAR, EV_TOGGLE_TIME_FORMAT, EV_DATE_FORMAT, EV_TIME_MASTER, EV_TIME_ZONE, EV_TOGGLE_SUMMERTIME, EV_TOGGLE_AUTO_SUMMERTIME, EV_TOGGLE_DISTANCE_UNIT, EV_TOGGLE_SPEED_UNIT, EV_TOGGLE_TEMP_UNIT, EV_VOLUME_UNIT, EV_PRESSURE_UNIT, EV_PETROL_UNIT };
    static final int[] MIN = {
        0, 0, 0, 0, 0, 0, 0,
        0, 0, 0, 0,
        0, 0, 0, 0, 0, 0, 0,
        0, 0, 0, 0, 0, 0, 0,
        0, 1, 1, 1, 1,
        0,
        0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
        0, 0,
        0, 0, 0, 0, 0, 0, -1, -1, -1, -1, -1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0 };
    static final int[] MAX = {
        2, 1, 1, 1, 1, 1, 1,
        100, 100, 30, 30,
        1, 1, 1, 1, 1, 1, 1,
        2, 2, 1, 1, 1, 1, 1,
        1, 9, 9, 9, 9,
        2,
        1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1,
        0, 0,
        0, 0, 4, 2, 1, 1, 1, 1, 1, 1, 1, 1, 2, 2, 34, 1, 1, 1, 1, 1, 2, 2, 3 };

    /* second event (STEP: "-1"), 0 = none */
    static final int[] EV2 = {
        0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, EV_DEC_HOUR, EV_DEC_MINUTE, EV_DEC_DAY, EV_DEC_MONTH, EV_DEC_YEAR, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0 };
    /* radio SETUP: boolean datapool "option available" (exists), 0 = use FID */
    static final int[] DPA = {
        0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1705, 1705, 1653, 1653, 1653, 1657, 1656, 1703, 1707, 1696, 1649, 1662, 1694, 1699, 1716, 1682, 1679 };
    /* radio SETUP: boolean datapool "option accessible" (usable now), 0 = always */
    static final int[] DPB = {
        0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1706, 1706, 1655, 1655, 1655, 1659, 1658, 1704, 1708, 1697, 1697, 1663, 1695, 1700, 1717, 1683, 1668 };

    static final int UNKNOWN = Integer.MIN_VALUE;

    static volatile boolean running, on = true, set = true, log = true;
    static volatile long lastPoll;
    private static Object datapool;
    private static java.lang.reflect.Method dpInt, dpBool;
    private String last = "";
    private long lastWrite;

    public void run() {
        running = true;
        Log.i("aasetup v2 running (car + radio setup)");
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
                    if (log && !s.equals(last)) Log.i2("aasetup ", s.replace('\n', ' '));
                    last = s;
                    lastWrite = now;
                }
            } catch (Throwable e) {
                Log.w("aasetup", e);
                try { Thread.sleep(5000); } catch (Throwable x) { }
            }
        }
    }

    /** Called by aaapp for every "car" command: keeps setup.txt fresh for 30 s. */
    public static void touch() {
        lastPoll = System.currentTimeMillis();
    }

    private static void config() {
        String path = Log.configPath("aasetup.cfg");
        String cfg = path == null ? null : aamedia.Component.read(path);
        on = aaapp.Component.flag(cfg, "on", true);
        set = aaapp.Component.flag(cfg, "set", true);
        log = aaapp.Component.flag(cfg, "log", true);
    }

    /* ---------- reading ---------- */

    static String snapshot() {
        StringBuffer s = new StringBuffer();
        line(s, "cs.ok", "1");
        for (int i = 0; i < KEY.length; i++) {
            int e = existsItem(i);
            if (e == 0) continue;                       /* not fitted / not coded in this car: like the VW menu, hide */
            line(s, c("cs.", KEY[i], ".a"), availableItem(i) ? "1" : "0");
            if (e < 0) line(s, c("cs.", KEY[i], ".e"), "?");
            if (KIND[i] == ACTION || KIND[i] == ACTION1) continue;
            int v = value(i);
            if (v != UNKNOWN) line(s, c("cs.", KEY[i], ""), String.valueOf(v));
        }
        sia(s, "cs.sia", LIST_SIA);
        sia(s, "cs.oil", LIST_OIL);
        line(s, "cs.set", set ? "1" : "0");
        return s.toString();
    }

    /** Car items: FunctionIds view options; radio SETUP items: the OEM "option available/accessible" datapool flags. */
    static int existsItem(int i) {
        if (DPA[i] == 0) return exists(FID[i]);
        int v = dpBool(DPA[i]);
        return v == UNKNOWN ? -1 : v;
    }

    static boolean availableItem(int i) {
        if (DPA[i] == 0 && DPB[i] == 0) return available(FID[i]);
        return DPB[i] == 0 || dpBool(DPB[i]) != 0;
    }

    /** 1 = exists, 0 = not, -1 = unknown (view options not evaluated yet). */
    static int exists(int fid) {
        if (fid < 0) return 1;
        try {
            boolean[] x = ASLCarContainer.functionExistent;
            if (x == null || fid >= x.length) return -1;
            return x[fid] ? 1 : 0;
        } catch (Throwable t) {
            return -1;
        }
    }

    static boolean available(int fid) {
        if (fid < 0) return true;
        try {
            CarFunctionCollector[] c = ASLCarContainer.collector;
            if (c == null || fid >= c.length || c[fid] == null) return true;
            return c[fid].functionAvailable;
        } catch (Throwable t) {
            return true;
        }
    }

    /** Current value of item i as the VW menu shows it, UNKNOWN when not readable. */
    static int value(int i) {
        switch (KIND[i]) {
            case TOGGLE: return dpBool(SRC[i]);
            case VALUE: return dpInt(SRC[i]);
            case ITOGGLE: return dpInt(SRC[i]);
            case STEP: return dpInt(SRC[i]);
            case HOME: return listInt(SRC[i], ROW[i]);
            case MFA: return listInt(SRC[i], ROW[i]);
            case PDC: return listInt(SRC[i], ROW[i]);
            default: return UNKNOWN;
        }
    }

    /** "<time status> <days> <distance status> <distance> <unit>" from the OEM service interval list. */
    private static void sia(StringBuffer s, String key, int list) {
        try {
            Object row = generated.de.vw.mib.asl.internal.ListManager.getGenericASLList(list).getRowItem(0);
            if (row == null) return;
            Field[] f = row.getClass().getFields();
            int ts = UNKNOWN, tv = UNKNOWN, ds = UNKNOWN, dv = UNKNOWN, du = UNKNOWN;
            for (int k = 0; k < f.length; k++) {
                if (f[k].getType() != Integer.TYPE) continue;
                String n = f[k].getName();
                int v = f[k].getInt(row);
                if (n.endsWith("_time_status")) ts = v;
                else if (n.endsWith("_time_value")) tv = v;
                else if (n.endsWith("_distance_status")) ds = v;
                else if (n.endsWith("_distance_value")) dv = v;
                else if (n.endsWith("_distance_unit")) du = v;
            }
            if (ts == UNKNOWN && ds == UNKNOWN) return;
            StringBuffer v = new StringBuffer();
            v.append(ts).append(' ').append(tv).append(' ').append(ds).append(' ').append(dv).append(' ').append(du);
            line(s, key, v.toString());
        } catch (Throwable e) {
        }
    }

    /** Row of an OEM ASL list as int: Integer, Boolean (1/0) or int[]{v}. */
    static int listInt(int list, int row) {
        try {
            de.vw.mib.asl.internal.list.impl.GenericASLList l = generated.de.vw.mib.asl.internal.ListManager.getGenericASLList(list);
            if (l == null || row >= l.getItemCount()) return UNKNOWN;
            return asInt(l.getRowItem(row));
        } catch (Throwable e) {
            return UNKNOWN;
        }
    }

    static int asInt(Object o) {
        if (o instanceof Integer) return ((Integer) o).intValue();
        if (o instanceof Boolean) return ((Boolean) o).booleanValue() ? 1 : 0;
        if (o instanceof int[] && ((int[]) o).length > 0) return ((int[]) o)[0];
        return UNKNOWN;
    }

    private static boolean pool() throws Exception {
        if (dpInt != null) return true;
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
        if (datapool == null) return false;
        dpBool = k.getMethod("getBoolean", new Class[] { Integer.TYPE });
        dpInt = k.getMethod("getInteger", new Class[] { Integer.TYPE, Integer.TYPE });
        return true;
    }

    static int dpInt(int id) {
        try {
            if (!pool()) return UNKNOWN;
            return ((Integer) dpInt.invoke(datapool, new Object[] { new Integer(id), new Integer(UNKNOWN) })).intValue();
        } catch (Throwable e) {
            return UNKNOWN;
        }
    }

    static int dpBool(int id) {
        try {
            if (!pool()) return UNKNOWN;
            return ((Boolean) dpBool.invoke(datapool, new Object[] { new Integer(id) })).booleanValue() ? 1 : 0;
        } catch (Throwable e) {
            return UNKNOWN;
        }
    }

    /* ---------- writing ---------- */

    /** "car <key> [value]" from the app; returns "OK ..." / "ERR ...". */
    public static String command(String args) {
        touch();
        /* "get" erst nach der Pruefung (10.12.): sonst meldet die App "OK", obwohl nie eine Wertedatei entsteht */
        if (!running) return "ERR aasetup aus (Schalter HMI_OFF_aasetup.Component)";
        if (!on) return "ERR aasetup on=0 in aasetup.cfg";
        if (args.equals("get")) return "OK";
        if (!set) return "ERR Aendern gesperrt (set=0 in aasetup.cfg)";
        String[] a = split(args);
        int i = index(a.length > 0 ? a[0] : "");
        if (i < 0) return c("ERR unbekannt: ", args, "");
        if (existsItem(i) == 0) return c("ERR im Fahrzeug nicht vorhanden: ", KEY[i], "");
        if (!availableItem(i)) return c("ERR gerade nicht verfuegbar: ", KEY[i], "");
        int want = a.length > 1 ? num(a[1]) : UNKNOWN;
        int[] ev = plan(i, want, KIND[i] == ACTION || KIND[i] == ACTION1 ? UNKNOWN : value(i));
        if (ev == null) return c("ERR Wert ungueltig oder Zustand unbekannt: ", args, "");
        if (ev.length == 0) return c("OK unveraendert ", args, "");
        try {
            GenericEvents ge = ASLFrameworkFactory.getASLFrameworkAPI().getServices().getGenericEvents();
            EventGeneric e = ge.getEventFactory().newEvent();
            for (int k = 0; k < ev[1]; k++) e.setInt(k, ev[2 + k]);
            if (!ge.getServiceRegister().triggerObserver(ev[0], e)) return c("ERR kein Empfaenger fuer Event ", String.valueOf(ev[0]), "");
            if (log) Log.i2("aasetup set ", args);
            return c("OK ", args, "");
        } catch (Throwable e) {
            Log.w("aasetup set", e);
            return c("ERR ", String.valueOf(e), "");
        }
    }

    static int index(String key) {
        for (int i = 0; i < KEY.length; i++) if (KEY[i].equals(key)) return i;
        return -1;
    }

    /**
     * Pure mapping (host-tested): item i, wanted value, current value -> {event, argc, a0, a1};
     * empty array = already set, null = not allowed / unknown state.
     */
    static int[] plan(int i, int want, int cur) {
        char k = KIND[i];
        if (k == ACTION) return want == UNKNOWN ? new int[] { EV[i], 0, 0, 0 } : null;
        if (k == ACTION1) return want == UNKNOWN ? new int[] { EV[i], 1, ROW[i], 0 } : null;
        if (want == UNKNOWN || want < MIN[i] || want > MAX[i]) return null;
        if (k == STEP) {
            if (want == 0) return new int[0];
            return new int[] { want > 0 ? EV[i] : EV2[i], 0, 0, 0 };
        }
        if (EV[i] == EV_TIME_MASTER && want == 1) return null;  /* receiver maps only 0 and 2 */
        switch (k) {
            case TOGGLE:
            case ITOGGLE:
                if (cur == UNKNOWN) return null;
                return cur == want ? new int[0] : new int[] { EV[i], 0, 0, 0 };
            case MFA:
                if (cur == UNKNOWN) return null;
                return cur == want ? new int[0] : new int[] { EV[i], 1, ROW[i], 0 };
            case VALUE:
                return new int[] { EV[i], 1, want, 0 };
            case HOME:
                if (want % 5 != 0) return null;
                return new int[] { EV[i], 2, want, ROW[i] };
            case PDC:
                return new int[] { EV[i], 2, want, ROW[i] };
            default:
                return null;
        }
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
            return UNKNOWN;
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
