package aanav;

import aahmi.Log;
import de.vw.mib.bap.mqbab2.common.api.APIFactory;
import java.io.File;
import java.io.FileInputStream;
import java.io.RandomAccessFile;

/**
 * Android Auto turn arrows in the cluster (issue #5). Started by aahmi.Activator.
 * Source: the nav trace that RC10+ AndroidAuto already writes to <card>/mods/log/nav.log
 * (navtrace=1), so no extra native interface is needed. Polls every 250 ms, keeps
 * the parsed guidance, and hands cluster writes to the BAP thread.
 * Switch off: <card>/mods/config/schalter/HMI_OFF_aanav.Component (Activator) or delete aanav.cfg test lines.
 */
public final class Component implements Runnable {
    static final long POLL_MS = 250, TAIL_START = 65536;

    private final Guidance g = new Guidance();
    private Config cfg = new Config();
    private Mapper map = new Mapper(cfg);
    private final Sink sink = new Sink();
    private final Probe probe = new Probe();
    private final GpsSpeed gps = new GpsSpeed();
    private int baseMeters = -2, shownMeters = -2;
    private long baseAt;
    private String gpsPath;
    private long offset = -1, lastSeen, cfgCheck;
    private int shownVersion = -1, fails;
    private String path;
    private final StringBuffer partial = new StringBuffer();
    private int testStep;
    private long testNext, lastSent;
    private int resends;

    public void run() {
        Log.i("aanav v3 running (resend, predict, rb_guess, leave)");
        for (;;) {
            try {
                Thread.sleep(POLL_MS);
                long now = System.currentTimeMillis();
                if (now - cfgCheck > 10000) loadConfig(now);
                step(now);
            } catch (Throwable e) {
                if (fails++ < 20) Log.w("aanav", e);
            }
        }
    }

    /** Host tests drive the loop with their own clock. */
    void tickForTest(long now) {
        step(now);
    }

    private void step(long now) {
        if (cfg.test != 0) {
            test(now);
            return;
        }
        if (poll()) lastSeen = now;
        boolean fresh = lastSeen != 0 && now - lastSeen < cfg.staleMs;
        final boolean want = fresh && g.hasManeuver();
        // predict (drive 03.12.: AA reports the distance 2-3 s late and in 1-2 s steps): count the
        // distance down with the GPS speed between two AA updates, a new AA value restarts the count
        if (g.meters != baseMeters) {
            baseMeters = g.meters;
            baseAt = now;
        }
        int predicted = g.meters;
        if (want && cfg.predict && g.meters > 0) {
            gps.poll(gpsPath(), now);
            predicted = GpsSpeed.predict(g.meters, now - baseAt, gps.metersPerSecond(now), cfg.predictLeadMs);
        }
        // resend: while we own the cluster, push the same maneuver again every resend_ms (Daniel 02.12.:
        // arrow sometimes missing). Also re-asserts RG state and lets NAVSD send its statuses again.
        final boolean again = want && sink.owned() && g.version == shownVersion && cfg.resend
            && now - lastSent >= cfg.resendMs;
        if (want && g.version == shownVersion && sink.owned() && !again && predicted == shownMeters) return;
        if (!want && !sink.owned()) return;
        shownVersion = g.version;
        shownMeters = predicted;
        lastSent = now;
        if (again && resends++ == 0) Log.i2("aanav: resend every ms ", String.valueOf(cfg.resendMs));
        final int main, dir, meters, pct, destM, destS;
        final boolean bar;
        final String road, sign;
        if (want) {
            map.map(g);
            main = map.main;
            dir = map.dir;
            meters = predicted;
            bar = cfg.bargraph && meters >= 0 && meters <= cfg.bargraphMeters;
            pct = bar ? (meters * 100) / cfg.bargraphMeters : 0;
            sign = g.cue.equals(g.road) ? "" : g.cue;
            if (map.rbUnknown && cfg.rbText && map.rbExitNo > 0) {
                // exit direction unknown: the exit number goes in front of the road name ("2. Ausf. Volmestrasse")
                StringBuffer r = new StringBuffer();
                r.append(map.rbExitNo).append(g.road.length() > 0 ? ". Ausf. " : ". Ausfahrt").append(g.road);
                road = r.toString();
            } else {
                road = g.road;
            }
            destM = cfg.dest ? g.destMeters : -1;
            destS = cfg.dest ? g.destSeconds : -1;
        } else {
            destM = destS = -1;
            main = dir = meters = pct = 0;
            bar = false;
            road = sign = "";
        }
        APIFactory.getAPIFactory().getThreadSwitchingService().enqueue(new Runnable() {
            public void run() {
                apply(want, again, main, dir, meters, bar, pct, road, sign, destM, destS);
            }
        });
    }

    /** BAP thread. Arbitration is decided here, right before writing. */
    void apply(boolean want, boolean again, int main, int dir, int meters, boolean bar, int pct, String road, String sign,
               int destM, int destS) {
        try {
            boolean oem = Sink.oemGuiding();
            if (want && !oem) {
                boolean was = sink.owned();
                sink.show(main, dir, meters, bar, pct, road, sign, again && was);
                sink.destination(destM, destS);
                if (!was) Log.i("aanav: cluster on (AA guidance, OEM navigation idle)");
                logManeuver(main, dir, meters, road);
                probe.run("show", cfg.forceRg, cfg.forceInfo, cfg.probe, again && was);
            } else if (sink.owned()) {
                sink.release(oem);
                Log.i(oem ? "aanav: OEM navigation active, AA arrows stopped" : "aanav: cluster released");
                if (!oem && cfg.leave && cfg.test == 0) Leave.run(cfg.leaveMs);
                probe.run("release", false, false, cfg.probe, false);
            }
        } catch (Throwable e) {
            if (fails++ < 20) Log.w("aanav apply", e);
        }
    }

    private int logMain = -1, logDir = -1, logExit = -1, logAngle = -2;
    private String logRoad;

    /** hmi-ext.log, per maneuver: type/event, roundabout exit and angle, fallback flag. */
    private void logManeuver(int main, int dir, int meters, String road) {
        boolean v17 = g.source == Guidance.SRC_V17;
        int exit = v17 ? g.rbExit : g.number, angle = v17 ? g.rbAngle : g.angle;
        if (main == logMain && dir == logDir && road.equals(logRoad) && exit == logExit && angle == logAngle) return;
        logMain = main;
        logDir = dir;
        logRoad = road;
        logExit = exit;
        logAngle = angle;
        StringBuffer s = new StringBuffer("aanav show main=");
        s.append(main).append(" dir=").append(dir).append(" m=").append(meters);
        s.append(" src=").append(g.source).append(" ev=").append(g.source == Guidance.SRC_V17 ? g.type : g.event);
        s.append(" side=").append(g.side).append(" exit=").append(exit).append(" angle=").append(angle);
        if (map.rbFallback) s.append(" rb=exit*90");
        if (map.rbUnknown) s.append(" rb=unknown-dir");
        s.append(" road=").append(road);
        Log.i(s.toString());
    }

    /** Reads new nav.log lines. Returns true when a guidance line arrived. */
    boolean poll() {
        String p = logPath();
        if (p == null) return false;
        RandomAccessFile f = null;
        boolean seen = false;
        try {
            File file = new File(p);
            if (!file.exists()) return false;
            f = new RandomAccessFile(file, "r");
            long len = f.length();
            boolean first = offset < 0;
            if (first || len < offset) {
                g.reset();
                partial.setLength(0);
                offset = len > TAIL_START ? len - TAIL_START : 0;
            }
            if (len == offset) return false;
            f.seek(offset);
            int n = (int) Math.min(len - offset, 262144);
            byte[] b = new byte[n];
            f.readFully(b);
            offset += n;
            String chunk = new String(b, "UTF-8");
            int i = 0;
            for (;;) {
                int j = chunk.indexOf('\n', i);
                if (j < 0) {
                    partial.append(chunk.substring(i));
                    break;
                }
                partial.append(chunk.substring(i, j));
                String line = partial.toString();
                partial.setLength(0);
                i = j + 1;
                g.feed(line);
                if (!first && line.length() > 0 && line.charAt(0) != '#') seen = true;
            }
        } catch (Throwable e) {
            if (fails++ < 20) Log.w("aanav poll", e);
        } finally {
            try { if (f != null) f.close(); } catch (Throwable e) { }
        }
        return seen;
    }

    private String logPath() {
        if (cfg.log.startsWith("/")) return cfg.log;
        if (path != null) return path;
        String r = card();
        if (r == null) return null;
        StringBuffer s = new StringBuffer(r);
        s.append("/mods/log/").append(cfg.log);
        path = s.toString();
        return path;
    }

    private String gpsPath() {
        if (cfg.gpsLog.startsWith("/")) return cfg.gpsLog;
        if (gpsPath != null) return gpsPath;
        String r = card();
        if (r == null) return null;
        StringBuffer s = new StringBuffer(r);
        s.append("/mods/log/").append(cfg.gpsLog);
        gpsPath = s.toString();
        return gpsPath;
    }

    private void loadConfig(long now) {
        cfgCheck = now;
        String r = card();
        if (r == null) return;
        String cp = Log.configPath("aanav.cfg");
        Config c = Config.parse(cp == null ? null : read(cp));
        if (c.test != cfg.test || c.dirCw != cfg.dirCw || c.dirOffset != cfg.dirOffset) {
            StringBuffer m = new StringBuffer("aanav cfg test=");
            m.append(c.test).append(" dir_cw=").append(c.dirCw ? 1 : 0).append(" dir_offset=").append(c.dirOffset);
            Log.i(m.toString());
            shownVersion = -1;
        }
        if (!c.log.equals(cfg.log)) {
            path = null;
            offset = -1;
        }
        if (!c.gpsLog.equals(cfg.gpsLog)) gpsPath = null;
        cfg = c;
        map = new Mapper(cfg);
    }

    /** test=1: TURN with direction 0,32..224; test=2: mainElement 11..31 with direction 64. 4 s per step. */
    private void test(long now) {
        if (now < testNext) return;
        testNext = now + 4000;
        final int main, dir;
        if (cfg.test == 2) {
            main = 11 + (testStep % 21);
            dir = 64;
        } else {
            main = Mapper.TURN;
            dir = (testStep % 8) * 32;
        }
        testStep++;
        StringBuffer t = new StringBuffer("Test ");
        t.append(cfg.test == 2 ? "main=" : "dir=").append(cfg.test == 2 ? main : dir);
        final String text = t.toString();
        final int meters = 100 + dir;
        Log.i2("aanav ", text);
        APIFactory.getAPIFactory().getThreadSwitchingService().enqueue(new Runnable() {
            public void run() {
                apply(true, false, main, dir, meters, false, 0, text, "", 1000 + dir * 10, 600);
            }
        });
    }

    private static String card;

    /** Card root from /ramdisk/sdmods/card (SD overlay), e.g. "/sdc1". */
    static String card() {
        if (card != null) return card;
        String s = read("/ramdisk/sdmods/card");
        if (s == null) return null;
        s = s.trim();
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        if (s.length() > 1 && s.charAt(0) == '/') card = s;
        return card;
    }

    static String read(String path) {
        FileInputStream in = null;
        try {
            in = new FileInputStream(path);
            byte[] b = new byte[4096];
            int n = 0, r;
            while (n < b.length && (r = in.read(b, n, b.length - n)) > 0) n += r;
            return new String(b, 0, n, "UTF-8");
        } catch (Throwable e) {
            return null;
        } finally {
            try { if (in != null) in.close(); } catch (Throwable e) { }
        }
    }
}
