package de.mib2mods.aafahrzeug;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * Persistent cache of HERE single-request results (reverse geocoding with speedLimits), so roads
 * driven once cost no HERE transaction again for 30 days (the tile API is Enterprise-only since
 * March 2025, so this is the way to keep the free quota).
 *
 * Key = grid cell of about 55 x 55 m (0.0005 deg lat x 0.0008 deg lon) + heading sector (8 x 45 deg,
 * "-" when the heading is unknown), because the limit can differ per direction.
 * Value = km/h, OsmLimit.FREE (0) for unlimited, or NONE when HERE knows no limit there.
 * Stored as an append-only text file "key value time" (newest line wins), compacted at load.
 * Pure Java, host-tested.
 */
final class HereCellCache {
    static final double CLAT = 0.0005, CLON = 0.0008;
    /** Storage duration (Tools > Tempolimit-Schild, default 30 days; unlimited possible). */
    static volatile long MAX_AGE = 30L * 24 * 3600_000;
    static final int NONE = -1;
    static final int MAX_ENTRIES = 200_000;   // about 8 MB file

    private final File file;
    private final Map<String, long[]> map = new HashMap<>();   // key -> {value, time}
    private int appended;

    HereCellCache(File file) {
        this.file = file;
        load();
    }

    static String sector(double bearing) {
        if (bearing < 0) return "-";
        return String.valueOf((int) Math.round(((bearing % 360) + 360) % 360 / 45.0) % 8);
    }

    /** Cell sizes (m) searched when reading, smallest = most exact first; the configured size is added via {@link #extra}. */
    static final int[] SIZES = { 20, 30, 40, 55, 80, 110, 165, 220, 330 };
    /** Configured (possibly custom) cell size in metres, so cells written with it are found again after a restart. */
    static volatile int extra = 55;

    /** Configured size clamped to 10..2000 m. */
    static int sizeMeters(int meters) {
        return Math.max(10, Math.min(2000, meters));
    }

    /** Size to use now: the setting, or at least 220 m at motorway speed when "Autobahn automatisch groesser" is on. */
    static int effective(int setting, boolean autoMotorway, double speedMs) {
        return autoMotorway && speedMs >= 25 ? Math.max(setting, 220) : setting;   // 25 m/s = 90 km/h
    }

    /** Key prefix per size; 55/110/220 m keep the old names (1, m2_, m4_), so existing caches stay valid. */
    private static String label(int m) {
        return m == 55 ? "" : m == 110 ? "m2_" : m == 220 ? "m4_" : "c" + m + "_";
    }

    private static String base(double lat, double lon, int m) {
        double f = m / 55.0;
        return label(m) + (long) Math.floor(lat / (CLAT * f)) + "_" + (long) Math.floor(lon / (CLON * f)) + "_";
    }

    static String key(double lat, double lon, double bearing) {
        return key(lat, lon, bearing, 55);
    }

    /** m = cell size in metres. */
    static String key(double lat, double lon, double bearing, int m) {
        return base(lat, lon, m) + sector(bearing);
    }

    /**
     * Cached value for the position (null = not cached or expired), smallest cell first (most exact),
     * then the larger ones. Unknown heading also accepts any sector.
     */
    synchronized Integer get(double lat, double lon, double bearing, long now) {
        int ex = extra;
        int[] sizes = SIZES;
        boolean has = false;
        for (int z : sizes) if (z == ex) has = true;
        if (!has) {
            sizes = java.util.Arrays.copyOf(SIZES, SIZES.length + 1);
            sizes[SIZES.length] = ex;
            java.util.Arrays.sort(sizes);
        }
        for (int m : sizes) {
            long[] e = map.get(key(lat, lon, bearing, m));
            if (e == null && bearing < 0) {
                String b = base(lat, lon, m);
                for (int s = 0; s < 8 && e == null; s++) e = map.get(b + s);
            }
            if (e != null && now - e[1] <= MAX_AGE) return (int) e[0];
        }
        return null;
    }

    synchronized void put(double lat, double lon, double bearing, int value, long now) {
        put(lat, lon, bearing, value, now, 55);
    }

    synchronized void put(double lat, double lon, double bearing, int value, long now, int m) {
        String k = key(lat, lon, bearing, m);
        long[] old = map.get(k);
        if (old != null && old[0] == value && now - old[1] < Math.min(MAX_AGE / 2, 15L * 24 * 3600_000)) return;   // nothing new
        map.put(k, new long[] { value, now });
        if (file == null) return;
        try (Writer w = new OutputStreamWriter(new FileOutputStream(file, true), StandardCharsets.UTF_8)) {
            w.write(k + " " + value + " " + now + "\n");
            appended++;
        } catch (IOException ignored) {
            // memory copy is enough for this drive
        }
    }

    synchronized int size() {
        return map.size();
    }

    /** "Cache leeren": forget everything and delete the file. */
    synchronized void clear() {
        map.clear();
        if (file != null) file.delete();
    }

    private void load() {
        if (file == null || !file.isFile()) return;
        long now = System.currentTimeMillis();
        int lines = 0;
        try (BufferedReader r = new BufferedReader(new FileReader(file))) {
            String l;
            while ((l = r.readLine()) != null) {
                lines++;
                String[] p = l.trim().split(" ");
                if (p.length != 3) continue;
                try {
                    long v = Long.parseLong(p[1]), t = Long.parseLong(p[2]);
                    if (now - t <= MAX_AGE) map.put(p[0], new long[] { v, t });
                    else map.remove(p[0]);
                } catch (NumberFormatException ignored) {
                    // skip broken line
                }
            }
        } catch (IOException ignored) {
            return;
        }
        if (map.size() > MAX_ENTRIES) {   // keep the newest
            java.util.List<Map.Entry<String, long[]>> l = new java.util.ArrayList<>(map.entrySet());
            l.sort((a, b) -> Long.compare(b.getValue()[1], a.getValue()[1]));
            map.clear();
            for (int i = 0; i < MAX_ENTRIES; i++) map.put(l.get(i).getKey(), l.get(i).getValue());
        }
        if (lines > map.size() * 2 + 100) compact();
    }

    private void compact() {
        File tmp = new File(file.getPath() + ".tmp");
        try (Writer w = new OutputStreamWriter(new FileOutputStream(tmp), StandardCharsets.UTF_8)) {
            for (Map.Entry<String, long[]> e : map.entrySet())
                w.write(e.getKey() + " " + e.getValue()[0] + " " + e.getValue()[1] + "\n");
        } catch (IOException e) {
            tmp.delete();
            return;
        }
        if (!tmp.renameTo(file)) tmp.delete();
    }
}
