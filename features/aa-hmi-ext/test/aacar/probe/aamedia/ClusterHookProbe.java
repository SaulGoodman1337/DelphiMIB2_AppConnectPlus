package aamedia;

import de.vw.mib.bap.mqbab2.generated.audiosd.serializer.CurrentStationInfo_Status;

/** Package-private access to ClusterHook for the aacar host test. */
public class ClusterHookProbe {
    public static int checks;

    static void check(boolean c, String what) {
        checks++;
        if (!c) throw new RuntimeException("FAILED: " + what);
    }

    public static void run() {
        CurrentStationInfo_Status s = new CurrentStationInfo_Status();
        s.primaryInformation.setContent("SWR3");
        s.pi_Type = 6;
        check(ClusterHook.overrideAll(s, new String[] { "Oel 95", "14.4 V", "", "" }, 72), "override");
        check(String.valueOf(s.primaryInformation).equals("Oel 95") && s.pi_Type == 72, "line 1");
        check(String.valueOf(s.secondaryInformation).equals("14.4 V") && s.si_Type == 73, "line 2");
        check(String.valueOf(s.tertiaryInformation).equals("") && s.ti_Type == 0 && s.qi_Type == 0, "empty lines");
        check(!ClusterHook.overrideAll(s, null, 72), "null untouched");
        StringBuffer b = new StringBuffer();
        for (int i = 0; i < 40; i++) b.append("ä");
        String f = ClusterHook.fit(b.toString());
        check(f.length() == 35, "70 byte cut keeps whole UTF-8 chars");
        check(ClusterHook.fit("abc").equals("abc") && ClusterHook.fit(null).equals(""), "fit short");
        /* the existing AA rule is unchanged */
        CurrentStationInfo_Status aa = new CurrentStationInfo_Status();
        aa.primaryInformation.setContent("Android Auto");
        aa.pi_Type = 72;
        check(!ClusterHook.rewrite(aa, null), "AA rule without data");
    }
}
