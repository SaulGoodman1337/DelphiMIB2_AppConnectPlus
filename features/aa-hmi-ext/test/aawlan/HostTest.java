package aawlan;

/** Host test: Auftragsformat "wlanap=<id> <enc> <ssid hex> <passwort hex>" (wie WlanAuto.kt in der App). */
public final class HostTest {
    static int ok;

    static void check(boolean c, String what) {
        if (!c) throw new AssertionError(what);
        ok++;
    }

    public static void main(String[] a) throws Exception {
        // App: "AndroidShare_4711" / "x7Kq9pLm2Rt8vZ3" hex-kodiert
        String[] p = Component.split("a1b2c3 7 416e64726f696453686172655f34373131 78374b7139704c6d32527438765a33");
        check(p != null && p[0].equals("a1b2c3") && p[1].equals("7"), "split");
        check("AndroidShare_4711".equals(Component.unhex(p[2])), "ssid");
        check("x7Kq9pLm2Rt8vZ3".equals(Component.unhex(p[3])), "psk");
        // Leerzeichen-Polster aus link.c (Datensatz mit Leerzeichen aufgefuellt) und offenes Netz
        p = Component.split("  id9 1 4142 -                       ");
        check(p != null && "AB".equals(Component.unhex(p[2])) && "".equals(Component.unhex(p[3])), "padding/open");
        check(Component.unhex("4") == null && Component.unhex("zz") == null, "bad hex");
        check(Component.split("") == null && Component.split("id") == null, "too short");
        // UTF-8-SSID
        check("Grüße".equals(Component.unhex("4772c3bc c39f65".replace(" ", ""))), "utf8");
        // fester Handy-Hotspot (10.12.): fuenftes Feld "p"
        p = Component.split("f1x2 7 50697865 6162636465666768 p");
        check(p != null && p.length == 5 && "p".equals(p[4]) && "Pixe".equals(Component.unhex(p[2])), "fixed");
        p = Component.split("a 7 41 6162636465666768");
        check(p != null && p.length == 4, "4 fields");
        check(Component.result(4).startsWith("falsches") && Component.result(99).equals("unbekannt"), "result");
        System.out.println("aawlan host test: " + ok + " checks ok");
    }
}
