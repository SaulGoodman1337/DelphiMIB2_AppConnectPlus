package aanav;

import java.io.BufferedReader;
import java.io.FileInputStream;
import java.io.InputStreamReader;

/** Host test for the pure parts (Guidance, Pb, Mapper, Config) against real device logs. */
public final class HostTest {
    static int fails;

    static void eq(String what, long want, long got) {
        if (want != got) {
            fails++;
            System.out.println("FAIL " + what + ": want " + want + " got " + got);
        } else {
            System.out.println("ok   " + what);
        }
    }

    static void eqs(String what, String want, String got) {
        if (!want.equals(got)) {
            fails++;
            System.out.println("FAIL " + what + ": want '" + want + "' got '" + got + "'");
        } else {
            System.out.println("ok   " + what);
        }
    }

    static Guidance feedFile(String path, int maxLines) throws Exception {
        Guidance g = new Guidance();
        BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(path), "UTF-8"));
        String l;
        int n = 0;
        while ((l = r.readLine()) != null && n++ < maxLines) g.feed(l);
        r.close();
        return g;
    }

    public static void main(String[] a) throws Exception {
        String dir = a[0];
        Mapper m = new Mapper(Config.parse("rb_guess=1\n"));

        // AA 1.3 log: first session ends with "T side=2 ev=4 road=Ramsloh", "D m=382", then "S 2"
        Guidance g = feedFile(dir + "/nav-1.3.log", 26);
        eq("1.3 status active", 1, g.status);
        eq("1.3 source classic", Guidance.SRC_CLASSIC, g.source);
        eq("1.3 side right", 2, g.side);
        eq("1.3 event turn", 4, g.event);
        eqs("1.3 road", "Ramsloh", g.road);
        eq("1.3 meters", 382, g.meters);
        eq("1.3 seconds", 57, g.seconds);
        eq("1.3 unit", 1, g.unit);
        m.map(g);
        eq("1.3 main TURN", Mapper.TURN, m.main);
        eq("1.3 dir right=64", 64, m.dir);
        g.feed("14.527 S 2");
        eq("1.3 inactive -> no maneuver", 0, g.hasManeuver() ? 1 : 0);

        // start of the 1.3 log: depart, side unspecified
        g = feedFile(dir + "/nav-1.3.log", 8);
        m.map(g);
        eqs("1.3 depart road", "Richtung Ramsloh", g.road);
        eq("1.3 depart FOLLOW_STREET", Mapper.FOLLOW_STREET, m.main);
        eq("1.3 depart dir 0", 0, m.dir);

        // whole 1.3 file: second session header resets
        g = feedFile(dir + "/nav-1.3.log", 100000);
        eq("1.3 new session resets", 0, g.hasManeuver() ? 1 : 0);
        eq("1.3 sessions", 2, g.sessions);

        // AA 1.7 log
        g = feedFile(dir + "/nav-1.7.log", 100000);
        eq("1.7 source", Guidance.SRC_V17, g.source);
        eq("1.7 type depart", 1, g.type);
        eqs("1.7 road", "Richtung Ramsloh", g.road);
        eqs("1.7 cue", "Richtung Ramsloh", g.cue);
        eq("1.7 step meters", 0, g.meters);
        eq("1.7 unit meters", 1, g.unit);
        eq("1.7 dest meters", 6975, g.destMeters);
        eq("1.7 dest seconds", 865, g.destSeconds);
        eqs("1.7 eta", "15:46", g.eta);
        m.map(g);
        eq("1.7 depart FOLLOW_STREET", Mapper.FOLLOW_STREET, m.main);

        // mapping table spot checks (classic)
        g = new Guidance();
        g.feed("1.0 S 1");
        String[][] cases = {
            {"side=1 ev=4", "13", "192"}, {"side=2 ev=3", "13", "32"}, {"side=1 ev=5", "13", "160"},
            {"side=1 ev=6", "25", "128"}, {"side=2 ev=8", "15", "32"}, {"side=1 ev=8", "16", "224"},
            {"side=3 ev=14", "11", "0"}, {"side=3 ev=11", "29", "0"}, {"side=3 ev=19", "4", "0"},
        };
        for (int i = 0; i < cases.length; i++) {
            g.feed("2.0 T " + cases[i][0] + " ang=0 num=0 img=0 rlen=0 road=");
            m.map(g);
            eq("map " + cases[i][0] + " main", Integer.parseInt(cases[i][1]), m.main);
            eq("map " + cases[i][0] + " dir", Integer.parseInt(cases[i][2]), m.dir);
        }
        // roundabout, right-hand traffic: 90 deg travelled = right exit, 270 = left exit
        g.feed("3.0 T side=1 ev=13 ang=90 num=1 img=0 rlen=0 road=");
        m.map(g);
        eq("roundabout main", Mapper.ROUNDABOUT_TRS_RIGHT, m.main);
        eq("roundabout 90 -> right", 64, m.dir);
        g.feed("3.1 T side=1 ev=13 ang=270 num=3 img=0 rlen=0 road=");
        m.map(g);
        eq("roundabout 270 -> left", 192, m.dir);
        g.feed("3.2 T side=1 ev=13 ang=180 num=2 img=0 rlen=0 road=");
        m.map(g);
        eq("roundabout 180 -> straight", 0, m.dir);
        // roundabout without angle (Daniel 2.12.: 3rd exit shown straight): exit*90 fallback
        g.feed("3.3 T side=1 ev=13 ang=0 num=3 img=0 rlen=0 road=");
        m.map(g);
        eq("rb no angle, exit 3 -> left", 192, m.dir);
        eq("rb fallback flag", 1, m.rbFallback ? 1 : 0);
        g.feed("3.4 T side=1 ev=12 ang=0 num=1 img=0 rlen=0 road=");
        m.map(g);
        eq("rb exit 1 -> right", 64, m.dir);
        eq("rb exit main", Mapper.EXIT_ROUNDABOUT_TRS_RIGHT, m.main);
        g.feed("3.5 T side=1 ev=13 ang=0 num=2 img=0 rlen=0 road=");
        m.map(g);
        eq("rb exit 2 -> straight", 0, m.dir);
        g.feed("3.6 T side=1 ev=13 ang=0 num=6 img=0 rlen=0 road=");
        m.map(g);
        eq("rb exit 4+ -> back", 128, m.dir);
        g.feed("3.7 T side=1 ev=13 ang=0 num=0 img=0 rlen=0 road=");
        m.map(g);
        eq("rb nothing -> straight", 0, m.dir);
        eq("rb no fallback", 0, m.rbFallback ? 1 : 0);
        g.feed("3.8 T side=1 ev=13 ang=270 num=1 img=0 rlen=0 road=");
        m.map(g);
        eq("rb angle wins over exit", 192, m.dir);
        eq("1.7 rbAngle -1 exit 3", -90, m.rbDeg(-1, 3));
        eq("1.7 rbAngle 90", 90, m.rbDeg(90, 3));
        Mapper ccw = new Mapper(Config.parse("dir_cw=0\nrb_guess=1\n"));
        g.feed("3.9 T side=1 ev=13 ang=0 num=3 img=0 rlen=0 road=");
        ccw.map(g);
        int leftTurnCcw = ccw.dirByte(-90);
        eq("dir_cw=0: rb exit 3 same byte as a left turn", leftTurnCcw, ccw.dir);
        eq("dir_cw=0: left = 64", 64, ccw.dir);
        eq("1.7 unknown type 45 -> follow street", Mapper.FOLLOW_STREET, mapType(m, 45));
        eq("1.7 type 34 roundabout", Mapper.ROUNDABOUT_TRS_RIGHT, mapType(m, 34));
        // default rb_guess=0 (drive 03.12.: exit 2 was a left turn): neutral symbol, number for the road line
        Mapper def = new Mapper(new Config());
        g.feed("3.95 T side=1 ev=13 ang=0 num=2 img=0 rlen=0 road=");
        def.map(g);
        eq("rb_guess=0: neutral roundabout symbol", Mapper.PREPARE_ROUNDABOUT, def.main);
        eq("rb_guess=0: unknown flag", 1, def.rbUnknown ? 1 : 0);
        eq("rb_guess=0: exit number", 2, def.rbExitNo);
        g.feed("3.96 T side=1 ev=13 ang=270 num=2 img=0 rlen=0 road=");
        def.map(g);
        eq("rb_guess=0 with angle: real direction", 192, def.dir);
        eq("rb_guess=0 with angle: roundabout element", Mapper.ROUNDABOUT_TRS_RIGHT, def.main);
        eq("rb_guess=0 with angle: not unknown", 0, def.rbUnknown ? 1 : 0);
        // distance countdown with GPS speed (drive 03.12.: AA 20 m while already turning)
        eq("predict 140 m, 1 s + 1 s lead at 50 km/h", 110, GpsSpeed.predict(140, 1000, 50 / 3.6, 1000));
        eq("predict standing: unchanged", 140, GpsSpeed.predict(140, 3000, 0, 1000));
        eq("predict never below 0", 0, GpsSpeed.predict(20, 2000, 14, 1000));
        eq("predict capped at 6 s (27.8 m/s * 6 s = 166 m)", 3400, GpsSpeed.predict(3600, 60000, 100 / 3.6, 1000) );
        eq("predict km rounded to 100 m", 3400, GpsSpeed.predict(3500, 1000, 30, 1000));
        GpsSpeed gs = new GpsSpeed();
        gs.feed("710.877 L lat=51.24 lon=7.53 acc=1 alt=221 kmh10=481 brg=143 n=564 tx=1 ts=0:b331c d=10690 x=1587", 1000);
        eq("gps kmh10 -> m/s*10", 133, (int) (gs.metersPerSecond(1500) * 10));
        eq("gps stale", -1, (int) gs.metersPerSecond(1000 + 4000));
        // destination within arrived_m
        g.feed("4.0 T side=3 ev=19 ang=0 num=0 img=0 rlen=0 road=");
        g.feed("4.0 D m=20 s=3 e3=0 u=1");
        m.map(g);
        eq("arrived", Mapper.ARRIVED, m.main);

        // config: counter-clockwise and offset
        Config c = Config.parse("# x\ndir_cw=0\ndir_offset=8 # cal\ntest=1\nlog=/tmp/n.log\n");
        eq("cfg dir_cw", 0, c.dirCw ? 1 : 0);
        eq("cfg offset", 8, c.dirOffset);
        eq("cfg test", 1, c.test);
        eqs("cfg log", "/tmp/n.log", c.log);
        Mapper mc = new Mapper(c);
        eq("ccw right turn", 200, mc.dirByte(90));

        // robustness: garbage lines and truncated protobuf
        g = new Guidance();
        eq("garbage", 0, g.feed("xx") ? 1 : 0);
        g.feed("1.0 U type=8006 len=3 hex=0a05");
        g.feed("1.0 U type=8007 len=3 hex=zz");
        g.feed("1.0 T side=");
        eq("no crash, no maneuver", 0, g.hasManeuver() ? 1 : 0);

        System.out.println(fails == 0 ? "ALL OK" : "FAILURES: " + fails);
        System.exit(fails == 0 ? 0 : 1);
    }

    static int mapType(Mapper m, int type) {
        Guidance g = new Guidance();
        g.source = Guidance.SRC_V17;
        g.type = type;
        g.rbExit = 3;
        g.rbAngle = -1;
        m.map(g);
        return m.main;
    }
}
