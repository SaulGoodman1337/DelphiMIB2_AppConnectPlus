package aacar;

import aamedia.ClusterHookProbe;
import org.dsi.ifc.cardriverassistance.TSDSignFct;
import org.dsi.ifc.carkombi.BCTankLevel;
import org.dsi.ifc.trafficregulation.SpeedLimitInfo;
import org.dsi.ifc.trafficregulation.TrafficSignInformation;
import org.dsi.ifc.carvehiclestates.DynamicVehicleInfoHighFrequent;
import org.dsi.ifc.carvehiclestates.DynamicVehicleInfoMidFrequent;
import org.dsi.ifc.global.CarBCTemperature;

/** Host test against the real OEM DSI value classes (MIBHMI.jar). */
public class HostTest {
    static int checks;

    static void check(boolean c, String what) {
        checks++;
        if (!c) throw new RuntimeException("FAILED: " + what);
    }

    static CarBCTemperature temp(int state, float v) {
        CarBCTemperature t = new CarBCTemperature();
        t.state = state;
        t.temperatureValue = v;
        return t;
    }

    public static void main(String[] a) {
        /* number formatting */
        check(Values.dec(14.24f, 1).equals("14.2") && Values.dec(14.26f, 1).equals("14.3"), "dec 1");
        check(Values.dec(1.05f, 2).equals("1.05") && Values.dec(0.5f, 0).equals("1"), "dec 2/0");
        check(Values.dec(-0.3f, 2).equals("-0.30") && Values.dec(-0.001f, 1).equals("0.0"), "dec negative");
        check(Values.dec(Float.NaN, 1).equals("--"), "dec NaN");

        /* tap: passive, remembers value + validity, never suppresses */
        Tap t = new Tap("CarKombi");
        Object[] args = new Object[] { temp(1, 95.4f), new Integer(1) };
        check(t.before("DSICarKombiListener", 0, 7, args), "tap returns true");
        check(t.value[7] == args[0] && t.valid[7] == 1 && t.count[7] == 1, "tap stored");
        check(t.before("x", 0, 9999, args) && t.overflow == 1, "tap out of range");
        check(t.before("x", 0, 3, null) && t.count[3] == 1, "tap null args");

        /* rvc (dynamic reversing lines) */
        check(Rvc.text(-4900, 0).equals("steer_deg10=-4900\nvis=0\n"), "rvc file text");
        check(Config.parse("").rvc && !Config.parse("rvc=0\n").rvc, "rvc default on, rvc=0 off");
        check(Component.LISTENERS[Component.FIRST_RVC_LISTENER][1].equals("CarParking"), "rvc listeners appended");
        check(Rvc.vis(Boolean.TRUE, 1) == 1, "rvc vis on: engaged + valid");
        check(Rvc.vis(Boolean.TRUE, 0) == 0 && Rvc.vis(Boolean.TRUE, 2) == 0, "rvc vis off: invalid flag");
        check(Rvc.vis(Boolean.FALSE, 1) == 0 && Rvc.vis(null, 1) == 0, "rvc vis off: released / never sent");
        check(Component.LISTENERS[Component.GENERAL][1].equals("GeneralVehicleStates"), "rvc reverse gear from GeneralVehicleStates tap");

        /* values */
        Values v = new Values();
        check(v.get("oil").equals("--") && v.render("Oel {oil}").equals("Oel --"), "empty");
        v.put(Values.KOMBI_OIL, temp(1, 95.4f), 1);
        v.put(Values.KOMBI_COOL, temp(1, 89.6f), 1);
        v.put(Values.KOMBI_OUT, temp(2, 5f), 1);
        check(v.get("oil").equals("95") && v.get("cool").equals("90"), "temps");
        check(v.get("out").equals("--"), "temperature state invalid");
        v.put(Values.KOMBI_COOL, temp(1, 89.6f), 2);
        check(v.get("cool").equals("--"), "dsi validity invalid");
        v.put(Values.KOMBI_OIL, temp(2, 50f), 1);
        check(v.get("oil").equals("<50") && v.render("Oel {oil}").equals("Oel <50"), "oil state 2 -> <50 (03.12.)");
        v.put(Values.KOMBI_OIL, temp(2, 192f), 1);
        check(v.get("oil").equals("--"), "oil state 2 with 192 -> -- (test 03.12. evening)");
        v.put(Values.KOMBI_OIL, temp(2, 77f), 1);
        check(v.get("oil").equals("--"), "oil state 2 with 77 -> --");
        v.put(Values.KOMBI_OIL, temp(1, 95.4f), 1);
        BCTankLevel tank = new BCTankLevel();
        tank.state = 1;
        tank.tankLevelValue = 37;
        v.put(Values.KOMBI_TANK, tank, 1);
        check(v.get("tank").equals("37"), "tank");
        DynamicVehicleInfoMidFrequent m = new DynamicVehicleInfoMidFrequent();
        m.batteryVoltage = 14.38f;
        m.currentGear = 6;
        m.gearboxOilTemperature = 71;
        m.tirePressureFrontLeft = 2.34f;
        v.put(Values.VS_MID, m, 1);
        check(v.get("volt").equals("14.4") && v.get("gear").equals("6") && v.get("gbx").equals("71") && v.get("tfl").equals("2.3"), "mid");
        m.gearboxOilTemperature = -58;
        m.batteryVoltage = 5.0f;
        check(v.get("gbx").equals("--") && v.get("volt").equals("--"), "sentinels -58 / 5.0 V are missing values");
        m.gearboxOilTemperature = 71;
        m.batteryVoltage = 14.38f;
        m.currentGear = 0;
        check(v.get("gear").equals("-"), "no gear");
        check(v.get("rpm").equals("--"), "no high frequent");
        DynamicVehicleInfoHighFrequent h = new DynamicVehicleInfoHighFrequent();
        h.engineSpeed = 2450;
        h.relChargingAirPressure = (byte) 12;
        h.absChargingAirPressure = 2.034f;
        h.lateralAcceleration = 4.905f;
        h.currentTorque = 380;
        v.put(Values.VS_HIGH, h, 1);
        check(v.get("rpm").equals("2450") && v.get("boost").equals("12") && v.get("pabs").equals("2.03"), "high");
        check(v.get("latg").equals("0.50") && v.get("nm").equals("380"), "g, torque");
        check(v.render("{rpm}/min {nope} {oil").equals("2450/min {nope} {oil"), "unknown placeholders stay");
        v.put("updateBCCurrentRange1", temp(1, 1), 1);
        check(v.get("range").equals("--"), "wrong type is missing, not a crash");

        /* config */
        Config c = Config.parse(null);
        check(c.show == 0 && c.log && c.activePages().length == 1, "defaults");
        c = Config.parse("show=2 # alt\nalt_on=3\nalt_off=2\nrotate=5\npage1=A {oil}#1|B\npage3=C\nlog=0\ntest=9\n");
        check(c.show == 2 && c.altOn == 3 && c.altOff == 2 && c.rotate == 5 && !c.log && c.test == 0, "parse");
        String[] p = c.activePages();
        check(p.length == 2 && p[0].equals("A {oil}#1|B") && p[1].equals("C"), "pages keep #");

        /* screen */
        check(Component.screen(Config.parse("show=0"), v, 0) == null, "off");
        String[] s = Component.screen(Config.parse("show=1\npage1=Oel {oil}|{volt} V|G {gear}|x|y"), v, 0);
        check(s.length == 4 && s[0].equals("Oel 95") && s[1].equals("14.4 V") && s[2].equals("G -") && s[3].equals("x"), "page render");
        Config alt = Config.parse("show=2\nalt_on=3\nalt_off=2\npage1=P1\npage2=P2\nrotate=10");
        check(Component.screen(alt, v, 2000)[0].equals("P1") && Component.screen(alt, v, 3000) == null
            && Component.screen(alt, v, 5000)[0].equals("P1") && Component.screen(alt, v, 10000)[0].equals("P2"), "alternate + rotate");
        check(Component.screen(Config.parse("test=1"), v, 0)[0].startsWith("1234567890"), "test ruler even when off");
        check(Component.same(new String[] { "a" }, new String[] { "a" }) && !Component.same(null, new String[] { "a" }), "same");

        /* custom values: formulas, decimals, raw fields */
        check(v.render("{oil*1.8+32}").equals("203") && v.render("{volt#2}").equals("14.40"), "formula + decimals");
        check(v.render("{volt*10-100#0}").equals("44") && v.render("{oil/0}").equals("--"), "minus, div 0");
        check(v.render("{gear*2}").equals("-") && v.render("{nix*2}").equals("{nix*2}"), "non-number + unknown");
        check(v.render("{raw:DynamicVehicleInfoMidFrequent.batteryVoltage}").equals("14.38")
            && v.render("{raw:updateDynamicVehicleInfoMidFrequent.batteryVoltage#1}").equals("14.4"), "raw field");
        check(v.render("{raw:Nope.x}").equals("--") && v.render("{raw:DynamicVehicleInfoMidFrequent.nofield}").equals("--"), "raw missing");

        /* phone menu */
        Config pc = Config.parse("phone=1\nlist1=Oel {oil} C|>2 Mehr|>5 Leer\nlist2=Volt {volt}\n");
        check(pc.phone == 1 && pc.lists[0].startsWith("Oel") && pc.lists[2] == null, "phone cfg");
        check(Config.parse("list2=x").lists[0].equals(Config.DEFAULT_LIST1), "list1 default");
        Menu menu = new Menu();
        Object[] l = menu.build(pc, v, 0);
        PresetElement e0 = (PresetElement) l[0], e1 = (PresetElement) l[1];
        check(l.length == 3 && e0.name.equals("Oel 95 C") && e1.name.equals("Mehr >") && e0.number.equals("AACAA"), "menu list1");
        for (int i = 0; i < l.length; i++) {
            String num = ((PresetElement) l[i]).number;
            boolean digits = false;
            for (int j = 0; j < num.length(); j++) if ("0123456789*#+".indexOf(num.charAt(j)) >= 0) digits = true;
            check(!digits && Menu.isMarker(num) && PhoneList.isOurs(-1, num), "marker never dialable");
        }
        check(menu.select(pc, "AACAC", 1).startsWith("value") && menu.current() == 0, "empty sub list stays");
        check(menu.select(pc, "AACAB", 1).startsWith("open") && menu.current() == 1, "open sub list");
        l = menu.build(pc, v, 2);
        check(l.length == 2 && ((PresetElement) l[0]).name.equals(Menu.BACK) && ((PresetElement) l[1]).name.equals("Volt 14.4"), "sub list");
        check(menu.select(pc, "AACAB", 3).equals("stale list") && menu.current() == 1, "stale marker ignored");
        check(menu.select(pc, " aacba ", 4).startsWith("back") && menu.current() == 0, "back");
        menu.select(pc, "AACAB", 5);
        menu.build(pc, v, 5 + 121000);
        check(menu.current() == 0, "phone_home");
        check(!Menu.isMarker("01711234567") && !Menu.isMarker(null) && !PhoneList.isOurs(5, "112"), "real numbers pass");

        /* wrapper: markers never reach the phone, real numbers do */
        final java.util.Vector calls = new java.util.Vector();
        final boolean[] inCall = { false };
        de.vw.mib.bap.mqbab2.common.api.phone.PhoneService orig = (de.vw.mib.bap.mqbab2.common.api.phone.PhoneService)
            java.lang.reflect.Proxy.newProxyInstance(HostTest.class.getClassLoader(),
                new Class[] { de.vw.mib.bap.mqbab2.common.api.phone.PhoneService.class },
                new java.lang.reflect.InvocationHandler() {
                    public Object invoke(Object p, java.lang.reflect.Method m, Object[] ar) {
                        calls.addElement(m.getName() + (ar != null && ar.length > 0 ? ":" + ar[ar.length - 1] : ""));
                        if (m.getName().equals("isPhoneCallActive")) return Boolean.valueOf(inCall[0]);
                        if (m.getName().equals("getCurrentPhoneCallCount")) return new Integer(inCall[0] ? 1 : 0);
                        if (m.getReturnType() == java.util.Iterator.class) return new ArrayIterator(new Object[0]);
                        return null;
                    }
                });
        PhoneServiceWrapper w = new PhoneServiceWrapper(orig);
        w.setNumberForDailing("AACAB");
        w.startCall(PresetElement.ID_BASE + 3, "xyz");
        w.startCall(0, "AACAA");
        check(!calls.contains("setNumberForDailing:AACAB") && !calls.contains("startCall:xyz") && !calls.contains("startCall:AACAA"), "markers swallowed");
        w.setNumberForDailing("0171555");
        w.startCall(7, "0171555");
        w.startEmergencyCallInternal();
        check(calls.contains("setNumberForDailing:0171555") && calls.contains("startCall:0171555") && calls.contains("startEmergencyCallInternal"), "real calls delegated");
        w.presets = new Object[] { e0 };
        w.where = 31;
        check(w.getPhonePresets().next() == e0, "presets ours");
        check(((de.vw.mib.bap.mqbab2.common.api.phone.datatypes.iterator.elements.PhoneMixedCallsElement) w.getMixedCalls().next())
            .getMixedCallTelNumber().equals("AACAA") && w.asked[1] == 1, "calls list ours");
        w.where = PhoneServiceWrapper.FAV;
        check(!w.getMixedCalls().hasNext() && w.getPhonePresets().hasNext(), "phone_in fav only");
        check(Config.parse("").phoneIn == 2 && Config.parse("").phoneMs == 3000 && Config.parse("phone_in=calls, x").phoneIn == 2 && Config.parse("phone_in=x").phoneIn == 31
            && Config.parse("phone_in=Calls, dialed").phoneIn == 10, "phone_in parse");
        w.netText = "Oel 95";
        check("Oel 95".equals(w.getNetworkName()) && w.getBluetoothDeviceName() == null && calls.contains("getBluetoothDeviceName"), "home texts");
        Config hc = Config.parse("phone_net=Oel {oil} #x\nphone_dev=\n");
        check(hc.phoneNet.equals("Oel {oil} #x") && hc.phoneDev == null, "phone_net parse");
        inCall[0] = true;
        check(!w.getPhonePresets().hasNext(), "call: OEM favourites");
        check(PhoneList.same(new Object[] { e0 }, new Object[] { new PresetElement(0, "Oel 95 C", "AACAA") }) && !PhoneList.same(null, new Object[0]), "same list");

        /* cluster text */
        ClusterHookProbe.run();
        /* speed limit (VZA nav map data / VZE camera) */
        Values sl = new Values();
        check(sl.get("limit").equals("--"), "limit empty");
        TrafficSignInformation ti = new TrafficSignInformation();
        ti.highestPrioritySpeedLimit = new SpeedLimitInfo(80, 1, 0);
        sl.put(Values.TR_SIGN, ti, 1);
        check(sl.get("limit").equals("80") && sl.get("limnav").equals("80") && sl.get("limcam").equals("--"), "limit nav");
        check(sl.render("Limit {limit}").equals("Limit 80"), "limit render");
        ti.highestPrioritySpeedLimit = new SpeedLimitInfo(0, 0, 0);
        ti.trafficSignOne = 11;   /* TRAFFICSIGNTYPE_SPEED_LIMIT_VARIABLE_50 */
        check(sl.get("limit").equals("50"), "limit from sign type 50");
        ti.trafficSignOne = 24;   /* 130 */
        check(sl.get("limit").equals("130"), "limit from sign type 130");
        ti.trafficSignOne = 39;   /* variable message sign 50 */
        check(sl.get("limit").equals("50"), "limit vms 50");
        ti.trafficSignOne = 119;  /* end of all restrictions */
        check(sl.get("limit").equals("frei"), "limit end");
        ti.trafficSignOne = 0;
        check(sl.get("limit").equals("--"), "limit none");
        sl.put(Values.TR_SIGN, ti, 2);
        check(sl.get("limnav").equals("--"), "limit invalid flag");
        check(Values.signTypeKmh(2) == 5 && Values.signTypeKmh(21) == 100 && Values.signTypeKmh(27) == 160
            && Values.signTypeKmh(28) == 200 && Values.signTypeKmh(122) == 250 && Values.signTypeKmh(55) == 160
            && Values.signTypeKmh(1) == 0 && Values.signTypeKmh(127) == 0, "sign table");
        TSDSignFct cam = new TSDSignFct();
        cam.signDynamicValue = 70;
        sl.put(Values.TSD_SIGN1, cam, 1);
        ti.highestPrioritySpeedLimit = new SpeedLimitInfo(100, 1, 0);
        sl.put(Values.TR_SIGN, ti, 1);
        check(sl.get("limit").equals("70") && sl.get("limnav").equals("100"), "camera wins");
        cam.signDynamicValue = 0;
        check(sl.get("limit").equals("100"), "camera without value -> nav");
        check(Component.keys().indexOf(",limit,") >= 0, "limit key listed");
        check("80".equals(Values.appLimit("80 osm\n")) && "frei".equals(Values.appLimit(" frei")), "app limit parse");
        check(Values.appLimit("--") == null && Values.appLimit("3") == null && Values.appLimit("") == null && Values.appLimit(null) == null, "app limit reject");
        sl.put(Values.APP_LIMIT, "60", 1);
        check(sl.get("limit").equals("60") && sl.get("limapp").equals("60"), "app before nav");
        cam.signDynamicValue = 70;
        check(sl.get("limit").equals("70"), "camera before app");
        sl.value.remove(Values.APP_LIMIT);
        cam.signDynamicValue = 0;
        check(sl.get("limit").equals("100") && sl.get("limapp").equals("--"), "app gone -> nav");

        check("83%".equals(Values.aaBattery("83 -1 0\n")) && "12%!".equals(Values.aaBattery("12 900 1")) && "100%".equals(Values.aaBattery("100")), "aa battery parse");
        check(Values.aaBattery("-1 -1 0") == null && Values.aaBattery("") == null && Values.aaBattery(null) == null && Values.aaBattery("x 1 1") == null && Values.aaBattery("101 0 0") == null, "aa battery reject");
        sl.put(Values.AA_BATT, "83%", 1);
        check(sl.render("Akku {aabatt}").equals("Akku 83%") && Component.keys().indexOf(",aabatt,") >= 0, "aabatt placeholder");
        sl.value.remove(Values.AA_BATT);
        check(sl.render("{aabatt}").equals("--"), "aabatt gone");

        /* feed for the phone (RC40) */
        Values fv = new Values();
        check(CarFeed.build(fv).equals(""), "feed empty");
        fv.put(CarFeed.PBRAKE, Boolean.TRUE, 1);
        fv.put(CarFeed.RANGE, new org.dsi.ifc.global.CarBCCurrentRange(1, 470, 0), 1);
        fv.put(CarFeed.OUT, new org.dsi.ifc.global.CarBCTemperature(1, 4.5f, 0), 1);
        org.dsi.ifc.carvehiclestates.DynamicVehicleInfoMidFrequent fm = new org.dsi.ifc.carvehiclestates.DynamicVehicleInfoMidFrequent();
        fm.lowBeamHeadlightIsActive = true;
        fv.put(CarFeed.MID, fm, 1);
        org.dsi.ifc.carvehiclestates.DynamicVehicleInfoHighFrequent fh = new org.dsi.ifc.carvehiclestates.DynamicVehicleInfoHighFrequent();
        fh.engineSpeed = 850;
        fh.wheelAngle = 24;
        fv.put(CarFeed.HIGH, fh, 1);
        String f1 = CarFeed.build(fv);
        check(f1.equals("pbrake=1\nrange_km=470\ntemp_c10=45\nlight=1\n"), "feed basic, no rpm without view options");
        org.dsi.ifc.carvehiclestates.DynamicVehicleInfoHighFrequentViewOptions fo = new org.dsi.ifc.carvehiclestates.DynamicVehicleInfoHighFrequentViewOptions();
        fo.engineSpeed = new org.dsi.ifc.global.CarViewOption(2, 0);
        fo.wheelAngle = new org.dsi.ifc.global.CarViewOption(1, 2);
        fv.put(CarFeed.HIGH_VO, fo, 1);
        String f2 = CarFeed.build(fv);
        check(f2.endsWith("light=1\nrpm=850\n") && f2.indexOf("steer") < 0, "feed rpm when accessible only");
        fv.put(CarFeed.PBRAKE, Boolean.FALSE, 0);
        fv.put(CarFeed.RANGE, new org.dsi.ifc.global.CarBCCurrentRange(0, 65535, 0), 1);
        check(CarFeed.build(fv).startsWith("temp_c10=45"), "feed drops invalid");
        check(Config.parse("").feed && !Config.parse("feed=0").feed, "feed cfg");

        checks += ClusterHookProbe.checks;
        System.out.println("aacar host test: " + checks + " checks ok");
    }
}
