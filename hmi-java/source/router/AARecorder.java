final class AARecorder implements org.dsi.ifc.androidauto2.DSIAndroidAuto2 {
 final PkRouterSelfTest.Log log;
 AARecorder(PkRouterSelfTest.Log log){this.log=log;}
 public void videoFocusNotification(int p0, boolean p1){throw new IllegalStateException("Unexpected videoFocusNotification");}
 public void audioFocusNotification(int p0, boolean p1){throw new IllegalStateException("Unexpected audioFocusNotification");}
 public void microphoneNotification(int p0, boolean p1){throw new IllegalStateException("Unexpected microphoneNotification");}
 public void navFocusNotification(int p0, boolean p1){throw new IllegalStateException("Unexpected navFocusNotification");}
 public void startService(org.dsi.ifc.androidauto2.ServiceConfiguration p0){throw new IllegalStateException("Unexpected startService");}
 public void postButtonEvent(int p0, int p1){log.add(1,p0,p1);}
 public void postTouchEvent(int p0, org.dsi.ifc.androidauto2.TouchEvent[] p1, int p2, int p3){throw new IllegalStateException("Unexpected postTouchEvent");}
 public void postRotaryEvent(int p0){throw new IllegalStateException("Unexpected postRotaryEvent");}
 public void setNightMode(boolean p0){throw new IllegalStateException("Unexpected setNightMode");}
 public void bluetoothPairingResponse(boolean p0){throw new IllegalStateException("Unexpected bluetoothPairingResponse");}
 public void bluetoothAuthenticationData(java.lang.String p0){throw new IllegalStateException("Unexpected bluetoothAuthenticationData");}
 public void setNotification(int[] p0, org.dsi.ifc.base.DSIListener p1){throw new IllegalStateException("Unexpected setNotification");}
 public void setNotification(int p0, org.dsi.ifc.base.DSIListener p1){throw new IllegalStateException("Unexpected setNotification");}
 public void setNotification(org.dsi.ifc.base.DSIListener p0){throw new IllegalStateException("Unexpected setNotification");}
 public void clearNotification(int[] p0, org.dsi.ifc.base.DSIListener p1){throw new IllegalStateException("Unexpected clearNotification");}
 public void clearNotification(int p0, org.dsi.ifc.base.DSIListener p1){throw new IllegalStateException("Unexpected clearNotification");}
 public void clearNotification(org.dsi.ifc.base.DSIListener p0){throw new IllegalStateException("Unexpected clearNotification");}
}
