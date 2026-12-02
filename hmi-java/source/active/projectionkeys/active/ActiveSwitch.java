package projectionkeys.active;

/** Runs only after the OEM key lock. Exactly one buffered gesture. No focus forcing. */
public final class ActiveSwitch {
    public static final int NO_SEND=0, SENT=1, UNCERTAIN=2, OEM_LONG=3; // OEM_LONG: deliver the gesture to OEM as a long press
    public interface Host {
        Object permit(int keyboard,int key); // null means OEM. Token includes session, endpoint and guard epoch.
        boolean same(Object before,Object after);
        int send(Object permit,int keyboard,int key);
    }
    public interface Sink { void oem(int keyboard,int key,int state); }
    private final Host host;
    private int keyboard=-1,key=-1,orphanKeyboard=-1,orphanKey=-1;
    private Object token;
    private boolean drain;
    public ActiveSwitch(Host host){this.host=host;}
    public static boolean supported(int b,int k){return b==13&&(k==1||k==3||k==4||k==50)||b==4&&(k==53||k==50);}
    public boolean holding(){return key!=-1||orphanKey!=-1;}
    public void cancel(){if(key!=-1){drain=true;token=null;}}
    private void clear(){keyboard=-1;key=-1;token=null;drain=false;}
    private Object permit(int b,int k){try{return host.permit(b,k);}catch(RuntimeException e){return null;}catch(LinkageError e){return null;}}
    private boolean same(Object a,Object b){try{return a!=null&&b!=null&&host.same(a,b);}catch(RuntimeException e){return false;}catch(LinkageError e){return false;}}
    public void event(Sink out,int b,int k,int s,boolean synthetic){
        if(synthetic){
            if(key==k&&keyboard==b){clear();orphanKeyboard=b;orphanKey=k;return;} // OEM never received the buffered press.
            cancel();out.oem(b,k,s);return;
        }
        if(orphanKey==k&&orphanKeyboard==b){
            orphanKey=-1;orphanKeyboard=-1;
            if(s==0||s==100)return; // matching physical release after synthetic cancellation
        }
        if(key!=-1){
            if(key!=k||keyboard!=b){cancel();out.oem(b,k,s);return;}
            if(s==1){cancel();return;} // duplicate, no second press
            if(s==0||s==100||s==3||s==4||s==2||s==5||s==101){
                Object t=token; boolean cancelled=drain;
                if(s==100||s==0)clear();
                if(cancelled)return; // drain until actual release
                Object fresh=permit(b,k);
                if(!same(t,fresh)){if(s!=0&&s!=100)cancel();return;}
                if(s==0){
                    int r=UNCERTAIN;
                    try{r=host.send(fresh,b,k);}catch(RuntimeException e){}catch(LinkageError e){}
                    if(r==OEM_LONG){out.oem(b,k,1);out.oem(b,k,3);out.oem(b,k,100);return;} // short VOICE = OEM long-press assistant path
                    if(r==NO_SEND&&same(t,permit(b,k))){out.oem(b,k,1);out.oem(b,k,0);}
                    return; // never replay after a possibly delivered DSI request
                }
                if(s==3||s==4||s==2||s==5||s==101){clear();out.oem(b,k,1);out.oem(b,k,s);return;}
                return; // orphan long release is not a short gesture
            }
            cancel();return;
        }
        if(s==1&&supported(b,k)){
            Object p=permit(b,k);
            if(p!=null){keyboard=b;key=k;token=p;drain=false;return;}
        }
        out.oem(b,k,s);
    }
}
