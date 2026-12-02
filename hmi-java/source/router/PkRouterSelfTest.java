/** Standalone dry run. Never calls a real DSI, opens sockets or instantiates OEM targets. */
public final class PkRouterSelfTest {
 public static final class Log {
  int count; final int[][] entries=new int[4][3];
  void add(int a,int b,int c){if(count>=entries.length)throw new IllegalStateException("overflow");entries[count][0]=a;entries[count][1]=b;entries[count][2]=c;count++;}
  void reset(){count=0;}
 }
 public static final class Host implements ProjectionDispatcher.Host {
  final Log log=new Log(); final AARecorder aa=new AARecorder(log); final CPRecorder cp=new CPRecorder(log);
  int platform=1; long generation=1; boolean permit=true,foreground=true,voice=true,wheelIdle=true,wheelVoice=true;
  public ProjectionDispatcher.State snapshot(){return new ProjectionDispatcher.State(platform,generation,permit,foreground,voice,wheelIdle,wheelVoice,aa,cp);}
  public boolean requestContext(int p,long t){log.add(3,p,0);return true;}
  public boolean startVoice(int p){log.add(4,p,0);return true;}
 }
 public static final class Recorder implements projectionkeys.GestureObserver.Sink {
  public final int[] observed={0,0,0};
  public void shortGesture(int b,int k){observed[0]++;observed[1]=b;observed[2]=k;}
 }
 static int checks;
 static void eq(boolean v){if(!v)throw new IllegalStateException("Router self-test assertion failed");checks++;}
 static void none(Host h,int result){eq(result==ProjectionDispatcher.OEM);eq(h.log.count==0);}
 static void entry(Log l,int i,int a,int b,int c){eq(l.entries[i][0]==a&&l.entries[i][1]==b&&l.entries[i][2]==c);}
 static void routed(Host h,int result,int key){eq(result==1);if(key==4){eq(h.log.count==1);entry(h.log,0,4,h.platform,0);}else if(h.platform==1){int code=key==1?65540:key==2?65538:65537;eq(h.log.count==2);entry(h.log,0,1,code,0);entry(h.log,1,1,code,1);}else{eq(h.log.count==1);entry(h.log,0,2,key+1,0);}h.log.reset();}
 public static void main(String[] args){
  Host h=new Host();ProjectionDispatcher d=new ProjectionDispatcher(h);
  int[][] keys={{13,3,1},{13,4,2},{13,1,3},{13,50,4},{4,53,1},{4,50,4}};
  for(int p=1;p<=2;p++){
   h.platform=p;
   for(int i=0;i<keys.length;i++){
    int b=keys[i][0],k=keys[i][1],l=keys[i][2];
    routed(h,d.dispatchRaw(b,k,false,0),l);
    none(h,d.dispatchRaw(b,k,true,0));
    h.permit=false;none(h,d.dispatchRaw(b,k,false,0));h.permit=true;
    h.platform=0;none(h,d.dispatchRaw(b,k,false,0));h.platform=p;
   }
   h.wheelIdle=false;none(h,d.dispatchRaw(4,53,false,0));h.wheelIdle=true;
   h.wheelVoice=false;none(h,d.dispatchRaw(4,50,false,0));h.wheelVoice=true;
   h.voice=false;none(h,d.dispatchRaw(13,50,false,0));h.voice=true;
   none(h,d.dispatchRaw(4,46,false,0));none(h,d.dispatchRaw(4,47,false,0));none(h,d.dispatchRaw(99,1,false,0));
   h.foreground=false;eq(d.dispatchRaw(13,3,false,100)==2);eq(h.log.count==1);entry(h.log,0,3,p,0);h.log.reset();long t=d.pendingToken();
   eq(d.onContextReady(t,200)==2);eq(h.log.count==0);h.foreground=true;routed(h,d.onContextReady(t,300),1);
   h.foreground=false;eq(d.dispatchRaw(13,4,false,100)==2);t=d.pendingToken();h.log.reset();h.generation++;h.foreground=true;eq(d.onContextReady(t,200)==3);eq(h.log.count==0);
   h.foreground=false;eq(d.dispatchRaw(13,1,false,100)==2);t=d.pendingToken();h.log.reset();h.foreground=true;eq(d.onContextReady(t,1600)==3);eq(h.log.count==0);
  }
  Recorder recorder=new Recorder();
  int[] observed=recorder.observed;
  projectionkeys.GestureObserver g=new projectionkeys.GestureObserver(recorder);
  for(int i=0;i<keys.length;i++){
   int b=keys[i][0],k=keys[i][1],n=observed[0];
   g.event(b,k,1,false);g.event(b,k,0,false);eq(observed[0]==n+1&&observed[1]==b&&observed[2]==k);n++;
   g.event(b,k,0,false);eq(observed[0]==n);
   g.event(b,k,1,false);g.event(b,k,3,false);g.event(b,k,100,false);eq(observed[0]==n);
   g.event(b,k,1,false);g.event(b,k,4,false);g.event(b,k,100,false);eq(observed[0]==n);
   g.event(b,k,1,false);g.event(b,k,0,true);eq(observed[0]==n);
   g.event(b,k,1,false);g.event(b,k,1,false);g.event(b,k,0,false);eq(observed[0]==n);
   g.event(b,k,1,false);g.cancel();g.event(b,k,0,false);eq(observed[0]==n);
  }
  System.out.print("PK_ROUTER_ASSERTIONS=");System.out.println(checks);
  System.out.println("PK_ROUTER_PASS_DRY_RUN");
 }
}
