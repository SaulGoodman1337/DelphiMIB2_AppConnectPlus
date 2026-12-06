package de.mib2mods.aafahrzeug;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

public class OsmTilesTest {
    static int fails;

    static void eq(Object a, Object b, String what) {
        if (a == null ? b != null : !a.equals(b)) {
            fails++;
            System.out.println("FAIL " + what + ": " + a + " != " + b);
        }
    }

    public static void main(String[] a) throws Exception {
        File dir = Files.createTempDirectory("osmtiles").toFile();
        // fake parser: body "N" -> one way with maxspeed N through the tile
        OsmTiles.Parser p = (body, w, ar) -> w.add(new OsmLimit.Way(Long.parseLong(body.trim()),
            new double[] { 51.2355, 51.2365 }, new double[] { 7.6100, 7.6100 }, "secondary", body.trim(), null, null, null));
        OsmTiles t = new OsmTiles(dir, p);
        String k = OsmTiles.key(51.236, 7.610);
        eq(k, "2561_253", "key");
        eq(OsmTiles.bbox(k), "51.2200,7.5900,51.2400,7.6200", "bbox");
        long now = 1_000_000_000L;
        eq(t.nextMissing(51.236, 7.610, -1, 0, now), k, "current tile first");
        t.failed(k, now);
        eq(t.nextMissing(51.2300, 7.6050, -1, 0, now + 1000) == null || !t.nextMissing(51.2300, 7.6050, -1, 0, now + 1000).equals(k), true, "backoff skips tile");
        t.put(k, "50", now);
        List<OsmLimit.Way> w = new ArrayList<>();
        t.around(51.236, 7.610, w, new ArrayList<>());
        eq(w.size(), 1, "around finds way");
        eq(OsmLimit.match(w, 51.236, 7.610, -1, 0).limit, 50, "limit from tile");
        // new instance = app restart: tile comes from the phone cache, no network needed
        OsmTiles t2 = new OsmTiles(dir, p);
        eq(t2.nextMissing(51.236, 7.610, -1, 0, now), k, "not in memory yet");
        eq(t2.loadDisk(k) != null, true, "disk cache hit");
        List<String> ahead = OsmTiles.needed(51.236, 7.610, 0, 20);
        eq(ahead.contains(OsmTiles.key(51.236 + 1500 / 110540.0, 7.610)), true, "tile 1.5 km ahead");
        // configurable duration + clear
        eq(OsmTiles.days(0) > 100L * 365 * 86400_000, true, "unlimited");
        eq(OsmTiles.days(7), 7L * 86400_000, "7 days");
System.out.println(fails == 0 ? "OsmTiles host test OK" : "OsmTiles host test FAILED " + fails);
        System.exit(fails == 0 ? 0 : 1);
    }
}
