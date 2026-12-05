package de.mib2mods.aafahrzeug;

/** Host test: OSM takes over whenever HERE cannot be used (no key, 401/403/429 for 10 min, no value). */
public class HereGateTest {
    static int n;

    static void eq(Object a, Object b, String what) {
        n++;
        if (a == null ? b != null : !a.equals(b)) throw new AssertionError(what + ": got " + a + ", want " + b);
    }

    public static void main(String[] a) {
        long t = 1_000_000L;
        HereGate.reset();
        eq(HereGate.usable(false, t), false, "no key -> OSM");
        eq(HereGate.why(false, t), "", "no key: no error text");
        eq(HereGate.usable(true, t), true, "key -> HERE");
        eq(HereGate.pick(null, "50"), "50", "HERE without value -> OSM value");
        eq(HereGate.pick("70", "50"), "70", "HERE value wins");
        eq(HereGate.pick(null, null), null, "neither");

        HereGate.error("HTTP 500", t);
        eq(HereGate.usable(true, t), true, "500 is not fatal (per-request backoff only)");
        HereGate.error("Fehler SocketTimeoutException", t);
        eq(HereGate.usable(true, t), true, "timeout not fatal");

        for (String code : new String[] { "401", "403", "429" }) {
            HereGate.reset();
            HereGate.error("Schluessel abgelehnt (HTTP " + code + ")", t);
            eq(HereGate.usable(true, t + 1), false, code + " suspends HERE");
            eq(HereGate.why(true, t + 1).contains("OSM aktiv"), true, code + " status says OSM active");
            eq(HereGate.usable(true, t + HereGate.SUSPEND_MS - 1), false, code + " still suspended at 9:59");
            eq(HereGate.usable(true, t + HereGate.SUSPEND_MS), true, code + " HERE again after 10 min");
        }
        HereGate.error("HTTP 401", t);
        HereGate.reset();   // new key entered
        eq(HereGate.usable(true, t + 1), true, "new key clears suspension");
        // monthly cap from the HERE account (Usage API)
        HereGate.reset();
        long dec = 1796515200000L;   // 2026-12-05 UTC
        eq(HereGate.month(dec), "2026-12", "month");
        HereGate.usage(24999, "2026-12", 25000);
        eq(HereGate.usable(true, dec), true, "below limit -> HERE");
        HereGate.usage(25000, "2026-12", 25000);
        eq(HereGate.usable(true, dec), false, "limit reached -> OSM");
        eq(HereGate.why(true, dec).contains("Monatsgrenze"), true, "status names the monthly limit");
        eq(HereGate.usable(true, dec + 31L * 86400_000), true, "next month -> HERE again");
        HereGate.usage(-1, "", 25000);
        eq(HereGate.usable(true, dec), true, "no usage known -> no cap");
        System.out.println("HereGateTest OK (" + n + " checks)");
    }
}
