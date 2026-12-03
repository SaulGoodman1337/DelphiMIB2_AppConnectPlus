package aacar;

import java.io.File;
import java.io.FileOutputStream;
import org.dsi.ifc.carvehiclestates.DynamicVehicleInfoHighFrequent;
import org.dsi.ifc.carvehiclestates.DynamicVehicleInfoHighFrequentViewOptions;

/**
 * Fast steering angle for the dynamic reversing lines (rvc=1, thread "Dynamische Rueckfahrlinien
 * per Lenkwinkel"). aa_car is written only once per second, which makes the overlay jerky.
 *
 * Own daemon thread (MIN_PRIORITY+1): every 40 ms it reads the last value the passive VehicleStates
 * tap saw for updateDynamicVehicleInfoHighFrequent (no subscription, OEM delivery unchanged) and,
 * only when wheelAngle or vis changed, writes /ramdisk/sdmods/rvc (RAM only, .part + rename):
 *   steer_deg10=<wheelAngle*10>
 *   vis=0|1      1 while the reversing camera is shown (not known yet: always 0)
 * Every 10 s it logs the HighFrequent update rate (tap count difference) to aacar.log.
 */
final class Rvc implements Runnable {
    static final String FILE = "/ramdisk/sdmods/rvc";
    static final long PERIOD_MS = 40, RATE_MS = 10000;

    private final Component owner;
    private int index = -1;
    private int lastSteer = Integer.MIN_VALUE, lastVis = -1, lastCount;
    private long lastRate;
    volatile boolean on = true;
    /** Set by a later finding (CarParking/DisplayMgmt state); 0 until then. */
    static volatile int vis;

    Rvc(Component owner) {
        this.owner = owner;
    }

    static void start(Component owner) {
        Thread t = new Thread(new Rvc(owner), "aacar-rvc");
        try { t.setPriority(Thread.MIN_PRIORITY + 1); } catch (Throwable e) { }
        t.setDaemon(true);
        t.start();
    }

    public void run() {
        aahmi.Log.i("aacar rvc thread running (40 ms -> /ramdisk/sdmods/rvc)");
        int fails = 0;
        for (;;) {
            try {
                Thread.sleep(PERIOD_MS);
                long now = System.currentTimeMillis();
                if (!owner.rvcOn()) continue;
                Tap t = owner.vehicleTap();
                if (t == null) continue;
                if (index < 0) index = owner.methodIndex(0, Values.VS_HIGH);
                if (index < 0) continue;
                int count = t.count[index];
                if (now - lastRate >= RATE_MS) {
                    if (lastRate != 0) {
                        long per = ((long) (count - lastCount) * 1000L) / (now - lastRate);
                        owner.write(Str.c("rvc HighFrequent rate/s=", String.valueOf(per), Str.c(" steer_deg10=", String.valueOf(lastSteer), "")));
                    }
                    lastRate = now;
                    lastCount = count;
                }
                Object v = t.value[index];
                if (!(v instanceof DynamicVehicleInfoHighFrequent)) continue;
                Object vo = owner.rawValue(CarFeed.HIGH_VO);
                if (vo instanceof DynamicVehicleInfoHighFrequentViewOptions
                    && !CarFeed.ok(((DynamicVehicleInfoHighFrequentViewOptions) vo).wheelAngle)) continue;
                int steer = ((DynamicVehicleInfoHighFrequent) v).wheelAngle * 10;
                int vs = vis;
                if (steer == lastSteer && vs == lastVis) continue;
                lastSteer = steer;
                lastVis = vs;
                write(text(steer, vs));
            } catch (Throwable e) {
                if (fails++ < 10) aahmi.Log.w("aacar rvc", e);
            }
        }
    }

    static String text(int steer, int vis) {
        StringBuffer s = new StringBuffer();
        s.append("steer_deg10=").append(steer).append('\n');
        s.append("vis=").append(vis).append('\n');
        return s.toString();
    }

    private static void write(String text) {
        File part = new File(Str.c(FILE, ".part", ""));
        FileOutputStream out = null;
        try {
            out = new FileOutputStream(part);
            out.write(text.getBytes("ISO-8859-1"));
            out.close();
            out = null;
            File dst = new File(FILE);
            if (!part.renameTo(dst)) {
                dst.delete();
                part.renameTo(dst);
            }
        } catch (Throwable e) {
        } finally {
            try { if (out != null) out.close(); } catch (Throwable e) { }
        }
    }
}
