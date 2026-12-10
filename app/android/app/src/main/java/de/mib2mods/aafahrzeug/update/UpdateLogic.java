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
    /** Paketnummer: neues Schema sd-<n>-<datum> bzw. dongle-<n>-<datum> (ab 09.12.), altes sd-<name>-rc<n>-<datum>.
     *  dongle-ml-* (Test-Kernel) passt absichtlich nicht. */
    private static final Pattern NUM_NEW = Pattern.compile("^(?:sd|dongle)-(\\d+)-\\d{8}$");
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

    /**
     * Reihenfolge der SD-Tags, neueste zuerst (09.12.2026): Die GitHub-API liefert Releases nach
     * created_at, und das ist der Commit-Zeitpunkt des Tags, nicht der Bauzeitpunkt. Deshalb stand
     * SD-68 vor SD-70, und newerSd() (erwartet "neueste zuerst") bot das aeltere Paket an.
     * Ordnung: Datum im Tag absteigend, dann Paketnummer absteigend, dann Tag-Text.
     * @return <0 wenn a vor b stehen soll (a neuer)
     */
    public static int compareSdNewestFirst(String a, String b) {
        String da = tagDate(a), db = tagDate(b);
        if (da != null && db != null && !da.equals(db)) return db.compareTo(da);
        if (da != null && db == null) return -1;
        if (da == null && db != null) return 1;
        int na = tagNumber(a), nb = tagNumber(b);
        if (na != nb) return nb - na;
        return String.valueOf(b).compareTo(String.valueOf(a));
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

    // ---------------------------------------------------------------------------------
    // Update-Kanal stabil/dev (Daniel, 09.12.2026). Gilt fuer App (app-v*) und SD (sd-*).
    // Ein neuer Bau erscheint als "Kanal: dev" (GitHub-Vorabversion). Erst auf Daniels
    // Anweisung setzt der Workflow release-kanal.yml dasselbe Release auf "Kanal: stabil".
    // Kanal "stabil" zeigt nur stabile Releases, Kanal "dev" zeigt alles (stabil + dev),
    // damit der Dev-Kanal nie hinter einem stabilen Stand zurueckbleibt.
    // ---------------------------------------------------------------------------------

    public static final String STABIL = "stabil";
    public static final String DEV = "dev";
    private static final Pattern KANAL = Pattern.compile("(?im)^\\s*Kanal:\\s*(\\S+)");

    /**
     * Kanal eines Releases aus der Zeile "Kanal: ..." im Release-Text; ohne Zeile entscheidet
     * das GitHub-Flag prerelease. "test" (alte SD-Releases bis SD-68) zaehlt als dev.
     */
    public static String channel(String body, boolean prerelease) {
        Matcher m = KANAL.matcher(body == null ? "" : body);
        if (m.find()) {
            String k = m.group(1).toLowerCase(java.util.Locale.ROOT);
            if (k.startsWith("stab")) return STABIL;   // stabil, stable
            return DEV;                                 // dev, test, beta, ...
        }
        return prerelease ? DEV : STABIL;
    }

    /** Gewaehlter Kanal aus den Einstellungen, alles Unbekannte = stabil. */
    public static String normSelected(String sel) {
        return DEV.equalsIgnoreCase(sel == null ? "" : sel.trim()) ? DEV : STABIL;
    }

    /** Ist ein Release mit Kanal relChannel im gewaehlten Kanal sichtbar? */
    public static boolean visible(String relChannel, String selected) {
        return DEV.equals(normSelected(selected)) || STABIL.equals(relChannel);
    }

    /**
     * Rueckwechsel dev -> stabil fuer die App. Android installiert eine kleinere versionCode
     * nicht ueber eine groessere (PackageInstaller lehnt Downgrades ohne Systemrecht ab), also
     * braucht der Rueckweg eine Neuinstallation. Liefert die neueste stabile Version, wenn die
     * installierte Version ein Dev-Bau und neuer als jede stabile ist, sonst null.
     * Ist eine stabile Version gleich oder neuer, regelt das der normale Weg (newerApp).
     * @param stable       stabile Versionen (beliebige Reihenfolge)
     * @param installedDev true, wenn die installierte Version als dev-Release gefuehrt wird
     *                     oder gar nicht unter den Releases steht (Pruefbau)
     */
    public static String appBackToStable(List<String> stable, String installed, boolean installedDev) {
        if (!installedDev || stable == null || stable.isEmpty()) return null;
        String best = null;
        for (String v : stable) if (best == null || compareVersions(v, best) > 0) best = v;
        return compareVersions(best, installed) < 0 ? best : null;
    }

    /**
     * SD-Kanal (ab 09.12.2026, Daniel): Ein stabiles SD-Paket ist ein EIGENER Bau (build-sd
     * kanal=stabil, ohne Logger und Testdinge, eigene Paketnummer), nicht das markierte Dev-Paket.
     * Darum zeigt jeder SD-Kanal nur seine eigenen Pakete: Dev nur Dev (mit Loggern),
     * Stabil nur Stabil. Anders als bei der App (gleiche APK, Dev zeigt alles).
     */
    public static boolean visibleSd(String relChannel, String selected) {
        return normSelected(selected).equals(relChannel);
    }

    /**
     * Kanalwechsel fuer die Karte (beide Richtungen). Steckt auf der Karte ein Paket des anderen
     * Kanals, wird das neueste Paket des gewaehlten Kanals angeboten, auch wenn seine Nummer
     * kleiner ist. SD-Pakete lassen sich frei "abwaerts" uebertragen (delphi.sh v3 tauscht die
     * Eintraege, der vorige Stand liegt in aaflash/old).
     * @param tags          sd-Tags des gewaehlten Kanals, neueste zuerst
     * @param cardOtherChan true, wenn der Kartentag als Release des anderen Kanals gefuehrt wird
     */
    public static String sdChannelSwitch(List<String> tags, String card, boolean cardOtherChan, String skipped) {
        if (!cardOtherChan || card == null || tags == null || tags.isEmpty()) return null;
        String t = tags.get(0);
        if (t.equals(card) || t.equals(skipped)) return null;
        return t;
    }

    /** true, wenn Version v im Bereich (from, to] liegt (fuer den Sammel-Changelog). */
    public static boolean appInRange(String v, String from, String to) {
        return compareVersions(v, from) > 0 && compareVersions(v, to) <= 0;
    }

    /**
     * true, wenn sd-Tag t neuer als die Karte und hoechstens das angebotene Paket ist
     * (Paketnummer, sonst Datum). Karte unbekannt: nur das angebotene Paket selbst.
     */
    public static boolean sdInRange(String t, String card, String to) {
        if (t.equals(to)) return true;
        int nt = tagNumber(t), nto = tagNumber(to), nc = tagNumber(card);
        if (nt < 0 || nto < 0 || nc < 0) return false;
        return nt > nc && nt <= nto;
    }
    private static final Pattern DONGLE_IMAGE = Pattern.compile("\"image\"\\s*:\\s*\"([^\"]*)\"");

    /**
     * Installiertes Dongle-Release aus der Antwort von GET /version (aa-proxy-rs-Patch 0008 ab Dongle-2):
     * Feld "image" = erste Zeile von /etc/image-version, "<tag> <kanal> <commit>". Liefert den Tag
     * (dongle-<n>-<datum>) oder null (Feld fehlt / null bei Dongle-1, kein dongle-Tag).
     */
    public static String dongleImageTag(String versionBody) {
        if (versionBody == null) return null;
        Matcher m = DONGLE_IMAGE.matcher(versionBody);
        if (!m.find()) return null;
        String t = m.group(1).trim().split("\\s+")[0];
        if (isDongleMl(t)) return t;
        return t.startsWith("dongle-") && tagNumber(t) >= 0 ? t : null;
    }

    /**
     * Test-Kernel-Variante des Dongles (Mainline-Linux statt BSP 4.19, build-dongle-mainline.yml, 10.12.2026):
     * Release dongle-ml-<n>-<datum>[-rt], Pruefbau dongle-ml-pruefbau-<lauf>[-rt]. Nie ein normales Dongle-Update.
     */
    private static final Pattern DONGLE_ML = Pattern.compile("^dongle-ml-(\\d+)-\\d{8}(-rt)?$");
    private static final Pattern DONGLE_ML_ANY = Pattern.compile("^dongle-ml-(?:\\d+-\\d{8}|pruefbau-\\d+)(?:-rt)?$");

    public static boolean isDongleMl(String tag) {
        return tag != null && DONGLE_ML_ANY.matcher(tag).matches();
    }

    /** Nummer eines dongle-ml-Releases (dongle-ml-3-20261211-rt -> 3), sonst -1 (auch Pruefbau). */
    public static int dongleMlNumber(String tag) {
        if (tag == null) return -1;
        Matcher m = DONGLE_ML.matcher(tag);
        if (!m.matches()) return -1;
        try { return Integer.parseInt(m.group(1)); } catch (NumberFormatException e) { return -1; }
    }

    /** Anzeigename eines Dongle-Tags: "Dongle-4", "Test-Kernel ML-1", "Test-Kernel ML-2 (RT)", sonst der Tag. */
    public static String dongleLabel(String tag) {
        if (tag == null || tag.isEmpty()) return "";
        if (isDongleMl(tag)) {
            int n = dongleMlNumber(tag);
            String rt = tag.endsWith("-rt") ? " (RT)" : "";
            return n >= 0 ? "Test-Kernel ML-" + n + rt : "Test-Kernel Prüfbau" + rt;
        }
        int n = tagNumber(tag);
        return n >= 0 && tag.startsWith("dongle-") ? "Dongle-" + n : tag;
    }
}
