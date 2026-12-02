package projectionkeys.active;
import de.vw.mib.asl.internal.system.util.SystemKeyUtil;

/** Entry from the exact OEM callsites. Default is pass-through. Never retry an OEM event. */
public final class ActiveHook {
    private static volatile ActiveSwitch gate;
    private static volatile Thread keyOwner;
    private static volatile boolean cancelPending;
    private static volatile boolean failed;
    private static final boolean CONFIGURED=System.getProperty("projectionkeys.modefile")!=null;
    private static synchronized ActiveSwitch get(){
        if(!CONFIGURED||failed)return null;
        if(gate==null)try{gate=new ActiveSwitch(new OemHost());}catch(RuntimeException e){failed=true;}catch(LinkageError e){failed=true;}
        return gate;
    }
    private static void fault(){failed=true;cancelPending=true;}
    public static final class Original implements ActiveSwitch.Sink {
        private final SystemKeyUtil util;
        Original(SystemKeyUtil u){util=u;}
        public void oem(int b,int k,int s){util.createAndSubmitHardkeyEvent(b,k,s);}
    }
    private static synchronized boolean owner(){if(keyOwner==null)keyOwner=Thread.currentThread();return keyOwner==Thread.currentThread();}
    private static void dispatch(SystemKeyUtil util,int b,int k,int s,boolean synthetic){
        if(!CONFIGURED){util.createAndSubmitHardkeyEvent(b,k,s);return;}
        if(!owner()){cancelPending=true;util.createAndSubmitHardkeyEvent(b,k,s);return;}
        ActiveSwitch g=get();if(g==null){util.createAndSubmitHardkeyEvent(b,k,s);return;}
        if(cancelPending){cancelPending=false;g.cancel();}
        g.event(new Original(util),b,k,s,synthetic);
    }
    public static void physical(SystemKeyUtil util,int b,int k,int s){dispatch(util,b,k,s,false);}
    public static void synthetic(SystemKeyUtil util,int b,int k,int s){dispatch(util,b,k,s,true);}
    public static void cancel(){cancelPending=true;}
    // OEM lifecycle hooks are isolated from errors in the new code.
    public static void onAAEvent(Object t){if(!CONFIGURED||failed)return;try{OemHost.onAAEvent(t);}catch(RuntimeException e){fault();}catch(LinkageError e){fault();}}
    public static void onCPEvent(Object t){if(!CONFIGURED||failed)return;try{OemHost.onCPEvent(t);}catch(RuntimeException e){fault();}catch(LinkageError e){fault();}}
    public static void invalidate(){if(!CONFIGURED||failed)return;try{OemHost.invalidate();}catch(RuntimeException e){fault();}catch(LinkageError e){fault();}}
    public static void invalidateGuard(){if(!CONFIGURED||failed)return;try{OemHost.invalidateGuard();}catch(RuntimeException e){fault();}catch(LinkageError e){fault();}}
    public static void aaPopup(int s){if(!CONFIGURED||failed)return;try{OemHost.aaPopup(s);}catch(RuntimeException e){fault();}catch(LinkageError e){fault();}}
    public static void aaCalls(Object t,org.dsi.ifc.androidauto2.CallState[] c,int v){if(!CONFIGURED||failed)return;try{OemHost.aaCalls(t,c,v);}catch(RuntimeException e){fault();}catch(LinkageError e){fault();}}
    public static void cpCalls(Object t,org.dsi.ifc.carplay.CallState[] c,int v){if(!CONFIGURED||failed)return;try{OemHost.cpCalls(t,c,v);}catch(RuntimeException e){fault();}catch(LinkageError e){fault();}}
}
