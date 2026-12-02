package projectionkeys;

/** Shadow-only classification of OEM events. Does not dispatch, buffer or suppress OEM input.
 * Must run on one OEM event thread. No timers, services, reflection or firmware writes. */
public final class GestureObserver implements ProjectionHook.Observer {
    public interface Sink { void shortGesture(int keyboard,int key); }
    private final Sink sink;
    private int keyboard=-1,key=-1;
    public GestureObserver(Sink sink) { if(sink==null)throw new IllegalArgumentException();this.sink=sink; }
    public void cancel(){keyboard=-1;key=-1;}
    public static boolean supported(int b,int k){return b==13&&(k==1||k==3||k==4||k==50)||b==4&&(k==53||k==50);}
    public void event(int b,int k,int s,boolean synthetic){
        if(synthetic||!supported(b,k)){cancel();return;}
        if(s==1){
            // Duplicate or overlapping presses invalidate the candidate, rather than arming another.
            if(key!=-1){cancel();return;}
            keyboard=b;key=k;return;
        }
        boolean shortGesture=s==0&&keyboard==b&&key==k;
        cancel(); // includes long, ultra-long, multi, unknown, mismatched and orphan release
        if(shortGesture)sink.shortGesture(b,k);
    }
}
