package aacar;

import de.vw.mib.asl.framework.api.dsiproxy.DSIProxyInterceptor;

/**
 * Passive DSI listener interceptor (DSIProxy.addListenerInterceptor, a
 * copy-on-write list in the OEM DSISkeletonTarget). The OEM calls before()
 * for every notification that is delivered to the OEM listener of this
 * listener type (only what the OEM itself subscribed). We only remember the
 * first argument (the value object) and the trailing validity flag, and
 * always return true, so the OEM delivery is never changed or suppressed.
 * No I/O, no allocation in before(): it runs on the OEM dispatch path.
 * The argument array is pooled by the OEM, so it is never kept.
 */
final class Tap implements DSIProxyInterceptor {
    static final int MAX = 160;

    final String listener;          /* short name for the log, e.g. CarKombi */
    volatile String typeName;       /* OEM listener type name as passed to before() */
    final Object[] value = new Object[MAX];
    final int[] valid = new int[MAX];
    final int[] count = new int[MAX];
    volatile int overflow;

    Tap(String listener) {
        this.listener = listener;
    }

    public boolean before(String type, int instance, int method, Object[] args) {
        try {
            if (method < 0 || method >= MAX) {
                overflow++;
                return true;
            }
            if (typeName == null) typeName = type;
            if (args != null && args.length > 0) {
                value[method] = args[0];
                Object v = args[args.length - 1];
                valid[method] = v instanceof Integer ? ((Integer) v).intValue() : -1;
            }
            count[method]++;
        } catch (Throwable e) {
            /* never disturb the OEM delivery */
        }
        return true;
    }

    public void after(String type, int instance, int method, Object[] args) {
    }
}
