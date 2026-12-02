package projectionkeys.active;

import java.io.FileInputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import org.dsi.ifc.androidauto2.DSIAndroidAuto2;
import org.dsi.ifc.androidauto2.Constants;
import org.dsi.ifc.carplay.DSICarplay;
import de.vw.mib.asl.api.system.ASLSystemFactory;
import de.vw.mib.asl.api.system.ASLSystemAPI;
import de.vw.mib.asl.api.phone.ASLPhoneFactory;
import de.vw.mib.asl.framework.api.displaymanagement.ASLDisplaymanagementFactory;
import de.vw.mib.asl.framework.api.displaymanagement.ASLDisplaymanagementAPI;
import de.vw.mib.asl.framework.api.displaymanagement.displayable.DisplayableService;
import de.vw.mib.asl.internal.smartphoneintegration.common.SmartPhoneIntegrationGlobalProperyAccessor;
import de.vw.mib.asl.internal.smartphoneintegration.common.DeviceASLExtended;
import de.vw.mib.asl.internal.system.util.KeyFilter;

/** Adapter to the H29.319.115 OEM state. No new DSI services, no focus change.
 * Category keys (front PHONE/NAV/MEDIA, wheel PHONE): real DSI category request while projection is visible.
 * VOICE keys (front and wheel, DSI key 50 = ASL PTT listener 15): a short press is handed to the OEM as a long
 * press, i.e. the OEM's own AA KeyHandler/SpeechHandler or CarPlay KeyHandler/SpeechApplicant assistant path. */
public final class OemHost implements ActiveSwitch.Host {
    private static volatile Object aaTarget,cpTarget;
    private static volatile Thread aaOwner,cpOwner;
    private static volatile int epoch, guardEpoch;
    private static volatile boolean aaPopupKnown,aaPopup;
    private static volatile boolean aaIdle,cpIdle;
    private static volatile int aaCallEpoch=-1,cpCallEpoch=-1;
    private static volatile String lastReason="OFF";
    public static String status(){return lastReason;}
    private static Object deny(String reason){if(!reason.equals(lastReason)){lastReason=reason;System.out.println("PK_GUARD ".concat(reason));}return null;}
    private static final String MODE=System.getProperty("projectionkeys.modefile");
    public static void onAAEvent(Object target){aaTarget=target;aaOwner=Thread.currentThread();}
    public static void onCPEvent(Object target){cpTarget=target;cpOwner=Thread.currentThread();}
    public static synchronized void invalidate(){epoch++;guardEpoch++;aaIdle=false;cpIdle=false;aaPopupKnown=false;aaCallEpoch=-1;cpCallEpoch=-1;}
    public static synchronized void invalidateGuard(){guardEpoch++;}
    public static synchronized void aaPopup(int state){aaPopupKnown=true;aaPopup=state==2;guardEpoch++;}
    public static synchronized void aaCalls(Object target,org.dsi.ifc.androidauto2.CallState[] calls,int validity){
        if(target!=aaTarget)return;
        guardEpoch++;
        // Empty valid snapshot is the only AA idle evidence accepted in this revision.
        aaIdle=validity==1&&calls!=null&&calls.length==0;
        aaCallEpoch=epoch;
    }
    public static synchronized void cpCalls(Object target,org.dsi.ifc.carplay.CallState[] calls,int validity){
        if(target!=cpTarget)return;
        guardEpoch++;
        // CP updates are incremental. Read the actual OEM state map after callback.
        cpIdle=false;cpCallEpoch=epoch;
        if(validity!=1||calls==null)return;
        try{Object p=field(target,"properties"); cpIdle=bool(p,"isConnected")&&((java.util.Hashtable)call(p,"getCurrentCallStates")).isEmpty()&&num(p,"getOcuCallState")==0;}catch(Exception e){}
    }
    static boolean armed(){
        if(MODE==null||!(MODE.equals("/sdc1/projectionkeys/mode.txt")||MODE.equals("/sdc2/projectionkeys/mode.txt")))return false;
        FileInputStream f=null;
        try{f=new FileInputStream(MODE);return f.read()==65&&f.read()==67&&f.read()==84&&f.read()==73&&f.read()==86&&f.read()==69&&(f.read()==10);}
        catch(Exception e){return false;}finally{if(f!=null)try{f.close();}catch(Exception e){}}
    }
    private static Object field(Object o,String n)throws Exception{Field f=o.getClass().getDeclaredField(n);f.setAccessible(true);return f.get(o);}
    private static Object call(Object o,String n)throws Exception{Method m=o.getClass().getDeclaredMethod(n,new Class[0]);m.setAccessible(true);return m.invoke(o,new Object[0]);}
    private static boolean bool(Object o,String n)throws Exception{return ((Boolean)call(o,n)).booleanValue();}
    private static int num(Object o,String n)throws Exception{return ((Integer)call(o,n)).intValue();}
    public static final class Permit {
        final int method,id,epoch,guard;
        final Object endpoint,device;
        final boolean voice;
        Permit(int m,int i,int e,int g,Object ep,Object dev,boolean v){method=m;id=i;epoch=e;guard=g;endpoint=ep;device=dev;voice=v;}
    }
    public Object permit(int b,int k){
        boolean category=b==13&&(k==1||k==3||k==4)||b==4&&k==53;
        boolean voice=(b==13||b==4)&&k==50;
        if(!(category||voice)||!armed())return null;
        try{
            if(KeyFilter.getKeyFilter()!=null)return deny("OEM_KEY_FILTER"); // never bypass OEM rate filter
            ASLSystemAPI sys=ASLSystemFactory.getSystemApi();
            // Same rules as touching the projection on screen: no extra speed gate, the phone applies its own driving rules.
            if(sys==null||sys.getEmergencyAnnouncementService().isEmergencyAnnouncementInProgress())return deny("SYSTEM_PRIORITY");
            if(ASLPhoneFactory.getPhoneApi().isCallsActive())return deny("OEM_CALL");
            if(category){
                if(!"HMI_SMARTPHONEINTEGRATION".equals(sys.getSystemStateService().getCurrentLastContentId()))return deny("OEM_CONTEXT");
                ASLDisplaymanagementAPI dm=ASLDisplaymanagementFactory.getDisplaymanagementApi();
                if(dm==null||dm.isInitialSwitchContextPending())return deny("DISPLAY_TRANSITION");
                DisplayableService d=dm.getDisplayableService();
                if(d==null||!d.isDisplayableShown(4)||d.isDisplayableShown(2)||d.isDisplayableShown(1)||d.isDisplayableShown(3))return deny("DISPLAY_NOT_EXCLUSIVE_PROJECTION");
            }
            SmartPhoneIntegrationGlobalProperyAccessor a=SmartPhoneIntegrationGlobalProperyAccessor.getInstance();
            if(a.getCurrentConnectionState()!=5||a.getDsiConnectionState()!=2||a.isConnectionSwitchActive()||a.isBusResetActive()||a.isInternalHFPorOCUCallActive()||a.isCarPlayConnectionConfirmPopupActive())return deny("SESSION_OR_CALL_TRANSITION");
            DeviceASLExtended dev=a.getCurrentConnectedDevice();if(dev==null||dev.getDeviceID()<0)return deny("NO_DEVICE");
            int m=dev.getLastConnectionMethod();int e=epoch,g=guardEpoch;
            if(m==8){
                Object t=aaTarget;if(t==null||aaOwner!=Thread.currentThread()||!aaIdle||aaCallEpoch!=e||category&&(!aaPopupKnown||aaPopup))return deny("AA_THREAD_CALL_OR_POPUP_UNKNOWN");
                Object p=field(t,"properties"),h=field(t,"startupHandler");
                if(!bool(h,"isDeviceConnected")||!bool(h,"isDSI2Registered")||bool(p,"isGALSpeechActive"))return deny("AA_NOT_READY");
                if(category&&(!bool(p,"isVideoStreamAvailable")||num(p,"getVideoFocusState")!=1))return deny("AA_NOT_VISIBLE");
                Object ep=field(t,"dsiAndroidAuto2");if(!(ep instanceof DSIAndroidAuto2)||epoch!=e||guardEpoch!=g)return deny("ENDPOINT_CHANGED");
                if(!"READY".equals(lastReason)){lastReason="READY";System.out.println("PK_GUARD READY");}
                return new Permit(m,dev.getDeviceID(),e,g,ep,dev,voice);
            }
            if(m==4){
                Object t=cpTarget;if(t==null||cpOwner!=Thread.currentThread()||!cpIdle||cpCallEpoch!=e)return deny("CP_THREAD_OR_CALL_UNKNOWN");
                Object p=field(t,"properties");
                if(!bool(p,"isConnected")||bool(p,"isSdsOpen")||num(p,"getOcuCallState")!=0||!((java.util.Hashtable)call(p,"getCurrentCallStates")).isEmpty())return deny("CP_NOT_READY");
                if(category&&(!bool(p,"isCanvasVisible")||bool(p,"isCanvasDimed")||bool(p,"isVideoBorrowState")||bool(p,"isPopupOpen")||num(p,"getCurrentScreenSource")!=2))return deny("CP_NOT_VISIBLE");
                Object ep=field(t,"dsiCarplay");if(!(ep instanceof DSICarplay)||epoch!=e||guardEpoch!=g)return deny("ENDPOINT_CHANGED");
                if(!"READY".equals(lastReason)){lastReason="READY";System.out.println("PK_GUARD READY");}
                return new Permit(m,dev.getDeviceID(),e,g,ep,dev,voice);
            }
        }catch(Exception e){return deny("OEM_STATE_UNAVAILABLE");}catch(LinkageError e){return deny("OEM_LINKAGE_ERROR");}
        return deny("NO_SUPPORTED_PROJECTION");
    }
    public boolean same(Object x,Object y){if(!(x instanceof Permit)||!(y instanceof Permit))return false;Permit a=(Permit)x,b=(Permit)y;return a.method==b.method&&a.id==b.id&&a.epoch==b.epoch&&a.guard==b.guard&&a.endpoint==b.endpoint&&a.device==b.device&&a.voice==b.voice;}
    public int send(Object permit,int b,int k){
        if(!same(permit,permit(b,k)))return ActiveSwitch.NO_SEND;
        Permit p=(Permit)permit;
        if(p.voice){System.out.println("PK_ACTIVE_VOICE_AS_OEM_LONG");return ActiveSwitch.OEM_LONG;}
        int result=CategorySender.send(p.method,p.endpoint,k==53?3:k); // wheel PHONE = PHONE category
        if(result==ActiveSwitch.SENT)System.out.println("PK_ACTIVE_DSI_SUBMITTED");
        return result;
    }
}
