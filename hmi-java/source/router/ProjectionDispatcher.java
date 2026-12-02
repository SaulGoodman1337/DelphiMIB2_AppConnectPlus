import org.dsi.ifc.androidauto2.DSIAndroidAuto2;
import org.dsi.ifc.androidauto2.Constants;
import org.dsi.ifc.carplay.DSICarplay;

/** Host integration contract, NOT a standalone HMI plugin. All calls on OEM dispatcher thread. */
public final class ProjectionDispatcher {
    public static final int NONE=0, AA=1, CP=2;
    public static final int PHONE=1, NAV=2, MEDIA=3, VOICE=4;
    public static final int OEM=0, HANDLED=1, PENDING=2, ABORTED=3;
    public static final int FRONT_KEYBOARD=13, WHEEL_KEYBOARD=4;
    public static final long TIMEOUT_MS=1500; // development default, not measured on vehicle
    public static final class State {
        public final int platform;
        public final long generation;
        public final boolean permitted, foreground, voiceReady, wheelPhoneIdle, wheelVoiceReady;
        public final DSIAndroidAuto2 aa;
        public final DSICarplay cp;
        public State(int platform,long generation,boolean permitted,boolean foreground,boolean voiceReady,boolean wheelPhoneIdle,boolean wheelVoiceReady,DSIAndroidAuto2 aa,DSICarplay cp) {
            this.platform=platform;this.generation=generation;this.permitted=permitted;
            this.foreground=foreground;this.voiceReady=voiceReady;
            this.wheelPhoneIdle=wheelPhoneIdle;this.wheelVoiceReady=wheelVoiceReady;this.aa=aa;this.cp=cp;
        }
    }
    public interface Host {
        // permitted means active session, no camera/PDC/priority dialog, no call or transition conflict.
        // If any required fact is unknown, return permitted=false. generation changes on any session change.
        State snapshot();
        // OEM context request, no forced video/audio focus. false ONLY if no request was submitted.
        boolean requestContext(int platform,long token);
        // OEM speech activation path, NOT a direct microphone grant. false ONLY if no request submitted.
        boolean startVoice(int platform);
    }
    private final Host host;
    private long serial, pendingToken, deadline, generation;
    private int key, platform, keyboard;
    public ProjectionDispatcher(Host host) {this.host=host;}
    public long pendingToken(){return pendingToken;}
    public void cancel(){pendingToken=0;}
    private static boolean eligible(State s){
        return s!=null && s.permitted && ((s.platform==AA && s.aa!=null)||(s.platform==CP && s.cp!=null));
    }
    /** Physical key IDs decoded from the supplied firmware. Unknown keys never route. */
    public static int physicalKey(int keyboard,int rawKey){
        if(keyboard==FRONT_KEYBOARD){
            switch(rawKey){case 3:return PHONE;case 4:return NAV;case 1:return MEDIA;case 50:return VOICE;default:return 0;}
        }
        if(keyboard==WHEEL_KEYBOARD){
            switch(rawKey){case 53:return PHONE;case 50:return VOICE;default:return 0;}
        }
        return 0;
    }
    public int dispatchRaw(int keyboard,int rawKey,boolean longPress,long now){
        return dispatch(keyboard,physicalKey(keyboard,rawKey),longPress,now);
    }
    private static boolean allowedSource(State s,int keyboard,int key){
        if(keyboard==FRONT_KEYBOARD)return true;
        return keyboard==WHEEL_KEYBOARD && ((key==PHONE && s.wheelPhoneIdle)||(key==VOICE && s.wheelVoiceReady));
    }
    /** OEM must classify short/long and retain unmodified OEM path on OEM return.
      * Call only after original priority/lock checks; only allowlisted steering-wheel events, after OEM call/speech checks.
      * now is monotonic milliseconds supplied by host. */
    public int dispatch(int keyboard,int key,boolean longPress,long now){
        // Unrelated keys do not get consumed; cancel pending on any user action.
        cancel();
        if(longPress || key<PHONE || key>VOICE || (keyboard!=FRONT_KEYBOARD && keyboard!=WHEEL_KEYBOARD))return OEM;
        State s=host.snapshot();
        if(!eligible(s) || !allowedSource(s,keyboard,key))return OEM;
        if(key==VOICE){
            if(!s.voiceReady)return OEM;
            try{return host.startVoice(s.platform)?HANDLED:OEM;}catch(RuntimeException e){return ABORTED;}
        }
        if(s.foreground)return send(s,key);
        this.key=key;this.keyboard=keyboard;platform=s.platform;generation=s.generation;
        pendingToken=++serial;if(pendingToken==0)pendingToken=++serial;
        deadline=now+TIMEOUT_MS;long token=pendingToken;
        try{
            if(!host.requestContext(platform,token)){cancel();return OEM;}
        }catch(RuntimeException e){cancel();return ABORTED;}
        return PENDING;
    }
    /** Called on OEM confirmed context-ready event. No retry/focus forcing and no OEM replay. */
    public int onContextReady(long token,long now){
        if(token==0 || token!=pendingToken)return ABORTED;
        State s=host.snapshot();
        if(now>=deadline || !eligible(s) || !allowedSource(s,keyboard,key) || s.generation!=generation || s.platform!=platform){cancel();return ABORTED;}
        if(!s.foreground)return PENDING;
        int k=key;cancel();return send(s,k);
    }
    /** Host calls when leaving context, on session/priority change, or timer expiry. */
    public void expire(long now){if(pendingToken!=0 && now>=deadline)cancel();}
    private static int send(State s,int key){
        try{
            if(s.platform==AA){
                int code=key==PHONE?Constants.BUTTON_TEL:key==NAV?Constants.BUTTON_NAVIGATION:Constants.BUTTON_MEDIA;
                s.aa.postButtonEvent(code,Constants.BUTTONSTATE_PRESSED);
                s.aa.postButtonEvent(code,Constants.BUTTONSTATE_RELEASED);
            }else{
                s.cp.requestUI(key==PHONE?DSICarplay.UI_PHONE:key==NAV?DSICarplay.UI_NAVIGATION:DSICarplay.UI_MEDIA);
            }
            return HANDLED;
        }catch(RuntimeException e){return ABORTED;} // delivery uncertain; do not replay OEM or retry
    }
}
