package aanav;

/** Host tests for ClusterArbiter with a recording sink. Synthetic inputs only. */
public final class ClusterArbiterTest {
    static final class Rec implements ClusterSink {
        int shows, restores, guidance, dests, resets;
        int arrow, meters, destM, destS;
        String road;
        boolean dv, destV;
        boolean lastReset;
        public void guidanceActive() { guidance++; }
        public void show(int a, String r, boolean d, int m) { shows++; arrow = a; road = r; dv = d; meters = m; }
        public void destination(boolean v, int m, int s) { dests++; destV = v; destM = m; destS = s; }
        public void restore(boolean reset) { restores++; lastReset = reset; if (reset) resets++; }
    }

    static int checks;
    static void check(boolean c, String what) {
        checks++;
        if (!c) throw new RuntimeException("FAILED: " + what);
    }

    /** Session 1 with every condition satisfied at time t. */
    static ClusterArbiter ready(Rec r, long t) {
        ClusterArbiter a = new ClusterArbiter(r);
        check(a.begin(1, t), "begin");
        a.authorized(1, t, true);
        a.aaGuidance(1, t, true);
        a.routeGuidanceState(1, t, 0);
        a.wpm(1, t, false);
        a.maneuver(1, t, true, 1, "Hauptstr.", false, 0);
        return a;
    }

    public static void main(String[] args) {
        // Acquire only after conditions are stable for ACQUIRE_STABLE_MS.
        Rec r = new Rec();
        ClusterArbiter a = ready(r, 100);
        check(!a.owned() && r.shows == 0, "no immediate acquire");
        a.tick(100 + ClusterArbiter.ACQUIRE_STABLE_MS - 1);
        check(!a.owned(), "still waiting");
        a.tick(100 + ClusterArbiter.ACQUIRE_STABLE_MS);
        check(a.owned() && r.shows == 1 && r.arrow == 1 && "Hauptstr.".equals(r.road), "acquired and shown");

        // Unchanged data is not rewritten; changes are.
        a.maneuver(1, 1200, true, 1, "Hauptstr.", false, 0);
        check(r.shows == 1, "no duplicate write");
        a.maneuver(1, 1201, true, 1, "Hauptstr.", true, 250);
        check(r.shows == 2 && r.dv && r.meters == 250, "distance update written");
        a.maneuver(1, 1202, true, 2, "Ring", true, 250);
        check(r.shows == 3 && r.arrow == 2, "new maneuver written");

        // OEM navigation becomes active: immediate release, exactly one restore, no further writes.
        a.routeGuidanceState(1, 1250, 1); // echo of our own write
        check(a.owned(), "own echo ignored");
        a.routeGuidanceState(1, 1300, 2); // OEM starts route calculation
        check(!a.owned() && r.restores == 1 && !r.lastReset && r.resets == 0, "OEM nav wins, 732 untouched");
        a.maneuver(1, 1301, true, 3, "X", false, 0);
        a.tick(5000);
        check(r.shows == 3 && r.restores == 1, "silent while OEM active");
        // Re-acquire needs the full stable period again after OEM ends.
        a.routeGuidanceState(1, 5001, 0);
        a.tick(5001 + ClusterArbiter.ACQUIRE_STABLE_MS - 1);
        check(!a.owned(), "debounce after OEM");
        a.tick(5001 + ClusterArbiter.ACQUIRE_STABLE_MS);
        check(a.owned() && r.shows == 4 && r.arrow == 3, "reacquired with latest maneuver");

        // Every single condition releases on its own.
        String[] names = { "authorized", "aaGuidance", "oemGuidance", "wpm", "maneuver" };
        for (int i = 0; i < names.length; i++) {
            Rec q = new Rec();
            ClusterArbiter b = ready(q, 0);
            b.tick(ClusterArbiter.ACQUIRE_STABLE_MS);
            check(b.owned(), names[i] + " setup");
            long t = ClusterArbiter.ACQUIRE_STABLE_MS + 1;
            switch (i) {
                case 0: b.authorized(1, t, false); break;
                case 1: b.aaGuidance(1, t, false); break;
                case 2: b.routeGuidanceState(1, t, 1); b.routeGuidanceState(1, t, 0); break;
                case 3: b.wpm(1, t, true); break;
                default: b.maneuver(1, t, false, 0, null, false, 0); break;
            }
            check(!b.owned() && q.restores == 1, names[i] + " releases");
        }

        // Unknown inputs never allow acquisition.
        Rec u = new Rec();
        ClusterArbiter c = new ClusterArbiter(u);
        check(c.begin(1, 0), "begin u");
        c.authorized(1, 0, true);
        c.aaGuidance(1, 0, true);
        c.maneuver(1, 0, true, 1, "A", false, 0); // OEM state and WPM never reported
        c.tick(100000);
        check(!c.owned() && u.shows == 0, "unknown OEM state blocks");
        c.routeGuidanceState(1, 100001, 0);
        c.tick(200000);
        check(!c.owned(), "unknown WPM blocks");

        // Invalid maneuvers do not count.
        Rec v = new Rec();
        ClusterArbiter d = ready(v, 0);
        d.maneuver(1, 1, true, 0, "A", false, 0);
        d.tick(10000);
        check(!d.owned(), "arrow NONE blocks");
        d.maneuver(1, 10001, true, 1, null, false, 0);
        d.tick(20000);
        check(!d.owned(), "null road blocks");

        // Flapping during the stable period restarts the timer.
        Rec w = new Rec();
        ClusterArbiter f = ready(w, 0);
        f.tick(900);
        f.aaGuidance(1, 901, false);
        f.aaGuidance(1, 902, true);
        f.tick(1500);
        check(!f.owned(), "timer restarted");
        f.tick(902 + ClusterArbiter.ACQUIRE_STABLE_MS);
        check(f.owned(), "acquired after restart");

        // Session handling: foreign epoch ignored, end releases, old epoch rejected.
        f.routeGuidanceState(2, 2000, 2);
        check(f.owned(), "foreign epoch ignored");
        f.end(1, 2001);
        check(!f.owned() && w.restores == 1, "end releases");
        f.end(1, 2002);
        check(w.restores == 1, "double end no second restore");
        check(!f.begin(1, 2003), "old epoch rejected");
        check(f.begin(2, 2003), "new epoch");
        f.tick(50000);
        check(!f.owned(), "new session starts unknown");

        // Time going backwards is ignored.
        Rec x = new Rec();
        ClusterArbiter g = ready(x, 1000);
        g.routeGuidanceState(1, 999, 2);
        g.tick(2000);
        check(g.owned(), "stale timestamp ignored");

        // A new session while owned releases the old one first.
        g.begin(2, 2001);
        check(!g.owned() && x.restores == 1, "begin releases");

        // 732 is set exactly once per takeover and only to 1.
        check(r.guidance == 2, "guidanceActive once per takeover");
        // Normal release (AA guidance ends) resets 732.
        Rec n = new Rec();
        ClusterArbiter h = ready(n, 0);
        h.tick(ClusterArbiter.ACQUIRE_STABLE_MS);
        check(h.owned() && n.guidance == 1, "takeover sets 732");
        h.aaGuidance(1, 2000, false);
        check(!h.owned() && n.restores == 1 && n.lastReset, "AA end resets 732");
        // OEM value 1 before takeover blocks; OEM value 0 again allows.
        Rec o = new Rec();
        ClusterArbiter k = ready(o, 0);
        k.routeGuidanceState(1, 1, 1);
        k.tick(50000);
        check(!k.owned() && o.guidance == 0, "OEM active before takeover blocks");

        // Destination data: written only while owned, change-detected, cleared by restore.
        Rec dd = new Rec();
        ClusterArbiter m = ready(dd, 0);
        m.destination(1, 1, true, 12000, 900);
        check(dd.dests == 0, "no destination write before takeover");
        m.tick(ClusterArbiter.ACQUIRE_STABLE_MS + 1);
        check(m.owned() && dd.dests == 1 && dd.destV && dd.destM == 12000 && dd.destS == 900, "destination on takeover");
        m.destination(1, 1002, true, 12000, 900);
        check(dd.dests == 1, "unchanged destination not rewritten");
        m.destination(1, 1003, true, 11000, 850);
        check(dd.dests == 2 && dd.destM == 11000, "destination update");
        m.destination(1, 1004, true, -1, 850);
        check(dd.dests == 3 && !dd.destV, "negative destination invalid");
        m.destination(1, 1005, false, 0, 0);
        check(dd.dests == 3 && m.owned(), "missing destination does not release");
        Rec de = new Rec();
        ClusterArbiter q2 = ready(de, 0);
        q2.tick(ClusterArbiter.ACQUIRE_STABLE_MS);
        check(q2.owned() && de.dests == 1 && !de.destV, "takeover without destination writes empty state");

        System.out.println("cluster arbiter host tests passed (" + checks + " checks)");
    }
}
