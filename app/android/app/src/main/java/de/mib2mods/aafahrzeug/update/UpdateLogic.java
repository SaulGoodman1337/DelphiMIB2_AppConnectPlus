package de.mib2mods.aafahrzeug.update;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reine Entscheidungslogik der automatischen Update-Pruefung (ohne Android,
 * daher im Hosttest pruefbar, hosttest/UpdateLogicTest.java).
 *
 * App: neuester Tag app-v<version> gegen BuildConfig.VERSION_NAME.
 * SD-Image: build-sd.yml schreibt in VERSION.txt der Karte eine Zeile
 * "Release: <tag>". Die Liste der sd-Releases kommt von der GitHub-API in der
 * Reihenfolge neueste zuerst (nach Kanal-Schalter gefiltert).
 */
public final class UpdateLogic {
    private UpdateLogic() {}

    private static final Pattern RELEASE = Pattern.compile("(?im)^\\s*Release:\\s*(\\S+)");
    private static final Pattern DATE = Pattern.compile("(\\d{8})$");
    private static final Pattern PAKET = Pattern.compile("(?im)^\\s*Paket:\\s*(.+?)\\s*$");
    private static final Pattern AA_VAR = Pattern.compile("(?im)^\\s*AA-Variante:\\s*(\\S+)");
    /** Paketnummer: neues Schema sd-<n>-<datum>, altes sd-<name>-rc<n>-<datum>. */
    private static final Pattern NUM_NEW = Pattern.compile("^sd-(\\d+)-\\d{8}$");
    private static final Pattern NUM_OLD = Pattern.compile("^sd-.*-rc(\\d+)-\\d{8}$");

    /** Vergleicht "1.2.3" mit "1.10.0" numerisch; &gt;0 wenn a neuer ist. */
    public static int compareVersions(String a, String b) {
        String[] x = a.split("[.\\-]"), y = b.split("[.\\-]");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int d = num(x, i) - num(y, i);
            if (d != 0) return d;
        }
        return 0;
    }

    private static int num(String[] p, int i) {
        if (i >= p.length) return 0;
        try { return Integer.parseInt(p[i].trim()); } catch (NumberFormatException e) { return 0; }
    }

    /** Neueste App-Version, falls neuer als installiert und nicht uebersprungen, sonst null. */
    public static String newerApp(List<String> versions, String installed, String skipped) {
        String best = null;
        for (String v : versions) if (best == null || compareVersions(v, best) > 0) best = v;
        if (best == null || compareVersions(best, installed) <= 0) return null;
        if (best.equals(skipped)) return null;
        return best;
    }

    /** Release-Tag aus VERSION.txt der Karte, null bei alten Karten ohne Zeile "Release:". */
    public static String cardTag(String versionTxt) {
        if (versionTxt == null) return null;
        Matcher m = RELEASE.matcher(versionTxt);
        return m.find() ? m.group(1) : null;
    }

    /** Paketnummer aus einem sd-Tag (sd-64-20261207 -> 64, sd-gesamttest-rc63-20261206 -> 63), sonst -1. */
    public static int tagNumber(String tag) {
        if (tag == null) return -1;
        Matcher m = NUM_NEW.matcher(tag);
        if (!m.find()) { m = NUM_OLD.matcher(tag); if (!m.find()) return -1; }
        try { return Integer.parseInt(m.group(1)); } catch (NumberFormatException e) { return -1; }
    }

    /**
     * Kartenstand fuer die Anzeige: Paketstand (SD-n) und AA-Variante getrennt beschriftet,
     * damit die AA-Binaervariante (RC58-AA7C) nicht als Paketversion erscheint (07.12.2026).
     * @param running laufende AA-Variante (ram/AndroidAuto.variant), null wenn unbekannt
     */
    public static String cardLabel(String versionTxt, String running) {
        if (versionTxt == null || versionTxt.trim().isEmpty()) return "keine VERSION.txt";
        String paket = null, aa = null;
        Matcher m = PAKET.matcher(versionTxt);
        if (m.find()) paket = m.group(1);
        if (paket == null) {
            int n = tagNumber(cardTag(versionTxt));
            if (n >= 0) paket = "SD-" + n;
        }
        m = AA_VAR.matcher(versionTxt);
        if (m.find()) aa = m.group(1);
        if (running != null && !running.trim().isEmpty()) aa = running.trim() + " (laeuft)";
        if (paket == null && aa == null) return versionTxt.trim().split("\\R", 2)[0];
        StringBuilder b = new StringBuilder("Paketstand ").append(paket == null ? "unbekannt" : paket);
        if (aa != null) b.append(" \u00b7 AA-Variante ").append(aa);
        return b.toString();
    }

    /** Datum yyyyMMdd am Ende eines Tags (sd-gesamttest-rc59-20261206), sonst null. */
    static String tagDate(String tag) {
        if (tag == null) return null;
        Matcher m = DATE.matcher(tag);
        return m.find() ? m.group(1) : null;
    }

    /**
     * Neuerer SD-Release-Tag fuer die Karte oder null.
     * @param sdTags sd-Tags neueste zuerst, schon nach Kanal gefiltert
     * @param card   Tag auf der Karte (null = Stand unbekannt, alte Karte)
     */
    public static String newerSd(List<String> sdTags, String card, String skipped) {
        if (sdTags == null || sdTags.isEmpty()) return null;
        String newest = sdTags.get(0);
        if (newest.equals(card) || newest.equals(skipped)) return null;
        if (card == null) return newest;                 // unbekannter Stand: einmal anbieten
        int idx = sdTags.indexOf(card);
        if (idx > 0) return newest;                      // Karte steht in der Liste weiter hinten
        // Karte nicht in der Liste (anderer Kanal, geloescht, eigener Bau): Paketnummer, sonst Datum
        int nn = tagNumber(newest), nc = tagNumber(card);
        if (nn >= 0 && nc >= 0) return nn > nc ? newest : null;
        String dn = tagDate(newest), dc = tagDate(card);
        if (dn != null && dc != null && dn.compareTo(dc) > 0) return newest;
        return null;
    }
}
