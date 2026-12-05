package de.mib2mods.aafahrzeug;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/** Host test for HereTiles (tiling per HERE docs, geometry decoding, cache, matching). */
public class HereTilesTest {
    static int n;

    static void eq(Object a, Object b, String what) {
        n++;
        if (a == null ? b != null : !a.equals(b)) throw new AssertionError(what + ": got " + a + ", want " + b);
    }

    public static void main(String[] a) throws Exception {
        // HERE docs example: level 10 (FC2), tile 1371046 = tileY 669, tileX 934
        double s = 180.0 / 1024;
        double lat = 669.5 * s - 90, lon = 934.5 * s - 180;
        eq(HereTiles.tileId(2, lat, lon), 1371046L, "doc example tile id");
        eq(HereTiles.key(2, lat, lon), "2_1371046", "key");
        eq(HereTiles.fc("5_123"), 5, "fc from key");
        eq(HereTiles.neighbour("2_1371046", 1, -1), "2_" + (670L * 2048 + 933), "neighbour");
        eq(HereTiles.size(5), 180.0 / 8192, "FC5 = level 13");

        double[] d = HereTiles.decode("5123456,10,,-5");
        eq(d.length, 4, "decode length");
        eq(d[1], 51.23466, "delta");
        eq(d[2], 51.23466, "empty = 0");
        eq(d[3], 51.23461, "negative delta");

        eq(HereTiles.limit("50", "K"), "50", "kmh");
        eq(HereTiles.limit("999", "K"), "none", "unlimited");
        eq(HereTiles.limit("998", "K"), null, "variable");
        eq(HereTiles.limit("", "K"), null, "empty");
        eq(HereTiles.limit("30", "M"), "48", "mph");

        // corridor: 3 km ahead (north) in the list, 5 km only from 80 km/h
        List<String> nd = HereTiles.needed(51.236, 7.610, 0, 20);
        eq(nd.get(0), HereTiles.key(5, 51.236, 7.610), "own FC5 tile first");
        eq(nd.contains(HereTiles.key(5, 51.236 + 3000 / 110540.0, 7.610)), true, "3 km ahead");
        String k5 = HereTiles.key(5, 51.236 + 5000 / 110540.0, 7.610);
        if (!k5.equals(HereTiles.key(5, 51.236 + 3000 / 110540.0, 7.610)))   // may share the 2.4 km tile with 3 km
            eq(nd.contains(k5), false, "no 5 km at 72 km/h");
        eq(HereTiles.needed(51.236, 7.610, 0, 30).contains(HereTiles.key(5, 51.236 + 5000 / 110540.0, 7.610)), true, "5 km at 108 km/h");
        List<String> reg = HereTiles.region(51.236, 7.610, 15000);
        eq(reg.size() > 200 && reg.size() < 1200, true, "region 15 km size " + reg.size());

        // cache: fake parser, one link north-south with 50 one way, 70 the other
        File dir = Files.createTempDirectory("here").toFile();
        HereTiles.Parser p = (body, fc, ways) -> {
            OsmLimit.Way w = HereTiles.way(1L, "5123500,100", "761000,0", "50", "70", "K", fc);
            if (w != null) ways.add(w);
        };
        HereTiles t = new HereTiles(dir, p);
        long now = System.currentTimeMillis();
        String k = HereTiles.key(5, 51.2355, 7.6100);
        eq(t.nextMissing(51.2355, 7.6100, -1, 0, now), k, "missing own tile");
        t.put(k, "{}", now);
        eq(t.freshOnDisk(k, now), true, "on disk");
        eq(t.stats(now)[0], 1L, "stats tiles");
        HereTiles t2 = new HereTiles(dir, p);   // app restart
        eq(t2.loadDisk(k) != null, true, "from disk");
        List<OsmLimit.Way> ways = new ArrayList<>();
        t2.around(51.2355, 7.6100, ways);
        eq(ways.size(), 1, "around");
        OsmLimit.Match north = OsmLimit.match(ways, 51.2355, 7.61001, 0, 15);
        OsmLimit.Match south = OsmLimit.match(ways, 51.2355, 7.61001, 180, 15);
        eq(north.limit, 50, "FROM_REF direction");
        eq(south.limit, 70, "TO_REF direction");
        eq(t2.freshOnDisk(k, now + HereTiles.MAX_AGE + 1), false, "expired after 30 days");
        System.out.println("HereTilesTest OK (" + n + " checks)");
    }
}
