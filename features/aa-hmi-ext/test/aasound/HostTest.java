package aasound;

/** Host test: command -> HMI event mapping, range reflection, event ids against the OEM constants. */
public final class HostTest {
    static int fails, n;

    static void eq(String what, String a, String b) {
        n++;
        if (!a.equals(b)) { fails++; System.out.println("FAIL " + what + ": " + a + " != " + b); }
    }

    static String p(String cmd) {
        int[] e = Component.plan(cmd);
        if (e == null) return "null";
        StringBuffer s = new StringBuffer();
        for (int i = 0; i < e.length; i++) { if (i > 0) s.append(','); s.append(e[i]); }
        return s.toString();
    }

    public static class Row {
        public int sound_tone_settings_bass_min = -9, sound_tone_settings_bass_max = 9, sound_volume_navi_max_popup = 30;
    }

    public static void main(String[] a) throws Exception {
        Class k = Class.forName("generated.de.vw.mib.asl.internal.sound.ASLSoundSetter");
        eq("TONE_SETTING", String.valueOf(Component.EV_TONE), String.valueOf(k.getField("TONE_SETTING").getInt(null)));
        eq("DYN CHAR", String.valueOf(Component.EV_CHAR_PRESET), String.valueOf(k.getField("DYNAUDIO_SOUNDCHARACTER_PRESET").getInt(null)));
        eq("DYN CHAR MODE", String.valueOf(Component.EV_CHAR_MODE), String.valueOf(k.getField("SET_DYNAUDIO_SOUNDCHARACTER_MODE").getInt(null)));
        eq("DYN FOCUS", String.valueOf(Component.EV_FOCUS_PRESET), String.valueOf(k.getField("DYNAUDIO_SOUND_FOCUS_PRESET").getInt(null)));
        eq("DYN FOCUS MODE", String.valueOf(Component.EV_FOCUS_MODE), String.valueOf(k.getField("SET_DYNAUDIO_SOUNDFOCUS_MODE").getInt(null)));
        eq("TOUCH", String.valueOf(Component.EV_TOUCH_TONE), String.valueOf(k.getField("ACOUSTIC_TOUCHSCREEN_FEEDBACK").getInt(null)));
        eq("NAVCALL", String.valueOf(Component.EV_NAV_IN_CALL), String.valueOf(k.getField("TOGGLE_NAV_VOLUME_DURING_PHONE_CALL").getInt(null)));
        eq("AUX", String.valueOf(Component.EV_AUX_LEVEL), String.valueOf(k.getField("SET_AUX_VOLUME_LEVEL").getInt(null)));
        eq("NAVLOW", String.valueOf(Component.EV_NAV_ENT_LOWER), String.valueOf(k.getField("SET_NAV_ENTERTAINMENT_LOWERING").getInt(null)));
        eq("bass", p("bass 2"), Component.EV_TONE + ",2,3,2");
        eq("bass range", p("bass 10"), "null");
        eq("sub", p("sub -9"), Component.EV_TONE + ",2,7,-9");
        eq("treble", p("treble 1"), Component.EV_TONE + ",2,1,1");
        eq("mid", p("mid 0"), Component.EV_TONE + ",2,2,0");
        eq("gala", p("gala 3"), Component.EV_TONE + ",2,6,3");
        eq("nav", p("nav 20"), Component.EV_SET_VOLUME + ",2,1,20");
        eq("ta", p("ta 5"), Component.EV_SET_VOLUME + ",2,3,5");
        eq("sds", p("sds 7"), Component.EV_SET_VOLUME + ",2,5,7");
        eq("onvol", p("onvol 15"), Component.EV_SET_VOLUME + ",2,4,15");
        eq("aux", p("aux 2"), Component.EV_AUX_LEVEL + ",1,2,0");
        eq("aux bad", p("aux 3"), "null");
        eq("char", p("char 2"), Component.EV_CHAR_PRESET + ",1,2,0");
        eq("focus", p("focus 3"), Component.EV_FOCUS_PRESET + ",1,3,0");
        eq("balfad", p("balfad -3 4"), Component.EV_BAL_FADER + ",2,-3,4");
        eq("balfad bad", p("balfad -3"), "null");
        eq("touch on", p("touch 1"), Component.EV_TOUCH_TONE + ",1,0,0");
        eq("touch off", p("touch 0"), Component.EV_TOUCH_TONE + ",1,1,0");
        eq("navcall", p("navcall"), Component.EV_NAV_IN_CALL + ",0,0,0");
        eq("unknown", p("volume 3"), "null");
        eq("junk", p("bass x"), "null");
        int[] r = Component.minMax(new Row());
        eq("minmax", r[0] + " " + r[1], "-9 9");
        eq("split", String.valueOf(Component.split("  a  b ").length), "2");
        eq("cmd off", Component.command("bass 1").startsWith("ERR") ? "ERR" : "?", "ERR");
        eq("collector", Class.forName("generated.de.vw.mib.asl.internal.sound.transformer.SoundToneSettingsBassLimitCollector")
            .getField("sound_tone_settings_bass_min").getType().getName(), "int");
        System.out.println(n + " Pruefungen, " + fails + " Fehler");
        if (fails > 0) System.exit(1);
    }
}
