package de.mib2mods.aafahrzeug;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * HERE speed limits from the tile interface (Map Attributes API v8), cached on the phone like the
 * OSM tiles: one request per (functional class, tile) returns ALL links of that tile with their
 * speed limit per direction (layer SPEED_LIMITS_FCn) and geometry (ROAD_GEOM_FCn). Roads driven
 * once never cost a request again (until MAX_AGE).
 *
 * Tiling (HERE docs "Map Attributes concepts"): level = FC + 8, tile size = 180 / 2^level degrees,
 * tileY = trunc((lat + 90) / size), tileX = trunc((lon + 180) / size), id = tileY * 2 * 2^level + tileX.
 * FC5 (local roads) = level 13 = 0.022 deg (about 2.4 x 1.6 km), FC1 (motorways) = level 9 = 0.35 deg.
 *
 * Links are turned into OsmLimit.Way (fwd = FROM_REF = direction from the first geometry point,
 * bwd = TO_REF) so the existing matcher (distance + heading) picks the road.
 * Pure Java (host-tested): the JSON parsing is passed in as {@link Parser}.
 */
final class HereTiles {
    /**
     * OFF: the Map Attributes API is only in the HERE Enterprise plan since March 2025 (HERE KB
     * "cannot access HERE Route Matching or Map Attributes API"); with a Base-Plan key every tile
     * request fails. Code kept for an Enterprise key; single requests + HereCellCache are used instead.
     */
    static final boolean ENABLED = false;
    static final long MAX_AGE = 30L * 24 * 3600_000;
    static final long DISK_LIMIT = 200L * 1024 * 1024;

    interface Parser {
        /** Adds the links of one answer (layers SPEED_LIMITS_FCn + ROAD_GEOM_FCn of one tile). */
        void parse(String body, int fc, List<OsmLimit.Way> ways) throws Exception;
    }

    static final class Tile {
        final List<OsmLimit.Way> ways;
        final long fetchedAt;

        Tile(List<OsmLimit.Way> w, long t) {
            ways = w;
            fetchedAt = t;
        }
    }

    private final File dir;
    private final Parser parser;
    private final Map<String, Tile> mem = new HashMap<>();
    private final Map<String, Long> failUntil = new HashMap<>();
    private final Map<String, Integer> fails = new HashMap<>();

    HereTiles(File dir, Parser parser) {
        this.dir = dir;
        this.parser = parser;
        if (dir != null) dir.mkdirs();
    }

    static int level(int fc) {
        return fc + 8;
    }

    static double size(int fc) {
        return 180.0 / (1 << level(fc));
    }

    static long tileId(int fc, double lat, double lon) {
        int lv = level(fc);
        double s = 180.0 / (1 << lv);
        long y = (long) ((lat + 90) / s), x = (long) ((lon + 180) / s);
        return y * 2L * (1L << lv) + x;
    }

    /** "fc_tileId" */
    static String key(int fc, double lat, double lon) {
        return fc + "_" + tileId(fc, lat, lon);
    }

    static int fc(String key) {
        return Integer.parseInt(key.substring(0, key.indexOf('_')));
    }

    static long id(String key) {
        return Long.parseLong(key.substring(key.indexOf('_') + 1));
    }

    /** Neighbour key dy/dx tiles away (same FC). */
    static String neighbour(String key, int dy, int dx) {
        int f = fc(key), lv = level(f);
        long id = id(key), w = 2L * (1L << lv);
        return f + "_" + ((id / w + dy) * w + (id % w + dx));
    }

    /**
     * Tiles needed now, most important first: for FC5..FC1 the current tile, then tiles 0.6 / 1.5 km
     * ahead (when moving), then neighbours closer than 400 m. Big FC1/FC2 tiles dedupe to one or two.
     */
    static List<String> needed(double lat, double lon, double bearing, double speed) {
        Set<String> k = new LinkedHashSet<>();
        double mLat = 1 / 110540.0, mLon = 1 / (Math.cos(Math.toRadians(lat)) * 111320.0);
        for (int f = 5; f >= 1; f--) k.add(key(f, lat, lon));
        if (bearing >= 0 && speed >= 3) {
            double b = Math.toRadians(bearing);
            for (double d : OsmTiles.ahead(speed))
                for (int f = 5; f >= 1; f--) k.add(key(f, lat + Math.cos(b) * d * mLat, lon + Math.sin(b) * d * mLon));
        }
        for (double[] o : new double[][] { { 800, 0 }, { -800, 0 }, { 0, 800 }, { 0, -800 }, { 800, 800 }, { 800, -800 }, { -800, 800 }, { -800, -800 } })
            for (int f = 5; f >= 1; f--) k.add(key(f, lat + o[0] * mLat, lon + o[1] * mLon));
        return new ArrayList<>(k);
    }

    /** All tiles (every FC) within radius (m) of the point, nearest first (for "Umgebung vorladen"). */
    static List<String> region(double lat, double lon, double radius) {
        double mLat = 1 / 110540.0, mLon = 1 / (Math.cos(Math.toRadians(lat)) * 111320.0);
        List<Object[]> c = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (int f = 5; f >= 1; f--) {
            double s = size(f);
            for (double y = lat - radius * mLat - s; y <= lat + radius * mLat + s; y += s)
                for (double x = lon - radius * mLon - s; x <= lon + radius * mLon + s; x += s) {
                    String k = key(f, y, x);
                    if (!seen.add(k)) continue;
                    // distance from the point to the tile rectangle
                    double ys = Math.floor((y + 90) / s) * s - 90, xs = Math.floor((x + 180) / s) * s - 180;
                    double dy = Math.max(0, Math.max(ys - lat, lat - (ys + s))) / mLat;
                    double dx = Math.max(0, Math.max(xs - lon, lon - (xs + s))) / mLon;
                    double d = Math.hypot(dy, dx);
                    if (d <= radius) c.add(new Object[] { d, k });
                }
        }
        c.sort((a, b) -> Double.compare((Double) a[0], (Double) b[0]));
        List<String> r = new ArrayList<>();
        for (Object[] e : c) r.add((String) e[1]);
        return r;
    }

    /** Next tile to fetch (missing or older than MAX_AGE, not in backoff), or null. */
    synchronized String nextMissing(double lat, double lon, double bearing, double speed, long now) {
        String stale = null;
        for (String k : needed(lat, lon, bearing, speed)) {
            Long fu = failUntil.get(k);
            if (fu != null && now < fu) continue;
            Tile t = mem.get(k);
            if (t == null) return k;
            if (stale == null && now - t.fetchedAt > MAX_AGE) stale = k;
        }
        return stale;
    }

    /** True when the current tile of every FC is loaded (then HERE covers this position). */
    synchronized boolean covered(double lat, double lon) {
        for (int f = 1; f <= 5; f++) if (mem.get(key(f, lat, lon)) == null) return false;
        return true;
    }

    synchronized Tile loadDisk(String k) {
        Tile t = mem.get(k);
        if (t != null || dir == null) return t;
        File f = new File(dir, k + ".json");
        if (!f.isFile()) return null;
        try {
            List<OsmLimit.Way> w = new ArrayList<>();
            parser.parse(read(f), fc(k), w);
            t = new Tile(w, f.lastModified());
            mem.put(k, t);
            return t;
        } catch (Exception e) {
            f.delete();
            return null;
        }
    }

    synchronized void put(String k, String body, long now) throws Exception {
        List<OsmLimit.Way> w = new ArrayList<>();
        parser.parse(body, fc(k), w);
        mem.put(k, new Tile(w, now));
        fails.remove(k);
        failUntil.remove(k);
        if (dir != null) {
            try {
                File tmp = new File(dir, k + ".tmp");
                try (OutputStream o = new FileOutputStream(tmp)) {
                    o.write(body.getBytes(StandardCharsets.UTF_8));
                }
                File f = new File(dir, k + ".json");
                if (!tmp.renameTo(f)) tmp.delete();
                else f.setLastModified(now);
                trim();
            } catch (IOException ignored) {
                // memory copy is enough for this drive
            }
        }
        if (mem.size() > 80) mem.keySet().removeIf(x -> !x.equals(k) && mem.size() > 60);
    }

    /** Fetch failed: back off this tile 30 s, 60 s, ... up to 5 min. */
    synchronized void failed(String k, long now) {
        int n = fails.containsKey(k) ? fails.get(k) + 1 : 1;
        fails.put(k, n);
        failUntil.put(k, now + Math.min(300_000L, 30_000L << Math.min(n - 1, 4)));
    }

    /** Links of the loaded 3x3 tiles around the position, all FCs. */
    synchronized void around(double lat, double lon, List<OsmLimit.Way> ways) {
        Set<Long> seen = new HashSet<>();
        for (int f = 1; f <= 5; f++) {
            String c = key(f, lat, lon);
            for (int dy = -1; dy <= 1; dy++)
                for (int dx = -1; dx <= 1; dx++) {
                    Tile t = mem.get(neighbour(c, dy, dx));
                    if (t == null) continue;
                    for (OsmLimit.Way w : t.ways) if (seen.add(w.id)) ways.add(w);
                }
        }
    }

    /** Disk cache: [tiles, bytes, expired tiles (older than MAX_AGE)]. */
    long[] stats(long now) {
        File[] f = dir == null ? null : dir.listFiles();
        long n = 0, b = 0, old = 0;
        if (f != null) for (File x : f) {
            if (!x.getName().endsWith(".json")) continue;
            n++;
            b += x.length();
            if (now - x.lastModified() > MAX_AGE) old++;
        }
        return new long[] { n, b, old };
    }

    /** True if the tile is on the phone and younger than MAX_AGE. */
    boolean freshOnDisk(String k, long now) {
        if (dir == null) return false;
        File f = new File(dir, k + ".json");
        return f.isFile() && now - f.lastModified() <= MAX_AGE;
    }

    int diskTiles() {
        String[] n = dir == null ? null : dir.list();
        return n == null ? 0 : n.length;
    }

    /**
     * HERE geometry string: comma-separated integers in 1e-5 degrees, the first absolute, the rest
     * deltas to the previous value; an empty element means delta 0.
     */
    static double[] decode(String s) {
        if (s == null || s.isEmpty()) return new double[0];
        String[] p = s.split(",", -1);
        double[] r = new double[p.length];
        long v = 0;
        for (int i = 0; i < p.length; i++) {
            String x = p[i].trim();
            long d = x.isEmpty() ? 0 : Long.parseLong(x);
            v = i == 0 ? d : v + d;
            r[i] = v / 100000.0;
        }
        return r;
    }

    /**
     * Speed limit value as OsmLimit understands it: km/h as text, "none" for unlimited (HERE 999),
     * null for unknown/variable (HERE 998, 0, empty). unit "M" = mph.
     */
    static String limit(String v, String unit) {
        if (v == null || v.trim().isEmpty() || "null".equals(v)) return null;
        int n;
        try {
            n = (int) Math.round(Double.parseDouble(v.trim()));
        } catch (NumberFormatException e) {
            return null;
        }
        if (n == 999) return "none";
        if (n <= 0 || n >= 998) return null;
        if (unit != null && unit.trim().toUpperCase(java.util.Locale.ROOT).startsWith("M")) n = (int) Math.round(n * 1.609344);
        return String.valueOf(n);
    }

    /** One HERE link as OsmLimit.Way; null if geometry is missing. */
    static OsmLimit.Way way(long linkId, String lat, String lon, String fromRef, String toRef, String unit, int fc) {
        double[] y = decode(lat), x = decode(lon);
        if (y.length < 2 || y.length != x.length) return null;
        String f = limit(fromRef, unit), t = limit(toRef, unit);
        return new OsmLimit.Way(linkId, y, x, "here_fc" + fc, null, f, t, null);
    }

    private void trim() {
        File[] f = dir.listFiles();
        if (f == null) return;
        long sum = 0;
        for (File x : f) sum += x.length();
        if (sum <= DISK_LIMIT) return;
        Arrays.sort(f, (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
        for (File x : f) {
            if (sum <= DISK_LIMIT * 9 / 10) break;
            sum -= x.length();
            x.delete();
        }
    }

    private static String read(File f) throws IOException {
        try (InputStream in = new FileInputStream(f)) {
            java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
            return b.toString("UTF-8");
        }
    }
}
