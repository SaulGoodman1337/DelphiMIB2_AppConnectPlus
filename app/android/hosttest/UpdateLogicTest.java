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
        // Schema SD-<n> (07.12.2026): Paketnummer statt AA-Variante, alte rc-Tags zaehlen weiter
        check(UpdateLogic.tagNumber("sd-64-20261207") == 64 && UpdateLogic.tagNumber("sd-gesamttest-rc63-20261206") == 63 && UpdateLogic.tagNumber("app-v1.0.3") == -1, "tagNumber");
        check(UpdateLogic.tagNumber("dongle-3-20261210") == 3 && UpdateLogic.compareSdNewestFirst("dongle-2-20261209", "dongle-10-20261209") > 0, "tagNumber dongle");
        check("dongle-2-20261209".equals(UpdateLogic.dongleImageTag("{\"version\":\"0.9.1\",\"image\":\"dongle-2-20261209 dev 1a2b3c4\"}"))
            && UpdateLogic.dongleImageTag("{\"version\":\"0.9.1\",\"image\":null}") == null
            && UpdateLogic.dongleImageTag("0.9.1") == null && UpdateLogic.dongleImageTag("{\"image\":\"x y\"}") == null, "dongleImageTag");
        // Test-Kernel dongle-ml-* (10.12.2026): eigene Erkennung, keine normale Dongle-Nummer
        check(UpdateLogic.isDongleMl("dongle-ml-1-20261210") && UpdateLogic.isDongleMl("dongle-ml-2-20261211-rt")
            && UpdateLogic.isDongleMl("dongle-ml-pruefbau-7") && UpdateLogic.isDongleMl("dongle-ml-pruefbau-8-rt")
            && !UpdateLogic.isDongleMl("dongle-4-20261210") && !UpdateLogic.isDongleMl("dongle-ml-x"), "isDongleMl");
        check(UpdateLogic.tagNumber("dongle-ml-1-20261210") == -1 && UpdateLogic.dongleMlNumber("dongle-ml-3-20261211-rt") == 3
            && UpdateLogic.dongleMlNumber("dongle-ml-pruefbau-7") == -1, "dongle-ml Nummern");
        check("dongle-ml-1-20261210".equals(UpdateLogic.dongleImageTag("{\"image\":\"dongle-ml-1-20261210 dev 5c7450e\"}"))
            && "dongle-ml-pruefbau-7-rt".equals(UpdateLogic.dongleImageTag("{\"image\":\"dongle-ml-pruefbau-7-rt dev 5c7450e\"}")), "dongleImageTag ml");
        check(eq(UpdateLogic.dongleLabel("dongle-4-20261210"), "Dongle-4") && eq(UpdateLogic.dongleLabel("dongle-ml-1-20261210"), "Test-Kernel ML-1")
            && eq(UpdateLogic.dongleLabel("dongle-ml-2-20261211-rt"), "Test-Kernel ML-2 (RT)")
            && eq(UpdateLogic.dongleLabel("dongle-ml-pruefbau-7"), "Test-Kernel Pr\u00fcfbau"), "dongleLabel");
        List<String> sd2 = Arrays.asList("sd-65-20261207", "sd-64-20261207", "sd-gesamttest-rc63-20261206");
        check(eq(UpdateLogic.newerSd(sd2, "sd-gesamttest-rc63-20261206", ""), "sd-65-20261207"), "alter rc-Tag -> neues SD-Paket");
        check(eq(UpdateLogic.newerSd(Arrays.asList("sd-65-20261207"), "sd-64-20261207", ""), "sd-65-20261207"), "gleicher Tag, hoehere Paketnummer");
        check(UpdateLogic.newerSd(Arrays.asList("sd-65-20261207"), "sd-66-20261207", "") == null, "Karte hat hoehere Paketnummer -> kein Downgrade");
        String v64 = "Paketstand SD-64 vom 07.12.2026 (Kanal test), AA-Standardvariante RC58-AA7C\nPaket: SD-64\nAA-Variante: RC58-AA7C\nRelease: sd-64-20261207\nInhalt: ...\n";
        check(eq(UpdateLogic.cardLabel(v64, null), "Paketstand SD-64 \u00b7 AA-Variante RC58-AA7C"), "cardLabel neu: " + UpdateLogic.cardLabel(v64, null));
        check(eq(UpdateLogic.cardLabel(v64, "RC57-AA7B\n"), "Paketstand SD-64 \u00b7 AA-Variante RC57-AA7B (laeuft)"), "cardLabel laufende Variante");
        String v63 = "gesamttest 2026-12-05 RC58-AA7C (Telefon-Fix)\nRelease: sd-gesamttest-rc63-20261206\n";
        check(eq(UpdateLogic.cardLabel(v63, "RC58-AA7C"), "Paketstand SD-63 \u00b7 AA-Variante RC58-AA7C (laeuft)"), "cardLabel alte Karte rc63");
        check(eq(UpdateLogic.cardLabel("nur Text\nzweite", null), "nur Text"), "cardLabel ohne Felder: erste Zeile");
        check(eq(UpdateLogic.cardLabel(null, null), "keine VERSION.txt"), "cardLabel ohne Datei");
        check(UpdateLogic.newerSd(sd, "eigenbau", "") == null, "Karte ohne Datum, nicht in Liste -> nichts");
        check(UpdateLogic.newerSd(Collections.<String>emptyList(), null, "") == null, "keine sd-Releases");
        // Kanal stabil/dev (09.12.2026)
        check(UpdateLogic.channel("Kanal: stabil\nPaket: SD-70", false).equals("stabil"), "Kanal-Zeile stabil");
        check(UpdateLogic.channel("Kanal: test\n", false).equals("dev"), "alte SD-Releases Kanal test = dev");
        check(UpdateLogic.channel("Kanal: dev\n", false).equals("dev"), "Kanal dev");
        check(UpdateLogic.channel("AppConnect+ 1.0.41", false).equals("stabil"), "alte app-v ohne Zeile, kein prerelease = stabil");
        check(UpdateLogic.channel("", true).equals("dev"), "ohne Zeile, prerelease = dev");
        check(UpdateLogic.channel("Kanal: stabil", true).equals("stabil"), "Zeile gewinnt vor Flag");
        check(UpdateLogic.visible("stabil", "stabil") && !UpdateLogic.visible("dev", "stabil"), "stabil zeigt nur stabil");
        check(UpdateLogic.visible("stabil", "dev") && UpdateLogic.visible("dev", "dev"), "dev zeigt alles");
        check(UpdateLogic.normSelected("quatsch").equals("stabil"), "unbekannter Kanal = stabil");
        // Rueckwechsel App
        List<String> st = Arrays.asList("1.0.41", "1.0.40");
        check(eq(UpdateLogic.appBackToStable(st, "1.0.44", true), "1.0.41"), "dev 1.0.44 -> stabil 1.0.41 (Neuinstallation)");
        check(UpdateLogic.appBackToStable(st, "1.0.44", false) == null, "installiert stabil -> kein Rueckwechsel");
        check(UpdateLogic.appBackToStable(st, "1.0.41", true) == null, "gleich -> nichts");
        check(UpdateLogic.appBackToStable(Arrays.asList("1.0.45"), "1.0.44", true) == null, "stabil neuer -> normales Update");
        check(UpdateLogic.appBackToStable(Collections.<String>emptyList(), "1.0.44", true) == null, "keine stabile Version");
        // Rueckwechsel SD
        List<String> sst = Arrays.asList("sd-66-20261208", "sd-64-20261207");
        check(eq(UpdateLogic.sdChannelSwitch(sst, "sd-69-20261209", true, ""), "sd-66-20261208"), "Karte dev SD-69 -> stabil SD-66");
        check(UpdateLogic.sdChannelSwitch(sst, "sd-69-20261209", false, "") == null, "Karte im selben Kanal -> nichts");
        check(UpdateLogic.sdChannelSwitch(sst, "sd-69-20261209", true, "sd-66-20261208") == null, "uebersprungen");
        check(UpdateLogic.sdChannelSwitch(sst, null, true, "") == null, "Karte unbekannt");
        check(eq(UpdateLogic.sdChannelSwitch(Arrays.asList("sd-72-20261209"), "sd-75-20261210", true, ""), "sd-72-20261209"),
            "Karte stabil SD-75 (eigener Stabil-Bau) -> Kanal dev bietet SD-72 an");
        check(UpdateLogic.visibleSd("dev", "dev") && !UpdateLogic.visibleSd("stabil", "dev"), "SD dev zeigt nur dev");
        check(UpdateLogic.visibleSd("stabil", "stabil") && !UpdateLogic.visibleSd("dev", "stabil"), "SD stabil zeigt nur stabil");
        // Bereich fuer den Sammel-Changelog
        check(UpdateLogic.appInRange("1.0.43", "1.0.41", "1.0.44") && !UpdateLogic.appInRange("1.0.41", "1.0.41", "1.0.44")
            && !UpdateLogic.appInRange("1.0.45", "1.0.41", "1.0.44"), "appInRange (from, to]");
        check(UpdateLogic.sdInRange("sd-68-20261209", "sd-66-20261208", "sd-69-20261209") && !UpdateLogic.sdInRange("sd-66-20261208", "sd-66-20261208", "sd-69-20261209"),
            "sdInRange nach Nummer");
        check(UpdateLogic.sdInRange("sd-69-20261209", null, "sd-69-20261209") && !UpdateLogic.sdInRange("sd-68-20261209", null, "sd-69-20261209"),
            "sdInRange Karte unbekannt = nur Ziel");
        // Sortierung neueste zuerst (API lieferte sd-68 vor sd-70, 09.12.2026)
        List<String> api = new java.util.ArrayList<String>(Arrays.asList("sd-68-20261209", "sd-gesamttest-rc63-20261206", "sd-70-20261209", "sd-66-20261208", "sd-69-20261209"));
        Collections.sort(api, new java.util.Comparator<String>() { public int compare(String a, String b) { return UpdateLogic.compareSdNewestFirst(a, b); } });
        check(api.equals(Arrays.asList("sd-70-20261209", "sd-69-20261209", "sd-68-20261209", "sd-66-20261208", "sd-gesamttest-rc63-20261206")), "SD-Sortierung " + api);
        check(eq(UpdateLogic.newerSd(api, "sd-70-20261209", ""), null), "sortiert: Karte SD-70 = neueste -> kein Angebot");
        System.out.println("UpdateLogicTest: " + n + " ok");
    }
}
