package aaradio;

import aahmi.Log;
import de.vw.mib.asl.framework.api.entertainmentmanager.EntertainmentContext;
import de.vw.mib.asl.framework.internal.entertainmentmanager.TargetRegistry;
import de.vw.mib.asl.framework.internal.entertainmentmanager.target.EntertainmentManagerTarget;
import de.vw.mib.asl.framework.internal.framework.ServiceManager;
import de.vw.mib.collections.ints.IntObjectOptHashMap;
import java.lang.reflect.Field;

/**
 * v3.5: every changeView of the tuner context inside the 6 s window is skipped
 * (v3.4 skipped only the first one).
 * v3.4: suppress the jump to the VW radio screen when aaradio switches the
 * source (Daniel 2026-12-04 22:53).
 *
 * Where the jump comes from (MIBHMI.jar): EntertainmentController, on an
 * explicit context request (requestContext -> event 1400025, also tile and
 * speech "Radio"), calls TargetRegistry.get(ctx).changeView().
 * DefaultEntertainmentContext.changeView() sends
 * ServiceManager.eventDispatcher.createAndSubmitHMIEvent(viewChangeEvent),
 * which makes the HMI open the radio main screen.
 *
 * Interceptor: the registry entry of context 1 (tuner) is replaced by this
 * wrapper. Every method is passed to the original object, only changeView()
 * is skipped while aaradio's own request is running (suppressUntil, 6 s from
 * the request). Tile, hard key and speech still open the radio screen as
 * before. The entry is put directly into TargetRegistry.contexts (private,
 * reflection) so the handshake set stays untouched; checked every 2 s and
 * re-wrapped if the radio registers a new object (e.g. after a restart).
 * Nothing is written to persistence or DSI.
 */
final class ViewGuard implements EntertainmentContext {
    static final int EM_TARGET = 1130000;
    static long suppressUntil;
    static int skipped;
    private static IntObjectOptHashMap contexts;
    private static boolean failed;

    private final EntertainmentContext inner;

    ViewGuard(EntertainmentContext inner) {
        this.inner = inner;
    }

    /** Called every 2 s by Component; installs or re-installs the wrapper. */
    static void check() {
        if (failed) return;
        try {
            if (contexts == null) {
                EntertainmentManagerTarget t = (EntertainmentManagerTarget) ServiceManager.eventMain.getEventDispatcher().getTarget(EM_TARGET);
                if (t == null || t.getController() == null) return;      /* not up yet */
                TargetRegistry reg = t.getController().getTargetRegistry();
                Field f = TargetRegistry.class.getDeclaredField("contexts");
                f.setAccessible(true);
                contexts = (IntObjectOptHashMap) f.get(reg);
            }
            Object o = contexts.get(Component.CTX_TUNER);
            if (o == null || o instanceof ViewGuard) return;
            contexts.put(Component.CTX_TUNER, new ViewGuard((EntertainmentContext) o));
            Log.i2("aaradio: view guard installed on tuner context ", o.getClass().getName());
        } catch (Throwable e) {
            failed = true;                                                /* stay with the OEM behaviour */
            Log.w("aaradio view guard", e);
        }
    }

    static void arm() {
        suppressUntil = System.currentTimeMillis() + 6000;
    }

    public void changeView() {
        if (System.currentTimeMillis() < suppressUntil) {
            skipped++;
            Log.i("aaradio: radio screen jump suppressed (changeView of the tuner context)");
            return;
        }
        inner.changeView();
    }

    public int contextId() { return inner.contextId(); }
    public boolean preActivate(int a, boolean b) { return inner.preActivate(a, b); }
    public int answer(int a) { return inner.answer(a); }
    public int skipSources(int a) { return inner.skipSources(a); }
    public int targetId() { return inner.targetId(); }
    public boolean isDeactivateOnSubcontextSwitch() { return inner.isDeactivateOnSubcontextSwitch(); }
    public void setDatapoolValue(int v) { inner.setDatapoolValue(v); }
}
