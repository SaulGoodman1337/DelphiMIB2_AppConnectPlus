import projectionkeys.active.ActiveSwitch;
import projectionkeys.active.CategorySender;
public final class ActiveSelfTest {
 static int checks;
 static void eq(boolean b){if(!b)throw new IllegalStateException("active assertion ".concat(String.valueOf(checks)));checks++;}
 static final class Host implements ActiveSwitch.Host {
  Object token=new Object();boolean allowed=true;int calls,answer=1;
  public Object permit(int b,int k){return allowed?token:null;}
  public boolean same(Object a,Object b){return a==b;}
  public int send(Object p,int b,int k){calls++;return answer;}
 }
 static final class Sink implements ActiveSwitch.Sink {
  int count;int[] states=new int[12];int[] keys=new int[12];
  public void oem(int b,int k,int s){states[count]=s;keys[count]=k;count++;}
  void reset(){count=0;}
 }
 public static void main(String[] args){
  int[][] keys={{13,3},{13,4},{13,1},{13,50},{4,53},{4,50}};
  for(int i=0;i<keys.length;i++){
   int b=keys[i][0],k=keys[i][1];Host h=new Host();Sink s=new Sink();ActiveSwitch a=new ActiveSwitch(h);
   a.event(s,b,k,1,false);eq(s.count==0);a.event(s,b,k,0,false);eq(h.calls==1&&s.count==0);
   a.event(s,b,k,1,false);a.event(s,b,k,3,false);a.event(s,b,k,100,false);eq(s.count==3&&s.states[0]==1&&s.states[1]==3&&s.states[2]==100&&h.calls==1);s.reset();
   h.allowed=false;a.event(s,b,k,1,false);a.event(s,b,k,0,false);eq(s.count==2&&h.calls==1);h.allowed=true;s.reset();
   a.event(s,b,k,1,false);a.event(s,b,k,0,true);a.event(s,b,k,0,false);eq(s.count==0&&h.calls==1);
   a.event(s,b,k,1,false);a.event(s,b,k,0,true);a.event(s,b,k,1,false);a.event(s,b,k,0,false);eq(s.count==0&&h.calls==2);
   a.event(s,b,k,1,false);h.token=new Object();a.event(s,b,k,0,false);eq(s.count==0&&h.calls==2);
   a.event(s,b,k,1,false);a.cancel();a.event(s,b,k,0,false);eq(s.count==0&&h.calls==2);
   a.event(s,b,k,1,false);a.event(s,4,46,1,false);a.event(s,b,k,0,false);eq(s.count==1&&s.keys[0]==46&&h.calls==2);s.reset();
   a.event(s,b,k,1,false);a.event(s,b,k,1,false);a.event(s,b,k,0,false);eq(s.count==0&&h.calls==2);
   h.answer=0;a.event(s,b,k,1,false);a.event(s,b,k,0,false);eq(s.count==2&&s.states[0]==1&&s.states[1]==0&&h.calls==3);s.reset();
   h.answer=2;a.event(s,b,k,1,false);a.event(s,b,k,0,false);eq(s.count==0&&h.calls==4);
   a.event(s,4,46,1,false);a.event(s,4,46,0,false);eq(s.count==2&&h.calls==4);s.reset();
   // VOICE path: host asks for OEM long-press delivery; exactly press, long, long-release, once.
   h.answer=3;a.event(s,b,k,1,false);eq(s.count==0);a.event(s,b,k,0,false);eq(s.count==3&&s.states[0]==1&&s.states[1]==3&&s.states[2]==100&&s.keys[2]==k&&h.calls==5);s.reset();
   // real long press while buffered is still pure OEM and never calls the host
   a.event(s,b,k,1,false);a.event(s,b,k,3,false);a.event(s,b,k,100,false);eq(s.count==3&&s.states[1]==3&&h.calls==5);s.reset();h.answer=1;
  }
  PkRouterSelfTest.Log log=new PkRouterSelfTest.Log();AARecorder aa=new AARecorder(log);CPRecorder cp=new CPRecorder(log);
  int[] keys2={3,4,1}, codes={65540,65538,65537};
  for(int i=0;i<3;i++){
   eq(CategorySender.send(8,aa,keys2[i])==1);eq(log.count==2&&log.entries[0][1]==codes[i]&&log.entries[0][2]==0&&log.entries[1][1]==codes[i]&&log.entries[1][2]==1);log.reset();
   eq(CategorySender.send(4,cp,keys2[i])==1);eq(log.count==1&&log.entries[0][1]==i+2);log.reset();
  }
  eq(CategorySender.send(8,aa,50)==0&&log.count==0);eq(CategorySender.send(4,cp,53)==0&&log.count==0);
  System.out.println("PK_ACTIVE_ASSERTIONS=".concat(String.valueOf(checks)));System.out.println("PK_ACTIVE_PASS_ISOLATED");
 }
}
