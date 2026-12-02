package aaradio;

import org.dsi.ifc.radio.Station;

/** Host test: list format, MHz strings, request parsing. */
public final class HostTest {
    static int n;
    static void eq(String what, Object a, Object b) {
        if (!a.equals(b)) throw new AssertionError(what + ": " + a + " != " + b);
        n++;
    }
    public static void main(String[] x) {
        eq("mhz", Component.mhz(98400), "98.4");
        eq("mhz2", Component.mhz(101000), "101");
        eq("mhz3", Component.mhz(87550), "87.55");
        Station a = new Station(), b = new Station(), c = new Station();
        a.frequency = 98400; a.name = "SWR3    ";
        b.frequency = 101300000L; b.name = "Bayern\n3";
        c.frequency = 1440; c.name = "AM";
        eq("list", Component.format(new Station[] { a, null, b, c }), "98400 SWR3\n101300 Bayern 3\n");
        eq("count", new Integer(Component.count("1 a\n2 b\n")), new Integer(2));
        eq("int", new Integer(Component.toInt("98400")), new Integer(98400));
        eq("int bad", new Integer(Component.toInt("98x")), new Integer(-1));
        System.out.println("aaradio host test: " + n + " checks ok");
    }
}
