package aawlan;

import de.vw.mib.asl.framework.api.dsiproxy.DSIProxyInterceptor;

/**
 * Passiver Interceptor auf DSIWLANListener (Regeln wie aaapp.Tap v4): kopiert nur
 * die Argumente und gibt immer true zurueck, die OEM-Zustellung bleibt unveraendert.
 */
final class Tap implements DSIProxyInterceptor {
    static final int MAX = 64;

    volatile String typeName;
    final int[] count = new int[MAX];
    final Object[][] all = new Object[MAX][];

    public boolean before(String type, int instance, int method, Object[] args) {
        try {
            if (method < 0 || method >= MAX) return true;
            if (typeName == null) typeName = type;
            else if (!typeName.equals(type)) return true;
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
