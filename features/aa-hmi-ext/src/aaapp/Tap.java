package aaapp;

import de.vw.mib.asl.framework.api.dsiproxy.DSIProxyInterceptor;

/**
 * Passive DSI listener interceptor, same rules as aacar.Tap: before() only
 * stores the latest argument array copy reference-free (first arg and the
 * trailing validity int) and always returns true, so the OEM delivery is
 * never changed. No I/O and no allocation on the OEM dispatch path.
 */
final class Tap implements DSIProxyInterceptor {
    static final int MAX = 200;

    final String listener;
    volatile String typeName;
    final Object[] first = new Object[MAX];
    final Object[] second = new Object[MAX];
    final int[] count = new int[MAX];
    /** Whole argument array (reference only), for responses whose result code is a later arg. */
    final Object[][] all = new Object[MAX][];

    Tap(String listener) {
        this.listener = listener;
    }

    public boolean before(String type, int instance, int method, Object[] args) {
        try {
            if (method < 0 || method >= MAX) return true;
            if (typeName == null) typeName = type;
            else if (!typeName.equals(type)) return true;   /* another listener type: not ours */
            if (args != null && args.length > 0) {
                first[method] = args[0];
                second[method] = args.length > 1 ? args[1] : null;
            }
            /* v4: the OEM pools the argument array (ObjArrayPool) and reuses it for other
               notifications after delivery, so keeping the reference showed foreign values
               (vehicle data under "Bluetooth updateUserFriendlyName"). Copy it. */
            Object[] c = null;
            if (args != null) {
                c = new Object[args.length];
                System.arraycopy(args, 0, c, 0, args.length);
            }
            all[method] = c;
            count[method]++;
        } catch (Throwable e) {
        }
        return true;
    }

    public void after(String type, int instance, int method, Object[] args) {
    }
}
