package projectionkeys.bundle;

import org.osgi.framework.BundleActivator;
import org.osgi.framework.BundleContext;

/** v0.11 lateload bundle entry. Must never throw: the OEM lateload thread only catches BundleException.
 * Only java.* and org.osgi types are touched here; all OEM work happens on a separate daemon thread. */
public final class PkActivator implements BundleActivator {
    private volatile Object installer;
    public void start(BundleContext c) {
        try {
            Thread t = new Thread((Runnable) (installer = Class.forName("projectionkeys.bundle.Installer").newInstance()), "PK_Installer");
            ((Installer) installer).context = c;
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY);
            t.start();
        } catch (Throwable e) {
            try { System.out.println("PK_ACTIVATOR_FAILED ".concat(String.valueOf(e))); } catch (Throwable x) { }
        }
    }
    public void stop(BundleContext c) {
        try { Object i = installer; if (i != null) ((Installer) i).shutdown(); } catch (Throwable e) { }
    }
}
