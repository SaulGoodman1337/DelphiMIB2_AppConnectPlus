package de.mib2mods.aafahrzeug;

import android.content.Context;
import android.location.Location;
import android.os.Build;
import android.os.Bundle;
import java.io.File;
import java.io.FileWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Phone-side log of every position the app gets (handy-gps.log in the app's
 * files, also inside the log ZIP export): provider, accuracy, mock flag and
 * extras. Lets us check whether Android Auto feeds the car GPS into Android
 * (then fixes typically come as mock/"gps" with car-like accuracy) and when
 * the source switches between car and phone ("QUELLE" lines). Compare with
 * "tx=1" in the radio's gps.log (RC28-GPS v2).
 */
final class GpsLog {
    static final long MAX = 2 * 1024 * 1024;
    private static String lastKey;
    private static final SimpleDateFormat TS = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.GERMANY);

    static File file(Context c) {
        return new File(c.getFilesDir(), "handy-gps.log");
    }

    static boolean mock(Location l) {
        if (Build.VERSION.SDK_INT >= 31) return l.isMock();
        return l.isFromMockProvider();
    }

    /** Short description of the source, also shown on the screens. */
    static String source(Location l) {
        return l.getProvider() + (mock(l) ? " mock" : "") + " ±" + Math.round(l.getAccuracy()) + "m";
    }

    static synchronized void write(Context c, String requested, Location l) {
        StringBuilder s = new StringBuilder();
        String now = TS.format(new Date());
        String key = l.getProvider() + "|" + mock(l);
        if (!key.equals(lastKey)) {
            s.append(now).append(" QUELLE ").append(lastKey == null ? "-" : lastKey).append(" -> ").append(key)
                .append(" (angefragt ").append(requested).append(")\n");
            lastKey = key;
        }
        s.append(now).append(" fix t=").append(TS.format(new Date(l.getTime())))
            .append(" prov=").append(l.getProvider())
            .append(" mock=").append(mock(l) ? 1 : 0)
            .append(" acc=").append(l.hasAccuracy() ? Math.round(l.getAccuracy()) : -1)
            .append(" spd=").append(l.hasSpeed() ? String.format(Locale.ROOT, "%.1f", l.getSpeed()) : "-")
            .append(" brg=").append(l.hasBearing() ? Math.round(l.getBearing()) : -1)
            .append(" alt=").append(l.hasAltitude() ? Math.round(l.getAltitude()) : -1)
            .append(" lat=").append(String.format(Locale.ROOT, "%.5f", l.getLatitude()))
            .append(" lon=").append(String.format(Locale.ROOT, "%.5f", l.getLongitude()));
        Bundle e = l.getExtras();
        if (e != null && !e.isEmpty()) {
            s.append(" extras={");
            boolean first = true;
            for (String k : e.keySet()) {
                if (!first) s.append(',');
                first = false;
                Object v = e.get(k);
                s.append(k).append('=').append(v instanceof Number || v instanceof Boolean || v instanceof String ? v : (v == null ? "null" : v.getClass().getSimpleName()));
            }
            s.append('}');
        }
        s.append('\n');
        append(c, s.toString());
    }

    static synchronized void note(Context c, String text) {
        append(c, TS.format(new Date()) + " " + text + "\n");
    }

    private static void append(Context c, String text) {
        try {
            File f = file(c);
            if (f.length() > MAX) {
                File old = new File(c.getFilesDir(), "handy-gps.1.log");
                old.delete();
                f.renameTo(old);
            }
            try (FileWriter w = new FileWriter(f, true)) {
                w.write(text);
            }
        } catch (Exception ignored) {
        }
    }
}
