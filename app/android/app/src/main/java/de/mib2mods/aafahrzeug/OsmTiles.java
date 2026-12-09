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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * OSM speed-limit data in fixed tiles (0.02 deg lat x 0.03 deg lon, about 2.2 x 2.1 km in
 * Germany), kept in memory and as raw Overpass answers on the phone (persistent offline cache).
 *
 * Why tiles instead of "around the position": a tile has a fixed bbox, so the same answer can be
 * stored and reused on every later drive through the same area - roads driven once keep working
 * when every Overpass server is down (log 05.12.2026: all four servers failed 16:20-16:27).
 * Tiles ahead in the driving direction are loaded before the car gets there.
 *
 * Pure Java (host-tested): the JSON parsing is passed in as {@link Parser}.
 */
final class OsmTiles {
    static final double TLAT = 0.02, TLON = 0.03;
    /** Cache duration (Tools > Tempolimit-Schild, default 30 days; "unbegrenzt" = never refreshed). Older tiles are refreshed, but still used until then. */
    static volatile long MAX_AGE = 30L * 24 * 3600_000;
    /** Bumped by "Cache leeren": every instance drops its memory copy on the next call. */
    static volatile int GEN;
    private int gen = GEN;

    private void sync() {
        if (gen != GEN) {
            gen = GEN;
            mem.clear();
            failUntil.clear();
            fails.clear();
        }
    }

    /** Days -> milliseconds; 0 = unlimited. */
    static long days(int d) {
        return d <= 0 ? Long.MAX_VALUE / 4 : d * 24L * 3600_000;
    }

    /** Deletes all cached tiles in dir (all instances forget their memory copy). */
    static int clear(File dir) {
        GEN++;
        File[] f = dir == null ? null : dir.listFiles();
        int n = 0;
        if (f != null) for (File x : f) if (x.delete()) n++;
        return n;
    }
    static final long DISK_LIMIT = 200L * 1024 * 1024;  // bytes; oldest tiles are deleted beyond this

    interface Parser {
        void parse(String body, List<OsmLimit.Way> ways, List<OsmLimit.Area> areas) throws Exception;
    }

    static final class Tile {
        final List<OsmLimit.Way> ways;
        final List<OsmLimit.Area> areas;
        final long fetchedAt;

        Tile(List<OsmLimit.Way> w, List<OsmLimit.Area> a, long t) {
            ways = w;
            areas = a;
            fetchedAt = t;
        }
    }

    private final File dir;
    private final Parser parser;
    private final Map<String, Tile> mem = new HashMap<>();
    private final Map<String, Long> failUntil = new HashMap<>();
    private final Map<String, Integer> fails = new HashMap<>();

    OsmTiles(File dir, Parser parser) {
        this.dir = dir;
        this.parser = parser;
        if (dir != null) dir.mkdirs();
    }

    static int ty(double lat) {
        return (int) Math.floor(lat / TLAT);
    }

    static int tx(double lon) {
        return (int) Math.floor(lon / TLON);
    }

    static String key(int y, int x) {
        return y + "_" + x;
    }

    static String key(double lat, double lon) {
        return key(ty(lat), tx(lon));
    }

    /** "south,west,north,east" for the Overpass bbox filter. */
    static String bbox(String key) {
        String[] p = key.split("_");
        int y = Integer.parseInt(p[0]), x = Integer.parseInt(p[1]);
        return String.format(Locale.ROOT, "%.4f,%.4f,%.4f,%.4f", y * TLAT, x * TLON, (y + 1) * TLAT, (x + 1) * TLON);
    }

    /**
     * Tiles needed now, most important first: the current one, the ones 0.6 / 1.5 km ahead
     * (when moving), and neighbours closer than 400 m to the position.
     */
    static List<String> needed(double lat, double lon, double bearing, double speed) {
        Set<String> k = new LinkedHashSet<>();
        k.add(key(lat, lon));
        double mLat = 1 / 110540.0, mLon = 1 / (Math.cos(Math.toRadians(lat)) * 111320.0);
        if (bearing >= 0 && speed >= 3) {
            double b = Math.toRadians(bearing);
            for (double d : ahead(speed))
                k.add(key(lat + Math.cos(b) * d * mLat, lon + Math.sin(b) * d * mLon));
        }
        for (double[] o : new double[][] { { 800, 0 }, { -800, 0 }, { 0, 800 }, { 0, -800 }, { 800, 800 }, { 800, -800 }, { -800, 800 }, { -800, -800 } })
            k.add(key(lat + o[0] * mLat, lon + o[1] * mLon));
        return new ArrayList<>(k);
    }

    /** All tiles within radius (m) of the point, nearest first (for "Umgebung vorladen"). */
    static List<String> region(double lat, double lon, double radius) {
        double mLat = 1 / 110540.0, mLon = 1 / (Math.cos(Math.toRadians(lat)) * 111320.0);
        int y0 = ty(lat - radius * mLat), y1 = ty(lat + radius * mLat), x0 = tx(lon - radius * mLon), x1 = tx(lon + radius * mLon);
        List<double[]> c = new ArrayList<>();
        for (int y = y0; y <= y1; y++)
            for (int x = x0; x <= x1; x++) {
                double cy = (y + 0.5) * TLAT, cx = (x + 0.5) * TLON;
                double d = Math.hypot((cy - lat) / mLat, (cx - lon) / mLon);
                if (d <= radius + 1600) c.add(new double[] { d, y, x });
            }
        c.sort((a, b) -> Double.compare(a[0], b[0]));
        List<String> r = new ArrayList<>();
        for (double[] e : c) r.add(key((int) e[1], (int) e[2]));
        return r;
    }

    /** Next tile to fetch (missing or older than MAX_AGE, not in failure backoff), or null. */
    synchronized String nextMissing(double lat, double lon, double bearing, double speed, long now) {
        sync();
        String stale = null;
        for (String k : needed(lat, lon, bearing, speed)) {
            Long fu = failUntil.get(k);
            if (fu != null && now < fu) continue;
            Tile t = mem.get(k);
            if (t == null) return k;   // caller first tries the phone cache (loadDisk), then the network
            if (stale == null && now - t.fetchedAt > MAX_AGE) stale = k;
        }
        return stale;
    }

    /** Tile from memory, else from the phone's cache (call off the main thread); null if never loaded. */
    synchronized Tile loadDisk(String k) {
        sync();
        Tile t = mem.get(k);
        if (t != null || dir == null) return t;
        File f = new File(dir, k + ".json");
        if (!f.isFile()) return null;
        try {
            List<OsmLimit.Way> w = new ArrayList<>();
            List<OsmLimit.Area> a = new ArrayList<>();
            parser.parse(read(f), w, a);
            t = new Tile(w, a, f.lastModified());
            mem.put(k, t);
            return t;
        } catch (Exception e) {
            f.delete();   // broken file -> fetch again
            return null;
        }
    }

    /** Stores a fresh Overpass answer (memory + phone cache). */
    synchronized void put(String k, String body, long now) throws Exception {
        sync();
        List<OsmLimit.Way> w = new ArrayList<>();
        List<OsmLimit.Area> a = new ArrayList<>();
        parser.parse(body, w, a);
        mem.put(k, new Tile(w, a, now));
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
        if (mem.size() > 40) mem.keySet().removeIf(x -> !x.equals(k) && mem.size() > 30);
    }

    /** Fetch failed: back off this tile 30 s, 60 s, ... up to 5 min. */
    synchronized void failed(String k, long now) {
        int n = fails.containsKey(k) ? fails.get(k) + 1 : 1;
        fails.put(k, n);
        failUntil.put(k, now + Math.min(300_000L, 30_000L << Math.min(n - 1, 4)));
    }

    /** Ways and areas of the 3x3 tiles around the position that are loaded. */
    synchronized void around(double lat, double lon, List<OsmLimit.Way> ways, List<OsmLimit.Area> areas) {
        sync();
        int y = ty(lat), x = tx(lon);
        Set<Long> seen = new java.util.HashSet<>();
        for (int dy = -1; dy <= 1; dy++)
            for (int dx = -1; dx <= 1; dx++) {
                Tile t = mem.get(key(y + dy, x + dx));
                if (t == null) continue;
                for (OsmLimit.Way w : t.ways) if (seen.add(w.id)) ways.add(w);   // ways crossing tile edges come twice
                areas.addAll(t.areas);
            }
    }

    synchronized boolean anyLoaded(double lat, double lon) {
        sync();
        return mem.get(key(lat, lon)) != null;
    }

    /** Distances (m) ahead in the driving direction that are loaded in advance. */
    static double[] ahead(double speed) {
        return speed >= 22 ? new double[] { 600, 1500, 3000, 5000 } : new double[] { 600, 1500, 3000 };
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
