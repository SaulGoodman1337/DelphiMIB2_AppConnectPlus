package de.mib2mods.aafahrzeug;

import java.util.ArrayList;
import java.util.List;

/** Host test: java -cp . de.mib2mods.aafahrzeug.OsmLimitTest (see run.sh). */
public final class OsmLimitTest {
    static int fails;

    static void eq(Object a, Object b, String what) {
        if (a == null ? b != null : !a.equals(b)) {
            fails++;
            System.out.println("FAIL " + what + ": " + a + " != " + b);
        }
    }

    public static void main(String[] a) {
        eq(OsmLimit.parse("50"), 50, "num");
        eq(OsmLimit.parse("30 mph"), 48, "mph");
        eq(OsmLimit.parse("none"), 0, "none");
        eq(OsmLimit.parse("DE:urban"), 50, "urban");
        eq(OsmLimit.parse("DE:rural"), 100, "rural");
        eq(OsmLimit.parse("DE:motorway"), 0, "de motorway");
        eq(OsmLimit.parse("AT:motorway"), 130, "at motorway");
        eq(OsmLimit.parse("DE:zone30"), 30, "zone30");
        eq(OsmLimit.parse("DE:zone:20"), 20, "zone:20");
        eq(OsmLimit.parse("walk"), 7, "walk");
        eq(OsmLimit.parse("signals"), null, "signals");
        eq(OsmLimit.parse("70;50"), 70, "list");
        eq(OsmLimit.parse("2"), null, "too small");
        eq(OsmLimit.text(0), "frei", "text frei");
        eq(OsmLimit.text(80), "80", "text");

        // Two parallel roads 20 m apart running north, and a crossing road east-west.
        double lat0 = 50.0, lon0 = 8.0, dLat = 1 / 110540.0, dLon = 1 / (Math.cos(Math.toRadians(50)) * 111320.0);
        List<OsmLimit.Way> w = new ArrayList<>();
        w.add(new OsmLimit.Way(1, new double[] { lat0 - 200 * dLat, lat0 + 200 * dLat }, new double[] { lon0, lon0 },
            "primary", "70", null, null, null));
        w.add(new OsmLimit.Way(2, new double[] { lat0 - 200 * dLat, lat0 + 200 * dLat }, new double[] { lon0 + 20 * dLon, lon0 + 20 * dLon },
            "residential", "DE:zone30", null, null, null));
        w.add(new OsmLimit.Way(3, new double[] { lat0 + 8 * dLat, lat0 + 8 * dLat }, new double[] { lon0 - 200 * dLon, lon0 + 200 * dLon },
            "secondary", "50", "60", "40", null));
        // On road 1 heading north: near crossing (8 m) but course says road 1
        OsmLimit.Match m = OsmLimit.match(w, lat0, lon0 + 2 * dLon, 0, 15);
        eq(m.way.id, 1L, "course picks road 1");
        eq(m.limit, 70, "limit road 1");
        // Heading east on road 3: forward = 60, west = 40
        m = OsmLimit.match(w, lat0 + 9 * dLat, lon0 + 60 * dLon, 90, 15);
        eq(m.way.id, 3L, "road 3");
        eq(m.limit, 60, "forward");
        m = OsmLimit.match(w, lat0 + 9 * dLat, lon0 + 60 * dLon, 270, 15);
        eq(m.limit, 40, "backward");
        // Standing still near road 2: nearest wins
        m = OsmLimit.match(w, lat0 - 100 * dLat, lon0 + 17 * dLon, -1, 0);
        eq(m.way.id, 2L, "nearest when stopped");
        eq(m.limit, 30, "zone 30");
        // Far away: nothing
        eq(OsmLimit.match(w, lat0 + 0.01, lon0 + 0.01, 0, 10), null, "far");
        // Implicit limits when maxspeed is missing
        List<OsmLimit.Way> w2 = new ArrayList<>();
        w2.add(new OsmLimit.Way(4, new double[] { lat0 - 200 * dLat, lat0 + 200 * dLat }, new double[] { lon0, lon0 },
            "residential", null, null, null, null));
        m = OsmLimit.match(w2, lat0, lon0, -1, 0);
        eq(m.limit, 50, "residential without tag = 50");
        eq(m.implied, true, "residential implied");
        w2.set(0, new OsmLimit.Way(4, new double[] { lat0 - 200 * dLat, lat0 + 200 * dLat }, new double[] { lon0, lon0 },
            "tertiary", null, null, null, null, "DE:rural"));
        eq(OsmLimit.match(w2, lat0, lon0, -1, 0).limit, 100, "tertiary DE:rural");
        w2.set(0, new OsmLimit.Way(4, new double[] { lat0 - 200 * dLat, lat0 + 200 * dLat }, new double[] { lon0, lon0 },
            "tertiary", null, null, null, null, null));
        eq(OsmLimit.match(w2, lat0, lon0, -1, 0).limit, 100, "tertiary rural = 100");
        // two residential streets nearby -> built-up area -> 50
        w2.add(new OsmLimit.Way(5, new double[] { lat0 + 50 * dLat, lat0 + 50 * dLat }, new double[] { lon0 - 100 * dLon, lon0 + 100 * dLon },
            "residential", null, null, null, null));
        w2.add(new OsmLimit.Way(6, new double[] { lat0 - 60 * dLat, lat0 - 60 * dLat }, new double[] { lon0 - 100 * dLon, lon0 + 100 * dLon },
            "residential", null, null, null, null));
        eq(OsmLimit.match(w2, lat0, lon0, -1, 0).limit, 50, "tertiary urban (residential density) = 50");
        // landuse polygon -> 50
        List<OsmLimit.Way> w3 = new ArrayList<>();
        w3.add(new OsmLimit.Way(7, new double[] { lat0 - 200 * dLat, lat0 + 200 * dLat }, new double[] { lon0, lon0 },
            "secondary", null, null, null, null));
        List<OsmLimit.Area> ar = new ArrayList<>();
        ar.add(new OsmLimit.Area(new double[] { lat0 - 0.001, lat0 - 0.001, lat0 + 0.001, lat0 + 0.001, lat0 - 0.001 },
            new double[] { lon0 - 0.001, lon0 + 0.001, lon0 + 0.001, lon0 - 0.001, lon0 - 0.001 }));
        eq(OsmLimit.match(w3, ar, lat0, lon0, -1, 0).limit, 50, "secondary in landuse = 50");
        eq(OsmLimit.match(w3, null, lat0, lon0, -1, 0).limit, 100, "secondary rural = 100");
        eq(OsmLimit.match(w, lat0, lon0 + 2 * dLon, 0, 15).implied, false, "tagged not implied");
        System.out.println(fails == 0 ? "OsmLimit host test OK" : "OsmLimit host test FAILED " + fails);
        System.exit(fails == 0 ? 0 : 1);
    }
}
