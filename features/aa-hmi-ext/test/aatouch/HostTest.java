package aatouch;

import org.dsi.ifc.androidauto2.TouchEvent;

/** aatouch without radio: config targets, interceptors stay passive, gesture/post matching, stats. */
public final class HostTest {
    static int fails, checks;

    static void check(boolean ok, String what) {
        checks++;
        if (!ok) {
            fails++;
            System.out.println("FAIL " + what);
        }
    }

    static Object[] g(int kbd, int code, int x, int y, int time) {
        return new Object[] { new Integer(kbd), new Integer(code), new Integer(0), Boolean.TRUE, new Integer(x), new Integer(y),
            new Integer(0), new Integer(0), new Integer(time), new Integer(0) };
    }

    static Object[] p(int action, int x, int y) {
        return new Object[] { new Integer(1), new TouchEvent[] { new TouchEvent(x, y, 0) }, new Integer(action), new Integer(0) };
    }

    public static void main(String[] a) throws Exception {
        // config
        Config d = Config.parse(null);
        check(d.log && d.abt, "defaults on");
        check(d.target(102, 10) == 5 && d.target(105, 40) == 20, "default 50 % drag/mclick");
        check(d.target(101, 30) == -1, "click untouched by default");
        check(d.target(102, 1) == -1, "1 * 50 % stays 1 -> no write");
        check(d.target(102, 0) == -1, "0 stays 0 -> no write");
        Config c = Config.parse("log=0\nabt=0\ndrag_pct=25\nmclick_pct=100\nclick_pct=50 # x\nset_109=7\nset_200=1\n");
        check(!c.log && !c.abt, "log/abt off");
        check(c.target(102, 8) == 2 && c.target(105, 40) == -1 && c.target(101, 30) == 15, "percentages");
        check(c.target(109, 255) == 7 && c.target(109, 7) == -1, "absolute value");
        check(c.target(116, 3) == -1, "id out of range");
        check(d.beep && d.beepTone == 4 && d.beepMs == 80, "beep defaults");
        Config b = Config.parse("beep=0\nbeep_tone=0\nbeep_ms=9999\n");
        check(!b.beep && b.beepTone == 0 && b.beepMs == 80, "beep parse + range");
        Component.cfg = Config.parse("beep=1\nbeep_ms=0\n");
        Component.beep(1000);
        check(Component.beeps + Component.beepFails == 1, "beep tried once (no OEM sound service on the host)");
        Component.cfg = Config.parse("beep=0\n");
        Component.beep(5000);
        check(Component.beeps + Component.beepFails == 1, "beep=0 plays nothing");

        // interceptors: always pass the OEM delivery
        Component.GESTURES.gestureMethod = 6;
        Component.GESTURES.respMethod = 8;
        Component.cfg = Config.parse("log=1\n");
        check(Component.GESTURES.before("L", 0, 6, g(13, 4, 100, 200, 500)), "gesture passes");
        check(Component.GESTURES.before("L", 0, 6, g(1, 4, 1, 1, 1)), "other keyboard passes, ignored");
        check(Component.GESTURES.before("L", 0, 8, new Object[] { new Integer(13), new Integer(102), new Integer(12) }), "response passes");
        check(Component.GESTURES.before("L", 0, 8, new Object[] { new Integer(13), new Integer(102), new Integer(99) }), "second response passes");
        check(Component.readOk[102 - Config.FIRST] && Component.read[102 - Config.FIRST] == 12, "first response is the original");
        check(Component.POSTS.before("S", 0, 3, p(0, 100, 200)), "post passes");
        check(Component.POSTS.before("S", 0, 3, new Object[] { "x" }), "foreign service call passes");

        // matching: drag stroke, posts later in the same order
        Component.Stats st = new Component.Stats();
        long t = 10000;
        Component.gesture(st, true, t, 4, 10, 10, 1000);
        Component.gesture(st, true, t + 20, 5, 12, 10, 1002);
        Component.gesture(st, true, t + 40, 5, 14, 10, 1004);
        Component.post(st, t + 30, 0, 0, 1, 10, 10);    // DOWN 30 ms after PRESS
        Component.post(st, t + 45, 2, 0, 1, 12, 10);    // MOVE 25 ms
        Component.post(st, t + 47, 2, 0, 1, 14, 10);    // MOVE 7 ms
        Component.post(st, t + 48, 2, 0, 1, 99, 99);    // no gesture with these coordinates
        check(st.qn == 3 && st.qmax == 30 && st.qsum == 62, "q matched by coordinates: n=" + st.qn + " sum=" + st.qsum);
        check(st.nomatch == 1, "unmatched post counted");
        check(st.g == 3 && st.p == 4 && st.dragMax == 2, "counts/drag rate");
        check(st.jn == 2 && st.jmax == 0, "abt spacing equals arrival spacing -> jitter 0");
        Component.gesture(st, true, t + 100, 5, 16, 10, 1005);   // arrives 60 ms later, abt says 10 ms
        check(st.jmax == 50, "jitter 50 ms, got " + st.jmax);
        check(st.p90() >= 25, "p90");
        String s = st.text(t + 200);
        check(s.startsWith("S ") && s.indexOf("q_max=30") > 0, s);
        // the same gesture is never matched twice
        Component.post(st, t + 120, 2, 0, 1, 14, 10);    // (14,10) used; (16,10) is 2 px away -> matched, q = 20
        check(st.nomatch == 1 && st.qn == 4 && st.qsum == 82, "used gesture not matched again, neighbour taken: sum=" + st.qsum);
        Component.post(st, t + 130, 2, 0, 1, 14, 10);    // nothing unmatched near
        check(st.nomatch == 2, "no second match");

        // ring buffer drain path
        Component.push(Component.E_G, t + 300, 3, 1, 1, 0, 0);
        System.out.println(fails == 0 ? "aatouch HostTest OK (" + checks + " checks)" : "aatouch HostTest FAILED " + fails + "/" + checks);
        if (fails != 0) System.exit(1);
    }
}
