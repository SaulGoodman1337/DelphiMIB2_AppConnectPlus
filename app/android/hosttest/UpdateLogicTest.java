package de.mib2mods.aafahrzeug;

import de.mib2mods.aafahrzeug.update.UpdateLogic;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Hosttest der Update-Entscheidung (App beim Start, SD-Image beim Tunnel). */
public class UpdateLogicTest {
    static int n = 0;
    static void check(boolean ok, String what) {
        n++;
        if (!ok) throw new AssertionError("FAIL " + what);
    }
    static boolean eq(String a, String b) { return a == null ? b == null : a.equals(b); }

    public static void main(String[] a) {
        // App
        List<String> v = Arrays.asList("1.0.3", "1.0.36", "1.0.9");
        check(eq(UpdateLogic.newerApp(v, "1.0.31", ""), "1.0.36"), "app newer 1.0.36 > 1.0.31 (numerisch, nicht lexikalisch)");
        check(UpdateLogic.newerApp(v, "1.0.36", "") == null, "app gleich -> nichts");
        check(UpdateLogic.newerApp(v, "1.0.40", "") == null, "app installiert neuer -> nichts");
        check(UpdateLogic.newerApp(v, "1.0.31", "1.0.36") == null, "app uebersprungen");
        check(UpdateLogic.newerApp(Collections.<String>emptyList(), "1.0.1", "") == null, "app keine Releases");
        check(UpdateLogic.compareVersions("1.10.0", "1.9.9") > 0, "compare 1.10 > 1.9");
        // Kartentag
        String vt = "gesamttest 2026-12-06 RC59 ...\nRelease: sd-gesamttest-rc59-20261206\n";
        check(eq(UpdateLogic.cardTag(vt), "sd-gesamttest-rc59-20261206"), "cardTag aus Zeile 2");
        check(UpdateLogic.cardTag("gesamttest 2026-12-05 RC58 ohne Zeile\n") == null, "alte Karte ohne Release-Zeile");
        check(UpdateLogic.cardTag(null) == null, "keine VERSION.txt");
        // SD (neueste zuerst)
        List<String> sd = Arrays.asList("sd-gesamttest-rc60-20261207", "sd-gesamttest-rc59-20261206", "sd-gesamttest-rc58-20261205");
        check(UpdateLogic.newerSd(sd, "sd-gesamttest-rc60-20261207", "") == null, "sd aktuell");
        check(eq(UpdateLogic.newerSd(sd, "sd-gesamttest-rc58-20261205", ""), "sd-gesamttest-rc60-20261207"), "sd aelter in Liste");
        check(eq(UpdateLogic.newerSd(sd, null, ""), "sd-gesamttest-rc60-20261207"), "sd unbekannt -> anbieten");
        check(UpdateLogic.newerSd(sd, null, "sd-gesamttest-rc60-20261207") == null, "sd unbekannt aber uebersprungen");
        check(UpdateLogic.newerSd(sd, "sd-gesamttest-rc59-20261206", "sd-gesamttest-rc60-20261207") == null, "sd uebersprungen");
        check(UpdateLogic.newerSd(sd, "sd-test-rc61-20261208", "") == null, "Karte neuer, nicht in Liste (Test-Kanal aus) -> kein Downgrade");
        check(eq(UpdateLogic.newerSd(sd, "sd-alt-20261101", ""), "sd-gesamttest-rc60-20261207"), "Karte nicht in Liste, aelteres Datum");
        check(UpdateLogic.newerSd(sd, "eigenbau", "") == null, "Karte ohne Datum, nicht in Liste -> nichts");
        check(UpdateLogic.newerSd(Collections.<String>emptyList(), null, "") == null, "keine sd-Releases");
        System.out.println("UpdateLogicTest: " + n + " ok");
    }
}
