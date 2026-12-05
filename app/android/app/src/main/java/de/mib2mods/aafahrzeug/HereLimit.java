package de.mib2mods.aafahrzeug;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Speed limit from HERE (Geocoding &amp; Search v7, reverse geocoding with
 * showNavAttributes=speedLimits). HERE map data is the professional source
 * (also behind the VW navigation); OSM stays the fallback (LimitService).
 *
 * Request budget: one call only after 120 m movement or 20 s, result kept for
 * 250 m / 90 s, so about 1 call per 10-20 s while driving. The API key is read
 * from Prefs.hereKey (entered in the app, stored only on the phone) and never
 * written to the log.
 */
final class HereLimit {
    static volatile String status = "aus (kein Schluessel)";
    private static volatile Integer value;        // km/h, OsmLimit.FREE, or null
    private static volatile double vLat = 999, vLon = 999, qLat = 999, qLon = 999;
    private static volatile long vTime, qTime, failUntil;
    private static volatile boolean busy;
    private static int fails;

    private HereLimit() {
    }

    static boolean enabled() {
        return !de.mib2mods.aafahrzeug.core.Prefs.INSTANCE.getHereKey().isEmpty();
    }

    static double dist(double a, double b, double c, double d) {
        double kx = Math.cos(Math.toRadians(a)) * 111320.0, ky = 110540.0;
        double dx = (d - b) * kx, dy = (c - a) * ky;
        return Math.sqrt(dx * dx + dy * dy);
    }

    /** Current HERE limit near the position (null = none/too old); starts a refresh on the executor if due. */
    static Integer get(double lat, double lon, double bearing, java.util.concurrent.ExecutorService ex) {
        long now = System.currentTimeMillis();
        if (!enabled()) {
            status = "aus (kein Schluessel)";
            return null;
        }
        if (!busy && now >= failUntil && (dist(lat, lon, qLat, qLon) > 120 || now - qTime > 20_000)) {
            busy = true;
            qLat = lat;
            qLon = lon;
            qTime = now;
            try {
                ex.execute(() -> fetch(lat, lon, bearing));
            } catch (Exception e) {
                busy = false;
            }
        }
        if (value != null && dist(lat, lon, vLat, vLon) < 250 && now - vTime < 90_000) return value;
        return null;
    }

    private static void fetch(double lat, double lon, double bearing) {
        long t0 = System.currentTimeMillis();
        try {
            String url = String.format(Locale.ROOT,
                "https://revgeocode.search.hereapi.com/v1/revgeocode?at=%.6f,%.6f&types=street&limit=1&showNavAttributes=speedLimits&lang=de-DE&apiKey=",
                lat, lon) + java.net.URLEncoder.encode(de.mib2mods.aafahrzeug.core.Prefs.INSTANCE.getHereKey(), "UTF-8");
            HttpURLConnection c = de.mib2mods.aafahrzeug.core.Net.open(url);
            c.setConnectTimeout(8000);
            c.setReadTimeout(10000);
            c.setRequestProperty("User-Agent", "AppConnectPlus/" + BuildConfig.VERSION_NAME);
            int code = c.getResponseCode();
            if (code != 200) {
                fails++;
                failUntil = System.currentTimeMillis() + Math.min(600_000L, 15_000L << Math.min(fails - 1, 5));
                status = code == 401 || code == 403 ? "Schluessel abgelehnt (HTTP " + code + ")"
                    : code == 429 ? "Kontingent/Rate erreicht (HTTP 429)" : "HTTP " + code;
                de.mib2mods.aafahrzeug.core.AppLog.log("HERE: " + status);
                return;
            }
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            try (InputStream in = c.getInputStream()) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
            }
            String body = b.toString("UTF-8");
            Integer v = parse(body, bearing);
            fails = 0;
            value = v;
            vLat = lat;
            vLon = lon;
            vTime = System.currentTimeMillis();
            String street = street(body);
            status = (v == null ? "kein Tempolimit" : OsmLimit.text(v)) + (street.isEmpty() ? "" : " (" + street + ")")
                + ", " + (System.currentTimeMillis() - t0) + " ms";
            if (v == null && !body.contains("speedLimits"))
                de.mib2mods.aafahrzeug.core.AppLog.log("HERE: Antwort ohne speedLimits: " + (body.length() > 300 ? body.substring(0, 300) : body));
        } catch (Exception e) {
            fails++;
            failUntil = System.currentTimeMillis() + Math.min(600_000L, 15_000L << Math.min(fails - 1, 5));
            status = "Fehler " + e.getClass().getSimpleName();
            String key = de.mib2mods.aafahrzeug.core.Prefs.INSTANCE.getHereKey();
            String m = String.valueOf(e.getMessage());
            if (!key.isEmpty()) m = m.replace(key, "***");   // never log the key
            de.mib2mods.aafahrzeug.core.AppLog.log("HERE: " + e.getClass().getSimpleName() + " " + m);
        } finally {
            busy = false;
        }
    }

    /**
     * items[0].navigationAttributes.speedLimits[]: {maxSpeed, speedUnit "kph"/"mph", direction}.
     * With several entries the one whose direction (compass letter) fits the heading wins, else the first.
     */
    static Integer parse(String body, double bearing) throws Exception {
        JSONArray items = new JSONObject(body).optJSONArray("items");
        if (items == null || items.length() == 0) return null;
        JSONObject nav = items.getJSONObject(0).optJSONObject("navigationAttributes");
        JSONArray sl = nav == null ? null : nav.optJSONArray("speedLimits");
        if (sl == null || sl.length() == 0) return null;
        JSONObject best = sl.getJSONObject(0);
        if (bearing >= 0 && sl.length() > 1) {
            String want = compass(bearing);
            for (int i = 0; i < sl.length(); i++) {
                String d = sl.getJSONObject(i).optString("direction", "");
                if (!d.isEmpty() && ("," + want + ",").contains("," + d.toUpperCase(Locale.ROOT) + ",")) {
                    best = sl.getJSONObject(i);
                    break;
                }
            }
        }
        if (!best.has("maxSpeed")) return null;
        double v = best.optDouble("maxSpeed", -1);
        if (v <= 0) return v == 0 ? OsmLimit.FREE : null;
        if ("mph".equalsIgnoreCase(best.optString("speedUnit", "kph"))) v *= 1.609344;
        int k = (int) Math.round(v);
        return k >= 5 && k <= 300 ? k : null;
    }

    /** Compass letters around the heading, e.g. 100 deg -> "E,SE,NE". */
    static String compass(double b) {
        String[] n = { "N", "NE", "E", "SE", "S", "SW", "W", "NW" };
        int i = (int) Math.round(((b % 360) + 360) % 360 / 45.0) % 8;
        return n[i] + "," + n[(i + 1) % 8] + "," + n[(i + 7) % 8];
    }

    static String street(String body) {
        try {
            JSONObject a = new JSONObject(body).getJSONArray("items").getJSONObject(0).optJSONObject("address");
            return a == null ? "" : a.optString("street", "");
        } catch (Exception e) {
            return "";
        }
    }
}
