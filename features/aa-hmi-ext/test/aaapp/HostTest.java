package aaapp;

/** Host test for aaapp helpers (cfg flags, value text). sh test/aaapp/run.sh <dir with MIBHMI.jar> */
public final class HostTest {
    static int fails;

    static void eq(Object a, Object b, String what) {
        if (a == null ? b != null : !a.equals(b)) {
            fails++;
            System.out.println("FAIL " + what + ": " + a + " != " + b);
        }
    }

    public static void main(String[] a) {
        String cfg = "# x\non=1\n#rdk=0\nrdk = 0\nlog=ja\n";
        eq(Boolean.valueOf(Component.flag(cfg, "on", false)), Boolean.TRUE, "on");
        eq(Boolean.valueOf(Component.flag(cfg, "rdk", true)), Boolean.FALSE, "rdk");
        eq(Boolean.valueOf(Component.flag(cfg, "log", false)), Boolean.TRUE, "log");
        eq(Boolean.valueOf(Component.flag(cfg, "missing", true)), Boolean.TRUE, "default");
        eq(Boolean.valueOf(Component.flag(null, "on", false)), Boolean.FALSE, "null cfg");
        String c2 = "pan=1\npan_addr = AA:BB:CC:DD:EE:FF # Handy\npan_role=2\npan_every=x\n";
        eq(Component.str(c2, "pan_addr", ""), "AA:BB:CC:DD:EE:FF", "str");
        eq(Integer.valueOf(Component.num(c2, "pan_role", 0)), Integer.valueOf(2), "num");
        eq(Integer.valueOf(Component.num(c2, "pan_every", 60)), Integer.valueOf(60), "num bad");
        eq(Component.str(c2, "nope", "d"), "d", "str default");
        eq(Component.describe(Integer.valueOf(5), Integer.valueOf(1)), "5 1", "ints");
        eq(Component.describe(Boolean.TRUE, null), "true", "bool");
        eq(Component.describe("a=b\nc", null), "a:b c", "clean");
        String s = Component.describe(new org.dsi.ifc.global.CarBCTemperature(), Integer.valueOf(1));
        if (!s.startsWith("{") || s.indexOf("temperatureValue:") < 0) { fails++; System.out.println("FAIL struct " + s); }
        eq(String.valueOf(Component.btHintFor(1, true) != null && Component.btHintFor(1, true).indexOf("AUS") > 0), "true", "bt off");
        eq(String.valueOf(Component.btHintFor(0, true)), "null", "bt on");
        eq(String.valueOf(Component.btHintFor(-1, true)), "null", "bt unknown with list");
        eq(String.valueOf(Component.btHintFor(-1, false) != null), "true", "bt unknown no list");
        eq(Component.btStateName(2).startsWith("nicht bereit") ? "ok" : "x", "ok", "state name");
        eq(Component.describeAll(new Object[] { "94:45", "Pixel", Integer.valueOf(262144), Integer.valueOf(0), Integer.valueOf(7) }), "94:45 Pixel 262144 0 7", "all args");
        eq(Component.describeAll(null), "", "all null");
        System.out.println(fails == 0 ? "aaapp host test OK" : "aaapp host test FAILED " + fails);
        System.exit(fails == 0 ? 0 : 1);
    }
}
