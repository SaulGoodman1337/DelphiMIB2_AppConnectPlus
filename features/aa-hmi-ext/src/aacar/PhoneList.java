package aacar;

import aahmi.Log;
import de.vw.mib.asl.framework.api.framework.ASLFrameworkFactory;
import de.vw.mib.bap.mqbab2.common.api.APIFactory;
import de.vw.mib.bap.mqbab2.common.api.BAPFunctionControlUnitExt;
import de.vw.mib.bap.mqbab2.common.api.adapter.AbstractBAPDataPool;
import de.vw.mib.bap.mqbab2.common.api.phone.PhoneService;
import de.vw.mib.bap.mqbab2.common.api.stages.BAPStage;
import de.vw.mib.bap.mqbab2.telephone.controller.TelephoneTarget;
import de.vw.mib.bap.mqbab2.telephone.functions.DialNumber;
import de.vw.mib.genericevents.Target;
import java.lang.reflect.Field;

/**
 * Vehicle values as a list in the cluster phone menu, like the FISCON box
 * (it acts as a phone module). The OEM BAP FavoriteList (telephone target
 * 1540004, function 60) builds its array from PhoneService.getPhonePresets().
 * We put a delegating PhoneService into APIFactory (private static field
 * phoneService, BAP side only; getPhonePresets has no other user) and let
 * the OEM function do the array protocol (positions, changed arrays).
 * During a call (or with phone=0) the real favourites are returned.
 *
 * Selecting an entry in the cluster sends BAP DialNumber (function 26) with
 * the entry's number. DialNumber compares it with the emergency number
 * (ours never match, they have no digits) and then calls
 * PhoneService.setNumberForDailing(), which our wrapper swallows for every
 * marker number (Menu.isMarker), independent of any state. The selection
 * goes to the menu (open sub list / back) and DialNumber is ended right away
 * with its own "dialing failed" HMI event (163), so no call is ever set up.
 */
final class PhoneList {
    static final int TELEPHONE_TARGET = 1540004, FAVORITE_LIST = 60, DIAL_NUMBER = 26, MISSED = 46, RECEIVED = 47, DIALED = 48, COMBINED = 49, ACTIVE_USER = 17, NETWORK_PROVIDER = 20, HMI_DIALING_FAILED = 163;
    static final Menu menu = new Menu();
    static volatile Config cfg = new Config();
    static volatile boolean dirty, dirtyMenu;
    static volatile String lastSelection;

    private static PhoneServiceWrapper wrapper;
    private static int fails;
    private boolean lastCall;
    private int lastIcon = -1;

    /** Logger thread. Returns false if the wrapper cannot be installed. */
    static synchronized boolean install() {
        if (wrapper != null) return true;
        try {
            Field f = APIFactory.class.getDeclaredField("phoneService");
            f.setAccessible(true);
            Object cur = f.get(null);
            if (cur == null) return false;      /* BAP side not up yet: never create it ourselves */
            if (cur instanceof PhoneServiceWrapper) {
                wrapper = (PhoneServiceWrapper) cur;
                return true;
            }
            PhoneService orig = (PhoneService) cur;
            PhoneServiceWrapper w = new PhoneServiceWrapper(orig);
            f.set(null, w);
            wrapper = w;
            Log.i("aacar phone: PhoneService wrapper installed");
            return true;
        } catch (Throwable e) {
            if (fails++ < 10) Log.w("aacar phone install", e);
            return false;
        }
    }

    /** New list (null = OEM favourites). Refreshes the cluster when it changed. */
    /** Phone home screen texts (null = OEM). Refreshes the two BAP functions on change. */
    void home(String net, String dev) {
        PhoneServiceWrapper w = wrapper;
        if (w == null) return;
        boolean n = !eq(net, w.netText), d = !eq(dev, w.devText);
        w.netText = net;
        w.devText = dev;
        if (n || d) refresh(new int[] { NETWORK_PROVIDER, ACTIVE_USER });
    }

    static boolean eq(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }

    /** process(-1) on the given telephone BAP functions, on the BAP thread. */
    static void refresh(final int[] fs) {
        try {
            APIFactory.getAPIFactory().getThreadSwitchingService().enqueue(new Runnable() {
                public void run() {
                    for (int i = 0; i < fs.length; i++) {
                        try {
                            BAPStage s = stage(fs[i]);
                            if (s != null) s.process(-1);
                        } catch (Throwable e) {
                            if (fails++ < 10) Log.w("aacar phone refresh", e);
                        }
                    }
                }
            });
        } catch (Throwable e) {
            if (fails++ < 10) Log.w("aacar phone refresh enqueue", e);
        }
    }

    void update(Object[] presets, int where) {
        PhoneServiceWrapper w = wrapper;
        if (w == null) return;
        boolean call = false;
        try {
            call = w.d.isPhoneCallActive() || w.d.getCurrentPhoneCallCount() > 0;
        } catch (Throwable e) {
        }
        boolean changed = !same(presets, (Object[]) w.presets) || call != lastCall || where != w.where || PresetElement.icon != lastIcon;
        lastIcon = PresetElement.icon;
        int mask = where | w.where;     /* lists that show (or showed) the values */
        w.where = where;
        w.presets = presets;
        lastCall = call;
        if (changed) kick(mask);
    }

    /** Number or entry id from our list? Then it must never reach the phone. */
    static boolean isOurs(long id, String number) {
        if (Menu.isMarker(number)) return true;
        return id >= PresetElement.ID_BASE && id < PresetElement.ID_BASE + 0x10000L;
    }

    /** BAP thread, from the wrapper: entry selected in the cluster. */
    static void selected(String number) {
        String r;
        try {
            r = number == null ? "no number" : menu.select(cfg, number, System.currentTimeMillis());
        } catch (Throwable e) {
            r = "error";
        }
        lastSelection = Str.c(String.valueOf(number), " -> ", r);
        dirty = true;
        dirtyMenu = true;
        endDial();
    }

    /** Ends the pending DialNumber at once (as the OEM does on a failed dial). */
    static void endDial() {
        try {
            APIFactory.getAPIFactory().getThreadSwitchingService().enqueue(new Runnable() {
                public void run() {
                    try {
                        BAPStage s = stage(DIAL_NUMBER);
                        if (s instanceof DialNumber) ((DialNumber) s).processHMIEvent(HMI_DIALING_FAILED);
                    } catch (Throwable e) {
                        if (fails++ < 10) Log.w("aacar phone endDial", e);
                    }
                }
            });
        } catch (Throwable e) {
            if (fails++ < 10) Log.w("aacar phone endDial enqueue", e);
        }
    }

    static BAPStage stage(int function) {
        Target t = ASLFrameworkFactory.getASLFrameworkAPI().getServices().getGenericEvents()
            .getEventDispatcher().getTarget(TELEPHONE_TARGET);
        if (!(t instanceof TelephoneTarget)) return null;
        BAPFunctionControlUnitExt lcu = (BAPFunctionControlUnitExt) ((TelephoneTarget) t).getLogicalControlUnit();
        AbstractBAPDataPool pool = lcu.getContextDataPool();
        return pool.getStage(function);
    }

    /** "fav=3 calls=0 ..." how often the cluster read each list (diagnostics). */
    static String asked() {
        PhoneServiceWrapper w = wrapper;
        if (w == null) return null;
        int[] a = w.asked;
        StringBuffer s = new StringBuffer("phone asked:");
        String[] n = { " fav=", " calls=", " missed=", " dialed=", " received=" };
        for (int i = 0; i < a.length; i++) {
            s.append(n[i]);
            s.append(a[i]);
        }
        return s.toString();
    }

    static boolean same(Object[] a, Object[] b) {
        if (a == null || b == null) return a == b;
        if (a.length != b.length) return false;
        for (int i = 0; i < a.length; i++) {
            PresetElement x = (PresetElement) a[i], y = (PresetElement) b[i];
            if (x.id != y.id || !x.name.equals(y.name) || !x.number.equals(y.number)) return false;
        }
        return true;
    }

    /** OEM FavoriteList recomputes and sends the delta, on the BAP thread. */
    static void kick() {
        kick(31);
    }

    /** Only the lists in the mask (PhoneServiceWrapper bits): fewer list rebuilds. */
    static void kick(final int mask) {
        try {
            APIFactory.getAPIFactory().getThreadSwitchingService().enqueue(new Runnable() {
                public void run() {
                    try {
                        int[] fs = { FAVORITE_LIST, COMBINED, MISSED, DIALED, RECEIVED };
                        for (int i = 0; i < fs.length; i++) {
                            if ((mask & (1 << i)) == 0) continue;
                            try {
                                BAPStage s = stage(fs[i]);
                                if (s != null) s.process(-1);
                            } catch (Throwable e) {
                                if (fails++ < 10) Log.w("aacar phone kick", e);
                            }
                        }
                    } catch (Throwable e) {
                        if (fails++ < 10) Log.w("aacar phone kick", e);
                    }
                }
            });
        } catch (Throwable e) {
            if (fails++ < 10) Log.w("aacar phone enqueue", e);
        }
    }
}
