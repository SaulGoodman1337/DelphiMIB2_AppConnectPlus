import java.lang.reflect.*;
import java.util.*;
import de.vw.mib.asl.internal.system.util.SystemKeyUtil;
import de.vw.mib.asl.internal.system.keypanel.lock.KeyLockServiceImpl;
import de.vw.mib.asl.internal.system.keypanel.lock.KeyLockManager;
import projectionkeys.active.ActiveHook;
import projectionkeys.active.ActiveSwitch;

/** Host integration test against the REAL converted H29.319.115 classes (woven overlay first on the class path).
 * OEM objects are allocated without constructors (no ASL services exist on the host) and only the fields the
 * exercised code paths touch are filled in. Run once without and once with -Dprojectionkeys.modefile. */
public final class OemKeyPathIT {
  static int checks; static void eq(boolean b,String n){checks++;if(!b)throw new IllegalStateException("IT FAIL "+n);}
  static sun.misc.Unsafe U;
  static Object alloc(Class c)throws Exception{return U.allocateInstance(c);}
  static void set(Object o,Class c,String f,Object v)throws Exception{Field x=c.getDeclaredField(f);x.setAccessible(true);x.set(o,v);}
  static Object quiet(Class itf){return Proxy.newProxyInstance(itf.getClassLoader(),new Class[]{itf},new InvocationHandler(){public Object invoke(Object p,Method m,Object[] a){
    Class r=m.getReturnType();if(r==boolean.class)return Boolean.FALSE;if(r==int.class)return 0;if(r==long.class)return 0L;if(r.isInterface())return quiet(r);return null;}});}
  /** Records what the OEM key pipeline would receive after the KeyLock and the ProjectionKeys hook. */
  public static final class RecordingUtil extends SystemKeyUtil {
    List<String> got;
    public void createAndSubmitHardkeyEvent(int b,int k,int s){got.add(b+"/"+k+"/"+s);}
  }
  static boolean locked;
  public static void main(String[] a)throws Exception{
    Field uf=sun.misc.Unsafe.class.getDeclaredField("theUnsafe");uf.setAccessible(true);U=(sun.misc.Unsafe)uf.get(null);
    Class LOG=Class.forName("de.vw.mib.log4mib.Logger");
    Class COMP=Class.forName("de.vw.mib.asl.internal.system.keypanel.lock.components.KeyLockComponent");
    Object comp=Proxy.newProxyInstance(COMP.getClassLoader(),new Class[]{COMP},new InvocationHandler(){public Object invoke(Object p,Method m,Object[] x){
      if(m.getName().equals("isLocked"))return Boolean.valueOf(locked);Class r=m.getReturnType();return r==boolean.class?Boolean.FALSE:r==int.class?(Object)0:null;}});
    KeyLockManager mgr=(KeyLockManager)alloc(KeyLockManager.class);
    set(mgr,KeyLockManager.class,"lockStateComponents",new ArrayList(Collections.singletonList(comp)));set(mgr,KeyLockManager.class,"logger",quiet(LOG));
    RecordingUtil util=(RecordingUtil)alloc(RecordingUtil.class);util.got=new ArrayList<>();
    KeyLockServiceImpl svc=(KeyLockServiceImpl)alloc(KeyLockServiceImpl.class);
    set(svc,KeyLockServiceImpl.class,"logger",quiet(LOG));set(svc,KeyLockServiceImpl.class,"keyLockManager",mgr);
    set(svc,KeyLockServiceImpl.class,"systemKeyUtil",util);set(svc,KeyLockServiceImpl.class,"keyEventHashMap",new HashMap());
    set(svc,KeyLockServiceImpl.class,"userInteractionLockService",quiet(Class.forName("de.vw.mib.asl.api.system.input.UserInteractionLockService")));
    eq(KeyLockServiceImpl.class.getDeclaredField("PK_ACTIVE_OVERLAY_VERSION")!=null,"woven KeyLockServiceImpl first on class path");
    boolean configured=System.getProperty("projectionkeys.modefile")!=null;
    // 1. all six keys plus an unrelated key, short and long: without an armed SD marker the OEM sees exactly the original events
    int[][] keys={{13,3},{13,4},{13,1},{13,50},{4,53},{4,50},{4,46}};
    for(int i=0;i<keys.length;i++){int b=keys[i][0],k=keys[i][1];util.got.clear();
      svc.processKeyEvent(b,k,1);svc.processKeyEvent(b,k,0);svc.processKeyEvent(b,k,1);svc.processKeyEvent(b,k,3);svc.processKeyEvent(b,k,100);
      eq(util.got.equals(Arrays.asList(b+"/"+k+"/1",b+"/"+k+"/0",b+"/"+k+"/1",b+"/"+k+"/3",b+"/"+k+"/100")),"pass-through "+b+"/"+k+" "+util.got);}
    // 2. OEM key lock still wins: a locked key never reaches the hook or the OEM pipeline
    locked=true;util.got.clear();svc.processKeyEvent(13,4,1);svc.processKeyEvent(13,4,0);eq(util.got.isEmpty(),"key lock respected "+util.got);locked=false;
    // 3. VOICE gesture handed back as OEM long press through the real OEM sink type
    final List<String> fake=new ArrayList<>();
    ActiveSwitch sw=new ActiveSwitch(new ActiveSwitch.Host(){Object t=new Object();
      public Object permit(int b,int k){return t;} public boolean same(Object x,Object y){return x==y;} public int send(Object p,int b,int k){fake.add("send");return ActiveSwitch.OEM_LONG;}});
    Constructor<ActiveHook.Original> oc=ActiveHook.Original.class.getDeclaredConstructor(SystemKeyUtil.class);oc.setAccessible(true);
    ActiveHook.Original sink=oc.newInstance(util);
    for(int b=4;b<=13;b+=9){util.got.clear();sw.event(sink,b,50,1,false);eq(util.got.isEmpty(),"voice press buffered");sw.event(sink,b,50,0,false);
      eq(util.got.equals(Arrays.asList(b+"/50/1",b+"/50/3",b+"/50/100")),"voice short -> OEM long "+util.got);}
    // 4. real OEM SystemKeyUtil listener mapping (DSI key -> ASL listener id), registered exactly like ASLSystemAPIImpl.addKeyListener(id,l) = (0,id,l) as the OEM AA/CarPlay KeyHandlers do
    SystemKeyUtil real=(SystemKeyUtil)alloc(SystemKeyUtil.class);
    Class MM=Class.forName("de.vw.mib.collections.ints.IntObjectMultimap");
    for(String f:new String[]{"mapKeyId2Listeners","mapKeyboardId2Listeners","mapKeyIdWithKeyboardId2Listeners"})set(real,SystemKeyUtil.class,f,MM.newInstance());
    set(real,SystemKeyUtil.class,"logger",quiet(LOG));
    set(real,SystemKeyUtil.class,"hardKeyReader",alloc(Class.forName("de.vw.mib.asl.internal.system.util.keymapping.HardKeyReader")));
    final List<String> heard=new ArrayList<>();
    for(final int id:new int[]{15,32,2,3,1}){
      real.addKeyListener(0,id,new de.vw.mib.asl.api.system.KeyAdapter(){
        public void onPressed(int k){heard.add(id+":P");} public void onReleased(int k){heard.add(id+":R");}
        public void onLongPressed(int k){heard.add(id+":L");} public void onLongReleased(int k){heard.add(id+":LR");}});}
    Method n=SystemKeyUtil.class.getDeclaredMethod("notifyKeyListeners",int.class,int.class,int.class);n.setAccessible(true);
    int[][] map={{13,50,15},{4,50,15},{4,53,32},{13,3,2},{13,4,3},{13,1,1}};
    for(int i=0;i<map.length;i++){heard.clear();for(int s:new int[]{1,3,100})n.invoke(real,map[i][0],map[i][1],s);
      String id=String.valueOf(map[i][2]);eq(heard.equals(Arrays.asList(id+":P",id+":L",id+":LR")),"OEM mapping "+map[i][0]+"/"+map[i][1]+" -> "+heard);}
    System.out.println("PK_IT configured="+configured+" checks="+checks+" PASS");
  }
}
