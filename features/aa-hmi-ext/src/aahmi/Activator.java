package aahmi;

import org.osgi.framework.BundleActivator;
import org.osgi.framework.BundleContext;

/**
 * Shared HMI extension bundle (bundles.properties id 77, Lateload).
 * start() only spawns one thread and returns; it never throws. The OEM
 * lateload runner (StartupManager) catches only Exception, an Error would
 * skip its "lateload finished" event, so everything here catches Throwable.
 * Components are optional classes with a public no-arg constructor that
 * implement Runnable: aamedia.Component (title/cover), aanav.Component (nav),
 * aacar.Component (vehicle values logger and MFA page), aakeys.Component
 * (key logger and remapping), aareboot.Component (reboot on request file), aaapp.Component (vehicle app files),
 * aaradio.Component (VW tuner bridge for the AA radio channel), aawlan.Component (WLAN credentials from the app -> DSIWLAN connect),
 * aatouch.Component (touch latency measuring + ABT settings while AA is in front),
 * aasound.Component (VW sound menu values/commands for the AA app page "Sound"),
 * aanotif.Component (phone notifications + playlist from AppConnect+ in the MFA),
 * aasetup.Component (VW vehicle settings menu for the AA app page "Fahrzeug-Einstellungen").
 */
public final class Activator implements BundleActivator, Runnable {
    private static final String[] COMPONENTS = { "aamedia.Component", "aanav.Component", "aacar.Component", "aakeys.Component", "aareboot.Component", "aaapp.Component", "aaradio.Component", "aawlan.Component", "aatouch.Component", "aasound.Component", "aasetup.Component", "aanotif.Component" };

    public void start(BundleContext context) {
        try {
            Thread t = new Thread(this, "AAHmiExt");
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY + 1);
            t.start();
        } catch (Throwable e) {
            Log.w("start", e);
        }
    }

    public void stop(BundleContext context) {
    }

    public void run() {
        try {
            Thread.sleep(5000);
        } catch (Throwable e) {
        }
        Log.i("AAHmiExt v1 started");
        for (int i = 0; i < COMPONENTS.length; i++) {
            try {
                if (Log.disabled(COMPONENTS[i])) {
                    Log.i2("disabled by switch: ", COMPONENTS[i]);
                    continue;
                }
                Class c = Class.forName(COMPONENTS[i]);
                Runnable r = (Runnable) c.newInstance();
                Thread t = new Thread(r, COMPONENTS[i]);
                t.setDaemon(true);
                t.setPriority(Thread.MIN_PRIORITY + 1);
                t.start();
                Log.i2("component started: ", COMPONENTS[i]);
            } catch (ClassNotFoundException e) {
                Log.i2("component not present: ", COMPONENTS[i]);
            } catch (Throwable e) {
                Log.w(COMPONENTS[i], e);
            }
        }
    }
}
