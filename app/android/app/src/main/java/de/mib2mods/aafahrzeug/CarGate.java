package de.mib2mods.aafahrzeug;

/**
 * "Auto wach"-Erkennung fuer VZE automatisch (pure Java, host-getestet).
 *
 * Kriterium (Daniel 06.12.): nicht "echte Fahrt", sondern Zuendung/Bus wach. Das Auto-Radio ist nur bei
 * Zuendung oder Zubehoer-Stellung an und haelt dann die Bluetooth-Verbindung zum Handy; Android Auto
 * laeuft ebenfalls nur dann. Beides braucht keine Hardware und keinen Verbindungsversuch zum MX+.
 * Ein Ping an den MX+ taugt dafuer nicht: der Versuch selbst kostet den Akku, den wir sparen wollen,
 * und der MX+ antwortet auch ausserhalb der Reichweite nicht eindeutig.
 */
public final class CarGate {
    /** Ohne Signal so lange (ms), dann beendet sich der Dienst (Ausrollen/Kurzzeit-Abriss abfangen). */
    public static final long GRACE_MS = 2 * 60_000L;

    private CarGate() {
    }

    /** Ist das Auto wach? aa = Android Auto verbunden, radioBt = Bluetooth-Verbindung zum Auto-Radio. */
    public static boolean awake(boolean aa, boolean radioBt) {
        return aa || radioBt;
    }

    /** Darf der Dienst starten? force = Start durch Radio/Android Auto selbst. */
    public static boolean allowStart(boolean gateOn, boolean force, boolean aa, boolean radioBt) {
        return !gateOn || force || awake(aa, radioBt);
    }

    /** Soll der laufende Dienst enden? noCarSince = Zeitpunkt seit dem kein Signal (0 = Signal da). */
    public static boolean shouldStop(boolean gateOn, boolean aa, boolean radioBt, long noCarSince, long now) {
        return gateOn && !awake(aa, radioBt) && noCarSince > 0 && now - noCarSince >= GRACE_MS;
    }
}
