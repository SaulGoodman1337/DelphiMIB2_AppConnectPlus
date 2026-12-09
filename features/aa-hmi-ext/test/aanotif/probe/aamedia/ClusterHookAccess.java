package aamedia;

import de.vw.mib.bap.mqbab2.generated.audiosd.serializer.CurrentStationInfo_Status;

/** Checks that the notification popup lines go through overrideAll like the vehicle page. */
public class ClusterHookAccess {
    public static boolean ok() {
        CurrentStationInfo_Status s = new CurrentStationInfo_Status();
        s.primaryInformation.setContent("Android Auto");
        s.pi_Type = 72;
        boolean r = ClusterHook.overrideAll(s, new String[] { "WhatsApp: Anna", "Hallo" }, ClusterHook.PI_TITLE);
        return r && String.valueOf(s.primaryInformation).equals("WhatsApp: Anna") && String.valueOf(s.secondaryInformation).equals("Hallo") && s.ti_Type == 0;
    }
}
