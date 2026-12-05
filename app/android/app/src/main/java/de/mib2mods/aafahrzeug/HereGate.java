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

    static boolean usable(boolean hasKey, long now) {
        return hasKey && now >= suspendUntil;
    }

    public static void reset() {
        suspendUntil = 0;
        reason = "";
    }

    /** Status suffix when HERE is not in use, e.g. "HERE-Fehler Schluessel abgelehnt (HTTP 401), OSM aktiv (noch 9 min)". */
    static String why(boolean hasKey, long now) {
        if (!hasKey) return "";
        if (now < suspendUntil) return "HERE-Fehler " + reason + ", OSM aktiv (noch " + ((suspendUntil - now) / 60000 + 1) + " min)";
        return "";
    }

    /** HERE value if there is one, else the OSM value (both as display text, null = none). */
    static String pick(String here, String osm) {
        return here != null ? here : osm;
    }
}
