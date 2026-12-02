package de.vw.mib.bap.mqbab2.common.api;
public class APIFactory { static APIFactory f = new APIFactory(); public static APIFactory getAPIFactory() { return f; }
  public TS getThreadSwitchingService() { return new TS(); }
  public static class TS { public void enqueue(Runnable r) { r.run(); } } }
