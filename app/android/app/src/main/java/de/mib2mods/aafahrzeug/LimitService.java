package de.mib2mods.aafahrzeug;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Speed limit for the VW cluster (hmi-ext aacar {limapp}): phone GPS +
 * OpenStreetMap maxspeed (Overpass API, ways within 1.2 km cached, reloaded
 * after 700 m; last sign held 60 s over OSM gaps). Every 5 s the current value goes to the radio, first through
 * the wireless-AA dongle (DongleLink: "limit=80 osm" inside the Android Auto
 * stream, radio side AndroidAuto RC42 link=1), and if that way is not open
 * directly to aaappd (GET /s?limit=80+osm over a shared network). Both end in
 * /ramdisk/sdmods/aaapp/limit.txt. Without a value the dongle way sends
 * "limit=-- osm" (the cluster then shows no app limit, the tunnel state stays
 * visible); the direct way sends nothing and the file gets stale by itself.
 *
 * Runs as a foreground service (type location) while Android Auto shows the
 * app session, so it keeps working when the driver switches to Maps.
 * Data © OpenStreetMap contributors, ODbL.
 */
public final class LimitService extends Service implements LocationListener {
    /**
     * Overpass servers, tried in turn: overpass-api.de is often overloaded in the
     * morning (HTTP 429/504 or a 25 s read timeout, test 03.12. "keine OSM-Daten"),
     * then the next mirror answers. The last working one is tried first next time.
     */
    static final String[] OVERPASS = {
        "https://overpass-api.de/api/interpreter",
        "https://overpass.private.coffee/api/interpreter",
        "https://overpass.kumi.systems/api/interpreter",
        "https://maps.mail.ru/osm/tools/overpass/api/interpreter",
    };
    static volatile int server = 0;
    /** Last error of a load, shown instead of "keine OSM-Daten" until a load succeeds. */
    volatile String lastErr = null;
    static final String CHANNEL = "limit";
    static final int RADIUS = 1200, RELOAD = 700; // m: load 1.2 km around, reload 500 m before the edge
    static final long HOLD_MS = 60_000;             // keep the last sign this long when OSM gives nothing

    public static volatile String status = "aus";
    public static volatile String current; // "80", "frei" or null
    private static volatile boolean running;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService net = Executors.newSingleThreadExecutor();
    private final ExecutorService radio = Executors.newSingleThreadExecutor();
    private volatile List<OsmLimit.Way> ways = Collections.emptyList();
    private volatile List<OsmLimit.Area> areas = Collections.emptyList();
    private volatile double cLat = 999, cLon = 999;
    private volatile long cTime, failUntil;
    private volatile boolean loading;
    private volatile Location last;
    private String requested = "-";
    static volatile String source = "-";
    static volatile String way = "-";   // how the last value reached the radio
    /** Debug page: no OSM value is sent before this time (ms), so a manual limit stays visible. */
    static volatile long pauseUntil;
    private String pending;
    private int idleTicks;
    private String lastLogged = "";
    private int pendingCount;
    private long validAt;     // last time a real limit was seen

    public static boolean enabled(Context c) {
        return de.mib2mods.aafahrzeug.core.Prefs.getLimitOn();
    }

    public static boolean permitted(Context c) {
        return c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    /** Called when the car session is visible (app counts as foreground then). */
    public static void start(Context c) {
        if (running || !enabled(c)) return;
        if (!permitted(c)) {
            status = "Standort-Berechtigung fehlt (App am Handy einmal oeffnen)";
            return;
        }
        try {
            c.startForegroundService(new Intent(c, LimitService.class));
        } catch (Exception e) {
            status = "Start nicht erlaubt: " + e.getClass().getSimpleName();
        }
    }

    public static void stop(Context c) {
        c.stopService(new Intent(c, LimitService.class));
    }

    /** Short text for the screens. */
    public static String describe() {
        return (current == null ? "--" : current.equals("frei") ? "frei" : current + " km/h") + " (" + status
            + (running ? ", Quelle " + source + ", Weg " + way : "") + ")";
    }

    /** Tempolimit auch ins DataHub (Dashboard-Instrument "limit"). */
    private static void publishLimit() {
        String v = current;
        if (v == null) de.mib2mods.aafahrzeug.data.DataHub.INSTANCE.put("limit", "--");
        else if (v.equals("frei")) de.mib2mods.aafahrzeug.data.DataHub.INSTANCE.put("limit", "frei");
        else de.mib2mods.aafahrzeug.data.DataHub.INSTANCE.put("limit", v);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        appCtx = getApplicationContext();
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Tempolimit", NotificationManager.IMPORTANCE_LOW));
        Notification n = new Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_speed)
            .setContentTitle("Tempolimit fuers Kombi").setContentText("GPS + OpenStreetMap, solange Android Auto laeuft")
            .setOngoing(true).build();
        // Android 14+: Typ "location" nur, wenn die App gerade Standort darf (sichtbar oder
        // "Immer erlauben"). Beim Start aus dem Hintergrund (VZE automatisch, Bluetooth)
        // wirft startForeground sonst SecurityException -> App-Absturz (05.12. 14:38).
        // Ersatz: Typ dataSync; GPS kommt dann nur mit "Standort immer erlauben".
        boolean locType = true;
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
            } catch (RuntimeException e) {
                locType = false;
                de.mib2mods.aafahrzeug.core.AppLog.log("Tempolimit: Standort-Dienst verweigert (" + e.getClass().getSimpleName()
                    + ") – starte ohne Standort-Typ; fuer GPS im Hintergrund Standort \"Immer erlauben\"");
                try {
                    startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
                } catch (RuntimeException e2) {
                    de.mib2mods.aafahrzeug.core.AppLog.log("Tempolimit: Start nicht moeglich (" + e2.getClass().getSimpleName() + ")");
                    status = "Start im Hintergrund nicht erlaubt";
                    stopSelf();
                    return;
                }
            }
        } else startForeground(1, n);
        running = true;
        status = "warte auf GPS";
        try {
            LocationManager lm = getSystemService(LocationManager.class);
            // Fused provider = what Android itself delivers (follows Android Auto's choice
            // of car or phone GPS if AA feeds the car position into Android); GPS as fallback.
            requested = Build.VERSION.SDK_INT >= 31 && lm.hasProvider(LocationManager.FUSED_PROVIDER)
                ? LocationManager.FUSED_PROVIDER : LocationManager.GPS_PROVIDER;
            if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                lm.requestLocationUpdates(requested, 1000, 0, this, Looper.getMainLooper());
                GpsLog.note(this, "START angefragt=" + requested);
            } else status = "Standort-Berechtigung fehlt";
        } catch (SecurityException e) {
            status = "Standort-Berechtigung fehlt";
        }
        main.postDelayed(tick, 5000);
    }

    @Override
    public void onDestroy() {
        running = false;
        main.removeCallbacks(tick);
        try {
            getSystemService(LocationManager.class).removeUpdates(this);
        } catch (Exception ignored) {
        }
        net.shutdownNow();
        radio.shutdownNow();
        current = null;
        status = "aus";
        GpsLog.note(this, "STOP");
        super.onDestroy();
    }

    @Override
    public int onStartCommand(Intent i, int flags, int id) {
        return START_NOT_STICKY;
    }

    @Override
    public IBinder onBind(Intent i) {
        return null;
    }

    @Override
    public void onLocationChanged(Location l) {
        last = l;
        source = GpsLog.source(l);
        GpsLog.write(this, requested, l);
        de.mib2mods.aafahrzeug.data.PhoneSensors.publish(l);
        if (needReload(l)) load(l.getLatitude(), l.getLongitude());
        evaluate(l);
    }

    @Override
    public void onStatusChanged(String p, int s, Bundle b) {
    }

    @Override
    public void onProviderEnabled(String p) {
    }

    @Override
    public void onProviderDisabled(String p) {
        status = "GPS aus";
    }

    private boolean needReload(Location l) {
        if (loading || System.currentTimeMillis() < failUntil) return false;
        float[] d = new float[1];
        Location.distanceBetween(cLat, cLon, l.getLatitude(), l.getLongitude(), d);
        return cLat > 900 || d[0] > RELOAD || System.currentTimeMillis() - cTime > 10 * 60_000;
    }

    /** Current limit from the cached ways; a new value must be seen twice (1 s apart) before it is used. */
    private void evaluate(Location l) {
        OsmLimit.Match m = OsmLimit.match(ways, areas, l.getLatitude(), l.getLongitude(),
            l.hasBearing() ? l.getBearing() : -1, l.hasSpeed() ? l.getSpeed() : 0);
        String v = m == null ? null : OsmLimit.text(m.limit);
        if (m == null) status = ways.isEmpty() ? (loading ? "lade OSM" : lastErr != null ? lastErr : "keine Strassen im Umkreis (OSM leer)") : "keine Strasse in der Naehe";
        else if (v == null) status = "Strasse ohne maxspeed (" + m.way.highway + ")";
        else status = "OSM " + m.way.highway + (m.implied ? " (implizit)" : "") + ", " + Math.round(m.dist) + " m";
        long now = System.currentTimeMillis();
        if (v != null) validAt = now;
        else if (current != null && now - validAt < HOLD_MS) {
            // OSM gap (server down, way without tag, between ways): keep the last sign for a while
            status += " - halte " + current + " noch " + (HOLD_MS - (now - validAt)) / 1000 + " s";
            pendingCount = 0;
            return;
        }
        if (v == null ? current == null : v.equals(current)) {
            pendingCount = 0;
            return;
        }
        if (v == null ? pending == null : v.equals(pending)) pendingCount++;
        else {
            pending = v;
            pendingCount = 1;
        }
        if (pendingCount >= 2) {
            current = v;
            publishLimit();
            pendingCount = 0;
        }
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            Location l = last;
            if (l != null && System.currentTimeMillis() - l.getTime() > 10_000) {
                current = null; // GPS too old
                status = "GPS veraltet";
            }
            final String v = current;
            String st = "Tempolimit " + (v == null ? "--" : v) + ": " + status;
            String key = st.replaceAll(", \\d+ m$", "");   // distance changes every tick
            if (!key.equals(lastLogged)) {
                lastLogged = key;
                de.mib2mods.aafahrzeug.core.AppLog.log(st);
            }
            final de.mib2mods.aafahrzeug.link.DongleLink dongle = de.mib2mods.aafahrzeug.link.DongleLink.get(LimitService.this);
            if (System.currentTimeMillis() < pauseUntil) {
                way = "pausiert (Debug-Seite)";
                main.postDelayed(this, 5000);
                return;
            }
            radio.execute(() -> {
                if (!de.mib2mods.aafahrzeug.link.LinkManager.INSTANCE.getAaConnected()) way = "keiner (Android Auto nicht verbunden)";
                else if (dongle.send("limit=" + (v == null ? "--" : v) + " osm")) way = "Dongle";
                else way = "keiner (" + dongle.status() + ")";
                if (way.startsWith("keiner")) {
                    if (++idleTicks > 180) {        // 15 min (5 s ticks) without any way to the radio
                        status = "aus (15 min kein Radio erreichbar)";
                        main.post(() -> stopSelf());
                    }
                } else idleTicks = 0;
            });
            main.postDelayed(this, 5000);
        }
    };

    private void load(final double lat, final double lon) {
        loading = true;
        net.execute(() -> {
            try {
                List<OsmLimit.Area> a = new ArrayList<>();
                List<OsmLimit.Way> w = fetchAny(lat, lon, a);
                ways = w;
                areas = a;
                lastErr = null;
                cLat = lat;
                cLon = lon;
                cTime = System.currentTimeMillis();
            } catch (Exception e) {
                failUntil = System.currentTimeMillis() + 30_000;
                lastErr = "OSM nicht erreichbar (" + e.getMessage() + ")";
                status = lastErr;
            } finally {
                loading = false;
            }
        });
    }

    public static android.content.Context appCtx;

    /**
     * While wireless Android Auto runs, the phone's WLAN is the dongle's access
     * point without internet. Overpass therefore goes explicitly over a network
     * with validated internet (normally mobile data), else the default one.
     */
    static java.net.URLConnection open(URL u) throws java.io.IOException {
        android.net.ConnectivityManager cm = appCtx == null ? null
            : (android.net.ConnectivityManager) appCtx.getSystemService(android.content.Context.CONNECTIVITY_SERVICE);
        if (cm != null) {
            for (android.net.Network n : cm.getAllNetworks()) {
                android.net.NetworkCapabilities nc = cm.getNetworkCapabilities(n);
                if (nc != null && nc.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                    && nc.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    && !nc.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)) return n.openConnection(u);
            }
        }
        return u.openConnection();
    }

    /** Tries every Overpass server once, starting with the last one that worked. */
    static List<OsmLimit.Way> fetchAny(double lat, double lon, List<OsmLimit.Area> areas) throws Exception {
        StringBuilder errs = new StringBuilder();
        for (int i = 0; i < OVERPASS.length; i++) {
            int k = (server + i) % OVERPASS.length;
            long t0 = System.currentTimeMillis();
            try {
                List<OsmLimit.Way> w;
                try {
                    { areas.clear(); w = fetch(OVERPASS[k], lat, lon, areas); }
                } catch (java.io.IOException se) {
                    // Bindung ans Mobilfunknetz verweigert -> sofort ohne Bindung wiederholen
                    if (!de.mib2mods.aafahrzeug.core.Net.bindFailed(se)) throw se;
                    { areas.clear(); w = fetch(OVERPASS[k], lat, lon, areas); }
                }
                if (k != server) de.mib2mods.aafahrzeug.core.AppLog.log("OSM: Server " + host(OVERPASS[k]) + " antwortet (" + w.size() + " Strassen, " + (System.currentTimeMillis() - t0) + " ms)");
                server = k;
                return w;
            } catch (Exception e) {
                String m = host(OVERPASS[k]) + ": " + e.getClass().getSimpleName() + (e.getMessage() == null ? "" : " " + e.getMessage())
                    + " nach " + (System.currentTimeMillis() - t0) + " ms";
                de.mib2mods.aafahrzeug.core.AppLog.log("OSM-Fehler " + m);
                if (errs.length() > 0) errs.append("; ");
                errs.append(m);
            }
        }
        throw new java.io.IOException(de.mib2mods.aafahrzeug.core.Net.INSTANCE.internet() == null
            ? "kein Mobilfunk-Internet: " + errs : errs.toString());
    }

    static String host(String url) {
        try {
            return new URL(url).getHost();
        } catch (Exception e) {
            return url;
        }
    }

    static List<OsmLimit.Way> fetch(String overpass, double lat, double lon, List<OsmLimit.Area> areas) throws Exception {
        String around = "(around:" + RADIUS + "," + lat + "," + lon + ")";
        String q = "[out:json][timeout:20];(way" + around + "[highway~\"^(motorway|motorway_link|trunk|trunk_link|primary|primary_link|secondary|secondary_link|tertiary|tertiary_link|unclassified|residential|living_street|road)$\"];"
            + "way" + around + "[landuse~\"^(residential|commercial|industrial|retail)$\"];);out tags geom;";
        HttpURLConnection c = de.mib2mods.aafahrzeug.core.Net.open(overpass);
        c.setConnectTimeout(8000);
        c.setReadTimeout(22000);
        c.setDoOutput(true);
        c.setRequestProperty("User-Agent", "AppConnectPlus/" + BuildConfig.VERSION_NAME + " (Android Auto car app)");
        c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
        try (OutputStream o = c.getOutputStream()) {
            o.write(("data=" + URLEncoder.encode(q, "UTF-8")).getBytes("UTF-8"));
        }
        if (c.getResponseCode() != 200) throw new java.io.IOException("HTTP " + c.getResponseCode());
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        try (InputStream in = c.getInputStream()) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
        }
        String body = b.toString("UTF-8");
        if (!body.trim().startsWith("{")) {
            // some servers answer 200 with an XML/HTML error page (rate limit, runtime error)
            String head = body.replaceAll("<[^>]*>", " ").replaceAll("\\s+", " ").trim();
            throw new java.io.IOException("keine JSON-Antwort: " + (head.length() > 120 ? head.substring(0, 120) : head));
        }
        JSONArray el = new JSONObject(body).getJSONArray("elements");
        List<OsmLimit.Way> r = new ArrayList<>();
        for (int i = 0; i < el.length(); i++) {
            JSONObject e = el.getJSONObject(i);
            JSONArray g = e.optJSONArray("geometry");
            JSONObject t = e.optJSONObject("tags");
            if (g == null || t == null || g.length() < 2) continue;
            double[] la = new double[g.length()], lo = new double[g.length()];
            for (int k = 0; k < g.length(); k++) {
                la[k] = g.getJSONObject(k).getDouble("lat");
                lo[k] = g.getJSONObject(k).getDouble("lon");
            }
            if (!t.has("highway")) {           // landuse polygon = built-up area
                if (g.length() >= 4) areas.add(new OsmLimit.Area(la, lo));
                continue;
            }
            r.add(new OsmLimit.Way(e.optLong("id"), la, lo, t.optString("highway", null), t.optString("maxspeed", null),
                t.optString("maxspeed:forward", null), t.optString("maxspeed:backward", null), t.optString("oneway", null),
                t.optString("maxspeed:type", t.optString("zone:maxspeed", t.optString("source:maxspeed", null)))));
        }
        return r;
    }
}
