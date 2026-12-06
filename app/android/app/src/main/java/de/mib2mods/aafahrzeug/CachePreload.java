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
    // own stop flag: an interrupt alone is lost while a blocking HTTP read or a catch inside
    // fetchAny swallows it (Daniel 05.12.: "stoppen laesst sich das nicht")
    private static volatile boolean stopRequested;

    private CachePreload() {
    }

    /** Applies the cache durations from the settings (call before using the caches). */
    public static void applySettings() {
        de.mib2mods.aafahrzeug.core.Prefs p = de.mib2mods.aafahrzeug.core.Prefs.INSTANCE;
        OsmTiles.MAX_AGE = OsmTiles.days(p.getOsmCacheDays());
        HereCellCache.MAX_AGE = OsmTiles.days(p.getHereCacheDays());
    }

    /** "Cache leeren": deletes OSM tiles and stored HERE results; returns a short summary. */
    public static String clearAll(Context c) {
        stop();
        int n = OsmTiles.clear(new File(c.getFilesDir(), "osm")) + OsmTiles.clear(new File(c.getFilesDir(), "here"));
        HereCellCache cc = HereLimit.cache;
        int h = cc == null ? 0 : cc.size();
        if (cc != null) cc.clear();
        else new File(c.getFilesDir(), "here_cells.txt").delete();
        String r = "Cache geleert: " + n + " Kacheln, " + h + " HERE-Stellen geloescht";
        status = r;
        de.mib2mods.aafahrzeug.core.AppLog.log(r);
        return r;
    }

    public static boolean running() {
        Thread t = worker;
        return t != null && t.isAlive();
    }

    public static void stop() {
        stopRequested = true;
        status = "wird gestoppt (nach der laufenden Kachel) ...";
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
        applySettings();
        long now = System.currentTimeMillis();
        long[] o = new OsmTiles(new File(c.getFilesDir(), "osm"), null).stats(now);
        StringBuilder b = new StringBuilder(fmt("OSM", o));
        if (HereLimit.enabled()) {
            HereCellCache cc = HereLimit.cache;
            if (cc == null) cc = HereLimit.cache = new HereCellCache(new File(c.getFilesDir(), "here_cells.txt"));
            b.append(" · HERE ").append(cc.size()).append(" Straßenstellen gespeichert (je 30 Tage, sparen Abfragen)");
        }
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
        stopRequested = false;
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
            String hereErr = HereTiles.ENABLED && HereLimit.enabled() && !HereGate.tilesUsable(true, System.currentTimeMillis())
                ? (HereGate.why(true, System.currentTimeMillis()) + HereGate.tileWhy(System.currentTimeMillis())) : null;
            int hereOk = 0, hereFailRow = 0;
            HereTiles here = HereTiles.ENABLED && HereGate.tilesUsable(HereLimit.enabled(), System.currentTimeMillis()) ? new HereTiles(new File(c.getFilesDir(), "here"), HereLimit::parseTile) : null;
            List<String> hk = here == null ? java.util.Collections.emptyList() : HereTiles.region(lat, lon, RADIUS_KM * 1000.0);
            int total = ok.size() + hk.size();
            int done = 0;
            for (String k : hk) {
                check(c, wlanOnly);
                if (!HereGate.tilesUsable(true, System.currentTimeMillis())) {   // limit reached or HERE/tiles suspended: rest from OSM only
                    hereErr = HereGate.why(true, System.currentTimeMillis()) + HereGate.tileWhy(System.currentTimeMillis());
                    de.mib2mods.aafahrzeug.core.AppLog.log("Vorladen HERE beendet: " + hereErr);
                    break;
                }
                done++;
                if (here.freshOnDisk(k, System.currentTimeMillis())) { skipped++; continue; }
                status = "HERE " + done + "/" + total + " (" + loaded + " neu, " + failed + " Fehler)";
                try {
                    here.put(k, HereLimit.fetchTile(k), System.currentTimeMillis());
                    loaded++;
                    hereOk++;
                    hereFailRow = 0;
                } catch (InterruptedException e) {
                    throw e;
                } catch (Exception e) {
                    failed++;
                    String m = HereLimit.scrub(String.valueOf(e.getMessage()));
                    HereGate.tileError(m, System.currentTimeMillis());
                    hereErr = m;
                    // key/service/quota error, or the first 5 tiles all failed (format, HTTP 400 ...): stop HERE, say why
                    if (HereGate.fatal(m) || (hereOk == 0 && ++hereFailRow >= 5)) {
                        de.mib2mods.aafahrzeug.core.AppLog.log("Vorladen HERE abgebrochen: " + m);
                        done += hk.size() - done;   // skip the remaining HERE tiles, continue with OSM
                        break;
                    }
                }
            }
            done = hk.size();
            int osmFailRow = 0, pauses = 0;
            String osmErr = null;
            for (String k : ok) {
                check(c, wlanOnly);
                done++;
                if (osm.freshOnDisk(k, System.currentTimeMillis())) { skipped++; continue; }
                String head = "OSM " + done + "/" + total + " (" + loaded + " neu, " + failed + " Fehler)";
                String tail = (osmErr != null && osmFailRow > 0 ? " - letzter Fehler: " + shortErr(osmErr) : "") + (hereErr != null ? " - HERE: " + hereErr : "");
                status = head + " lädt ..." + tail;
                try {
                    osm.put(k, LimitService.fetchAny(OsmTiles.bbox(k)), System.currentTimeMillis());
                    loaded++;
                    osmFailRow = 0;
                    nap(c, wlanOnly, 1, null);   // be gentle with the public Overpass servers
                } catch (InterruptedException e) {
                    throw e;
                } catch (Exception e) {
                    failed++;
                    osmErr = String.valueOf(e.getMessage());
                    // Fehler zaehlen und ueberspringen; nach 3 in Folge 2 min Pause (Server ueberlastet),
                    // nach der 3. Pause aufhoeren statt endlos zu haengen
                    if (++osmFailRow >= 3) {
                        if (++pauses > 3) {
                            status = "abgebrochen: OSM-Server ueberlastet (" + loaded + " geladen, " + failed + " Fehler), spaeter erneut versuchen. Letzter Fehler: " + shortErr(osmErr);
                            throw new InterruptedException();
                        }
                        osmFailRow = 0;
                        nap(c, wlanOnly, 120, head.replace("%", "%%") + " - OSM-Server ueberlastet, Pause " + pauses + "/3: noch %d s - " + shortErr(osmErr).replace("%", "%%"));
                    } else nap(c, wlanOnly, 5, null);
                }
            }
            status = "fertig: " + loaded + " geladen, " + skipped + " schon aktuell, " + failed + " Fehler, "
                + (System.currentTimeMillis() - t0) / 60000 + " min"
                + (hereErr != null ? ". HERE: " + hereErr : here != null ? ". HERE-Kacheln: " + hereOk + " neu" : "");
        } catch (InterruptedException e) {
            if (!status.startsWith("abgebrochen")) status = "gestoppt (" + loaded + " geladen)";
        } catch (Exception e) {
            status = "Fehler: " + HereLimit.scrub(String.valueOf(e.getMessage()));
        }
        de.mib2mods.aafahrzeug.core.AppLog.log("Cache vorladen (" + RADIUS_KM + " km): " + status);
    }

    /** Sleeps in 1 s steps so Stop and WLAN loss act at once; fmt (with %d = seconds left) updates the status. */
    private static void nap(Context c, boolean wlanOnly, int seconds, String fmt) throws InterruptedException {
        for (int i = seconds; i > 0; i--) {
            check(c, wlanOnly);
            if (fmt != null) status = String.format(Locale.GERMANY, fmt, i);
            Thread.sleep(1000);
        }
    }

    private static String shortErr(String m) {
        m = HereLimit.scrub(m == null ? "" : m);
        return m.length() > 140 ? m.substring(0, 140) + " ..." : m;
    }

    private static void check(Context c, boolean wlanOnly) throws InterruptedException {
        if (stopRequested || Thread.currentThread().isInterrupted()) throw new InterruptedException();
        if (wlanOnly && !unmetered(c)) {
            status = "abgebrochen: WLAN weg";
            throw new InterruptedException();
        }
    }
}
