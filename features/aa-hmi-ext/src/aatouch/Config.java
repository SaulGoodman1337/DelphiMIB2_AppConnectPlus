package aatouch;

/**
 * mods/config/aatouch.cfg. Lines "name=value", '#' starts a comment.
 *   log=0|1        G/P lines per touch event in mods/log/aatouch.log (summary lines S always)
 *   abt=0|1        H1: change ABT touch controller settings while Android Auto is in front,
 *                  restore the values read at start when AA leaves the screen
 *   drag_pct=n     new GENERICSETTING_TOUCHSCREEN_DRAGSTEP (102) = read value * n / 100
 *   mclick_pct=n   new TOUCHSCREEN_MCLICKTIME (105) = read value * n / 100
 *   click_pct=n    new TOUCHSCREEN_CLICKTIME (101) = read value * n / 100
 *   set_<id>=v     absolute value for setting id 101..115 (wins over the *_pct keys)
 *   beep=0|1       Wunsch 6 (09.12.2026): OEM key click on every touch-down sent to Android Auto
 *                  (ASLSoundServices.createBeep, the same wave player tone the VW sensor keys use)
 *   beep_tone=n    tone id for createBeep (4 = sensor key click, 0 = error beep), default 4
 *   beep_ms=n      minimum time between two beeps, default 80
 * A percentage of 100 (or a missing key) leaves the setting alone. Values never go below 1
 * when the read value was above 0. Settings that never answered the read request are never written.
 */
final class Config {
    static final int FIRST = 101, LAST = 115, N = LAST - FIRST + 1;

    boolean log = true;
    boolean abt = true;
    boolean beep = true;
    int beepTone = 4, beepMs = 80;
    final int[] pct = new int[N];      /* 0 = untouched */
    final int[] abs = new int[N];
    final boolean[] hasAbs = new boolean[N];
    String text = "";

    Config() {
        pct[102 - FIRST] = 50;
        pct[105 - FIRST] = 50;
    }

    /** Target value for setting id, or -1 = leave alone. */
    int target(int id, int read) {
        int i = id - FIRST;
        if (i < 0 || i >= N) return -1;
        if (hasAbs[i]) return abs[i] == read ? -1 : abs[i];
        int p = pct[i];
        if (p <= 0 || p == 100) return -1;
        long v = ((long) read * p) / 100;
        if (read > 0 && v < 1) v = 1;
        if (v > 0x7fffffffL) v = 0x7fffffff;
        return (int) v == read ? -1 : (int) v;
    }

    static Config parse(String s) {
        Config c = new Config();
        if (s == null) return c;
        c.text = s;
        int p = 0, n = s.length();
        while (p < n) {
            int e = s.indexOf('\n', p);
            if (e < 0) e = n;
            String line = s.substring(p, e);
            p = e + 1;
            int h = line.indexOf('#');
            if (h >= 0) line = line.substring(0, h);
            int eq = line.indexOf('=');
            if (eq <= 0) continue;
            String k = line.substring(0, eq).trim(), v = line.substring(eq + 1).trim();
            int iv = num(v);
            if (k.equals("log")) c.log = iv != 0;
            else if (k.equals("abt")) c.abt = iv != 0;
            else if (k.equals("beep")) c.beep = iv != 0;
            else if (k.equals("beep_tone")) c.beepTone = iv >= 0 && iv <= 255 ? iv : 4;
            else if (k.equals("beep_ms")) c.beepMs = iv >= 0 && iv <= 5000 ? iv : 80;
            else if (k.equals("drag_pct")) c.pct[102 - FIRST] = clampPct(iv, 50);
            else if (k.equals("mclick_pct")) c.pct[105 - FIRST] = clampPct(iv, 50);
            else if (k.equals("click_pct")) c.pct[101 - FIRST] = clampPct(iv, 100);
            else if (k.startsWith("set_")) {
                int id = num(k.substring(4));
                if (id >= FIRST && id <= LAST && iv >= 0) {
                    c.abs[id - FIRST] = iv;
                    c.hasAbs[id - FIRST] = true;
                }
            }
        }
        return c;
    }

    private static int clampPct(int v, int dflt) {
        if (v < 0) return dflt;
        return v > 400 ? 400 : v;
    }

    static int num(String v) {
        try {
            return Integer.parseInt(v.trim());
        } catch (Throwable e) {
            return -1;
        }
    }
}
