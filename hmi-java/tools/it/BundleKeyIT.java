package projectionkeys.bundle;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import org.dsi.ifc.keypanel.DSIKeyPanelListener;
import projectionkeys.active.ActiveSwitch;

/** Host test of the v0.11 interceptor: what reaches the OEM (passed through or injected) for each gesture. */
public final class BundleKeyIT {
    static final List<String> injected = new ArrayList<>();
    static int checks;
    static Object permitResult; static int sendResult;
    static void eq(Object want, Object got, String what) { checks++; if (!want.equals(got)) throw new AssertionError(what + ": want " + want + " got " + got); }

    public static void main(String[] a) {
        DSIKeyPanelListener inject = (DSIKeyPanelListener) Proxy.newProxyInstance(BundleKeyIT.class.getClassLoader(), new Class[]{DSIKeyPanelListener.class},
            (p, m, args) -> { if (m.getName().equals("updateKey2")) injected.add(args[0] + "/" + args[1] + ":" + args[2]); return null; });
        ActiveSwitch.Host host = new ActiveSwitch.Host() {
            public Object permit(int b, int k) { return permitResult; }
            public boolean same(Object x, Object y) { return x != null && x == y; }
            public int send(Object p, int b, int k) { return sendResult; }
        };
        KeyInterceptor ki = new KeyInterceptor(inject, host);
        Object P = new Object();
        // unsupported key: untouched
        permitResult = P; eq(true, ki.before("updateKey2", 0, 0, ev(13, 9, 1)), "other key passes"); eq(0, injected.size(), "nothing injected");
        eq(true, ki.before("updateEncoder2", 0, 0, ev(13, 50, 1)), "other method passes");
        // no permit: VOICE passes untouched
        permitResult = null; eq(true, ki.before("updateKey2", 0, 0, ev(13, 50, 1)), "voice no permit press");
        eq(true, ki.before("updateKey2", 0, 0, ev(13, 50, 0)), "voice no permit release"); eq(0, injected.size(), "nothing injected 2");
        // VOICE short with permit: press held, release becomes OEM press+long+long-release
        permitResult = P; sendResult = ActiveSwitch.OEM_LONG;
        eq(false, ki.before("updateKey2", 0, 0, ev(4, 50, 2)), "voice press (raw state 2) held");
        eq(0, injected.size(), "held: nothing yet");
        eq(false, ki.before("updateKey2", 0, 0, ev(4, 50, 0)), "voice release dropped");
        eq("[4/50:1, 4/50:3, 4/50:100]", injected.toString(), "voice short -> OEM long"); injected.clear();
        // VOICE real long press: OEM sees press+long, then its own long-release
        eq(false, ki.before("updateKey2", 0, 0, ev(13, 50, 1)), "long press held");
        eq(false, ki.before("updateKey2", 0, 0, ev(13, 50, 3)), "long state replaced");
        eq("[13/50:1, 13/50:3]", injected.toString(), "long press -> OEM press+long"); injected.clear();
        eq(true, ki.before("updateKey2", 0, 0, ev(13, 50, 100)), "long release passes");
        // category sent to phone: OEM sees nothing
        sendResult = ActiveSwitch.SENT;
        eq(false, ki.before("updateKey2", 0, 0, ev(13, 3, 1)), "phone press held");
        eq(false, ki.before("updateKey2", 0, 0, ev(13, 3, 0)), "phone release dropped"); eq(0, injected.size(), "sent: OEM sees nothing");
        // category not sent: OEM gets the short press back
        sendResult = ActiveSwitch.NO_SEND;
        ki.before("updateKey2", 0, 0, ev(13, 4, 1)); ki.before("updateKey2", 0, 0, ev(13, 4, 0));
        eq("[13/4:1, 13/4:0]", injected.toString(), "not sent -> OEM short press"); injected.clear();
        // other key while one is held: held gesture cancelled, other key passes, release of held key drained
        sendResult = ActiveSwitch.SENT;
        ki.before("updateKey2", 0, 0, ev(13, 1, 1));
        eq(true, ki.before("updateKey2", 0, 0, ev(13, 9, 1)), "other key during hold passes");
        eq(false, ki.before("updateKey2", 0, 0, ev(13, 1, 0)), "cancelled release drained"); eq(0, injected.size(), "drain: nothing injected");
        // injected events re-entering the interceptor on the same thread pass untouched
        DSIKeyPanelListener[] self = new DSIKeyPanelListener[1];
        List<Boolean> reentry = new ArrayList<>();
        KeyInterceptor[] k2 = new KeyInterceptor[1];
        self[0] = (DSIKeyPanelListener) Proxy.newProxyInstance(BundleKeyIT.class.getClassLoader(), new Class[]{DSIKeyPanelListener.class},
            (p, m, args) -> { if (m.getName().equals("updateKey2")) reentry.add(k2[0].before("updateKey2", 0, 0, args)); return null; });
        k2[0] = new KeyInterceptor(self[0], host); sendResult = ActiveSwitch.OEM_LONG;
        k2[0].before("updateKey2", 0, 0, ev(13, 50, 1)); k2[0].before("updateKey2", 0, 0, ev(13, 50, 0));
        eq("[true, true, true]", reentry.toString(), "re-entry passes");
        System.out.println("BUNDLE_KEY_IT_PASS checks=" + checks);
    }
    static Object[] ev(int b, int k, int s) { return new Object[]{b, k, s, 0, 0}; }
}
