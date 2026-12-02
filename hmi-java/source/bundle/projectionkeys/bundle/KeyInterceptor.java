package projectionkeys.bundle;

import de.vw.mib.asl.framework.api.dsiproxy.DSIProxyInterceptor;
import org.dsi.ifc.keypanel.DSIKeyPanelListener;
import projectionkeys.active.ActiveSwitch;

/** OEM DSIProxy listener interceptor for DSIKeyPanelListener. Runs on the DSI side before the event is queued
 * to the ASL target thread. before() returning true lets the OEM event through unchanged; false drops it.
 * Additional events go through the OEM key panel listener proxy, so they are queued exactly like real key events.
 * Any error lets the original event through (the OEM also catches Throwable around interceptors). */
final class KeyInterceptor implements DSIProxyInterceptor, ActiveSwitch.Sink {
    volatile boolean enabled = true;
    private final DSIKeyPanelListener inject;
    private final ActiveSwitch gate;
    private final ActiveSwitch.Host host;
    private Thread injecting;
    private int cb, ck, cs, a3, a4;
    private boolean deferred;   // first emission equals the current event: let the OEM event itself through
    private int emitted;

    KeyInterceptor(DSIKeyPanelListener inject, ActiveSwitch.Host host) { this.inject = inject; this.host = host; gate = new ActiveSwitch(host); }

    public boolean before(String m, int type, int inst, Object[] a) {
        if (!enabled || injecting == Thread.currentThread() || !"updateKey2".equals(m) || a == null || a.length != 5) return true;
        int b, k, s;
        try {
            b = ((Integer) a[0]).intValue(); k = ((Integer) a[1]).intValue(); s = ((Integer) a[2]).intValue();
            a3 = ((Integer) a[3]).intValue(); a4 = ((Integer) a[4]).intValue();
        } catch (RuntimeException e) { return true; }
        if (s == 2) s = 1; // same normalisation as AslTargetSystemKeyPanelHandling.overrideKeyState
        synchronized (this) {
            if (!ActiveSwitch.supported(b, k) && !gate.holding()) return true;
            cb = b; ck = k; cs = s; deferred = false; emitted = 0;
            if (host instanceof Host11) ((Host11) host).reason = null;
            try { gate.event(this, b, k, s, false); }
            catch (Throwable t) { PkLog.log(PkLog.s("GATE_ERROR ", t)); return emitted == 0 || deferred && emitted == 1; }
            boolean pass = deferred && emitted == 1;
            StringBuffer l = new StringBuffer("KEY ").append(b).append('/').append(k).append(" s=").append(s)
                .append(pass ? " OEM" : emitted == 0 ? " HELD" : " REMAPPED").append(" n=").append(emitted);
            String r = host instanceof Host11 ? ((Host11) host).reason : null;
            if (r != null) l.append(' ').append(r);
            PkLog.log(l.toString());
            return pass;
        }
    }

    public void after(String m, int type, int inst, Object[] a) { }

    public void oem(int b, int k, int s) {
        emitted++;
        if (emitted == 1 && b == cb && k == ck && s == cs) { deferred = true; return; }
        if (deferred) { deferred = false; send(cb, ck, cs); } // keep order: the current event first
        send(b, k, s);
    }

    private void send(int b, int k, int s) {
        Thread me = Thread.currentThread();
        injecting = me;
        try { inject.updateKey2(b, k, s, a3, a4); }
        catch (Throwable t) { PkLog.log(PkLog.s("INJECT_ERROR ", t)); }
        finally { injecting = null; }
    }
}
