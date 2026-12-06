package aahmi;

/**
 * Shared AA session marker between components of the combined jar.
 * aakeys.AaState sets videoUp on every DSIAndroidAuto2 videoAvailable false->true
 * (= a new AA session delivers a picture; not touched by mere screen changes).
 * aaradio v3.7 uses it to tell "AA just connected" from a later source change.
 * 0 = never seen (aakeys off or no session yet).
 */
public final class AaSession {
    public static volatile long videoUp;
    public static volatile boolean video;

    private AaSession() {
    }

    public static void video(boolean on) {
        if (on && !video) videoUp = System.currentTimeMillis();
        video = on;
    }
}
