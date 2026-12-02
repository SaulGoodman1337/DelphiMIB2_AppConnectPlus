package de.vw.mib.asl.api.navbap;
public interface ASLNavBAPAPI { void updateBapDistanceToNextManeuver(int a, int b, boolean c, int d); void updateBapTurnToInfo(String a, String b);
  void updateBapDistanceToDestination(int a, int b); void updateBapTimeToDestination2(int a, int b, int c); }
