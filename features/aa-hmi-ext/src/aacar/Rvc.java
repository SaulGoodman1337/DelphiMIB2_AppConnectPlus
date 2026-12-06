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
 *   vis=0|1      1 while reverse gear is engaged with a valid flag
 * vis comes from DSIGeneralVehicleStatesListener.updateReverseGear(boolean engaged, int validity),
 * seen by the passive GeneralVehicleStates tap (OEM subscribers: OpsVpsHsmTarget,
 * HsmTargetCarViewOption). vis=1 only while engaged=true and validity==1 (ATTRVALIDFLAG_VALID).
 * Every reverse gear notification is logged at once with a millisecond time stamp.
 * Every 10 s it logs the HighFrequent update rate (tap count difference) to aacar.log.
 */
final class Rvc implements Runnable {
    static final String FILE = "/ramdisk/sdmods/rvc";
    static final long PERIOD_MS = 40, RATE_MS = 10000;

    private final Component owner;
    static final String REVERSE = "updateReverseGear";
    private int index = -1, revIndex = -1, revCount;
    private int steer, lastSteer = Integer.MIN_VALUE, lastVis = -1, lastCount;
    private long lastRate;
    volatile boolean on = true;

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
                int vs = reverse(now);
                Tap t = owner.vehicleTap();
                if (t != null && index < 0) index = owner.methodIndex(0, Values.VS_HIGH);
                if (t != null && index >= 0) {
                    int count = t.count[index];
                    if (now - lastRate >= RATE_MS) {
                        if (lastRate != 0) {
                            long per = ((long) (count - lastCount) * 1000L) / (now - lastRate);
                            owner.write(Str.c("rvc HighFrequent rate/s=", String.valueOf(per), Str.c(" steer_deg10=", String.valueOf(steer), Str.c(" vis=", String.valueOf(vs), ""))));
                        }
                        lastRate = now;
                        lastCount = count;
                    }
                    Object v = t.value[index];
                    Object vo = owner.rawValue(CarFeed.HIGH_VO);
                    if (v instanceof DynamicVehicleInfoHighFrequent
                        && !(vo instanceof DynamicVehicleInfoHighFrequentViewOptions
                             && !CarFeed.ok(((DynamicVehicleInfoHighFrequentViewOptions) vo).wheelAngle)))
                        steer = ((DynamicVehicleInfoHighFrequent) v).wheelAngle * 10;
                }
                if (steer == lastSteer && vs == lastVis) continue;
                lastSteer = steer;
                lastVis = vs;
                write(text(steer, vs));
            } catch (Throwable e) {
                if (fails++ < 10) aahmi.Log.w("aacar rvc", e);
            }
        }
    }

    /**
     * Reverse gear from the GeneralVehicleStates tap: 1 while engaged=true and validity==1.
     * Logs every new notification (tap count changed) immediately with ms time stamp.
     */
    private int reverse(long now) {
        Tap g = owner.generalTap();
        if (g == null) return 0;
        if (revIndex < 0) revIndex = owner.methodIndex(Component.GENERAL, REVERSE);
        if (revIndex < 0) return 0;
        int c = g.count[revIndex];
        Object e = g.value[revIndex];
        int valid = g.valid[revIndex];
        int vs = vis(e, valid);
        if (c != revCount) {
            revCount = c;
            owner.write(Str.c("rvc reverse engaged=", String.valueOf(e), Str.c(" v=", String.valueOf(valid),
                Str.c(" vis=", String.valueOf(vs), Str.c(" t_ms=", String.valueOf(now), "")))));
        }
        return vs;
    }

    static int vis(Object engaged, int valid) {
        return engaged instanceof Boolean && ((Boolean) engaged).booleanValue() && valid == 1 ? 1 : 0;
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
