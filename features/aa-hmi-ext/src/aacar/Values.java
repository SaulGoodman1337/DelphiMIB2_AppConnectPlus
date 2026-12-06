package aacar;

import java.util.Hashtable;
import org.dsi.ifc.cardriverassistance.TSDSignFct;
import org.dsi.ifc.carkombi.BCTankLevel;
import org.dsi.ifc.carvehiclestates.DynamicVehicleInfoHighFrequent;
import org.dsi.ifc.carvehiclestates.DynamicVehicleInfoMidFrequent;
import org.dsi.ifc.global.CarBCConsumption;
import org.dsi.ifc.global.CarBCCurrentRange;
import org.dsi.ifc.global.CarBCTemperature;
import org.dsi.ifc.trafficregulation.SpeedLimitInfo;
import org.dsi.ifc.trafficregulation.TrafficSignInformation;

/**
 * Latest DSI values by listener method name (e.g. "updateBCCoolantTemperature")
 * and the placeholders the MFA templates can use. Pure, host-tested.
 * A value whose DSI validity flag is not 1 (ATTRVALIDFLAG_VALID) or whose
 * struct state says "not available" is shown as "--".
 *
 * Placeholders (units as delivered by the car, see the logger for raw data):
 *   {oil} {cool} {out}   oil, coolant, outside temperature (Kombi BC, integer)
 *   {gbx}                gearbox oil temperature (VehicleStates mid frequent)
 *   {volt}               battery voltage, one decimal
 *   {gear}               current gear (1..10, "-" none)
 *   {tfl} {tfr} {trl} {trr}  tyre pressures, one decimal
 *   {rpm}                engine speed
 *   {boost}              relative boost pressure, raw byte from the car
 *   {pabs}               absolute charge air pressure, two decimals
 *   {kw} {nm}            current output power / torque
 *   {brake}              brake pressure (bar; live on the GTD, log 30.11.2026)
 *   {latg} {longg}       lateral / longitudinal acceleration in g (m/s^2 / 9.81)
 *   {range} {tank} {cons} range, tank level, current consumption
 *   {limit}              current speed limit: camera (VZE) if present, else factory nav
 *                        map data (VZA); "frei" after an end-of-restrictions sign
 *                        order: camera, AA vehicle app (phone GPS + OSM), nav map data
 *   {limnav} {limcam} {limapp}  the same from one source only
 *   {aabatt}             phone battery from Android Auto (BatteryStatus, RC31+):
 *                        "83%", "12%!" when critical, -- when unknown/old
 *
 * Custom values:
 *   {raw:Method.field}   any public field of a value the logger sees, e.g.
 *                        {raw:DynamicVehicleInfoMidFrequent.batteryVoltage}
 *                        (method name as in aacar.log, "update" optional;
 *                        without .field the value itself)
 *   formula suffix       *k /k +k -k in order, e.g. {oil*1.8+32} (Fahrenheit)
 *   decimals suffix      #n, e.g. {raw:...brakePressure*0.1#1}
 */
final class Values {
    static final String NA = "--";
    static final String KOMBI_OIL = "updateBCOilTemperatureValue", KOMBI_COOL = "updateBCCoolantTemperature",
        KOMBI_OUT = "updateBCOutsideTemperature", KOMBI_RANGE = "updateBCCurrentRange1",
        KOMBI_TANK = "updateBCTankLevel1", KOMBI_CONS = "updateBCCurrentConsumption1",
        VS_MID = "updateDynamicVehicleInfoMidFrequent", VS_HIGH = "updateDynamicVehicleInfoHighFrequent",
        TR_SIGN = "updateCurrentTrafficSign", TSD_SIGN1 = "updateTSDSign1", APP_LIMIT = "app.limit", AA_BATT = "aa.battery";
    static final String FREE = "frei";

    final Hashtable value = new Hashtable();   /* method name -> Object */
    final Hashtable valid = new Hashtable();   /* method name -> Integer */

    void put(String method, Object v, int validFlag) {
        if (method == null || v == null) return;
        value.put(method, v);
        valid.put(method, new Integer(validFlag));
    }

    /** Latest value of a method if its DSI validity flag is 1, else null. */
    Object valid(String method) {
        return raw(method);
    }

    private Object raw(String method) {
        Object v = value.get(method);
        Integer f = (Integer) valid.get(method);
        if (v == null || f == null || f.intValue() != 1) return null;
        return v;
    }

    String get(String key) {
        try {
            if (key.equals("oil")) return oilTemp(raw(KOMBI_OIL));
            if (key.equals("cool")) return temp(raw(KOMBI_COOL));
            if (key.equals("out")) return temp(raw(KOMBI_OUT));
            if (key.equals("range")) {
                CarBCCurrentRange r = (CarBCCurrentRange) raw(KOMBI_RANGE);
                return r == null || r.state != 1 ? NA : String.valueOf(r.currentRangeValue);
            }
            if (key.equals("tank")) {
                BCTankLevel t = (BCTankLevel) raw(KOMBI_TANK);
                return t == null || t.state != 1 ? NA : String.valueOf(t.tankLevelValue);
            }
            if (key.equals("cons")) {
                CarBCConsumption c = (CarBCConsumption) raw(KOMBI_CONS);
                return c == null || c.state != 1 ? NA : dec(c.consumptionValue, 1);
            }
            if (key.equals("limnav")) return limitNav(raw(TR_SIGN));
            if (key.equals("limcam")) return limitCam(raw(TSD_SIGN1));
            if (key.equals("limapp")) return limitApp(raw(APP_LIMIT));
            if (key.equals("aabatt")) return limitApp(raw(AA_BATT));
            if (key.equals("limit")) {
                String c = limitCam(raw(TSD_SIGN1));
                if (!NA.equals(c)) return c;
                c = limitApp(raw(APP_LIMIT));
                return !NA.equals(c) ? c : limitNav(raw(TR_SIGN));
            }
            DynamicVehicleInfoMidFrequent m = (DynamicVehicleInfoMidFrequent) raw(VS_MID);
            if (key.equals("gbx")) return m == null || m.gearboxOilTemperature <= -40 ? NA : String.valueOf(m.gearboxOilTemperature); /* -58 = no value yet */
            if (key.equals("volt")) return m == null || m.batteryVoltage < 6f ? NA : dec(m.batteryVoltage, 1); /* 5.0 = start value */
            if (key.equals("gear")) return m == null ? NA : (m.currentGear > 0 && m.currentGear <= 10 ? String.valueOf(m.currentGear) : "-");
            if (key.equals("tfl")) return m == null ? NA : dec(m.tirePressureFrontLeft, 1);
            if (key.equals("tfr")) return m == null ? NA : dec(m.tirePressureFrontRight, 1);
            if (key.equals("trl")) return m == null ? NA : dec(m.tirePressureRearLeft, 1);
            if (key.equals("trr")) return m == null ? NA : dec(m.tirePressureRearRight, 1);
            DynamicVehicleInfoHighFrequent h = (DynamicVehicleInfoHighFrequent) raw(VS_HIGH);
            if (h == null) return NA;
            if (key.equals("rpm")) return String.valueOf(h.engineSpeed);
            if (key.equals("boost")) return String.valueOf(h.relChargingAirPressure);
            if (key.equals("pabs")) return dec(h.absChargingAirPressure, 2);
            if (key.equals("kw")) return dec(h.currentOutputPower, 0);
            if (key.equals("nm")) return String.valueOf(h.currentTorque);
            if (key.equals("brake")) return dec(h.brakePressure < 0 ? 0 : h.brakePressure, 0); /* -30 = rest, shown as 0 */
            if (key.equals("latg")) return dec(h.lateralAcceleration / 9.81f, 2);
            if (key.equals("longg")) return dec(h.longitudinalAcceleration / 9.81f, 2);
        } catch (Throwable e) {
            /* wrong type from an unexpected method: treat as missing */
        }
        return NA;
    }

    /**
     * DSITrafficRegulation.updateCurrentTrafficSign (native nav, map data):
     * highestPrioritySpeedLimit first (speedUnit 0 metric / 1 imperial, the
     * number is shown as delivered), else the speed from the sign type of
     * trafficSignOne..Three (TRAFFICSIGNTYPE_* constants, DSI 2.11.14).
     */
    static String limitNav(Object o) {
        if (!(o instanceof TrafficSignInformation)) return NA;
        TrafficSignInformation t = (TrafficSignInformation) o;
        SpeedLimitInfo s = t.highestPrioritySpeedLimit;
        if (s != null && s.speedLimit > 0 && s.speedLimit <= 300) return String.valueOf(s.speedLimit);
        int[] signs = { t.highestPrioritySign, t.trafficSignOne, t.trafficSignTwo, t.trafficSignThree };
        for (int i = 0; i < signs.length; i++) {
            int k = signTypeKmh(signs[i]);
            if (k > 0) return String.valueOf(k);
        }
        for (int i = 0; i < signs.length; i++) if (signs[i] == 119 || signs[i] == 120) return FREE;
        return NA;
    }

    /** Speed of a TRAFFICSIGNTYPE_*SPEED_LIMIT_VARIABLE_n sign, 0 = no speed sign. */
    static int signTypeKmh(int type) {
        if (type >= 2 && type <= 21) return (type - 1) * 5;          /* 5..100 */
        if (type >= 22 && type <= 27) return 110 + (type - 22) * 10; /* 110..160 */
        if (type == 28 || type == 125) return 200;
        if (type == 122 || type == 126) return 250;
        if (type >= 30 && type <= 49) return (type - 29) * 5;        /* variable message sign */
        if (type >= 50 && type <= 55) return 110 + (type - 50) * 10;
        return 0;
    }

    /**
     * DSICarDriverAssistance.updateTSDSign1 (front camera VZE, only cars with
     * a camera): the OEM HMI uses signDynamicValue as the speed (VZEHandling
     * .roundSpeedValue). Sign type codes are not mapped (unknown).
     */
    static String limitCam(Object o) {
        if (!(o instanceof TSDSignFct)) return NA;
        int v = ((TSDSignFct) o).signDynamicValue;
        return v >= 5 && v <= 300 ? String.valueOf(v) : NA;
    }

    static String limitApp(Object o) {
        return o instanceof String ? (String) o : NA;
    }

    /**
     * aa_battery line "<percent> <seconds left> <critical 0/1>" -> "83%" / "12%!";
     * percent outside 0..100 (e.g. -1) or garbage = null (no value).
     */
    static String aaBattery(String text) {
        if (text == null) return null;
        String t = text.trim();
        int a = 0, n = t.length();
        while (a < n && t.charAt(a) > ' ') a++;
        int p;
        try {
            p = Integer.parseInt(t.substring(0, a));
        } catch (Throwable e) {
            return null;
        }
        if (p < 0 || p > 100) return null;
        String rest = t.substring(a).trim();
        int last = rest.lastIndexOf(' ');
        boolean crit = rest.length() > 0 && rest.substring(last + 1).equals("1") && last >= 0;
        return Str.c(String.valueOf(p), crit ? "%!" : "%");
    }

    /** First word of limit.txt: 5..300 km/h or "frei"; anything else = null (no value). */
    static String appLimit(String text) {
        if (text == null) return null;
        String w = text.trim();
        int sp = 0;
        while (sp < w.length() && w.charAt(sp) > ' ') sp++;
        w = w.substring(0, sp);
        if (w.equals(FREE)) return FREE;
        try {
            int k = Integer.parseInt(w);
            return k >= 5 && k <= 300 ? String.valueOf(k) : null;
        } catch (Throwable e) {
            return null;
        }
    }

    /** CarBCTemperature.state: DSICarKombi BCTEMPERATURESTATE 0 initial, 1 valid, 2 invalid. */
    /**
     * Oil temperature. state 1 = valid value. state 2 = the cluster has no displayable value:
     * while cold it reports 50 (aacar.log 03.12.: "<50" in App 1.0.2), but state 2 also comes
     * with other numbers (test 03.12. evening: 192, 77), which are not real readings. So only
     * state 2 with a value of at most 50 becomes "<50"; any other state-2 value stays "--".
     */
    static String oilTemp(Object o) {
        if (o instanceof CarBCTemperature) {
            CarBCTemperature t = (CarBCTemperature) o;
            if (t.state == 2 && t.temperatureValue > 0 && t.temperatureValue <= 50)
                return Str.c("<", String.valueOf(Math.round(t.temperatureValue)), "");
        }
        return temp(o);
    }

    static String temp(Object o) {
        if (!(o instanceof CarBCTemperature)) return NA;
        CarBCTemperature t = (CarBCTemperature) o;
        if (t.state != 1) return NA;
        return String.valueOf(Math.round(t.temperatureValue));
    }

    /** Fixed decimals without String.format (not in J9 Foundation 1.1). */
    static String dec(float v, int digits) {
        if (v != v || v > 1e7f || v < -1e7f) return NA;
        boolean neg = v < 0;
        if (neg) v = -v;
        int f = 1;
        for (int i = 0; i < digits; i++) f *= 10;
        long n = (long) (v * f + 0.5f);
        StringBuffer s = new StringBuffer();
        if (neg && n != 0) s.append('-');
        s.append(n / f);
        if (digits > 0) {
            s.append('.');
            String frac = String.valueOf(n % f);
            for (int i = frac.length(); i < digits; i++) s.append('0');
            s.append(frac);
        }
        return s.toString();
    }

    /** Replaces {key} in a template line. Unknown keys stay visible as {key}. */
    String render(String template) {
        StringBuffer out = new StringBuffer();
        int i = 0, n = template.length();
        while (i < n) {
            char c = template.charAt(i);
            int e = c == '{' ? template.indexOf('}', i) : -1;
            if (e > i + 1) {
                String v = eval(template.substring(i + 1, e));
                out.append(v != null ? v : template.substring(i, e + 1));
                i = e + 1;
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }

    /** One placeholder with optional raw source, formula and decimals; null = unknown. */
    String eval(String k) {
        int digits = -1, n = k.length();
        int h = k.lastIndexOf('#');
        if (h > 0 && h == n - 2 && k.charAt(n - 1) >= '0' && k.charAt(n - 1) <= '6') {
            digits = k.charAt(n - 1) - '0';
            k = k.substring(0, h);
            n = h;
        }
        boolean raw = k.startsWith("raw:");
        int op = raw ? 4 : 0;
        while (op < n && "*/+-".indexOf(k.charAt(op)) < 0) op++;
        if (op == 0) return null;
        String base = k.substring(0, op), s;
        if (raw) s = rawValue(base.substring(4));
        else if (KEYS.indexOf(Str.c(",", base, ",")) >= 0) s = get(base);
        else return null;
        if (op == n && digits < 0) return s;
        if (s == null || s.equals(NA)) return NA;
        float x;
        try {
            x = Float.parseFloat(s.trim());
        } catch (Throwable t) {
            return s;   /* not a number (e.g. gear "-"): unchanged */
        }
        int sd = s.indexOf('.');
        int d = digits >= 0 ? digits : (sd < 0 ? 0 : s.length() - sd - 1);
        int i = op;
        while (i < n) {
            char o = k.charAt(i++);
            int j = i;
            if (j < n && k.charAt(j) == '-') j++;
            while (j < n && "*/+".indexOf(k.charAt(j)) < 0 && k.charAt(j) != '-') j++;
            float c;
            try {
                c = Float.parseFloat(k.substring(i, j));
            } catch (Throwable t) {
                return null;
            }
            if (o == '*') x *= c;
            else if (o == '/') x = c == 0 ? Float.NaN : x / c;
            else if (o == '+') x += c;
            else x -= c;
            i = j;
        }
        return dec(x, d);
    }

    /** Public field of a stored value (custom placeholders). */
    String rawValue(String spec) {
        int dot = spec.indexOf('.');
        String m = dot < 0 ? spec : spec.substring(0, dot);
        Object o = value.get(m);
        if (o == null) o = value.get(Str.c("update", m));
        if (o == null) return NA;
        if (dot < 0) return String.valueOf(o);
        try {
            Object f = o.getClass().getField(spec.substring(dot + 1)).get(o);
            if (f instanceof Boolean) return ((Boolean) f).booleanValue() ? "1" : "0";
            return String.valueOf(f);
        } catch (Throwable t) {
            return NA;
        }
    }

    static final String KEYS = ",oil,cool,out,gbx,volt,gear,tfl,tfr,trl,trr,rpm,boost,pabs,kw,nm,brake,latg,longg,range,tank,cons,limit,limnav,limcam,limapp,aabatt,";
}
