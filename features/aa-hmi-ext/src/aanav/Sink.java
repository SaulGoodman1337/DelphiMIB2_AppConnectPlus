package aanav;

import de.vw.mib.asl.api.navbap.ASLNavBAPAPI;
import de.vw.mib.asl.api.navbap.ASLNavBAPFactory;
import de.vw.mib.asl.api.navigation.guidance.ASLNavigationGuidanceAPI;
import de.vw.mib.asl.api.navigation.guidance.ASLNavigationGuidanceFactory;
import de.vw.mib.asl.framework.internal.framework.GenericCollector;
import de.vw.mib.asl.framework.internal.framework.ServiceManager;
import generated.de.vw.mib.asl.internal.ListManager;

/**
 * Writes the AA maneuver into the same ASL lists the OEM navigation fills for the
 * cluster (owner decision 30.11.2026, option A with strict arbitration):
 *   751/838 ManeuverDescriptor (mainElement, direction, zLevel, sideStreets)
 *   744 TurnToInfo, 741 DistanceToNextManeuver (meters, unit 0 like the OEM)
 *   749 DistanceToDestination, 750/RTT TimeToDestination (AA 1.7 only, cfg dest)
 *   datapool 732 RouteGuidanceState := 1 while showing (never 2), 0 on release.
 * Never writes while the OEM navigation guides; on OEM takeover it only stops.
 * All methods run on the BAP thread (ThreadSwitchingService).
 */
final class Sink {
    static final int DP_RG_STATE = 732, L_DIST = 741, L_TURNTO = 744, L_MANEUVER = 751, L_MANEUVER2 = 838;

    /**
     * DistanceToDestination unit 255 = "meters, NAVSD converts" (cnv2Distance1Kilometers by the radio's unit
     * setting). Any other unit is passed through raw: unit 0 showed 6973 m as "697 m" (device 30.11. 20:39).
     */
    static final int UNIT_CONVERT = 255;

    private boolean owned;
    private int lastMain = -1, lastDir = -1, lastMeters = -2;
    private String lastRoad, lastSign;
    private int lastDestM = -1, lastDestS = -1;

    boolean owned() {
        return owned;
    }

    /** OEM route guidance active? Errors count as active (fail safe). */
    static boolean oemGuiding() {
        try {
            ASLNavigationGuidanceAPI g = ASLNavigationGuidanceFactory.getNavigationGuidanceApi();
            return g == null || g.getGuidanceState() != 0;
        } catch (Throwable e) {
            return true;
        }
    }

    /** @param again resend: write everything again although unchanged (lost/overwritten cluster update). */
    void show(int main, int dir, int meters, boolean bar, int barPct, String road, String sign, boolean again) {
        if (again && owned) {
            ServiceManager.aslPropertyManager.valueChangedInteger(DP_RG_STATE, 1);
            lastMain = lastDir = -1;
            lastMeters = -2;
            lastRoad = lastSign = null;
            lastDestM = lastDestS = -2;
        }
        if (!owned) {
            ServiceManager.aslPropertyManager.valueChangedInteger(DP_RG_STATE, 1);
            owned = true;
            lastMain = lastDir = -1;
            lastMeters = -2;
            lastRoad = lastSign = null;
            lastDestM = lastDestS = -1;
        }
        if (main != lastMain || dir != lastDir) {
            maneuver(main, dir);
            lastMain = main;
            lastDir = dir;
        }
        ASLNavBAPAPI api = ASLNavBAPFactory.getNavBAPApi();
        if (!road.equals(lastRoad) || !sign.equals(lastSign)) {
            api.updateBapTurnToInfo(road, sign);
            lastRoad = road;
            lastSign = sign;
        }
        if (meters != lastMeters) {
            api.updateBapDistanceToNextManeuver(meters < 0 ? 0 : meters, 0, bar, bar ? barPct : 0);
            lastMeters = meters;
        }
    }

    /**
     * Distance (m) and remaining time (s) to the destination, from AA 1.7 0x8007; -1 = unknown.
     * 749 DistanceToDestination (meters, unit 255 = NAVSD converts), 750 + RTT list via TimeToDestination2(h, min):
     * the OEM adds the remaining time to the radio clock for the ETA. Only on change.
     */
    void destination(int meters, int seconds) {
        if (!owned) return;
        ASLNavBAPAPI api = ASLNavBAPFactory.getNavBAPApi();
        if (meters != lastDestM && (meters >= 0 || lastDestM >= 0)) {
            api.updateBapDistanceToDestination(meters < 0 ? 0 : meters, UNIT_CONVERT);
        }
        lastDestM = meters;
        int min = seconds < 0 ? -1 : (seconds + 30) / 60;
        int lastMin = lastDestS < 0 ? -1 : (lastDestS + 30) / 60;
        if (min != lastMin || (lastDestS == -1 && seconds >= 0)) {
            if (min < 0) api.updateBapTimeToDestination2(-1, -1, 0);
            else api.updateBapTimeToDestination2(min / 60, min % 60, 0);
        }
        lastDestS = seconds;
    }

    /** AA guidance ended. With oemNow the OEM owns the cluster already: touch nothing. */
    void release(boolean oemNow) {
        if (!owned) return;
        owned = false;
        if (oemNow) return;
        maneuver(Mapper.NO_SYMBOL, 0);
        ASLNavBAPAPI api = ASLNavBAPFactory.getNavBAPApi();
        api.updateBapTurnToInfo("", "");
        api.updateBapDistanceToNextManeuver(0, 0, false, 0);
        if (lastDestM >= 0) api.updateBapDistanceToDestination(0, UNIT_CONVERT);
        if (lastDestS >= 0) api.updateBapTimeToDestination2(-1, -1, 0);
        lastDestM = lastDestS = -1;
        ServiceManager.aslPropertyManager.valueChangedInteger(DP_RG_STATE, 0);
    }

    private static void maneuver(int main, int dir) {
        GenericCollector c = new GenericCollector();
        c.setIntItem(0, main);
        c.setIntItem(1, dir);
        c.setIntItem(2, 0);
        c.setStringItem(3, "");
        GenericCollector[] a = new GenericCollector[] {c};
        ListManager.getGenericASLList(L_MANEUVER).updateList(a);
        ListManager.getGenericASLList(L_MANEUVER2).updateList(a);
    }
}
