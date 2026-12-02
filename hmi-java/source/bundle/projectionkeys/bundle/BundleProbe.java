package projectionkeys.bundle;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

/** v0.11 isolated J9 probe. Separate JVM, no HMI, no file writes, no DSI. Prints PK_BP_* lines. */
public final class BundleProbe {
    interface Svc { int v(); }
    static final class One implements Svc { public int v() { return 1; } }
    static final class Two implements Svc { public int v() { return 2; } }
    static final class Holder {
        private final Svc s;
        Holder(Svc s) { this.s = s; }
        int call() { return s.v(); }
    }
    static int fail;
    static void pass(String m) { System.out.println("PK_BP_PASS_".concat(m)); }
    static void bad(String m) { System.out.println("PK_BP_FAIL_".concat(m)); fail++; }

    public static void main(String[] a) {
        System.out.println("PK_BP 0.11 isolated probe");
        // 1. Swap a private final interface field via reflection (same shape as AslTargetSystemKeyPanelHandling.keyLockService).
        try {
            Holder h = new Holder(new One());
            Field f = h.getClass().getDeclaredField("s");
            f.setAccessible(true);
            Object old = f.get(h);
            f.set(h, new Two());
            int seen = 0;
            for (int i = 0; i < 20000; i++) seen += h.call(); // let the JIT see the field too
            if (seen == 40000) pass("FINAL_SET"); else bad("FINAL_SET_NOEFFECT ".concat(String.valueOf(seen)));
            f.set(h, old);
            if (h.call() == 1) pass("FINAL_RESTORE"); else bad("FINAL_RESTORE");
        } catch (Throwable t) { bad("FINAL_SET ".concat(String.valueOf(t))); }
        // 2. Real OEM field shapes, without initialising the OEM classes.
        try {
            Class k = Class.forName("de.vw.mib.asl.internal.system.AslTargetSystemKeyPanelHandling", false, null);
            Field f = k.getDeclaredField("keyLockService");
            int m = f.getModifiers();
            if (Modifier.isPrivate(m) && Modifier.isFinal(m) && !Modifier.isStatic(m)
                && f.getType().getName().equals("de.vw.mib.asl.internal.system.keypanel.lock.KeyLockService")) pass("OEM_KEYLOCK_FIELD");
            else bad("OEM_KEYLOCK_FIELD ".concat(String.valueOf(m)).concat(" ").concat(f.getType().getName()));
            f.setAccessible(true);
            pass("OEM_KEYLOCK_ACCESSIBLE");
        } catch (Throwable t) { bad("OEM_KEYLOCK_FIELD ".concat(String.valueOf(t))); }
        try {
            Class k = Class.forName("de.vw.mib.asl.api.system.ASLSystemFactory", false, null);
            Field f = k.getDeclaredField("systemKeyPanelHandlingInstance");
            int m = f.getModifiers();
            if (Modifier.isPrivate(m) && Modifier.isStatic(m) && !Modifier.isFinal(m)) pass("OEM_FACTORY_FIELD"); else bad("OEM_FACTORY_FIELD ".concat(String.valueOf(m)));
            f.setAccessible(true);
            pass("OEM_FACTORY_ACCESSIBLE");
        } catch (Throwable t) { bad("OEM_FACTORY_FIELD ".concat(String.valueOf(t))); }
        // 3. Activator from the TestInterface jar copy, through the boot loader, like BundleInfo.loadBundleActivator.
        try {
            Class k = Class.forName("projectionkeys.bundle.ProbeActivator");
            if (k.getClassLoader() != null) bad("ACTIVATOR_NOT_BOOT ".concat(String.valueOf(k.getClassLoader())));
            Object o = k.newInstance();
            if (o instanceof org.osgi.framework.BundleActivator) pass("ACTIVATOR"); else bad("ACTIVATOR_TYPE");
        } catch (Throwable t) { bad("ACTIVATOR ".concat(String.valueOf(t))); }
        // 4. Original TestInterface content still loads from the copy.
        String probe = a.length > 0 ? a[0] : null;
        if (probe != null) {
            try { Class.forName(probe, false, null); pass("TESTINTERFACE_ORIGINAL"); }
            catch (Throwable t) { bad("TESTINTERFACE_ORIGINAL ".concat(String.valueOf(t))); }
        }
        System.out.println(fail == 0 ? "PK_BP_ALL_PASS" : "PK_BP_FAILURES=".concat(String.valueOf(fail)));
    }
}
