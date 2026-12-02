final class CPRecorder implements org.dsi.ifc.carplay.DSICarplay {
 final PkRouterSelfTest.Log log;
 CPRecorder(PkRouterSelfTest.Log log){this.log=log;}
 public void startService(org.dsi.ifc.carplay.ServiceConfiguration p0){throw new IllegalStateException("Unexpected startService");}
 public void postButtonEvent(int p0, int p1){throw new IllegalStateException("Unexpected postButtonEvent");}
 public void postTouchEvent(int p0, int p1, org.dsi.ifc.carplay.TouchEvent[] p2){throw new IllegalStateException("Unexpected postTouchEvent");}
 public void postRotaryEvent(int p0){throw new IllegalStateException("Unexpected postRotaryEvent");}
 public void postCharacterEvent(int p0, java.lang.String[] p1){throw new IllegalStateException("Unexpected postCharacterEvent");}
 public void requestModeChange(org.dsi.ifc.carplay.ResourceRequest[] p0, org.dsi.ifc.carplay.AppStateRequest[] p1, java.lang.String p2){throw new IllegalStateException("Unexpected requestModeChange");}
 public void responseUpdateMode(org.dsi.ifc.carplay.Resource[] p0, org.dsi.ifc.carplay.AppState[] p1){throw new IllegalStateException("Unexpected responseUpdateMode");}
 public void responseBTDeactivation(){throw new IllegalStateException("Unexpected responseBTDeactivation");}
 public void requestUI(int p0){log.add(2,p0,0);}
 public void requestNightMode(boolean p0){throw new IllegalStateException("Unexpected requestNightMode");}
 public void requestSIRIAction(int p0){throw new IllegalStateException("Unexpected requestSIRIAction");}
 public void responseUpdateMainAudioType(int p0){throw new IllegalStateException("Unexpected responseUpdateMainAudioType");}
 public void requestUI2(java.lang.String p0){throw new IllegalStateException("Unexpected requestUI2");}
 public void setNotification(int[] p0, org.dsi.ifc.base.DSIListener p1){throw new IllegalStateException("Unexpected setNotification");}
 public void setNotification(int p0, org.dsi.ifc.base.DSIListener p1){throw new IllegalStateException("Unexpected setNotification");}
 public void setNotification(org.dsi.ifc.base.DSIListener p0){throw new IllegalStateException("Unexpected setNotification");}
 public void clearNotification(int[] p0, org.dsi.ifc.base.DSIListener p1){throw new IllegalStateException("Unexpected clearNotification");}
 public void clearNotification(int p0, org.dsi.ifc.base.DSIListener p1){throw new IllegalStateException("Unexpected clearNotification");}
 public void clearNotification(org.dsi.ifc.base.DSIListener p0){throw new IllegalStateException("Unexpected clearNotification");}
}
