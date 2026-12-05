package de.mib2mods.aafahrzeug;

import android.content.Context;
import android.location.Location;
import android.location.LocationManager;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import java.io.File;
import java.util.List;
import java.util.Locale;

/**
 * "Umgebung vorladen": loads all OSM tiles (and HERE tiles, if a key is set) within RADIUS of the
 * phone's last position into the phone cache, nearest first. Tiles that are already on the phone
 * and younger than 30 days are skipped, so a repeated run only refreshes what expired or is missing.
 * Runs only on an unmetered network (home WLAN) unless allowed otherwise; stops when the network
 * becomes metered. Writes into the same cache folders the LimitService reads (files/osm, files/here).
 */
public final class CachePreload {
    public static final int RADIUS_KM = 15;
    public static volatile String status = "";
    private static volatile Thread worker;

    private CachePreload() {
    }

    public static boolean running() {
        Thread t = worker;
        return t != null && t.isAlive();
    }

    public static void stop() {
        Thread t = worker;
        if (t != null) t.interrupt();
    }

    static boolean unmetered(Context c) {
        try {
            ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            NetworkCapabilities nc = cm.getNetworkCapabilities(cm.getActiveNetwork());
            return nc != null && nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
                && nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        } catch (Exception e) {
            return false;
        }
    }

    @SuppressWarnings("MissingPermission")
    static Location lastLocation(Context c) {
        try {
            LocationManager lm = (LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
            Location best = null;
            for (String p : lm.getProviders(true)) {
                Location l = lm.getLastKnownLocation(p);
                if (l != null && (best == null || l.getTime() > best.getTime())) best = l;
            }
            return best;
        } catch (Exception e) {
            return null;
        }
    }

    /** Cache summary for the app, e.g. "OSM 312 Kacheln, 41 MB (3 abgelaufen) · HERE 120 Kacheln, 18 MB". */
    public static String summary(Context c) {
        long now = System.currentTimeMillis();
        long[] o = new OsmTiles(new File(c.getFilesDir(), "osm"), null).stats(now);
        StringBuilder b = new StringBuilder(fmt("OSM", o));
        if (HereLimit.enabled()) b.append(" · ").append(fmt("HERE", new HereTiles(new File(c.getFilesDir(), "here"), null).stats(now)));
        return b.toString();
    }

    private static String fmt(String name, long[] s) {
        return String.format(Locale.GERMANY, "%s %d Kacheln, %.1f MB", name, s[0], s[1] / 1048576.0)
            + (s[2] > 0 ? " (" + s[2] + " abgelaufen, werden beim Vorbeifahren erneuert)" : "");
    }

    /** Starts the preload around the last known position; false (with status) if it cannot start. */
    public static synchronized boolean start(Context ctx, boolean wlanOnly) {
        if (running()) return true;
        final Context c = ctx.getApplicationContext();
        if (wlanOnly && !unmetered(c)) {
            status = "nicht gestartet: kein WLAN (nur im WLAN, um mobile Daten zu sparen)";
            return false;
        }
        final Location l = lastLocation(c);
        if (l == null) {
            status = "nicht gestartet: keine Position bekannt (Standort einschalten)";
            return false;
        }
        Thread t = new Thread(() -> run(c, l.getLatitude(), l.getLongitude(), wlanOnly), "cache-preload");
        t.setDaemon(true);
        worker = t;
        t.start();
        return true;
    }

    private static void run(Context c, double lat, double lon, boolean wlanOnly) {
        long t0 = System.currentTimeMillis();
        int loaded = 0, skipped = 0, failed = 0;
        try {
            OsmTiles osm = new OsmTiles(new File(c.getFilesDir(), "osm"), LimitService::parse);
            List<String> ok = OsmTiles.region(lat, lon, RADIUS_KM * 1000.0);
            HereTiles here = HereLimit.usable() ? new HereTiles(new File(c.getFilesDir(), "here"), HereLimit::parseTile) : null;
            List<String> hk = here == null ? java.util.Collections.emptyList() : HereTiles.region(lat, lon, RADIUS_KM * 1000.0);
            int total = ok.size() + hk.size();
            int done = 0;
            for (String k : hk) {
                check(c, wlanOnly);
                if (!HereLimit.usable()) {   // monthly limit reached or HERE suspended: rest from OSM only
                    de.mib2mods.aafahrzeug.core.AppLog.log("Vorladen HERE beendet: " + HereGate.why(true, System.currentTimeMillis()));
                    break;
                }
                done++;
                if (here.freshOnDisk(k, System.currentTimeMillis())) { skipped++; continue; }
                status = "HERE " + done + "/" + total + " (" + loaded + " neu, " + failed + " Fehler)";
                try {
                    here.put(k, HereLimit.fetchTile(k), System.currentTimeMillis());
                    loaded++;
                } catch (InterruptedException e) {
                    throw e;
                } catch (Exception e) {
                    failed++;
                    String m = HereLimit.scrub(String.valueOf(e.getMessage()));
                    HereGate.error(m, System.currentTimeMillis());
                    if (HereGate.fatal(m)) {
                        de.mib2mods.aafahrzeug.core.AppLog.log("Vorladen HERE abgebrochen: " + m);
                        done += hk.size() - done;   // skip the remaining HERE tiles, continue with OSM
                        break;
                    }
                }
            }
            done = hk.size();
            for (String k : ok) {
                check(c, wlanOnly);
                done++;
                if (osm.freshOnDisk(k, System.currentTimeMillis())) { skipped++; continue; }
                status = "OSM " + done + "/" + total + " (" + loaded + " neu, " + failed + " Fehler)";
                try {
                    osm.put(k, LimitService.fetchAny(OsmTiles.bbox(k)), System.currentTimeMillis());
                    loaded++;
                    Thread.sleep(1000);   // be gentle with the public Overpass servers
                } catch (InterruptedException e) {
                    throw e;
                } catch (Exception e) {
                    failed++;
                    Thread.sleep(5000);
                }
            }
            status = "fertig: " + loaded + " geladen, " + skipped + " schon aktuell, " + failed + " Fehler, "
                + (System.currentTimeMillis() - t0) / 60000 + " min";
        } catch (InterruptedException e) {
            if (!status.startsWith("abgebrochen")) status = "gestoppt (" + loaded + " geladen)";
        } catch (Exception e) {
            status = "Fehler: " + HereLimit.scrub(String.valueOf(e.getMessage()));
        }
        de.mib2mods.aafahrzeug.core.AppLog.log("Cache vorladen (" + RADIUS_KM + " km): " + status);
    }

    private static void check(Context c, boolean wlanOnly) throws InterruptedException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
        if (wlanOnly && !unmetered(c)) {
            status = "abgebrochen: WLAN weg";
            throw new InterruptedException();
        }
    }
}
