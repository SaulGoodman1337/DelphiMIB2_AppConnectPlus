package de.mib2mods.aafahrzeug;

import java.io.File;
import java.nio.file.Files;

/** Host test: HERE single results are reused per 55 m cell + heading sector, persist, expire after 30 days. */
public class HereCellCacheTest {
    static int n;

    static void eq(Object a, Object b, String what) {
        n++;
        if (a == null ? b != null : !a.equals(b)) throw new AssertionError(what + ": got " + a + ", want " + b);
    }

    public static void main(String[] a) throws Exception {
        File f = new File(Files.createTempDirectory("hcc").toFile(), "cells.txt");
        long now = 1_800_000_000_000L;
        HereCellCache c = new HereCellCache(f);
        eq(c.get(51.2360, 7.6100, 0, now), null, "empty");
        c.put(51.23602, 7.61003, 0, 50, now);          // driving north
        c.put(51.23602, 7.61003, 180, 70, now);        // other direction
        c.put(51.30020, 7.70020, 90, HereCellCache.NONE, now);
        eq(c.get(51.23620, 7.61030, 10, now), 50, "same cell, similar heading");
        eq(c.get(51.23620, 7.61030, 185, now), 70, "same cell, opposite heading");
        eq(c.get(51.23620, 7.61030, 90, now), null, "other sector not cached");
        eq(c.get(51.23620, 7.61030, -1, now) != null, true, "unknown heading takes any sector");
        eq(c.get(51.24000, 7.61003, 0, now), null, "other cell");
        eq(c.get(51.30022, 7.70022, 90, now), HereCellCache.NONE, "no limit is cached too");
        HereCellCache r = new HereCellCache(f);         // app restart
        eq(r.size(), 3, "loaded from file");
        eq(r.get(51.23620, 7.61030, 0, now + 1000), 50, "persisted");
        eq(r.get(51.23620, 7.61030, 0, now + HereCellCache.MAX_AGE + 1), null, "expired after 30 days");
        r.put(51.23602, 7.61003, 0, 60, now + 5000);   // limit changed
        eq(new HereCellCache(f).get(51.23602, 7.61003, 0, now + 6000), 60, "newest line wins");
        HereCellCache u = new HereCellCache(f);
        HereCellCache.MAX_AGE = OsmTiles.days(0);
        eq(u.get(51.23602, 7.61003, 0, now + 400L * 86400_000) != null, true, "unlimited keeps old entries");
        HereCellCache.MAX_AGE = OsmTiles.days(30);
        u.clear();
        eq(u.size(), 0, "cleared");
        eq(f.exists(), false, "file deleted");
        // cell size 55/110/220 m and motorway automatic
        eq(HereCellCache.sizeFactor(55), 1, "55 m");
        eq(HereCellCache.sizeFactor(110), 2, "110 m");
        eq(HereCellCache.sizeFactor(220), 4, "220 m");
        eq(HereCellCache.effective(1, true, 30), 4, "motorway speed -> 220 m");
        eq(HereCellCache.effective(1, false, 30), 1, "auto off");
        eq(HereCellCache.effective(2, true, 15), 2, "town speed keeps setting");
        HereCellCache big = new HereCellCache(null);
        big.put(51.2001, 7.6001, 0, 130, now, 4);
        eq(big.get(51.2015, 7.6025, 0, now), 130, "220 m cell covers ~150 m away");
        eq(big.get(51.2040, 7.6001, 0, now), null, "outside the 220 m cell");
        big.put(51.2001, 7.6001, 0, 100, now, 1);
        eq(big.get(51.2002, 7.6002, 0, now), 100, "small cell wins over big cell");
        System.out.println("HereCellCacheTest OK (" + n + " checks)");
    }
}
