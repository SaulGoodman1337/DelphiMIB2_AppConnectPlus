package projectionkeys.probe;
/** Standalone J9 diagnostic. Never initializes or constructs an OEM HMI class. */
public final class HmiClassProbe {
 private static void check(String name,boolean expect) throws Exception {
  System.out.println("PK_CHECK ".concat(name));
  Class c=Class.forName(name,false,null);
  if(c.getClassLoader()!=null)throw new IllegalStateException("Not bootstrap loaded");
  boolean found=false;
  Class[] interfaces=c.getInterfaces();
  for(int i=0;i<interfaces.length;i++) if("projectionkeys.probe.PassiveMarker".equals(interfaces[i].getName())) found=true;
  if(found!=expect)throw new IllegalStateException("Unexpected class precedence");
 }
 public static void main(String[] args) throws Exception {
  if(args.length!=1||!("base".equals(args[0])||"overlay".equals(args[0])))throw new IllegalArgumentException("base/overlay required");
  boolean overlay="overlay".equals(args[0]);
  check("de.vw.mib.asl.internal.system.keypanel.lock.KeyLockServiceImpl",overlay);
  check("de.vw.mib.asl.internal.system.util.SystemKeyUtil",overlay);
  if(overlay){
   Class hook=Class.forName("projectionkeys.probe.PassiveMarker",false,null);
   if(hook.getClassLoader()!=null)throw new IllegalStateException("Marker not bootstrap loaded");
  }
  System.out.println(overlay?"PK_HMICLASS_PASS_OVERLAY":"PK_HMICLASS_PASS_BASE");
 }
}
