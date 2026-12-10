package de.mib2mods.aafahrzeug;

/**
 * Wann gilt der letzte Standort fuer das Tempolimit als veraltet? (pure Java, host-getestet)
 *
 * Befund Logs 10.12.2026 09:06 (handy-gps.log 09:01-09:07): Steht das Auto (Tiefgarage, Hof), liefert der
 * Fused-Provider trotz Anfrage im 1-s-Takt nur noch alle 30 s einen Standort (acc=100, spd=-). Die alte feste
 * Grenze von 10 s setzte das Schild zwischen zwei Standorten jedes Mal auf "--" (Status "GPS veraltet"), der
 * naechste Standort setzte es wieder auf 50: das Kombi-Schild (VZE) und die MFA-Zeile wechselten alle 30 s
 * zwischen 50 und "kein Schild".
 *
 * Neu: Fahrend (letzter Standort mit Geschwindigkeit >= 1,5 m/s = 5,4 km/h) bleibt es bei 10 s, damit z. B. in
 * einem Tunnel kein altes Schild stehen bleibt. Stehend oder ohne Geschwindigkeitsangabe gilt 75 s; das
 * ueberbrueckt zwei ausgelassene 30-s-Standorte. Ein stehendes Auto wechselt die Strasse nicht.
 */
public final class GpsStale {
    /** Grenze in ms, solange das Auto faehrt (Standorte kommen dann jede Sekunde). */
    public static final long MOVING_MS = 10_000L;
    /** Grenze in ms im Stand oder ohne Geschwindigkeit (Fused liefert dann nur alle ~30 s). */
    public static final long STILL_MS = 75_000L;
    /** Ab dieser Geschwindigkeit (m/s) gilt das Auto als fahrend. */
    public static final float MOVING_SPEED = 1.5f;

    private GpsStale() {
    }

    /**
     * @param ageMs    Alter des letzten Standorts in ms (jetzt - Location.getTime())
     * @param hasSpeed Location.hasSpeed()
     * @param speed    Location.getSpeed() in m/s
     */
    public static boolean stale(long ageMs, boolean hasSpeed, float speed) {
        boolean moving = hasSpeed && speed >= MOVING_SPEED;
        return ageMs > (moving ? MOVING_MS : STILL_MS);
    }
}
