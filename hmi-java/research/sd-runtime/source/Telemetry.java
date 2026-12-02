package vehiclemonitor;
/** Values are copied from a future, independently verified source. No vehicle I/O. */
public final class Telemetry {
    public static final int RPM=0, BOOST_RAW=1, POWER_RAW=2, TORQUE_RAW=3, VOLTAGE_RAW=4, OIL_RAW=5, COOLANT_RAW=6;
    private final double[] values = new double[7];
    private final long[] received = new long[7];
    private final boolean[] valid = new boolean[7];
    private final long maxAge;
    public Telemetry(long maxAge) { if(maxAge<=0)throw new IllegalArgumentException(); this.maxAge=maxAge; }
    public synchronized void update(int id, double value, boolean allowed, long now) {
        if(id<0 || id>=valid.length)throw new IllegalArgumentException();
        valid[id]=allowed && now>=0 && !Double.isNaN(value) && !Double.isInfinite(value);
        values[id]=value; received[id]=now;
    }
    public synchronized void invalidate() { for(int i=0;i<valid.length;i++)valid[i]=false; }
    public synchronized String display(int id,long now) {
        if(id<0 || id>=valid.length)throw new IllegalArgumentException();
        if(!valid[id] || now<received[id] || now-received[id]>maxAge)return "--";
        return String.valueOf(values[id]);
    }
}
