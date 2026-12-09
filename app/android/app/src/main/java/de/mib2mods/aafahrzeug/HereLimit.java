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
public final class HereLimit {
    public static volatile String status = "aus (kein Schluessel)";
    public static volatile String tileStatus = "";
    /** Persistent cache of single-request results (set by LimitService); null = memory only. */
    static volatile HereCellCache cache;
    static volatile int cacheHits, requests;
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

    /** Key set and HERE not suspended after a key/quota error (then OSM is used, see HereGate). */
    static boolean usable() {
        return HereGate.usable(enabled(), System.currentTimeMillis());
    }

    static double dist(double a, double b, double c, double d) {
        double kx = Math.cos(Math.toRadians(a)) * 111320.0, ky = 110540.0;
        double dx = (d - b) * kx, dy = (c - a) * ky;
        return Math.sqrt(dx * dx + dy * dy);
    }

    /** Current HERE limit near the position (null = none/too old); starts a refresh on the executor if due. */
    static Integer get(double lat, double lon, double bearing, java.util.concurrent.ExecutorService ex) {
        return get(lat, lon, bearing, 0, ex);
    }

    /** Cell size in metres for storing results now (setting, larger at motorway speed). */
    static int cellFactor(double speedMs) {
        de.mib2mods.aafahrzeug.core.Prefs p = de.mib2mods.aafahrzeug.core.Prefs.INSTANCE;
        return HereCellCache.effective(HereCellCache.sizeMeters(p.getHereCellM()), p.getHereCellAuto(), speedMs);
    }

    static Integer get(double lat, double lon, double bearing, double speedMs, java.util.concurrent.ExecutorService ex) {
        long now = System.currentTimeMillis();
        if (!enabled()) {
            status = "aus (kein Schluessel)";
            return null;
        }
        if (!usable()) return null;
        HereCellCache cc = cache;
        HereCellCache.extra = HereCellCache.sizeMeters(de.mib2mods.aafahrzeug.core.Prefs.INSTANCE.getHereCellM());
        Integer cached = cc == null ? null : cc.get(lat, lon, bearing, now);
        if (cached != null) {   // road driven before: no HERE transaction
            cacheHits++;
            value = cached == HereCellCache.NONE ? null : cached;
            vLat = lat;
            vLon = lon;
            vTime = now;
            qLat = lat;
            qLon = lon;
            qTime = now;
            status = (value == null ? "kein Tempolimit" : OsmLimit.text(value)) + " aus Cache (" + cacheHits + " Treffer, " + requests + " Abfragen)";
            return value;
        }
        if (!busy && now >= failUntil && (dist(lat, lon, qLat, qLon) > 120 || now - qTime > 20_000)) {
            busy = true;
            qLat = lat;
            qLon = lon;
            qTime = now;
            try {
                final int cf = cellFactor(speedMs);
                ex.execute(() -> fetch(lat, lon, bearing, cf));
            } catch (Exception e) {
                busy = false;
            }
        }
        if (value != null && dist(lat, lon, vLat, vLon) < 250 && now - vTime < 90_000) return value;
        return null;
    }

    private static void fetch(double lat, double lon, double bearing) {
        fetch(lat, lon, bearing, 1);
    }

    private static void fetch(double lat, double lon, double bearing, int cellFactor) {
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
                HereGate.error(status, System.currentTimeMillis());
                de.mib2mods.aafahrzeug.core.AppLog.log("HERE: " + status + (HereGate.fatal(status) ? " - HERE 10 min aus, OSM aktiv" : ""));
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
            requests++;
            HereCellCache cc = cache;
            if (cc != null) cc.put(lat, lon, bearing, v == null ? HereCellCache.NONE : v, System.currentTimeMillis(), cellFactor);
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
            de.mib2mods.aafahrzeug.core.AppLog.log("HERE: " + e.getClass().getSimpleName() + " " + scrub(String.valueOf(e.getMessage())));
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

    /** Removes the API key from a text before it is shown or logged. */
    static String scrub(String m) {
        String key = de.mib2mods.aafahrzeug.core.Prefs.INSTANCE.getHereKey();
        return key.isEmpty() || m == null ? m : m.replace(key, "***");
    }

    /**
     * One tile of the Map Attributes API v8: layers SPEED_LIMITS_FCn + ROAD_GEOM_FCn
     * (key "fc_tileId", see HereTiles). Throws with a readable message on HTTP errors.
     */
    static String fetchTile(String key) throws Exception {
        int fc = HereTiles.fc(key);
        String url = "https://smap.hereapi.com/v8/maps/attributes?in=tile:" + HereTiles.id(key)
            + "&layers=SPEED_LIMITS_FC" + fc + ",ROAD_GEOM_FC" + fc
            + "&apiKey=" + java.net.URLEncoder.encode(de.mib2mods.aafahrzeug.core.Prefs.INSTANCE.getHereKey(), "UTF-8");
        HttpURLConnection c = de.mib2mods.aafahrzeug.core.Net.open(url);
        c.setConnectTimeout(8000);
        c.setReadTimeout(20000);
        c.setRequestProperty("User-Agent", "AppConnectPlus/" + BuildConfig.VERSION_NAME);
        c.setRequestProperty("Accept-Encoding", "gzip");
        int code = c.getResponseCode();
        if (code != 200) {
            String m = code == 401 || code == 403 ? "Schluessel abgelehnt oder Map Attributes API nicht freigeschaltet (HTTP " + code + ")"
                : code == 429 ? "Kontingent/Rate erreicht (HTTP 429)" : "HTTP " + code;
            throw new java.io.IOException(m);
        }
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        InputStream raw = c.getInputStream();
        try (InputStream in = "gzip".equalsIgnoreCase(c.getContentEncoding()) ? new java.util.zip.GZIPInputStream(raw) : raw) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
        }
        String body = b.toString("UTF-8");
        java.util.List<OsmLimit.Way> test = new java.util.ArrayList<>();
        parseTile(body, fc, test);   // fail here (and back off) instead of caching a body we cannot read
        tileStatus = "Kachel " + key + ": " + test.size() + " Strassen";
        return body;
    }

    /**
     * Map Attributes answer: {"Tiles":[{"Rows":[{...}, ...]}, ...]}, one entry per layer.
     * Rows of both layers are joined by LINK_ID: SPEED_LIMITS has FROM_REF_SPEED_LIMIT /
     * TO_REF_SPEED_LIMIT / UNIT, ROAD_GEOM has LAT / LON (delta-encoded 1e-5 deg).
     * Links without speed-limit row are skipped (they would only add unknown roads).
     */
    static void parseTile(String body, int fc, java.util.List<OsmLimit.Way> ways) throws Exception {
        JSONObject root = new JSONObject(body);
        JSONArray tiles = root.optJSONArray("Tiles");
        if (tiles == null) tiles = root.optJSONArray("tiles");
        if (tiles == null) throw new Exception("unerwartete Antwort: " + (body.length() > 200 ? body.substring(0, 200) : body));
        java.util.Map<String, JSONObject> geom = new java.util.HashMap<>(), speed = new java.util.HashMap<>();
        for (int i = 0; i < tiles.length(); i++) {
            JSONObject t = tiles.getJSONObject(i);
            JSONArray rows = t.optJSONArray("Rows");
            if (rows == null) rows = t.optJSONArray("rows");
            if (rows == null) continue;
            for (int j = 0; j < rows.length(); j++) {
                JSONObject r = rows.getJSONObject(j);
                String id = r.optString("LINK_ID", "");
                if (id.isEmpty()) continue;
                if (r.has("LAT") && r.has("LON")) geom.put(id, r);
                if (r.has("FROM_REF_SPEED_LIMIT") || r.has("TO_REF_SPEED_LIMIT")) speed.put(id, r);
            }
        }
        for (java.util.Map.Entry<String, JSONObject> e : speed.entrySet()) {
            JSONObject g = geom.get(e.getKey());
            if (g == null) continue;
            JSONObject s = e.getValue();
            long id;
            try {
                id = Long.parseLong(e.getKey().trim());
            } catch (NumberFormatException ex) {
                continue;
            }
            OsmLimit.Way w = HereTiles.way(id, g.optString("LAT", ""), g.optString("LON", ""),
                s.optString("FROM_REF_SPEED_LIMIT", ""), s.optString("TO_REF_SPEED_LIMIT", ""), s.optString("UNIT", "K"), fc);
            if (w != null) ways.add(w);
        }
    }

    /**
     * "HERE testen" (Tools > Tempolimit-Schild): one request of each kind at the last known position, without
     * driving and without the speed-limit service: reverse geocoding, one FC5 tile, account usage.
     * Results go to status / tileStatus / HereUsage.status, errors without secrets.
     */
    public static void selfTest(android.content.Context c) {
        if (!enabled()) {
            status = "aus (kein Schluessel)";
            return;
        }
        status = "Test laeuft ...";
        tileStatus = "";
        Thread t = new Thread(() -> {
            android.location.Location l = CachePreload.lastLocation(c.getApplicationContext());
            if (l == null) {
                status = "Test: keine Position bekannt (Standort einschalten, kurz Maps oeffnen)";
                return;
            }
            failUntil = 0;
            fetch(l.getLatitude(), l.getLongitude(), -1);
            status = "Test Einzelabfrage: " + status;
            if (HereTiles.ENABLED) {
                String k = HereTiles.key(5, l.getLatitude(), l.getLongitude());
                try {
                    fetchTile(k);
                    tileStatus = "Test " + tileStatus;
                } catch (Exception e) {
                    tileStatus = "Test Kachel: " + scrub(String.valueOf(e.getMessage()));
                }
            }
            de.mib2mods.aafahrzeug.core.AppLog.log("HERE-Test: " + status + " | " + tileStatus);
            HereUsage.maybeRefresh(Runnable::run, true);
        }, "here-test");
        t.setDaemon(true);
        t.start();
    }
}
