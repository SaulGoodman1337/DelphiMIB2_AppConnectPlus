package projectionkeys.bundle;

import de.vw.mib.asl.api.phone.ASLPhoneFactory;
import de.vw.mib.asl.api.system.ASLSystemAPI;
import de.vw.mib.asl.api.system.ASLSystemFactory;
import de.vw.mib.asl.framework.api.displaymanagement.ASLDisplaymanagementAPI;
import de.vw.mib.asl.framework.api.displaymanagement.ASLDisplaymanagementFactory;
import de.vw.mib.asl.framework.api.displaymanagement.displayable.DisplayableService;
import de.vw.mib.asl.framework.api.dsiproxy.DSIProxy;
import de.vw.mib.asl.internal.smartphoneintegration.common.DeviceASLExtended;
import de.vw.mib.asl.internal.smartphoneintegration.common.SmartPhoneIntegrationGlobalProperyAccessor;
import de.vw.mib.asl.internal.system.util.KeyFilter;
import de.vw.mib.genericevents.Target;
import org.dsi.ifc.androidauto2.DSIAndroidAuto2;
import org.dsi.ifc.carplay.DSICarplay;
import projectionkeys.active.ActiveSwitch;
import projectionkeys.active.CategorySender;

/** v0.11 permission logic, read-only OEM state, no woven hooks.
 * VOICE (13/50, 4/50): short press is handed to the OEM as a long press while AA or CarPlay is connected.
 * PHONE/NAV/MEDIA (13/3, 13/4, 13/1) and wheel PHONE (4/53): checked and logged only (dry run, see CATEGORY_LIVE). */
final class Host11 implements ActiveSwitch.Host {
    static final boolean CATEGORY_LIVE = false;
    volatile String reason;
    private final DSIProxy proxy;
    private final Target owner;
    private Object aaEndpoint, cpEndpoint;

    Host11(DSIProxy proxy, Target owner) { this.proxy = proxy; this.owner = owner; }

    private Object deny(String r) { reason = r; return null; }

    static final class Permit {
        final int method, device; final boolean voice; final Object endpoint;
        Permit(int m, int d, boolean v, Object e) { method = m; device = d; voice = v; endpoint = e; }
    }

    public Object permit(int b, int k) {
        boolean category = b == 13 && (k == 1 || k == 3 || k == 4) || b == 4 && k == 53;
        boolean voice = (b == 13 || b == 4) && k == 50;
        if (!(category || voice)) return deny("UNSUPPORTED");
        if (!PkLog.armed) return deny("MODE_OFF");
        try {
            if (KeyFilter.getKeyFilter() != null) return deny("OEM_KEY_FILTER");
            ASLSystemAPI sys = ASLSystemFactory.getSystemApi();
            if (sys == null || sys.getEmergencyAnnouncementService().isEmergencyAnnouncementInProgress()) return deny("SYSTEM_PRIORITY");
            if (ASLPhoneFactory.getPhoneApi().isCallsActive()) return deny("OEM_CALL");
            SmartPhoneIntegrationGlobalProperyAccessor a = SmartPhoneIntegrationGlobalProperyAccessor.getInstance();
            int cs = a.getCurrentConnectionState(), ds = a.getDsiConnectionState();
            if (cs != 5 || ds != 2) return deny(new StringBuffer("SPI_STATE ").append(cs).append('/').append(ds).toString());
            if (a.isConnectionSwitchActive() || a.isBusResetActive() || a.isInternalHFPorOCUCallActive() || a.isCarPlayConnectionConfirmPopupActive()) return deny("SPI_TRANSITION");
            DeviceASLExtended dev = a.getCurrentConnectedDevice();
            if (dev == null || dev.getDeviceID() < 0) return deny("NO_DEVICE");
            int m = dev.getLastConnectionMethod();
            if (m != 8 && m != 4) return deny(PkLog.s("METHOD ", String.valueOf(m)));
            if (voice) { reason = m == 8 ? "VOICE_AA" : "VOICE_CP"; return new Permit(m, dev.getDeviceID(), true, null); }
            String ctx = sys.getSystemStateService().getCurrentLastContentId();
            if (!"HMI_SMARTPHONEINTEGRATION".equals(ctx)) return deny(PkLog.s("CONTEXT ", ctx));
            ASLDisplaymanagementAPI dm = ASLDisplaymanagementFactory.getDisplaymanagementApi();
            if (dm == null || dm.isInitialSwitchContextPending()) return deny("DISPLAY_TRANSITION");
            DisplayableService d = dm.getDisplayableService();
            if (d == null || !d.isDisplayableShown(4) || d.isDisplayableShown(2) || d.isDisplayableShown(1) || d.isDisplayableShown(3)) return deny("DISPLAY_NOT_EXCLUSIVE_PROJECTION");
            // 0.11: dry run. DSIProxy service calls are only accepted from the owner target's ASL task thread, and this
            // code runs on the DSI side. Category keys stay OEM; the log shows whether the remap would have fired.
            if (!CATEGORY_LIVE) return deny(m == 8 ? "CATEGORY_READY_AA_DRYRUN" : "CATEGORY_READY_CP_DRYRUN");
            Object ep = endpoint(m);
            if (ep == null) return deny("NO_ENDPOINT");
            reason = m == 8 ? "CATEGORY_AA" : "CATEGORY_CP";
            return new Permit(m, dev.getDeviceID(), false, ep);
        } catch (Throwable t) { return deny(PkLog.s("OEM_STATE ", t)); }
    }

    private Object endpoint(int m) throws Exception {
        if (m == 8) {
            if (aaEndpoint == null) aaEndpoint = proxy.getService(owner, Class.forName("org.dsi.ifc.androidauto2.DSIAndroidAuto2"));
            return aaEndpoint instanceof DSIAndroidAuto2 ? aaEndpoint : null;
        }
        if (cpEndpoint == null) cpEndpoint = proxy.getService(owner, Class.forName("org.dsi.ifc.carplay.DSICarplay"));
        return cpEndpoint instanceof DSICarplay ? cpEndpoint : null;
    }

    public boolean same(Object x, Object y) {
        if (!(x instanceof Permit) || !(y instanceof Permit)) return false;
        Permit a = (Permit) x, b = (Permit) y;
        return a.method == b.method && a.device == b.device && a.voice == b.voice && a.endpoint == b.endpoint;
    }

    public int send(Object permit, int b, int k) {
        Permit p = (Permit) permit;
        if (p.voice) return ActiveSwitch.OEM_LONG;
        int r = CategorySender.send(p.method, p.endpoint, k == 53 ? 3 : k);
        reason = r == ActiveSwitch.SENT ? (p.method == 8 ? "SENT_AA" : "SENT_CP") : PkLog.s("SEND_RESULT ", String.valueOf(r));
        return r;
    }
}
