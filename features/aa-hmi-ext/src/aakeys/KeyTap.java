package aakeys;

import de.vw.mib.asl.framework.api.dsiproxy.DSIProxyInterceptor;

/**
 * Interceptor on DSIKeyPanelListener: every radio and steering-wheel key
 * arrives here BEFORE the OEM key handling (AslTargetSystemKeyPanelHandling).
 * updateKey2(kbd, key, state, x, y). Returning false means the OEM never sees
 * the key (DSINotificationListenerInvokationHandler skips the delivery), and
 * the arguments are copied only after before(), so editing args[0]/args[1]
 * delivers another VW key.
 *
 * A key that was taken on press stays ours until its release (also if AA
 * disconnects in between), so the OEM never sees a release without press.
 * Any error: pass the key through unchanged.
 */
final class KeyTap implements DSIProxyInterceptor {
    static final int KST_RELEASED = 0;
    private static final int SLOTS = 32 * 128;

    volatile Config cfg = new Config();
    volatile int keyMethod = -1;          /* resolved index of updateKey2 */
    volatile int encMethod = -1;          /* resolved index of updateEncoder2 */
    private final byte[] owned = new byte[SLOTS];  /* rule index + 1 while held */
    volatile int seen;

    public boolean before(String type, int instance, int method, Object[] args) {
        try {
            if (args == null || args.length != 5) return true;
            Config c = cfg;
            int km = c.keyMethod >= 0 ? c.keyMethod : keyMethod;
            if (method != km) {
                if (c.log && km < 0) Component.raw(method, args);
                return true;
            }
            int kbd = ((Integer) args[0]).intValue();
            int key = ((Integer) args[1]).intValue();
            int st = ((Integer) args[2]).intValue();
            seen++;
            int slot = ((kbd & 31) << 7) | (key & 127);
            int held = owned[slot] - 1;
            int r;
            if (held >= 0) {
                r = held;                         /* ours until release, even after a cfg reload */
            } else {
                r = c.remap ? c.find(kbd, key) : -1;
                if (r >= 0 && st != KST_RELEASED && !Component.gate(c, r)) r = -1;
                if (st == KST_RELEASED) r = -1;   /* release without our press: OEM */
            }
            if (c.log) Component.key(kbd, key, st, args, r, c);
            if (r < 0) return true;
            boolean first = held < 0;
            if (first) owned[slot] = (byte) (r + 1);
            if (st == KST_RELEASED) owned[slot] = 0;
            if (r >= c.n) return false;           /* rule gone after a cfg reload: swallow until release */
            if (c.act[r][0] == Config.A_VW) {
                args[0] = new Integer(c.vwKbd[r]);
                args[1] = new Integer(c.vwKey[r]);
                return true;
            }
            Component.act(c, r, st, first);
            return false;
        } catch (Throwable e) {
            Component.fail("keytap", e);
            return true;
        }
    }

    public void after(String type, int instance, int method, Object[] args) {
    }
}
