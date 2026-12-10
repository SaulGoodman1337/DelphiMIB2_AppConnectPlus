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
 * OpenStreetMap maxspeed (Overpass API, fixed tiles ~2 km kept on the phone = offline cache,
 * tiles ahead loaded early, 7 servers with backoff; last sign held 60 s over gaps). Every 5 s the current value goes to the radio, first through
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
        "https://lz4.overpass-api.de/api/interpreter",
        "https://z.overpass-api.de/api/interpreter",
        "https://overpass.private.coffee/api/interpreter",
        "https://overpass.kumi.systems/api/interpreter",
        "https://maps.mail.ru/osm/tools/overpass/api/interpreter",
        "https://overpass.openstreetmap.fr/api/interpreter",
    };
    static volatile int server = 0;
    /** Per server: consecutive failures and "skip until" (backoff 1, 2, 4 ... 15 min). */
    static final int[] srvFails = new int[OVERPASS.length];
    static final long[] srvSkip = new long[OVERPASS.length];
    /** Last error of a load, shown instead of "keine OSM-Daten" until a load succeeds. */
    volatile String lastErr = null;
    static final String CHANNEL = "limit";
    static final long HOLD_MS = 60_000;             // keep the last sign this long when OSM gives nothing

    public static volatile String status = "aus";
    public static volatile String current; // "80", "frei" or null
    private static volatile boolean running;

    /** Laeuft der Dienst gerade (fuer den Wachhund in VzeAutoService). */
    public static boolean isRunning() {
        return running;
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService net = Executors.newSingleThreadExecutor();
    private final ExecutorService net2 = Executors.newSingleThreadExecutor();   // HERE requests, independent of OSM tile loads
    private final ExecutorService radio = Executors.newSingleThreadExecutor();
    private volatile OsmTiles tiles;
    private volatile HereTiles hereTiles;
    private volatile boolean hereLoading;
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
        tiles = new OsmTiles(new java.io.File(getFilesDir(), "osm"), LimitService::parse);
        hereTiles = new HereTiles(new java.io.File(getFilesDir(), "here"), HereLimit::parseTile);
        CachePreload.applySettings();
        HereLimit.cache = new HereCellCache(new java.io.File(getFilesDir(), "here_cells.txt"));
        HereUsage.apply();   // monthly HERE usage from the account (stored), checked by HereGate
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
        net2.shutdownNow();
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
        OsmTiles t = tiles;
        if (t != null && !loading) {
            String k = t.nextMissing(l.getLatitude(), l.getLongitude(), l.hasBearing() ? l.getBearing() : -1,
                l.hasSpeed() ? l.getSpeed() : 0, System.currentTimeMillis());
            if (k != null) load(k);
        }
        if (HereLimit.enabled()) HereUsage.maybeRefresh(net2, false);
        HereTiles ht = hereTiles;
        if (HereTiles.ENABLED && ht != null && !hereLoading && HereGate.tilesUsable(HereLimit.enabled(), System.currentTimeMillis())) {
            String k = ht.nextMissing(l.getLatitude(), l.getLongitude(), l.hasBearing() ? l.getBearing() : -1,
                l.hasSpeed() ? l.getSpeed() : 0, System.currentTimeMillis());
            if (k != null) loadHere(ht, k);
        }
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

    /** Current limit from the cached ways; a new value must be seen twice (1 s apart) before it is used. */
    private void evaluate(Location l) {
        List<OsmLimit.Way> ways = new ArrayList<>();
        List<OsmLimit.Area> areas = new ArrayList<>();
        if (tiles != null) tiles.around(l.getLatitude(), l.getLongitude(), ways, areas);
        OsmLimit.Match m = OsmLimit.match(ways, areas, l.getLatitude(), l.getLongitude(),
            l.hasBearing() ? l.getBearing() : -1, l.hasSpeed() ? l.getSpeed() : 0);
        String v = m == null ? null : OsmLimit.text(m.limit);
        // HERE (professional map data) is the main source when a key is set; OSM fills gaps.
        // 1. HERE tiles (cached on the phone), 2. single HERE reverse-geocode request only where no
        // tile is loaded yet (saves quota), 3. OSM.
        Integer here = null;
        String hereSrc = null;
        HereTiles ht = hereTiles;
        if (ht != null && HereLimit.usable()) {
            List<OsmLimit.Way> hw = new ArrayList<>();
            if (HereTiles.ENABLED) ht.around(l.getLatitude(), l.getLongitude(), hw);
            OsmLimit.Match hm = OsmLimit.match(hw, l.getLatitude(), l.getLongitude(),
                l.hasBearing() ? l.getBearing() : -1, l.hasSpeed() ? l.getSpeed() : 0);
            if (hm != null && hm.limit != null && !hm.implied) {
                here = hm.limit;
                hereSrc = "HERE Kachel " + hm.way.highway.replace("here_", "").toUpperCase(java.util.Locale.ROOT) + ", " + Math.round(hm.dist) + " m";
            } else if (!HereTiles.ENABLED || !ht.covered(l.getLatitude(), l.getLongitude())) {
                here = HereLimit.get(l.getLatitude(), l.getLongitude(), l.hasBearing() ? l.getBearing() : -1, l.hasSpeed() ? l.getSpeed() : 0, net2);
                if (here != null) hereSrc = "HERE " + HereLimit.status;
            }
        }
        if (here != null) {
            v = OsmLimit.text(here);
            status = hereSrc;
        } else if (!HereGate.why(HereLimit.enabled(), System.currentTimeMillis()).isEmpty()) {
            status = HereGate.why(HereLimit.enabled(), System.currentTimeMillis())
                + (v != null ? ": OSM " + m.way.highway + (m.implied ? " (implizit)" : "") : "");
        } else if (m == null) status = ways.isEmpty() ? (loading ? "lade OSM" : lastErr != null ? lastErr : "keine Strassen im Umkreis (OSM leer)") : "keine Strasse in der Naehe";
        else if (lastErr != null && !loading && v != null) status = "OSM " + m.way.highway + " (aus Cache; " + lastErr.split(":")[0] + ")";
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
            if (l != null && GpsStale.stale(System.currentTimeMillis() - l.getTime(), l.hasSpeed(), l.getSpeed())) {
                current = null; // GPS too old (10 s while driving, 75 s standing: Fused gives only every 30 s then)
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

    /** Loads one tile: phone cache first (if younger than 30 days), else Overpass; old cache stays usable. */
    private void load(final String key) {
        loading = true;
        net.execute(() -> {
            OsmTiles t = tiles;
            try {
                long now = System.currentTimeMillis();
                OsmTiles.Tile c = t.loadDisk(key);
                if (c != null && now - c.fetchedAt < OsmTiles.MAX_AGE) return;
                if (c == null) status = "lade OSM";
                long t0 = now;
                String body = fetchAny(OsmTiles.bbox(key));
                t.put(key, body, System.currentTimeMillis());
                lastErr = null;
                de.mib2mods.aafahrzeug.core.AppLog.log("OSM: Kachel " + key + " geladen (" + (body.length() / 1024) + " kB, "
                    + (System.currentTimeMillis() - t0) + " ms, " + t.diskTiles() + " Kacheln im Handy-Speicher)");
            } catch (Exception e) {
                t.failed(key, System.currentTimeMillis());
                lastErr = e.getMessage();
                status = lastErr;
            } finally {
                loading = false;
            }
        });
    }

    /** Loads one HERE tile: phone cache first (if younger than 30 days), else the Map Attributes API. */
    private void loadHere(final HereTiles ht, final String key) {
        hereLoading = true;
        try {
            net2.execute(() -> {
                try {
                    long now = System.currentTimeMillis();
                    HereTiles.Tile c = ht.loadDisk(key);
                    if (c != null && now - c.fetchedAt < HereTiles.MAX_AGE) return;
                    String body = HereLimit.fetchTile(key);
                    ht.put(key, body, System.currentTimeMillis());
                    de.mib2mods.aafahrzeug.core.AppLog.log("HERE: Kachel " + key + " geladen (" + (body.length() / 1024) + " kB, "
                        + (System.currentTimeMillis() - now) + " ms, " + ht.diskTiles() + " Kacheln im Handy-Speicher)");
                } catch (Exception e) {
                    ht.failed(key, System.currentTimeMillis());
                    HereGate.tileError(String.valueOf(e.getMessage()), System.currentTimeMillis());
                    HereLimit.tileStatus = "Kachel " + key + ": " + HereLimit.scrub(String.valueOf(e.getMessage()));
                    de.mib2mods.aafahrzeug.core.AppLog.log("HERE: " + HereLimit.tileStatus);
                } finally {
                    hereLoading = false;
                }
            });
        } catch (Exception e) {
            hereLoading = false;
        }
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

    /**
     * Tries the Overpass servers, last working one first, servers in backoff last.
     * Returns the raw JSON answer for the bbox.
     */
    static String fetchAny(String bbox) throws Exception {
        StringBuilder errs = new StringBuilder();
        boolean serverAnswered = false;
        long now = System.currentTimeMillis();
        Integer[] order = new Integer[OVERPASS.length];
        for (int i = 0; i < order.length; i++) order[i] = (server + i) % OVERPASS.length;
        java.util.Arrays.sort(order, (a, b) -> Boolean.compare(srvSkip[a] > now, srvSkip[b] > now));   // stable
        int tried = 0;
        for (int k : order) {
            if (srvSkip[k] > now && tried >= 2) continue;   // backoff: only if fewer than 2 others were tried
            tried++;
            long t0 = System.currentTimeMillis();
            try {
                String body;
                try {
                    body = fetch(OVERPASS[k], bbox);
                } catch (java.io.IOException se) {
                    // Bindung ans Mobilfunknetz verweigert -> sofort ohne Bindung wiederholen
                    if (!de.mib2mods.aafahrzeug.core.Net.bindFailed(se)) throw se;
                    body = fetch(OVERPASS[k], bbox);
                }
                if (k != server) de.mib2mods.aafahrzeug.core.AppLog.log("OSM: Server " + host(OVERPASS[k]) + " antwortet ("
                    + (System.currentTimeMillis() - t0) + " ms)");
                server = k;
                srvFails[k] = 0;
                srvSkip[k] = 0;
                return body;
            } catch (Exception e) {
                String em = e.getMessage() == null ? "" : e.getMessage();
                if (em.startsWith("HTTP") || em.startsWith("keine JSON")) serverAnswered = true;
                srvFails[k]++;
                srvSkip[k] = System.currentTimeMillis() + Math.min(15 * 60_000L, 60_000L << Math.min(srvFails[k] - 1, 4));
                String m = host(OVERPASS[k]) + ": " + e.getClass().getSimpleName() + " " + em
                    + " nach " + (System.currentTimeMillis() - t0) + " ms";
                de.mib2mods.aafahrzeug.core.AppLog.log("OSM-Fehler " + m);
                if (errs.length() > 0) errs.append("; ");
                errs.append(m);
            }
        }
        // HTTP 429/502/504 or an error page = the servers are reachable but overloaded/throttled
        throw new java.io.IOException((serverAnswered ? "OSM-Server ueberlastet, halte Cache: "
            : de.mib2mods.aafahrzeug.core.Net.INSTANCE.internet() == null ? "OSM nicht erreichbar (kein Internet): "
            : "OSM nicht erreichbar: ") + errs);
    }

    static String host(String url) {
        try {
            return new URL(url).getHost();
        } catch (Exception e) {
            return url;
        }
    }

    static final String QUERY_HW = "[highway~\"^(motorway|motorway_link|trunk|trunk_link|primary|primary_link|secondary|secondary_link|tertiary|tertiary_link|unclassified|residential|living_street|road)$\"]";

    /** One server, one bbox; POST, and once GET if the answer is no JSON (some mirrors mishandle POST). */
    static String fetch(String overpass, String bbox) throws Exception {
        String q = "[out:json][timeout:25];(way(" + bbox + ")" + QUERY_HW + ";"
            + "way(" + bbox + ")[landuse~\"^(residential|commercial|industrial|retail)$\"];);out tags geom;";
        String body = request(overpass, q, true);
        if (!body.trim().startsWith("{")) body = request(overpass, q, false);
        if (!body.trim().startsWith("{")) {
            // answer 200 with an XML/HTML error page (rate limit, runtime error)
            String head = body.replaceAll("<[^>]*>", " ").replaceAll("\\s+", " ").trim();
            throw new java.io.IOException("keine JSON-Antwort: " + (head.length() > 120 ? head.substring(0, 120) : head));
        }
        return body;
    }

    static String request(String overpass, String q, boolean post) throws Exception {
        String enc = URLEncoder.encode(q, "UTF-8");
        HttpURLConnection c = de.mib2mods.aafahrzeug.core.Net.open(post ? overpass : overpass + "?data=" + enc);
        c.setConnectTimeout(8000);
        c.setReadTimeout(30000);
        c.setRequestProperty("User-Agent", "AppConnectPlus/" + BuildConfig.VERSION_NAME + " (Android Auto car app)");
        if (post) {
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            try (OutputStream o = c.getOutputStream()) {
                o.write(("data=" + enc).getBytes("UTF-8"));
            }
        }
        if (c.getResponseCode() != 200) throw new java.io.IOException("HTTP " + c.getResponseCode());
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        try (InputStream in = c.getInputStream()) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
        }
        return b.toString("UTF-8");
    }

    /** Overpass JSON -> ways (with maxspeed tags) and built-up landuse polygons. */
    static void parse(String body, List<OsmLimit.Way> r, List<OsmLimit.Area> areas) throws Exception {
        JSONArray el = new JSONObject(body).getJSONArray("elements");
        for (int i = 0; i < el.length(); i++) {
            JSONObject e = el.getJSONObject(i);
            JSONArray g = e.optJSONArray("geometry");
            JSONObject t = e.optJSONObject("tags");
            if (g == null || t == null || g.length() < 2) continue;
            double[] la = new double[g.length()], lo = new double[g.length()];
            int n = 0;
            for (int k = 0; k < g.length(); k++) {
                JSONObject p = g.optJSONObject(k);   // null for nodes outside an "out geom" bbox clip
                if (p == null) continue;
                la[n] = p.getDouble("lat");
                lo[n] = p.getDouble("lon");
                n++;
            }
            if (n < 2) continue;
            if (n < la.length) {
                la = java.util.Arrays.copyOf(la, n);
                lo = java.util.Arrays.copyOf(lo, n);
            }
            if (!t.has("highway")) {           // landuse polygon = built-up area
                if (n >= 4) areas.add(new OsmLimit.Area(la, lo));
                continue;
            }
            r.add(new OsmLimit.Way(e.optLong("id"), la, lo, t.optString("highway", null), t.optString("maxspeed", null),
                t.optString("maxspeed:forward", null), t.optString("maxspeed:backward", null), t.optString("oneway", null),
                t.optString("maxspeed:type", t.optString("zone:maxspeed", t.optString("source:maxspeed", null)))));
        }
    }
}
