package projectionkeys.bundle;

import org.osgi.framework.BundleActivator;
import org.osgi.framework.BundleContext;

/** v0.11 probe only: proves the HMI bundle loader could instantiate a class from the TestInterface jar copy. Does nothing. */
public final class ProbeActivator implements BundleActivator {
    public static volatile int starts;
    public void start(BundleContext c) { starts++; }
    public void stop(BundleContext c) { }
}
