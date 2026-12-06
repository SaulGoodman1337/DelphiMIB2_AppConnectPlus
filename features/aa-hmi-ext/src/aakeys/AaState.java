package aakeys;

import de.vw.mib.asl.framework.api.dsiproxy.DSIProxyInterceptor;
import org.dsi.ifc.androidauto2.CallState;

/**
 * Passive interceptor on DSIAndroidAuto2Listener (what the native AA process
 * tells the OEM HMI). Recognised by argument types, so no method names are
 * needed: videoAvailable(boolean,int) and updateCallState(CallState[],int).
 * Always returns true: the OEM delivery is never changed.
 */
final class AaState implements DSIProxyInterceptor {
    volatile boolean videoSeen;
    volatile boolean video;
    volatile int calls;
    volatile String lastCalls = "-";

    public boolean before(String type, int instance, int method, Object[] args) {
        try {
            if (args == null || args.length == 0) return true;
            Object a = args[0];
            if (a instanceof Boolean && args.length == 2) {
                video = ((Boolean) a).booleanValue();
                videoSeen = true;
                aahmi.AaSession.video(video);
                Component.note(video ? "AA videoAvailable=1" : "AA videoAvailable=0");
            } else if (a instanceof CallState[]) {
                CallState[] c = (CallState[]) a;
                int n = 0;
                StringBuffer s = new StringBuffer("AA calls:");
                if (c != null) {
                    for (int i = 0; i < c.length; i++) {
                        if (c[i] == null) continue;
                        s.append(' ');
                        s.append(c[i].status);
                        if (c[i].status != 0) n++;
                    }
                }
                calls = n;
                lastCalls = s.toString();
                Component.note(lastCalls);
            }
        } catch (Throwable e) {
            /* never disturb the OEM delivery */
        }
        return true;
    }

    public void after(String type, int instance, int method, Object[] args) {
    }
}
