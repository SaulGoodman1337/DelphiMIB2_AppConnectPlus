package de.mib2mods.aafahrzeug;

/** Host test: VZE automatisch only runs while the car is awake (radio Bluetooth or Android Auto). */
public class CarGateTest {
    static int n;

    static void eq(Object a, Object b, String what) {
        n++;
        if (!a.equals(b)) throw new AssertionError(what + ": got " + a + ", want " + b);
    }

    public static void main(String[] x) {
        eq(CarGate.awake(false, false), false, "living room");
        eq(CarGate.awake(true, false), true, "Android Auto");
        eq(CarGate.awake(false, true), true, "radio Bluetooth");
        // start from app open / switch (force=false)
        eq(CarGate.allowStart(true, false, false, false), false, "app opened in living room -> no MX+ search");
        eq(CarGate.allowStart(true, false, false, true), true, "app opened with radio connected");
        eq(CarGate.allowStart(true, true, false, false), true, "radio/AA trigger itself");
        eq(CarGate.allowStart(false, false, false, false), true, "gate off = old behaviour");
        // watchdog
        long t = 1_000_000L;
        eq(CarGate.shouldStop(true, false, false, t, t + CarGate.GRACE_MS - 1), false, "grace period");
        eq(CarGate.shouldStop(true, false, false, t, t + CarGate.GRACE_MS), true, "2 min without signal -> stop");
        eq(CarGate.shouldStop(true, true, false, t, t + 10 * CarGate.GRACE_MS), false, "AA keeps it running");
        eq(CarGate.shouldStop(true, false, false, 0, t), false, "signal present (noCarSince=0)");
        eq(CarGate.shouldStop(false, false, false, t, t + 10 * CarGate.GRACE_MS), false, "gate off never stops");
        System.out.println("CarGateTest OK (" + n + " checks)");
    }
}
