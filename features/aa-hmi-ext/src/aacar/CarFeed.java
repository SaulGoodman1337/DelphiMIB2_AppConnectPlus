package aacar;

import org.dsi.ifc.carvehiclestates.DynamicVehicleInfoHighFrequent;
import org.dsi.ifc.carvehiclestates.DynamicVehicleInfoHighFrequentViewOptions;
import org.dsi.ifc.carvehiclestates.DynamicVehicleInfoMidFrequent;
import org.dsi.ifc.global.CarBCCurrentRange;
import org.dsi.ifc.global.CarBCDistance;
import org.dsi.ifc.global.CarBCTemperature;
import org.dsi.ifc.global.CarViewOption;

/**
 * Vehicle values for the phone (RC40 "sensors to the phone"): the AndroidAuto
 * blob reads /ramdisk/sdmods/aa_car once per second and reports them through
 * SensorSource::report*. One line per value, "name=integer", only values that
 * are valid right now (DSI validity 1, struct state valid, view option normal).
 * Pure text building, host-tested; Component writes the file (.part + rename).
 *
 *   pbrake=0|1        parking brake (GeneralVehicleStates)
 *   range_km          range (Kombi BC, km only)
 *   temp_c10          outside temperature in 0.1 deg C (Kombi BC, deg C only)
 *   rpm               engine speed (only if the car marks it accessible)
 *   odo_km            total distance (Kombi BC, only if the OEM subscribed it)
 *   light=0..2        0 off, 1 low beam, 2 high beam
 *   steer_deg10       wheelAngle*10 (only if accessible; unit as delivered)
 *   wheel_fl/fr/rl/rr ESP wheel velocity, rounded (only if accessible; not ticks)
 * Not available on the radio side: fuel_pct (BC tank level has no percent),
 * door (no door state in the DSI listeners aacar sees).
 */
final class CarFeed {
    static final String PBRAKE = "updateParkingBrake", RANGE = "updateBCCurrentRange1",
        OUT = "updateBCOutsideTemperature", ODO = "updateBCTotalDistance",
        MID = "updateDynamicVehicleInfoMidFrequent", HIGH = "updateDynamicVehicleInfoHighFrequent",
        HIGH_VO = "updateDynamicVehicleInfoHighFrequentViewOptions";

    static String build(Values v) {
        StringBuffer s = new StringBuffer();
        try {
            Object p = v.valid(PBRAKE);
            if (p instanceof Boolean) line(s, "pbrake", ((Boolean) p).booleanValue() ? 1 : 0);
            Object r = v.valid(RANGE);
            if (r instanceof CarBCCurrentRange) {
                CarBCCurrentRange c = (CarBCCurrentRange) r;
                if (c.state == 1 && c.currentRangeUnit == 0 && c.currentRangeValue >= 0 && c.currentRangeValue < 5000)
                    line(s, "range_km", c.currentRangeValue);
            }
            Object t = v.valid(OUT);
            if (t instanceof CarBCTemperature) {
                CarBCTemperature c = (CarBCTemperature) t;
                if (c.state == 1 && c.temperatureUnit == 0) line(s, "temp_c10", Math.round(c.temperatureValue * 10f));
            }
            Object o = v.valid(ODO);
            if (o instanceof CarBCDistance) {
                CarBCDistance d = (CarBCDistance) o;
                if (d.distanceValueState == 1 && d.distanceUnit == 0 && d.distanceValue > 0) line(s, "odo_km", (long) d.distanceValue);
            }
            Object m = v.valid(MID);
            if (m instanceof DynamicVehicleInfoMidFrequent) {
                DynamicVehicleInfoMidFrequent d = (DynamicVehicleInfoMidFrequent) m;
                line(s, "light", d.highBeamHeadlightIsActive ? 2 : d.lowBeamHeadlightIsActive ? 1 : 0);
            }
            Object h = v.valid(HIGH), vo = v.valid(HIGH_VO);
            if (h instanceof DynamicVehicleInfoHighFrequent && vo instanceof DynamicVehicleInfoHighFrequentViewOptions) {
                DynamicVehicleInfoHighFrequent d = (DynamicVehicleInfoHighFrequent) h;
                DynamicVehicleInfoHighFrequentViewOptions x = (DynamicVehicleInfoHighFrequentViewOptions) vo;
                if (ok(x.engineSpeed)) line(s, "rpm", d.engineSpeed);
                if (ok(x.wheelAngle)) line(s, "steer_deg10", d.wheelAngle * 10L);
                if (ok(x.espWheelVelocityFrontLeft)) line(s, "wheel_fl", Math.round(d.espWheelVelocityFrontLeft));
                if (ok(x.espWheelVelocityFrontRight)) line(s, "wheel_fr", Math.round(d.espWheelVelocityFrontRight));
                if (ok(x.espWheelVelocityRearLeft)) line(s, "wheel_rl", Math.round(d.espWheelVelocityRearLeft));
                if (ok(x.espWheelVelocityRearRight)) line(s, "wheel_rr", Math.round(d.espWheelVelocityRearRight));
            }
        } catch (Throwable e) {
            /* unexpected type: leave the rest out */
        }
        return s.toString();
    }

    /** CarViewOption state 2 = normal (0 not existing, 1 not accessible). */
    static boolean ok(CarViewOption o) {
        return o != null && o.state == 2;
    }

    private static void line(StringBuffer s, String k, long n) {
        s.append(k);
        s.append('=');
        s.append(n);
        s.append('\n');
    }
}
