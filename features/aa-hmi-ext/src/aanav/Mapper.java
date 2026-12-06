package aanav;

/**
 * Android Auto maneuver -> BAP NavSD ManeuverDescriptor (mainElement, direction).
 * Pure, host-tested.
 *
 * mainElement values are the OEM constants (ManeuverDescriptor_Status.Maneuver_1).
 * The direction byte has no constants in the HMI. Assumption until calibrated on
 * the car: one byte per full circle (256 = 360 deg), 0 = straight ahead, clockwise
 * (right turn = 64). Config.dirCw = false flips it, Config.dirOffset rotates it.
 * The test mode (Config.test) cycles directions so the owner can check this.
 */
public final class Mapper {
    public static final int NO_SYMBOL = 0, ARRIVED = 3, NEAR_DESTINATION = 4, FOLLOW_STREET = 11,
        CHANGE_LANE = 12, TURN = 13, EXIT_RIGHT = 15, EXIT_LEFT = 16, FORK_2 = 19,
        ROUNDABOUT_TRS_RIGHT = 21, ROUNDABOUT_TRS_LEFT = 22, UTURN = 25,
        EXIT_ROUNDABOUT_TRS_RIGHT = 26, EXIT_ROUNDABOUT_TRS_LEFT = 27, PREPARE_ROUNDABOUT = 29;

    /** Result: mainElement and direction byte; rbFallback = roundabout direction taken from the exit number. */
    public int main, dir;
    public boolean rbFallback;
    /** Roundabout whose exit direction is unknown (no angle, rb_guess=0): rbExitNo = exit number or 0. */
    public boolean rbUnknown;
    public int rbExitNo;

    private final Config cfg;

    public Mapper(Config cfg) {
        this.cfg = cfg;
    }

    /** Degrees (positive = right/clockwise, negative = left) to the BAP byte. */
    public int dirByte(int deg) {
        int d = cfg.dirCw ? deg : -deg;
        int v = (d * 256) / 360 + cfg.dirOffset;
        return ((v % 256) + 256) % 256;
    }

    private void set(int m, int deg) {
        main = m;
        dir = dirByte(deg);
    }

    /** Signed degrees for a side: 1 left, 2 right, otherwise straight. */
    private static int sided(int side, int deg) {
        return side == 1 ? -deg : side == 2 ? deg : 0;
    }

    public void map(Guidance g) {
        rbFallback = rbUnknown = false;
        rbExitNo = 0;
        if (g.source == Guidance.SRC_V17) mapV17(g);
        else mapClassic(g);
        if (main == NEAR_DESTINATION && g.meters >= 0 && g.meters <= cfg.arrivedMeters) main = ARRIVED;
    }

    /** AA 1.3 NextTurnEvent: side 1 left, 2 right, 3 unspecified; event 0..19 (OEM validator). */
    void mapClassic(Guidance g) {
        int s = g.side;
        switch (g.event) {
        case 3:  set(TURN, sided(s, 45)); break;                // SLIGHT_TURN
        case 4:  set(TURN, sided(s, 90)); break;                // TURN
        case 5:  set(TURN, sided(s, 135)); break;               // SHARP_TURN
        case 6:  set(UTURN, s == 2 ? 180 : -180); break;        // U_TURN
        case 7:  set(TURN, sided(s, 45)); break;                // ON_RAMP
        case 8:  set(s == 1 ? EXIT_LEFT : EXIT_RIGHT, sided(s == 1 ? 1 : 2, 45)); break; // OFF_RAMP
        case 9:  set(FORK_2, sided(s, 30)); break;              // FORK
        case 10: set(CHANGE_LANE, sided(s, 30)); break;         // MERGE
        case 11: set(PREPARE_ROUNDABOUT, 0); break;             // ROUNDABOUT_ENTER
        case 12: rb(rbExitElement(), g.angle, g.number); break;          // ROUNDABOUT_EXIT
        case 13: rb(rbElement(), g.angle, g.number); break;              // ROUNDABOUT_ENTER_AND_EXIT
        case 19: set(NEAR_DESTINATION, 0); break;               // DESTINATION
        default: set(FOLLOW_STREET, 0); break;                  // 0 unknown, 1 depart, 2 name change, 14 straight, ferries
        }
    }

    /** AA 1.7 NavigationManeuver.type (androidx.car.app Maneuver.TYPE_* numbering, 0..29 verified, rest assumed). */
    void mapV17(Guidance g) {
        int t = g.type;
        switch (t) {
        case 3:  set(CHANGE_LANE, -30); break;   // KEEP_LEFT
        case 4:  set(CHANGE_LANE, 30); break;    // KEEP_RIGHT
        case 5:  set(TURN, -45); break;
        case 6:  set(TURN, 45); break;
        case 7:  set(TURN, -90); break;
        case 8:  set(TURN, 90); break;
        case 9:  set(TURN, -135); break;
        case 10: set(TURN, 135); break;
        case 11: set(UTURN, -180); break;
        case 12: set(UTURN, 180); break;
        case 13: case 15: case 17: set(TURN, t == 13 ? -45 : t == 15 ? -90 : -135); break; // ON_RAMP_*_LEFT
        case 14: case 16: case 18: set(TURN, t == 14 ? 45 : t == 16 ? 90 : 135); break;    // ON_RAMP_*_RIGHT
        case 19: set(UTURN, -180); break;
        case 20: set(UTURN, 180); break;
        case 21: case 23: set(EXIT_LEFT, -45); break;  // OFF_RAMP_*_LEFT
        case 22: case 24: set(EXIT_RIGHT, 45); break;  // OFF_RAMP_*_RIGHT
        case 25: set(FORK_2, -30); break;
        case 26: set(FORK_2, 30); break;
        case 27: set(CHANGE_LANE, -30); break;
        case 28: set(CHANGE_LANE, 30); break;
        case 29: set(CHANGE_LANE, 0); break;
        default:
            if (t >= 30 && t <= 37) {                   // roundabout family
                rb(rbElement(), g.rbAngle, g.rbExit);
            } else if (t >= 39 && t <= 42) {            // destination family (assumed)
                set(NEAR_DESTINATION, 0);
            } else {
                set(FOLLOW_STREET, 0);                  // 0 unknown, 1 depart, 2 name change, straight, ferries
            }
        }
    }

    private int rbElement() {
        return cfg.rightHandTraffic ? ROUNDABOUT_TRS_RIGHT : ROUNDABOUT_TRS_LEFT;
    }

    private int rbExitElement() {
        return cfg.rightHandTraffic ? EXIT_ROUNDABOUT_TRS_RIGHT : EXIT_ROUNDABOUT_TRS_LEFT;
    }

    /**
     * Roundabout. With an angle: element + exit direction. Without an angle AA gives only the
     * exit number, and the exit number says nothing about the direction (drive 03.12.: exit 2
     * of a three-arm roundabout was a LEFT turn, exit*90 showed straight). rb_guess=0 (default)
     * then shows the neutral roundabout symbol and leaves the number to the road line;
     * rb_guess=1 keeps the old exit*90 guess.
     */
    void rb(int element, int angle, int exit) {
        if (angle <= 0 && exit > 0 && !cfg.rbGuess) {
            main = PREPARE_ROUNDABOUT;
            dir = dirByte(0);
            rbUnknown = true;
            rbExitNo = exit;
            return;
        }
        set(element, rbDeg(angle, exit));
    }

    /**
     * Roundabout direction. AA often sends the exit number without an angle (angle
     * 0 or -1), which used to give 0 = straight ahead (Daniel 2.12.: 3rd exit shown
     * as straight). Then exit*90 deg travelled is used instead: 1 = right, 2 =
     * straight, 3 = left, 4+ = back. Same sign convention as all turns, so dir_cw
     * mirrors it together with them.
     */
    int rbDeg(int angle, int exit) {
        if (angle > 0) return exitDeg(angle);
        if (exit <= 0) return 0;
        rbFallback = true;
        return exitDeg((exit > 4 ? 4 : exit) * 90);
    }

    /**
     * AA roundabout angle (degrees travelled around the roundabout, 0..360) to the exit
     * direction relative to the entry heading: in right-hand traffic you drive counter-
     * clockwise, so 90 deg travelled = right exit, 180 = straight, 270 = left.
     */
    int exitDeg(int travelled) {
        if (travelled <= 0) return 0;
        int rel = 180 - travelled;              // CCW: 90 -> +90 (right), 270 -> -90 (left)
        if (!cfg.rightHandTraffic) rel = -rel;
        while (rel > 180) rel -= 360;
        while (rel <= -180) rel += 360;
        return rel;
    }
}
