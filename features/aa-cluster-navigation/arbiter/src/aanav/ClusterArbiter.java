package aanav;

/**
 * Fail-closed arbitration for showing Android Auto maneuvers in the cluster.
 * Owner rule exceptions of 2026-11-30 (#5): the NAVSD lists 741/744/751/838
 * may be written, and datapool 732 (RouteGuidanceState) may be set to 1, only
 * while AA guidance is active and the OEM navigation is inactive. Destination
 * distance/time may be filled when AA supplies it. Any doubt releases at once;
 * the OEM navigation always wins.
 *
 * Single-threaded, caller supplies a monotonic clock in ms. Java 1.4 language
 * level (no generics, enums or autoboxing) for the target J9. No OEM calls.
 */
public final class ClusterArbiter {
    /** Conditions must hold this long before the cluster is taken over. */
    public static final long ACQUIRE_STABLE_MS = 1000;
    /** The only value of 732 this module ever writes. */
    public static final int GUIDANCE_ACTIVE = 1;

    private static final int UNKNOWN = 0, FALSE = 1, TRUE = 2;

    private final ClusterSink sink;
    private long epoch, clock;
    private int authorized, aaGuidance, oemGuidance, wpm;
    private int observed732 = -1;
    private boolean hasManeuver;
    private int arrow, meters;
    private String road;
    private boolean distanceValid;
    private boolean destValid;
    private int destMeters, destSeconds;
    private boolean owned, dirty, destDirty;
    private long eligibleSince = -1;

    public ClusterArbiter(ClusterSink sink) {
        if (sink == null) throw new IllegalArgumentException("sink");
        this.sink = sink;
        reset();
    }

    private void reset() {
        authorized = aaGuidance = oemGuidance = wpm = UNKNOWN;
        observed732 = -1;
        hasManeuver = false;
        road = "";
        arrow = meters = 0;
        distanceValid = false;
        destValid = false;
        destMeters = destSeconds = 0;
        eligibleSince = -1;
    }

    private static int tri(boolean b) { return b ? TRUE : FALSE; }

    /** New AA session; drops all knowledge of the previous one. */
    public boolean begin(long newEpoch, long now) {
        if (newEpoch <= epoch || now < clock) return false;
        release(true);
        epoch = newEpoch;
        clock = now;
        reset();
        return true;
    }

    /** Session end or disconnect. */
    public void end(long e, long now) {
        if (e != epoch) return;
        tick(now);
        release(true);
        reset();
    }

    public void authorized(long e, long now, boolean v) { if (accept(e, now)) { authorized = tri(v); evaluate(); } }
    /** Property 2910005 (AndroidAutoService route guidance active). */
    public void aaGuidance(long e, long now, boolean v) { if (accept(e, now)) { aaGuidance = tri(v); evaluate(); } }
    /** INavigationDP.isWpmActive(): OEM itself skips maneuver updates then. */
    public void wpm(long e, long now, boolean active) { if (accept(e, now)) { wpm = tri(active); evaluate(); } }

    /**
     * Every observed value of datapool 732, including echoes of our own write.
     * Not owned: 0 means OEM guidance inactive, anything else active.
     * Owned: our value 1 is treated as the echo of our write; any other value
     * is an OEM write and releases immediately without touching 732 again.
     * Residual risk (documented): an OEM write of exactly 1 while owned is
     * indistinguishable from the echo.
     */
    public void routeGuidanceState(long e, long now, int value) {
        if (!accept(e, now)) return;
        observed732 = value;
        if (owned) {
            if (value != GUIDANCE_ACTIVE) {
                oemGuidance = TRUE;
                eligibleSince = -1;
                release(false);
            }
            return;
        }
        oemGuidance = value == 0 ? FALSE : TRUE;
        evaluate();
    }

    /** Current preview from the host model; preview=false means no fresh maneuver. */
    public void maneuver(long e, long now, boolean preview, int a, String r, boolean dv, int m) {
        if (!accept(e, now)) return;
        if (!preview || a <= 0 || r == null) {
            hasManeuver = false;
        } else {
            if (!hasManeuver || a != arrow || !r.equals(road) || dv != distanceValid || (dv && m != meters)) dirty = true;
            hasManeuver = true;
            arrow = a;
            road = r;
            distanceValid = dv;
            meters = dv ? m : 0;
        }
        evaluate();
    }

    /** Destination data from AA if the protocol supplies it; never a condition for takeover. */
    public void destination(long e, long now, boolean valid, int m, int s) {
        if (!accept(e, now)) return;
        boolean v = valid && m >= 0 && s >= 0;
        if (v != destValid || (v && (m != destMeters || s != destSeconds))) destDirty = true;
        destValid = v;
        destMeters = v ? m : 0;
        destSeconds = v ? s : 0;
        evaluate();
    }

    /** Periodic call so the acquire delay can elapse without new events. */
    public void tick(long now) {
        if (now < clock) return;
        clock = now;
        evaluate();
    }

    public boolean owned() { return owned; }

    private boolean accept(long e, long now) {
        if (epoch == 0 || e != epoch || now < clock) return false;
        clock = now;
        return true;
    }

    private boolean eligible() {
        return authorized == TRUE && aaGuidance == TRUE && oemGuidance == FALSE && wpm == FALSE && hasManeuver;
    }

    private void evaluate() {
        if (!eligible()) {
            eligibleSince = -1;
            release(true);
            return;
        }
        if (!owned) {
            if (eligibleSince < 0) eligibleSince = clock;
            if (clock - eligibleSince < ACQUIRE_STABLE_MS) return;
            owned = true;
            dirty = destDirty = true;
            sink.guidanceActive();
        }
        if (dirty) {
            dirty = false;
            sink.show(arrow, road, distanceValid, meters);
        }
        if (destDirty) {
            destDirty = false;
            sink.destination(destValid, destMeters, destSeconds);
        }
    }

    /** resetAllowed=false when the OEM has just written 732 itself. */
    private void release(boolean resetAllowed) {
        if (!owned) return;
        owned = false;
        dirty = destDirty = false;
        // Reset 732 only while it still carries our value (or no foreign value was seen).
        boolean ours = observed732 == -1 || observed732 == GUIDANCE_ACTIVE || observed732 == 0;
        sink.restore(resetAllowed && ours);
    }
}
