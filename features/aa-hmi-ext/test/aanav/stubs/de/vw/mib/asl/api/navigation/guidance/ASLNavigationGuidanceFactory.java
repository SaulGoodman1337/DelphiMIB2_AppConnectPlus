package de.vw.mib.asl.api.navigation.guidance;
public class ASLNavigationGuidanceFactory { public static int state;
  public static ASLNavigationGuidanceAPI getNavigationGuidanceApi() { return new ASLNavigationGuidanceAPI() { public int getGuidanceState() { return state; } }; } }
