package projectionkeys.bundle;

import java.lang.reflect.Field;
import org.osgi.framework.BundleContext;
import org.osgi.framework.ServiceReference;
import de.vw.mib.asl.framework.api.dsiproxy.DSIProxy;
import de.vw.mib.asl.framework.api.dsiproxy.DSIProxyAPI;
import de.vw.mib.asl.framework.api.dsiproxy.DSIProxyFactory;
import org.dsi.ifc.keypanel.DSIKeyPanelListener;

/** Registers the key interceptor through the OEM DSIProxy listener-interceptor API. No OEM class or field is replaced.
 * Finds the OEM response-listener proxy for DSIKeyPanelListener (an OSGi service registered by the ASL DSI skeleton);
 * extra key events are delivered through that proxy, i.e. exactly like events coming from the key panel. */
final class Installer implements Runnable {
    volatile BundleContext context;
    private volatile DSIProxy proxy;
    private volatile Class keyIfc;
    private volatile KeyInterceptor interceptor;
    private volatile boolean down;

    public void run() {
        Thread logger = new Thread(PkLog.runner(), "PK_Log");
        logger.setDaemon(true); logger.setPriority(Thread.MIN_PRIORITY); logger.start();
        PkLog.log("PK 0.11 start");
        try {
            for (int i = 0; i < 300 && !down; i++) { // up to ~10 minutes
                if (tryInstall()) return;
                try { Thread.sleep(2000); } catch (InterruptedException e) { return; }
            }
            PkLog.log("INSTALL_GAVE_UP");
        } catch (Throwable t) { PkLog.log(PkLog.s("INSTALL_FAILED ", t)); }
    }

    private boolean tryInstall() throws Exception {
        DSIProxyAPI api = DSIProxyFactory.getDSIProxyAPI();
        DSIProxy p = api == null ? null : api.getDSIProxy();
        Object target = keyPanelTarget();
        if (p == null || target == null) return false;
        DSIKeyPanelListener inject = findKeyPanelProxy();
        if (inject == null) return false;
        Class k = Class.forName("org.dsi.ifc.keypanel.DSIKeyPanelListener");
        KeyInterceptor ki = new KeyInterceptor(inject, new Host11(p, (de.vw.mib.genericevents.Target) target));
        p.addListenerInterceptor(k, ki);
        proxy = p; keyIfc = k; interceptor = ki;
        PkLog.log(PkLog.s("INSTALLED inject=", inject.getClass().getName()));
        if (down) shutdown();
        return true;
    }

    /** ASLSystemFactory.systemKeyPanelHandlingInstance, read only. Never calls the factory (it would create one). */
    static Object keyPanelTarget() throws Exception {
        Class f = Class.forName("de.vw.mib.asl.api.system.ASLSystemFactory");
        Field fl = f.getDeclaredField("systemKeyPanelHandlingInstance");
        fl.setAccessible(true);
        return fl.get(null);
    }

    private DSIKeyPanelListener findKeyPanelProxy() throws Exception {
        BundleContext c = context;
        if (c == null) return null;
        ServiceReference[] refs = c.getServiceReferences("org.dsi.ifc.base.DSIListener", null);
        if (refs == null) return null;
        DSIKeyPanelListener found = null; int n = 0;
        for (int i = 0; i < refs.length; i++) {
            Object o = c.getService(refs[i]);
            if (o instanceof DSIKeyPanelListener) {
                n++;
                if (found == null) found = (DSIKeyPanelListener) o;
                String[] keys = refs[i].getPropertyKeys();
                StringBuffer b = new StringBuffer("KEYPANEL_PROXY");
                for (int j = 0; keys != null && j < keys.length; j++) b.append(' ').append(keys[j]).append('=').append(refs[i].getProperty(keys[j]));
                PkLog.log(b.toString());
            } else if (o != null) c.ungetService(refs[i]);
        }
        if (n != 1) { PkLog.log(PkLog.s("KEYPANEL_PROXY_COUNT ", String.valueOf(n))); return null; }
        return found;
    }

    void shutdown() {
        down = true; PkLog.stop = true;
        try { DSIProxy p = proxy; KeyInterceptor ki = interceptor; if (p != null && ki != null) { ki.enabled = false; p.removeListenerInterceptor(keyIfc, ki); } }
        catch (Throwable t) { }
    }
}
