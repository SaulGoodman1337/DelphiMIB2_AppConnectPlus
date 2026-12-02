package de.vw.mib.asl.framework.internal.framework;
public class ServiceManager { public static de.vw.mib.asl.ASLPropertyManager aslPropertyManager = new de.vw.mib.asl.ASLPropertyManager() {
  public void valueChangedInteger(int a, int b) { de.vw.mib.asl.api.navbap.ASLNavBAPFactory.log.add("DP " + a + "=" + b); } }; }
