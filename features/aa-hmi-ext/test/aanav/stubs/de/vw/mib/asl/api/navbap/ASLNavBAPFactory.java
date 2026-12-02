package de.vw.mib.asl.api.navbap;
public class ASLNavBAPFactory { public static java.util.List log = new java.util.ArrayList();
  public static ASLNavBAPAPI getNavBAPApi() { return new ASLNavBAPAPI() {
    public void updateBapDistanceToNextManeuver(int a, int b, boolean c, int d) { log.add("741 " + a + " " + b + " " + c + " " + d); }
    public void updateBapTurnToInfo(String a, String b) { log.add("744 " + a + "|" + b); }
    public void updateBapDistanceToDestination(int a, int b) { log.add("749 " + a + " " + b); }
    public void updateBapTimeToDestination2(int a, int b, int c) { log.add("750 " + a + ":" + b); } }; } }
