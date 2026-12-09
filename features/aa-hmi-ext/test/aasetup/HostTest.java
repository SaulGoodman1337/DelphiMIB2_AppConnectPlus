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

    public static void main(String[] a) throws Exception {
        int len = Component.KEY.length;
        eq("KIND len", "" + Component.KIND.length, "" + len);
        eq("FID len", "" + Component.FID.length, "" + len);
        eq("SRC len", "" + Component.SRC.length, "" + len);
        eq("ROW len", "" + Component.ROW.length, "" + len);
        eq("EV len", "" + Component.EV.length, "" + len);
        eq("MIN len", "" + Component.MIN.length, "" + len);
        eq("MAX len", "" + Component.MAX.length, "" + len);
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
        System.out.println(fails == 0 ? "aasetup host test OK (" + n + " checks)" : "aasetup host test FAILED " + fails + "/" + n);
        if (fails != 0) System.exit(1);
    }
}
