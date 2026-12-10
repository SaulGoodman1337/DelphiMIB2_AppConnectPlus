package de.mib2mods.aafahrzeug;

/** Host-Test fuer GpsStale (Befund 10.12.: Schild flackert im Stand alle 30 s). */
public class GpsStaleTest {
    static int ok = 0;
    static void check(boolean c, String what) {
        if (!c) throw new AssertionError(what);
        ok++;
    }
    public static void main(String[] a) {
        // fahrend: alte 10-s-Grenze bleibt
        check(!GpsStale.stale(9_000, true, 14f), "fahrend 9 s frisch");
        check(GpsStale.stale(11_000, true, 14f), "fahrend 11 s veraltet");
        check(GpsStale.stale(10_001, true, 1.5f), "Grenze 1,5 m/s zaehlt als fahrend");
        // stehend: Fused liefert nur alle 30 s (handy-gps.log 09:01-09:07, acc=100 spd=-)
        check(!GpsStale.stale(30_000, false, 0f), "ohne Geschwindigkeit 30 s frisch");
        check(!GpsStale.stale(31_000, true, 0f), "Stand 31 s frisch");
        check(!GpsStale.stale(60_000, true, 1.4f), "Schritttempo 60 s frisch");
        check(!GpsStale.stale(75_000, false, 0f), "75 s noch frisch");
        check(GpsStale.stale(75_001, false, 0f), "ueber 75 s veraltet");
        check(GpsStale.stale(120_000, true, 0f), "Stand 2 min veraltet");
        System.out.println("GpsStaleTest " + ok + "/" + ok + " ok");
    }
}
