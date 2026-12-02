package projectionkeys;

import de.vw.mib.asl.internal.system.util.SystemKeyUtil;

/** Offline integration experiment. No routing and no observer by default. */
public final class ProjectionHook {
    public interface Observer { void event(int keyboard, int key, int state, boolean synthetic); }
    private static volatile Observer observer;
    private ProjectionHook() {}
    public static void setObserver(Observer value) { observer = value; }
    private static void observe(int keyboard, int key, int state, boolean synthetic) {
        Observer o = observer;
        if (o != null) {
            try { o.event(keyboard, key, state, synthetic); }
            catch (RuntimeException ignored) { /* diagnostic observer must not interfere */ }
        }
    }
    public static void physical(SystemKeyUtil original, int keyboard, int key, int state) {
        original.createAndSubmitHardkeyEvent(keyboard, key, state);
        observe(keyboard, key, state, false);
    }
    public static void synthetic(SystemKeyUtil original, int keyboard, int key, int state) {
        original.createAndSubmitHardkeyEvent(keyboard, key, state);
        observe(keyboard, key, state, true);
    }
}
