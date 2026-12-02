/** Load actual overlay classes without initializing HMI or calling services. */
public final class ActiveClassProbe {
 public static void main(String[] args)throws Exception{
  String[] names={"de.vw.mib.asl.internal.system.keypanel.lock.KeyLockServiceImpl","de.vw.mib.asl.internal.system.util.SystemKeyUtil","de.vw.mib.asl.internal.androidauto.target.AndroidAutoTarget","de.vw.mib.asl.internal.carplay.target.HsmTarget","de.vw.mib.asl.internal.androidauto.target.StartupHandler","de.vw.mib.asl.internal.carplay.common.CarPlayGlobalProperies","de.vw.mib.asl.internal.smartphoneintegration.common.SmartPhoneIntegrationGlobalProperyAccessor","de.vw.mib.asl.framework.internal.impl.displaymanagement.DisplayableServiceImpl","de.vw.mib.asl.internal.androidauto.target.PopupHandler"};
  for(int i=0;i<names.length;i++){
   Class c=Class.forName(names[i],false,null);
   if(c.getClassLoader()!=null)throw new IllegalStateException("Not bootstrap");
   c.getDeclaredField("PK_ACTIVE_OVERLAY_VERSION");
   System.out.println("PK_ACTIVE_CLASS_OK ".concat(names[i]));
  }
  Class.forName("projectionkeys.active.ActiveHook",false,null);
  Class.forName("projectionkeys.active.OemHost",false,null);
  System.out.println("PK_ACTIVE_PASS_CLASSES");
  ActiveSelfTest.main(new String[0]);
 }
}
