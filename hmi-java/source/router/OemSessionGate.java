import de.vw.mib.asl.internal.smartphoneintegration.common.SmartPhoneIntegrationGlobalProperyAccessor;
import de.vw.mib.asl.internal.smartphoneintegration.common.DeviceASLExtended;

/** Read-only connection classification derived from the H29 OEM DSIHandler.
 * NOT a display, speech or telephone permission grant. Call on OEM owning thread. */
public final class OemSessionGate {
    private OemSessionGate() {}
    public static int classify(int asl, int dsi, int id, int method, boolean switching,
                               boolean busReset, boolean internalCall) {
        if (asl != 5 || dsi != 2 || id < 0 || switching || busReset || internalCall)
            return ProjectionDispatcher.NONE;
        if (method == 8) return ProjectionDispatcher.AA;
        if (method == 4) return ProjectionDispatcher.CP;
        return ProjectionDispatcher.NONE;
    }
    public static int read(SmartPhoneIntegrationGlobalProperyAccessor a) {
        if (a == null) return ProjectionDispatcher.NONE;
        try {
            DeviceASLExtended d = a.getCurrentConnectedDevice();
            if (d == null) return ProjectionDispatcher.NONE;
            return classify(a.getCurrentConnectionState(), a.getDsiConnectionState(),
                d.getDeviceID(), d.getLastConnectionMethod(), a.isConnectionSwitchActive(),
                a.isBusResetActive(), a.isInternalHFPorOCUCallActive());
        } catch (RuntimeException e) { return ProjectionDispatcher.NONE; }
    }
}
