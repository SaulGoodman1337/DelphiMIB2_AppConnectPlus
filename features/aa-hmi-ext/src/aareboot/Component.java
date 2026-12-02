package aareboot;

import aahmi.Log;
import de.vw.mib.asl.framework.api.dsiproxy.DSIProxy;
import de.vw.mib.asl.framework.api.dsiproxy.DSIProxyFactory;
import de.vw.mib.asl.framework.api.framework.ASLFrameworkFactory;
import de.vw.mib.genericevents.Target;
import java.io.File;
import org.dsi.ifc.base.DSIBase;
import org.dsi.ifc.powermanagement.DSIPowerManagement;

/**
 * Reboot on request (SD overlay AUTO_REBOOT after INSTALL_HMI_EXT).
 * Every 2 s: when /ramdisk/sdmods/hmi_reboot.req exists, it is renamed to
 * hmi_reboot.done (fires once; /ramdisk is RAM, so nothing survives the
 * reboot) and DSIPowerManagement.rebootSystem() is called through the
 * DSIProxy, the same call the VW SWDL targets make. If the request file
 * can neither be renamed nor deleted, nothing happens (no reboot loop).
 * Never writes anything persistent.
 */
public final class Component implements Runnable {
    static final String REQ = "/ramdisk/sdmods/hmi_reboot.req";
    static final String DONE = "/ramdisk/sdmods/hmi_reboot.done";
    /* any existing target works as the request owner; rebootSystem has no response */
    static final int[] TARGETS = { 1540002, 1540003 };

    public void run() {
        Log.i("aareboot v1 running");
        File req = new File(REQ);
        for (;;) {
            try {
                Thread.sleep(2000);
            } catch (Throwable e) {
            }
            try {
                if (req.exists() && consume(req, new File(DONE))) reboot();
            } catch (Throwable e) {
                Log.w("aareboot", e);
            }
        }
    }

    /** True only when the request is gone, so it can never fire twice. */
    static boolean consume(File req, File done) {
        if (done.exists()) done.delete();
        if (req.renameTo(done)) return true;
        if (req.delete()) return true;
        Log.i("aareboot: request file stuck, ignored");
        return false;
    }

    static void reboot() {
        Log.i("aareboot: reboot requested, calling DSIPowerManagement.rebootSystem()");
        DSIProxy proxy = DSIProxyFactory.getDSIProxyAPI().getDSIProxy();
        for (int i = 0; i < TARGETS.length; i++) {
            try {
                Target t = ASLFrameworkFactory.getASLFrameworkAPI().getServices().getGenericEvents()
                    .getEventDispatcher().getTarget(TARGETS[i]);
                if (t == null) continue;
                DSIBase s = proxy.getService(t, Class.forName("org.dsi.ifc.powermanagement.DSIPowerManagement"));
                if (s instanceof DSIPowerManagement) {
                    ((DSIPowerManagement) s).rebootSystem();
                    Log.i("aareboot: rebootSystem() sent");
                    return;
                }
            } catch (Throwable e) {
                Log.w("aareboot target", e);
            }
        }
        Log.i("aareboot: no DSIPowerManagement service, no reboot");
    }
}
