package de.mib2mods.aafahrzeug;

import java.util.List;
import java.util.Locale;

/**
 * Speed limit from OpenStreetMap ways (maxspeed tags) for the current GPS
 * position. Pure Java (host-tested): parsing of maxspeed values and choice
 * of the way by distance and course. Data © OpenStreetMap contributors (ODbL).
 */
final class OsmLimit {
    static final int FREE = 0;          // no limit ("frei")
    static final double MAX_DIST = 35;  // m, farther ways are ignored

    static final class Way {
        final long id;
        final double[] lat, lon;
        final String highway, maxspeed, fwd, bwd;
        /** maxspeed:type / zone:maxspeed / source:maxspeed (e.g. "DE:urban"), used when maxspeed is missing. */
        final String implicit;
        final boolean oneway;

        Way(long id, double[] lat, double[] lon, String highway, String maxspeed, String fwd, String bwd, String oneway) {
            this(id, lat, lon, highway, maxspeed, fwd, bwd, oneway, null);
        }

        Way(long id, double[] lat, double[] lon, String highway, String maxspeed, String fwd, String bwd, String oneway, String implicit) {
            this.implicit = implicit;
            this.id = id;
            this.lat = lat;
            this.lon = lon;
            this.highway = highway;
            this.maxspeed = maxspeed;
            this.fwd = fwd;
            this.bwd = bwd;
            this.oneway = "yes".equals(oneway) || "1".equals(oneway) || "true".equals(oneway)
                || "motorway".equals(highway) || "motorway_link".equals(highway);
        }
    }

    static final class Match {
        final Way way;
        final double dist;
        final Integer limit; // km/h, FREE, or null = way has no usable maxspeed
        final boolean implied; // limit derived from implicit tags / road class, not from maxspeed

        Match(Way w, double d, Integer l) {
            this(w, d, l, false);
        }

        Match(Way w, double d, Integer l, boolean implied) {
            way = w;
            dist = d;
            limit = l;
            this.implied = implied;
        }
    }

    /**
     * Limit when the way has no maxspeed: the implicit tag (DE:urban, DE:rural,
     * DE:zone30 ...) if present, else 50 for residential roads (German default
     * inside built-up areas, where residential ways practically always are).
     * Other classes stay unknown: tertiary/unclassified can be urban (50) or
     * rural (100), guessing would show wrong signs.
     */
    static Integer implied(Way w) {
        Integer v = parse(w.implicit);
        if (v != null) return v;
        return "residential".equals(w.highway) ? Integer.valueOf(50) : null;
    }

    /** km/h, FREE (0) for no limit, null if unknown/variable. */
    static Integer parse(String v) {
        if (v == null) return null;
        String s = v.trim().toLowerCase(Locale.ROOT);
        int semi = s.indexOf(';');
        if (semi > 0) s = s.substring(0, semi).trim();
        if (s.isEmpty() || s.equals("signals") || s.equals("variable") || s.equals("implicit")) return null;
        if (s.equals("none") || s.endsWith(":motorway") && s.startsWith("de:")) return FREE;
        if (s.equals("walk") || s.endsWith(":living_street")) return 7;
        if (s.endsWith(":urban")) return 50;
        if (s.endsWith(":bicycle_road") || s.endsWith(":cyclestreet")) return 30;
        if (s.equals("ch:rural")) return 80;
        if (s.endsWith(":rural")) return 100;
        if (s.equals("at:motorway")) return 130;
        if (s.equals("ch:motorway")) return 120;
        if (s.equals("ch:trunk")) return 100;
        int z = s.indexOf("zone");
        if (z >= 0) {
            String d = s.substring(z + 4).replace(":", "").trim();
            try {
                int n = Integer.parseInt(d);
                return n >= 5 && n <= 300 ? n : null;
            } catch (NumberFormatException e) {
                return null;
            }
        }
        boolean mph = s.endsWith("mph");
        String num = s.replace("mph", "").replace("km/h", "").replace("kmh", "").trim();
        try {
            double n = Double.parseDouble(num);
            int k = (int) Math.round(mph ? n * 1.609344 : n);
            return k >= 5 && k <= 300 ? k : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Text for the radio: "80" or "frei". */
    static String text(Integer limit) {
        return limit == null ? null : limit == FREE ? "frei" : String.valueOf(limit);
    }

    /**
     * Best way for the position: smallest distance plus a course penalty
     * (only when moving, bearing >= 0). Direction decides forward/backward
     * limits; driving against a oneway is penalised strongly.
     */
    static Match match(List<Way> ways, double lat, double lon, double bearing, double speed) {
        double kx = Math.cos(Math.toRadians(lat)) * 111320.0, ky = 110540.0;
        boolean useCourse = bearing >= 0 && speed >= 3;
        Match best = null;
        double bestScore = Double.MAX_VALUE;
        for (Way w : ways) {
            for (int i = 0; i + 1 < w.lat.length; i++) {
                double ax = (w.lon[i] - lon) * kx, ay = (w.lat[i] - lat) * ky;
                double bx = (w.lon[i + 1] - lon) * kx, by = (w.lat[i + 1] - lat) * ky;
                double dx = bx - ax, dy = by - ay, len2 = dx * dx + dy * dy;
                double t = len2 == 0 ? 0 : Math.max(0, Math.min(1, -(ax * dx + ay * dy) / len2));
                double px = ax + t * dx, py = ay + t * dy;
                double dist = Math.sqrt(px * px + py * py);
                if (dist > MAX_DIST) continue;
                boolean forward = true;
                double penalty = 0;
                if (useCourse && len2 > 0) {
                    double seg = (Math.toDegrees(Math.atan2(dx, dy)) + 360) % 360;
                    double diff = Math.abs(((bearing - seg) % 360 + 540) % 360 - 180); // 0..180
                    forward = diff <= 90;
                    double ang = forward ? diff : 180 - diff;
                    penalty = ang * 0.4;
                    if (w.oneway && !forward) penalty += 60;
                }
                double score = dist + penalty;
                if (score < bestScore) {
                    bestScore = score;
                    String v = forward ? (w.fwd != null ? w.fwd : w.maxspeed) : (w.bwd != null ? w.bwd : w.maxspeed);
                    Integer lim = parse(v);
                    best = lim != null ? new Match(w, dist, lim) : new Match(w, dist, implied(w), implied(w) != null);
                }
            }
        }
        return best;
    }
}
