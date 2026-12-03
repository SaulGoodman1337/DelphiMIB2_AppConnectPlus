package aanav;

import java.io.File;
import java.io.RandomAccessFile;

/**
 * Vehicle speed from the GPS trace that the AndroidAuto RC writes anyway
 * (<card>/mods/log/gps.log, one "L ... kmh10=<0.1 km/h> ..." line per fix, 1 Hz).
 * The DSI speed is not accessible on this car (aacar: always 0), so this is the
 * only speed the HMI has. Tail-reads new bytes only; pure Java 1.4.
 */
final class GpsSpeed {
    static final long STALE_MS = 3000;

    private long offset = -1;
    private final StringBuffer partial = new StringBuffer();
    private int kmh10 = -1;
    private long at;

    /** Speed in m/s, or -1 when unknown or older than STALE_MS. */
    double metersPerSecond(long now) {
        if (kmh10 < 0 || now - at > STALE_MS) return -1;
        return kmh10 / 36.0;
    }

    /** Reads new lines of path; now = local clock for the freshness of the value. */
    void poll(String path, long now) {
        if (path == null) return;
        RandomAccessFile f = null;
        try {
            File file = new File(path);
            if (!file.exists()) return;
            f = new RandomAccessFile(file, "r");
            long len = f.length();
            if (offset < 0 || len < offset) {
                offset = len > 4096 ? len - 4096 : 0;
                partial.setLength(0);
            }
            if (len == offset) return;
            f.seek(offset);
            int n = (int) Math.min(len - offset, 65536);
            byte[] b = new byte[n];
            f.readFully(b);
            offset += n;
            String chunk = new String(b, "ISO-8859-1");
            int i = 0;
            for (;;) {
                int j = chunk.indexOf('\n', i);
                if (j < 0) {
                    partial.append(chunk.substring(i));
                    break;
                }
                partial.append(chunk.substring(i, j));
                feed(partial.toString(), now);
                partial.setLength(0);
                i = j + 1;
            }
        } catch (Throwable e) {
        } finally {
            try { if (f != null) f.close(); } catch (Throwable e) { }
        }
    }

    /** One gps.log line; host tests call this directly. */
    void feed(String line, long now) {
        int k = line.indexOf(" L ");
        if (k < 0) return;
        int p = line.indexOf("kmh10=", k);
        if (p < 0) return;
        p += 6;
        int e = p;
        while (e < line.length() && line.charAt(e) >= '0' && line.charAt(e) <= '9') e++;
        if (e == p) return;
        kmh10 = Guidance.toInt(line.substring(p, e), -1);
        at = now;
    }

    /**
     * Distance shown between two AA updates: base minus the way driven since the update
     * (speed * (age + lead)), never below 0, at most 6 s of driving, rounded down to
     * 10 m below 1 km and to 100 m above (like AA itself).
     */
    static int predict(int base, long ageMs, double mps, int leadMs) {
        if (base <= 0 || mps <= 0.5) return base;
        long t = Math.min(ageMs + leadMs, 6000);
        int m = base - (int) (mps * t / 1000.0);
        if (m < 0) m = 0;
        int step = base >= 1000 ? 100 : 10;
        m = (m / step) * step;
        return m > base ? base : m;
    }
}
