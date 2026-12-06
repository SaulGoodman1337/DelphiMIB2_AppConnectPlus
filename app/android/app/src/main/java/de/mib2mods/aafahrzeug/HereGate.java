package de.mib2mods.aafahrzeug;

/**
 * Decides whether HERE may be asked and which source wins (pure Java, host-tested).
 * Rule (Daniel 05.12.): if HERE cannot be used - no key, key rejected, quota, network or format
 * error - OSM takes over. Key/quota errors (HTTP 401/403/429) suspend HERE for 10 min instead of
 * asking again at every position; other errors only back off per request/tile.
 */
public final class HereGate {
    static final long SUSPEND_MS = 10 * 60_000L;
    private static volatile long suspendUntil;
    private static volatile String reason = "";
    // monthly quota guard: usage read from the HERE account (Usage API), not counted by the app
    private static volatile long used = -1;
    private static volatile String usedMonth = "";
    private static volatile int limit = 25000;

    private HereGate() {
    }

    /** True for errors that will not go away by asking again soon. */
    static boolean fatal(String msg) {
        return msg != null && (msg.contains("HTTP 401") || msg.contains("HTTP 403") || msg.contains("HTTP 429"));
    }

    static void error(String msg, long now) {
        if (fatal(msg)) {
            suspendUntil = now + SUSPEND_MS;
            reason = msg;
        }
    }

    // tile interface (Map Attributes API) separately: a key without that service must not switch off
    // the single requests (Geocoding & Search) as well
    private static volatile long tilesUntil;
    private static volatile String tileReason = "";

    /** Error of a tile request: 401/403 = Map Attributes not enabled for this key -> tiles off 60 min; 429 = whole HERE. */
    static void tileError(String msg, long now) {
        if (msg != null && msg.contains("HTTP 429")) error(msg, now);
        else if (fatal(msg)) {
            tilesUntil = now + 60 * 60_000L;
            tileReason = msg;
        }
    }

    static boolean tilesUsable(boolean hasKey, long now) {
        return usable(hasKey, now) && now >= tilesUntil;
    }

    static String tileWhy(long now) {
        return now < tilesUntil ? "HERE-Kacheln aus: " + tileReason + " (Einzelabfragen laufen weiter)" : "";
    }

    static boolean usable(boolean hasKey, long now) {
        return hasKey && now >= suspendUntil && !capped(now);
    }

    /** "yyyy-MM" of a time (UTC; HERE bills per calendar month). */
    static String month(long t) {
        java.util.Calendar c = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"));
        c.setTimeInMillis(t);
        return String.format(java.util.Locale.ROOT, "%04d-%02d", c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH) + 1);
    }

    /** Monthly usage from the HERE account; a new month clears the cap automatically. */
    static void usage(long u, String m, int lim) {
        used = u;
        usedMonth = m == null ? "" : m;
        limit = lim;
    }

    static boolean capped(long now) {
        return used >= 0 && limit > 0 && used >= limit && usedMonth.equals(month(now));
    }

    public static void reset() {
        suspendUntil = 0;
        reason = "";
        tilesUntil = 0;
        tileReason = "";
    }

    /** Status suffix when HERE is not in use, e.g. "HERE-Fehler Schluessel abgelehnt (HTTP 401), OSM aktiv (noch 9 min)". */
    static String why(boolean hasKey, long now) {
        if (!hasKey) return "";
        if (capped(now)) return "HERE-Monatsgrenze erreicht (" + used + " von " + limit + " laut HERE-Konto), OSM aktiv bis Monatsende";
        if (now < suspendUntil) return "HERE-Fehler " + reason + ", OSM aktiv (noch " + ((suspendUntil - now) / 60000 + 1) + " min)";
        return "";
    }

    /** HERE value if there is one, else the OSM value (both as display text, null = none). */
    static String pick(String here, String osm) {
        return here != null ? here : osm;
    }
}
