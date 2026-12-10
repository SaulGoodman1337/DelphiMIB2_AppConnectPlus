package aakeys;

import org.dsi.ifc.androidauto2.CallState;

/** Routing logic of KeyTap without radio: AA state from the AaState interceptor. */
public final class HostTest {
    static int fails, checks;

    static void check(boolean ok, String what) {
        checks++;
        if (!ok) {
            fails++;
            System.out.println("FAIL " + what);
        }
    }

    static Object[] k(int kbd, int key, int st) {
        return new Object[] { new Integer(kbd), new Integer(key), new Integer(st), new Integer(0), new Integer(0) };
    }

    static boolean key(int kbd, int key, int st) {
        return Component.KEYS.before("DSIKeyPanelListener", 0, 7, k(kbd, key, st));
    }

    public static void main(String[] a) throws Exception {
        String cfg = "log=1\nremap=1\nlong=0\nkey_method=7\n"
            + "1:1 = screen      # MEDIA\n"
            + "4:50 = voice\n"
            + "4:53 = phone nocall\n"
            + "4:46 = vw:1:4\n"
            + "1:78 = aus\n"
            + "x:y = kaputt\n9:9 = unbekannt\n";
        Config c = Config.parse(cfg);
        check(c.n == 5, "5 rules parsed, got " + c.n);
        Config m = Config.parse("*:3 = screen+aa:5\n1:3 = aa_screen + aa_voice nocall\n2:2 = screen+bogus\n3:3 = vw:1:1+aa:5\nvoice_delay=9999\n");
        check(m.n == 2 && m.kbd[0] == Config.ANY && m.na[0] == 2 && m.act[0][1] == Config.A_AA && m.p1[0][1] == 5, "multi action + wildcard");
        check(m.na[1] == 2 && m.act[1][1] == Config.A_VOICE && m.noCall[1], "old names, nocall");
        check(m.voiceDelay == 3000, "voice_delay clamped");
        check(m.find(1, 3) == 1 && m.find(4, 3) == 0 && m.find(4, 4) < 0, "exact keyboard before wildcard");
        check(c.remap && c.keyMethod == 7, "remap/key_method");
        check(c.act[0][0] == Config.A_SCREEN && c.act[1][0] == Config.A_VOICE && c.act[2][0] == Config.A_PHONE && c.noCall[2], "actions");
        check(c.act[3][0] == Config.A_VW && c.vwKbd[3] == 1 && c.vwKey[3] == 4, "vw rule");
        check(Config.parse(null).n == 0 && !Config.parse(null).remap, "no file = nothing");
        Component.KEYS.cfg = c;

        // AA not connected: everything goes to the OEM
        check(key(1, 1, 1) && key(1, 1, 0), "MEDIA passes without AA");
        // AA connected (videoAvailable true)
        Component.AA.before("DSIAndroidAuto2Listener", 0, 1, new Object[] { Boolean.TRUE, new Integer(1) });
        check(!key(1, 1, 1), "MEDIA press swallowed with AA");
        check(!key(1, 1, 3), "MEDIA long-press state swallowed");
        check(!key(1, 1, 0), "MEDIA release swallowed");
        check(key(1, 4, 1) && key(1, 4, 0), "NAV without rule passes");
        check(!key(4, 50, 1) && !key(4, 50, 0), "PTT -> voice");
        // phone key, no call -> AA phone; with call -> OEM
        check(!key(4, 53, 1) && !key(4, 53, 0), "phone key -> phone without call");
        CallState cs = new CallState();
        cs.status = 2;
        Component.AA.before("DSIAndroidAuto2Listener", 0, 9, new Object[] { new CallState[] { cs }, new Integer(1) });
        check(Component.AA.calls == 1, "call counted");
        check(key(4, 53, 1) && key(4, 53, 0), "phone key to OEM during call");
        // press taken, then call starts: release still ours
        Component.AA.before("DSIAndroidAuto2Listener", 0, 9, new Object[] { new CallState[0], new Integer(1) });
        check(!key(4, 53, 1), "phone press taken");
        Component.AA.before("DSIAndroidAuto2Listener", 0, 9, new Object[] { new CallState[] { cs }, new Integer(1) });
        check(!key(4, 53, 0), "release stays ours");
        // vw remap edits args
        Object[] x = k(4, 46, 1);
        check(Component.KEYS.before("t", 0, 7, x), "vw remap delivered");
        check(((Integer) x[0]).intValue() == 1 && ((Integer) x[1]).intValue() == 4, "vw remap args");
        Object[] y = k(4, 46, 0);
        Component.KEYS.before("t", 0, 7, y);
        check(((Integer) y[1]).intValue() == 4, "vw remap release");
        // other methods untouched
        check(Component.KEYS.before("t", 0, 8, k(1, 1, 1)), "encoder/other method passes");
        // AA disconnects while MEDIA held: release still swallowed, then OEM again
        check(!key(1, 1, 1), "MEDIA held");
        Component.AA.before("DSIAndroidAuto2Listener", 0, 1, new Object[] { Boolean.FALSE, new Integer(1) });
        check(!key(1, 1, 0), "release after disconnect swallowed");
        check(key(1, 1, 1) && key(1, 1, 0), "MEDIA back to OEM");
        // remap=0: log only
        Component.AA.before("DSIAndroidAuto2Listener", 0, 1, new Object[] { Boolean.TRUE, new Integer(1) });
        Component.KEYS.cfg = Config.parse("remap=0\nkey_method=7\n1:1 = screen\n");
        check(key(1, 1, 1) && key(1, 1, 0), "remap=0 passes");
        // long=1 (default): short press -> rule on release, long press -> original VW key
        check(Config.parse("").longVw && !Config.parse("long=0\n").longVw, "long default on, long=0 off");
        Config r = Config.parse("remap=1\nkey_method=7\nx:15 = radio\n1:1 = screen\n4:46 = vw:1:4\n");
        check(r.n == 3 && r.act[0][0] == Config.A_RADIO && r.find(13, 15) == 0, "radio action parsed, RADIO 13:15");
        // shipped aakeys.cfg (09.12.2026): MEDIA = screen + HOME + BACK, SOUND rule present
        Config sh = Config.parse(new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(System.getProperty("cfg", "aakeys.cfg"))), "ISO-8859-1"));
        int mi = sh.find(13, 1), so = sh.find(13, 86);
        check(mi >= 0 && sh.na[mi] == 3 && sh.act[mi][0] == Config.A_SCREEN && sh.act[mi][1] == Config.A_AA && sh.p1[mi][1] == 3
            && sh.act[mi][2] == Config.A_AA && sh.p1[mi][2] == 4, "shipped cfg: MEDIA = screen+aa:3+aa:4");
        check(so >= 0 && sh.act[so][0] == Config.A_SOUND && sh.find(13, 78) < 0, "shipped cfg: SOUND 13:86 = sound, MENU 13:78 stays VW");
        Component.KEYS.cfg = r;
        check(!key(1, 1, 1), "long=1: press held back");
        check(!key(1, 1, 0), "long=1: short release runs rule, swallowed");
        check(!key(1, 1, 1), "long=1: second press held back");
        Object[] lp = k(1, 1, 3);
        check(Component.KEYS.before("t", 0, 7, lp), "long=1: KST_LONGPRESSED goes to VW");
        check(((Integer) lp[2]).intValue() == 1 && ((Integer) lp[1]).intValue() == 1, "long=1: delivered as press of the original key");
        check(key(1, 1, 4), "long=1: further long state to VW");
        check(key(1, 1, 0), "long=1: release after long press to VW");
        check(!key(1, 1, 1) && !key(1, 1, 0), "long=1: next short press is ours again");
        Object[] vw = k(4, 46, 1);
        check(Component.KEYS.before("t", 0, 7, vw) && ((Integer) vw[1]).intValue() == 4, "long=1: vw rule still plain remap");
        Component.KEYS.before("t", 0, 7, k(4, 46, 0));
        // sound (v4.2): SOUND key 13:86 -> AA front + open.txt request for the app; CarPlay keeps VW
        Config sr = Config.parse("remap=1\nkey_method=7\nx:86 = sound\n");
        check(sr.n == 1 && sr.act[0][0] == Config.A_SOUND && sr.find(13, 86) == 0, "sound action parsed, SOUND 13:86");
        // setup (v4.3): CAR key 13:6 (KEY_CAR) -> AA front + open.txt "setup" for the app "Fahrzeug-Einstellungen"
        Config su = Config.parse("remap=1\nkey_method=7\nx:6 = setup\n");
        check(su.n == 1 && su.act[0][0] == Config.A_SETUP && su.find(13, 6) == 0, "setup action parsed, CAR 13:6");
        int ca = sh.find(13, 6);
        check(ca >= 0 && sh.act[ca][0] == Config.A_SETUP, "shipped cfg: CAR 13:6 = setup");
        // radiosetup (v4.4): SETUP key 13:7 (KEY_SET) -> AA front + open.txt "setupradio"
        Config rs = Config.parse("remap=1\nkey_method=7\nx:7 = radiosetup\n");
        check(rs.n == 1 && rs.act[0][0] == Config.A_RSETUP && rs.find(13, 7) == 0, "radiosetup action parsed, SETUP 13:7");
        int se = sh.find(13, 7);
        check(se >= 0 && sh.act[se][0] == Config.A_RSETUP, "shipped cfg: SETUP 13:7 = radiosetup");
        // bad args never throw
        check(Component.KEYS.before("t", 0, 7, new Object[] { "a", null, null, null, null }), "garbage passes");
        // ---- v4.5 launch (autostart of the AA app via launcher taps) ----
        Config lc = Config.parse("launch_btn=40, 440\nlaunch_setup=bad\nlaunch_wait=50\nlaunch=1\n");
        check(lc.launch && lc.lBtnX == 40 && lc.lBtnY == 440 && lc.lSetupX == -1 && lc.launchWait == 200, "launch cfg parse/clamp");
        check(!Config.parse("launch=0\n").launch && Config.parse("").launch, "launch default on, 0 off");
        Launch.loaded = true;                         /* no card in the host test */
        long t0 = 1000000L;
        check(Launch.command("1 launcher setup", t0).startsWith("OK sess 1") && Launch.iconX[0] == -1, "no learning without touches");
        Launch.down(t0 + 1000, 44, 436);              /* launcher button */
        Launch.down(t0 + 2500, 120, 90);              /* icon Fahrzeug-Einstellungen */
        Launch.injectUntil = 0;
        String lr = Launch.command("1 launcher setup", t0 + 4000);
        check(Launch.btnX == 44 && Launch.btnY == 436 && Launch.iconX[0] == 120 && Launch.iconY[0] == 90, "learned btn+icon: " + lr);
        check(Launch.sess == 1, "sess 1");
        check(!Launch.request(Config.parse(""), "setup", true), "session running -> no taps");
        Launch.down(t0 + 5000, 300, 200);
        Launch.command("1 intent acp", t0 + 6000);
        check(Launch.iconX[1] == -1, "intent start does not learn");
        Launch.command("1 launcher dash", t0 + 6500);
        check(Launch.iconX[0] == 120 && Launch.iconX[1] == -1, "dashboard start does not learn");
        Launch.down(t0 + 30000, 500, 300);
        Launch.command("1 launcher acp", t0 + 50000);
        check(Launch.iconX[1] == -1, "touch too old -> not learned");
        Launch.down(t0 + 60000, 210, 95);
        Launch.down(t0 + 60500, 212, 97);             /* same spot twice: button stays */
        Launch.command("1 launcher acp", t0 + 61000);
        check(Launch.iconX[1] == 212 && Launch.btnX == 44, "icon acp learned, near-double tap keeps button");
        String f = Launch.fileText();
        Launch.btnX = -1; Launch.iconX[0] = -1; Launch.iconX[1] = -1;
        Launch.parse(f);
        check(Launch.btnX == 44 && Launch.iconX[0] == 120 && Launch.iconY[1] == 97, "file round trip");
        check(Launch.command("0", t0 + 70000).equals("OK sess 0") && Launch.sess == 0, "sess 0");
        check(Launch.command("x", t0).startsWith("ERR") && Launch.command("", t0).startsWith("ERR"), "bad sess");
        Launch.reset();
        check(Launch.sess == -1, "reset -> unknown");
        check(!Launch.request(Config.parse("launch=0\n"), "setup", true), "launch=0 -> no taps");
        Launch.btnX = 44;
        check(!Launch.request(Config.parse(""), "setup", true), "call active -> no taps");
        Component.AA.calls = 0;
        Launch.btnX = -1;
        check(!Launch.request(Config.parse("launch_home=0\n"), "setup", true), "launch_home=0 + button unknown -> no taps");
        check(Config.parse("").launchHome && !Config.parse("launch_home=0\n").launchHome, "launch_home default 1");
        Launch.btnX = 44;
        boolean st = Launch.request(Config.parse("launch_setup=700,50\n"), "setupradio", false);
        check(st && Launch.iconX[0] == 700, "taps started, cfg position wins " + st + " " + Launch.posText() + " sess=" + Launch.sess + " calls=" + Component.AA.calls);
        check(!Launch.request(Config.parse(""), "setup", false), "second request within 4 s ignored");

        System.out.println("aakeys host test: " + (checks - fails) + "/" + checks + " ok");
        if (fails > 0) System.exit(1);
    }
}
