package aasetup;

/** Host test: item table consistency, command -> HMI event mapping, event ids against the OEM setter constants. */
public final class HostTest {
    static int fails, n;

    static void eq(String what, String a, String b) {
        n++;
        if (!a.equals(b)) { fails++; System.out.println("FAIL " + what + ": " + a + " != " + b); }
    }

    static String p(String key, int want, int cur) {
        int i = Component.index(key);
        if (i < 0) return "nokey";
        int[] e = Component.plan(i, want, cur);
        if (e == null) return "null";
        StringBuffer s = new StringBuffer();
        for (int k = 0; k < e.length; k++) { if (k > 0) s.append(','); s.append(e[k]); }
        return s.toString();
    }

    static int c(String cls, String field) throws Exception {
        return Class.forName("generated.de.vw.mib.asl.internal.car." + cls).getField(field).getInt(null);
    }

    static void ev(String what, int mine, String cls, String field) throws Exception {
        eq(what, String.valueOf(mine), String.valueOf(c(cls, field)));
    }

    static int s(String field) throws Exception {
        return Class.forName("generated.de.vw.mib.asl.internal.system.ASLSystemPropertyManager").getField(field).getInt(null);
    }

    static void sy(String what, int mine, String field) throws Exception {
        eq(what, String.valueOf(mine), String.valueOf(Class.forName("generated.de.vw.mib.asl.internal.system.ASLSystemSetter").getField(field).getInt(null)));
    }

    static void dp(String key, String field) throws Exception {
        eq(key, "" + Component.SRC[Component.index(key)], "" + s(field));
    }

    public static void main(String[] a) throws Exception {
        int len = Component.KEY.length;
        eq("KIND len", "" + Component.KIND.length, "" + len);
        eq("FID len", "" + Component.FID.length, "" + len);
        eq("SRC len", "" + Component.SRC.length, "" + len);
        eq("ROW len", "" + Component.ROW.length, "" + len);
        eq("EV len", "" + Component.EV.length, "" + len);
        eq("MIN len", "" + Component.MIN.length, "" + len);
        eq("MAX len", "" + Component.MAX.length, "" + len);
        eq("EV2 len", "" + Component.EV2.length, "" + len);
        eq("DPA len", "" + Component.DPA.length, "" + len);
        eq("DPB len", "" + Component.DPB.length, "" + len);
        for (int i = 0; i < len; i++) for (int k = i + 1; k < len; k++) if (Component.KEY[i].equals(Component.KEY[k])) eq("dup", Component.KEY[i], "");

        /* event ids = OEM constants (MIBHMI.jar P0879D) */
        ev("CLH", Component.EV_COMING_LEAVING_HOME, "light.ASLCarLightSetter", "SET_COMING_LEAVING_HOME_DURATION");
        ev("BLINK", Component.EV_COMFORT_BLINKING, "light.ASLCarLightSetter", "TOGGLE_COMFORT_BLINKING");
        ev("TOURIST", Component.EV_TOURIST_LIGHT, "light.ASLCarLightSetter", "SET_TOURIST_LIGHT");
        ev("DRL", Component.EV_DAY_DRIVING_LIGHT, "light.ASLCarLightSetter", "TOGGLE_DAY_DRIVING_LIGHT");
        ev("AFS", Component.EV_AFS, "light.ASLCarLightSetter", "TOGGLE_ASF");
        ev("RAINLIGHT", Component.EV_AUTO_RAIN_LIGHT, "light.ASLCarLightSetter", "TOGGLE_AUTO_RAIN_LIGHT");
        ev("SENS", Component.EV_AUTO_LIGHT_SENS, "light.ASLCarLightSetter", "SET_AUTO_LIGHT_SENSITIVITY");
        ev("INSTR", Component.EV_INSTRUMENT_LIGHT, "light.ASLCarLightSetter", "SET_INSTRUMENT_PANEL_LIGHTING");
        ev("MDF", Component.EV_MDF, "light.ASLCarLightSetter", "TOGGLE_MDF");
        ev("FOOT", Component.EV_FOOTSPACE_LIGHT, "light.ASLCarLightSetter", "SET_FOOTSPACE_LIGHT");
        ev("COMFORT_OPEN", Component.EV_COMFORT_OPEN, "openclose.ASLCarOpenCloseSetter", "SET_COMFORT_OPEN");
        ev("UNLOCK", Component.EV_MANUAL_UNLOCK, "openclose.ASLCarOpenCloseSetter", "SET_MANUAL_UNLOCK");
        ev("AUTOLOCK", Component.EV_AUTO_LOCK, "openclose.ASLCarOpenCloseSetter", "TOGGLE_AUTO_LOCK");
        ev("AUTOUNLOCK", Component.EV_AUTO_UNLOCK, "openclose.ASLCarOpenCloseSetter", "TOGGLE_AUTO_UNLOCK");
        ev("RAINCLOSE", Component.EV_RAIN_CLOSING, "openclose.ASLCarOpenCloseSetter", "TOGGLE_RAIN_PROTECTION_SYSTEM");
        ev("WINCLOSE", Component.EV_WINDOW_AUTO_CLOSE, "openclose.ASLCarOpenCloseSetter", "TOGGLE_WINDOW_AUTO_CLOSE");
        ev("INTERIOR", Component.EV_INTERIOR_SURV, "openclose.ASLCarOpenCloseSetter", "TOGGLE_ACTIVE_INTERIEUR_SURVEILLANCE");
        ev("MSYNC", Component.EV_MIRROR_SYNC, "sight.ASLCarSightSetter", "TOGGLE_MIRROR_ADJUST_SYNC");
        ev("MLOWER", Component.EV_MIRROR_LOWERING, "sight.ASLCarSightSetter", "TOGGLE_MIRROR_LOWERING");
        ev("MFOLD", Component.EV_MIRROR_FOLD, "sight.ASLCarSightSetter", "TOGGLE_MIRROR_FOLD");
        ev("MHEAT", Component.EV_MIRROR_HEATING, "sight.ASLCarSightSetter", "TOGGLE_AUTO_MIRROR_HEATING");
        ev("MDIM", Component.EV_MIRROR_DIMMING, "sight.ASLCarSightSetter", "TOGGLE_AUTO_MIRROR_SHADING");
        ev("RAINSENS", Component.EV_RAIN_SENSOR, "sight.ASLCarSightSetter", "TOGGLE_RAIN_SENSOR");
        ev("REARWIPE", Component.EV_REAR_WIPING, "sight.ASLCarSightSetter", "TOGGLE_REAR_WIPING");
        ev("PDC_SET", Component.EV_PDC_SETTINGS, "parkassistence.ASLCarParkAssistenceSetter", "SET_PDC_SETTINGS");
        ev("PDC_ACT", Component.EV_PDC_ACTIVATION, "parkassistence.ASLCarParkAssistenceSetter", "TOGGLE_PDC_ACTIVATION");
        ev("AUTOHOLD", Component.EV_AUTOHOLD, "assistants.ASLCarAssistantsSetter", "SET_AUTOHOLD");
        ev("KOMBI", Component.EV_KOMBI_DISPLAY, "bordcomputer.ASLCarBordComputerSetter", "TOGGLE_KOMBI_DISPLAY_CONFIGURATION__1");
        ev("BC1", Component.EV_RESET_BC_1, "bordcomputer.ASLCarBordComputerSetter", "RESET_BC_MENU1");
        ev("BC2", Component.EV_RESET_BC_2, "bordcomputer.ASLCarBordComputerSetter", "RESET_BC_MENU2");
        ev("OIL", Component.EV_RESET_OIL, "service.ASLCarServiceSetter", "RESET_SIA_OIL");
        ev("FACTORY", Component.EV_RESET_FACTORY, "ASLCarSetter", "RESET_TO_FACTORY_SETTING");
        sy("BRIGHT", Component.EV_DISPLAY_BRIGHTNESS, "DISPLAY_BRIGHTNESS");
        sy("DAYNIGHT", Component.EV_DAY_NIGHT_MODE, "DAY_NIGHT_MODE");
        sy("PROX", Component.EV_TOGGLE_PROXIMITY, "TOGGLE_PROXIMITY_ON_OFF");
        sy("CLOCK", Component.EV_TOGGLE_SHOW_CLOCK, "TOGGLE_SHOW_CLOCK");
        sy("H+", Component.EV_INC_HOUR, "INCREASE_TIME_HOUR");
        sy("H-", Component.EV_DEC_HOUR, "DECREASE_TIME_HOUR");
        sy("M+", Component.EV_INC_MINUTE, "INCREASE_TIME_MINUTE");
        sy("M-", Component.EV_DEC_MINUTE, "DECREASE_TIME_MINUTE");
        sy("D+", Component.EV_INC_DAY, "INCREASE_DATE_DAY");
        sy("D-", Component.EV_DEC_DAY, "DECREASE_DATE_DAY");
        sy("MO+", Component.EV_INC_MONTH, "INCREASE_DATE_MONTH");
        sy("MO-", Component.EV_DEC_MONTH, "DECREASE_DATE_MONTH");
        sy("Y+", Component.EV_INC_YEAR, "INCREASE_DATE_YEAR");
        sy("Y-", Component.EV_DEC_YEAR, "DECREASE_DATE_YEAR");
        sy("TFMT", Component.EV_TOGGLE_TIME_FORMAT, "TOGGLE_TIME_FORMAT");
        sy("DFMT", Component.EV_DATE_FORMAT, "DATE_FORMAT");
        sy("TMASTER", Component.EV_TIME_MASTER, "TIME_MASTER");
        sy("TZ", Component.EV_TIME_ZONE, "TIME_ZONE");
        sy("DST", Component.EV_TOGGLE_SUMMERTIME, "TOGGLE_SUMMERTIME");
        sy("ADST", Component.EV_TOGGLE_AUTO_SUMMERTIME, "TOGGLE_AUTO_SUMMERTIME");
        sy("DIST", Component.EV_TOGGLE_DISTANCE_UNIT, "TOGGLE_DISTANCE_UNIT");
        sy("SPEED", Component.EV_TOGGLE_SPEED_UNIT, "TOGGLE_SPEED_UNIT");
        sy("TEMP", Component.EV_TOGGLE_TEMP_UNIT, "TOGGLE_TEMPERATURE_UNIT");
        sy("VOL", Component.EV_VOLUME_UNIT, "VOLUME_UNIT");
        sy("PRESS", Component.EV_PRESSURE_UNIT, "PRESSURE_UNIT");
        sy("PETROL", Component.EV_PETROL_UNIT, "PETROL_CONSUMPTION_UNIT");
        /* radio SETUP datapool ids = ASLSystemPropertyManager constants */
        dp("disp.bright", "DISPLAY_BRIGHTNESS");
        dp("disp.daynight", "DAY_NIGHT_MODE");
        dp("disp.prox", "PROXIMITY_ON_OFF_ACTIVE");
        dp("disp.clock", "SHOW_OFF_CLOCK_ACTIVE");
        dp("time.h", "TIME__HOUR");
        dp("time.m", "TIME__MINUTE");
        dp("time.fmt", "TIME_FORMAT");
        dp("date.fmt", "DATE_FORMAT");
        dp("time.src", "CURRENT_TIMEMASTER");
        dp("time.zone", "CURRENT_TIMEZONE");
        dp("time.dst", "SUMMERTIME");
        dp("time.autodst", "AUTO_SUMMERTIME_ACTIVE");
        dp("unit.dist", "CURRENT_DISTANCE_UNIT");
        dp("unit.speed", "CURRENT_SPEED_UNIT");
        dp("unit.temp", "CURRENT_TEMPERATURE_UNIT");
        dp("unit.vol", "CURRENT_VOLUME_UNIT");
        dp("unit.press", "CURRENT_PRESSURE_UNIT");
        dp("unit.cons", "CURRENT_PETROL_CONSUMPTION_UNIT");
        eq("DPA dist", "" + Component.DPA[Component.index("unit.dist")], "" + s("DISTANCE_UNIT_OPTION_AVAILABLE"));
        eq("DPB dist", "" + Component.DPB[Component.index("unit.dist")], "" + s("DISTANCE_UNIT_OPTION_ACCESSIBLE"));
        eq("DPA zone", "" + Component.DPA[Component.index("time.zone")], "" + s("TIMEZONE_OPTION_AVAILABLE"));
        eq("DPB cons", "" + Component.DPB[Component.index("unit.cons")], "" + s("PETROL_CONSUMPTION_UNIT_OPTION_ACCESSIBLE"));
        eq("DPA time", "" + Component.DPA[Component.index("time.h")], "" + s("TIME_OPTION_AVAILABLE"));
        /* datapool / list ids = OEM property / list constants */
        eq("DP light sens", "" + Component.SRC[Component.index("light.sens")], "" + c("light.ASLCarLightPropertyManager", "AUTO_LIGHT_SENSITIVITY"));
        eq("DP drl", "" + Component.SRC[Component.index("light.drl")], "" + c("light.ASLCarLightPropertyManager", "DAY_DRIVING_LIGHT_ON"));
        eq("DP foot", "" + Component.SRC[Component.index("light.foot")], "" + c("light.ASLCarLightPropertyManager", "FOOTSPACE_LIGHT"));
        eq("LIST home", "" + Component.LIST_HOME, "" + c("light.ASLCarLightListConstants", "COMING_LEAVING_HOME_DURATION"));
        eq("LIST sia", "" + Component.LIST_SIA, "" + c("service.ASLCarServiceListConstants", "SIA_SERVICE"));
        eq("LIST oil", "" + Component.LIST_OIL, "" + c("service.ASLCarServiceListConstants", "SIA_OIL"));

        /* mapping */
        int U = Component.UNKNOWN;
        int sens = Component.EV_AUTO_LIGHT_SENS;
        eq("sens 2", p("light.sens", 2, 0), sens + ",1,2,0");
        eq("sens 3", p("light.sens", 3, 0), "null");
        eq("drl on from off", p("light.drl", 1, 0), Component.EV_DAY_DRIVING_LIGHT + ",0,0,0");
        eq("drl already", p("light.drl", 1, 1), "");
        eq("drl unknown", p("light.drl", 1, U), "null");
        eq("chome 15", p("light.chome", 15, 0), Component.EV_COMING_LEAVING_HOME + ",2,15,0");
        eq("lhome 10", p("light.lhome", 10, 0), Component.EV_COMING_LEAVING_HOME + ",2,10,1");
        eq("chome 12", p("light.chome", 12, 0), "null");
        eq("chome 35", p("light.chome", 35, 0), "null");
        eq("instr 101", p("light.instr", 101, 0), "null");
        eq("unlock 1", p("oc.unlock", 1, 0), Component.EV_MANUAL_UNLOCK + ",1,1,0");
        eq("pdc freqr 7", p("pdc.freqr", 7, 5), Component.EV_PDC_SETTINGS + ",2,7,3");
        eq("pdc volf 0", p("pdc.volf", 0, 5), "null");
        eq("mfa digital on", p("mfa.digital", 1, 0), Component.EV_KOMBI_DISPLAY + ",1,8,0");
        eq("mfa sign off", p("mfa.sign", 0, 1), Component.EV_KOMBI_DISPLAY + ",1,13,0");
        eq("mfa tow row", "" + Component.ROW[Component.index("mfa.tow")], "11");
        eq("bc reset", p("bc.reset1", U, U), Component.EV_RESET_BC_1 + ",0,0,0");
        eq("bc reset with value", p("bc.reset1", 1, U), "null");
        eq("autohold 2", p("as.autohold", 2, 0), Component.EV_AUTOHOLD + ",1,2,0");
        eq("asInt int[]", "" + Component.asInt(new int[] { 7 }), "7");
        eq("asInt Boolean", "" + Component.asInt(Boolean.TRUE), "1");
        eq("asInt Integer", "" + Component.asInt(new Integer(20)), "20");
        eq("asInt other", "" + (Component.asInt("x") == U), "true");
        eq("unknown key", "" + Component.index("x.y"), "-1");
        eq("oil reset", p("reset.oil", U, U), Component.EV_RESET_OIL + ",0,0,0");
        eq("factory reset", p("reset.factory", U, U), Component.EV_RESET_FACTORY + ",1,0,0");
        eq("factory reset with value", p("reset.factory", 3, U), "null");
        eq("hour +", p("time.h", 1, 10), Component.EV_INC_HOUR + ",0,0,0");
        eq("hour -", p("time.h", -1, 10), Component.EV_DEC_HOUR + ",0,0,0");
        eq("hour 0", p("time.h", 0, 10), "");
        eq("hour 5", p("time.h", 5, 10), "null");
        eq("year -", p("date.y", -1, U), Component.EV_DEC_YEAR + ",0,0,0");
        eq("dist mi", p("unit.dist", 1, 0), Component.EV_TOGGLE_DISTANCE_UNIT + ",0,0,0");
        eq("dist same", p("unit.dist", 0, 0), "");
        eq("dist unknown", p("unit.dist", 1, U), "null");
        eq("tmaster gps", p("time.src", 2, 0), Component.EV_TIME_MASTER + ",1,2,0");
        eq("tmaster 1", p("time.src", 1, 0), "null");
        eq("tz 34", p("time.zone", 34, 0), Component.EV_TIME_ZONE + ",1,34,0");
        eq("tz 35", p("time.zone", 35, 0), "null");
        eq("bright 4", p("disp.bright", 4, 0), Component.EV_DISPLAY_BRIGHTNESS + ",1,4,0");
        eq("prox off", p("disp.prox", 0, 1), Component.EV_TOGGLE_PROXIMITY + ",0,0,0");
        eq("cons 3", p("unit.cons", 3, 0), Component.EV_PETROL_UNIT + ",1,3,0");
        eq("car item DPA 0", "" + Component.DPA[Component.index("light.drl")], "0");
        System.out.println(fails == 0 ? "aasetup host test OK (" + n + " checks)" : "aasetup host test FAILED " + fails + "/" + n);
        if (fails != 0) System.exit(1);
    }
}
