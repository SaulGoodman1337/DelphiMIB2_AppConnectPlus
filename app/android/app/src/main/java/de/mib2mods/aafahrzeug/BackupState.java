package de.mib2mods.aafahrzeug;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Zustand des fs0-Backups auf dem Radio (mods/bin/backup/backup.sh watch schreibt alle 5 s
 * /ramdisk/sdmods/aaapp/backup.state = Linkpfad "ram/aaapp/backup.state"):
 * <pre>
 *   lauf=ja|nein
 *   dump=&lt;ordner&gt;|keiner          letzter gepruefter Dump (ERGEBNIS.txt "FERTIG OK")
 *   status=&lt;erste Zeile mods/log/backup.status&gt;
 *   datei=backup/&lt;ordner&gt;/&lt;name&gt; &lt;byte&gt;   je Abbild-Teil (fs0*.000.., ffs.tar)
 * </pre>
 * Auftraege der App: ram/aaapp/backup.req mit "start", "start neu" oder "verify".
 * Reines Java, Hosttest hosttest/BackupStateTest.java.
 */
public final class BackupState {
    public final boolean running;
    /** Ordner des letzten gepruften Dumps unter backup/, null = keiner. */
    public final String dump;
    public final String status;
    /** Pfade auf der Karte (backup/&lt;ordner&gt;/&lt;name&gt;) mit Groesse in Byte. */
    public final List<String> files;
    public final Map<String, Long> sizes;

    private BackupState(boolean running, String dump, String status, List<String> files, Map<String, Long> sizes) {
        this.running = running; this.dump = dump; this.status = status;
        this.files = Collections.unmodifiableList(files); this.sizes = Collections.unmodifiableMap(sizes);
    }

    public static BackupState parse(String text) {
        boolean run = false; String dump = null, st = "";
        List<String> files = new ArrayList<>(); Map<String, Long> sizes = new HashMap<>();
        if (text != null) for (String raw : text.split("\\r?\\n")) {
            String l = raw.trim();
            int eq = l.indexOf('=');
            if (eq <= 0) continue;
            String k = l.substring(0, eq), v = l.substring(eq + 1).trim();
            switch (k) {
                case "lauf": run = v.equalsIgnoreCase("ja"); break;
                case "dump": dump = (v.isEmpty() || v.equalsIgnoreCase("keiner")) ? null : v; break;
                case "status": st = v; break;
                case "datei": {
                    String[] p = v.split("\\s+");
                    if (p.length < 1 || !safe(p[0])) break;
                    long n = -1;
                    if (p.length > 1) try { n = Long.parseLong(p[1]); } catch (NumberFormatException e) { n = -1; }
                    if (!files.contains(p[0])) files.add(p[0]);
                    sizes.put(p[0], n);
                    break;
                }
                default: break;
            }
        }
        return new BackupState(run, dump, st, files, sizes);
    }

    /** Nur Pfade unter backup/, ohne "..", ohne Leerzeichen, Linkprotokoll max. 120 Zeichen. */
    static boolean safe(String p) {
        return p.startsWith("backup/") && !p.contains("..") && !p.contains(" ") && p.length() <= 120;
    }

    /** Summe der Dateigroessen (nur bekannte), fuer Fortschritt und Platzbedarf. */
    public long totalBytes() {
        long t = 0;
        for (long n : sizes.values()) if (n > 0) t += n;
        return t;
    }

    /** Zusatzdateien des Dump-Ordners, die die App mitnimmt, falls vorhanden (Pruefsummen, Ergebnis). */
    public List<String> extras() {
        List<String> l = new ArrayList<>();
        if (dump == null) return l;
        for (String n : new String[] {"SHA256SUMS.txt", "info.txt", "ERGEBNIS.txt"}) l.add("backup/" + dump + "/" + n);
        return l;
    }

    /**
     * Erwartete SHA-256 je Dateiname aus SHA256SUMS.txt ("&lt;hex&gt;  &lt;name&gt;" bzw. "&lt;hex&gt; *&lt;name&gt;").
     */
    public static Map<String, String> sums(String text) {
        Map<String, String> m = new HashMap<>();
        if (text == null) return m;
        for (String l : text.split("\\r?\\n")) {
            String[] p = l.trim().split("\\s+", 2);
            if (p.length < 2 || !p[0].matches("[0-9a-fA-F]{64}")) continue;
            String n = p[1].trim();
            if (n.startsWith("*")) n = n.substring(1);
            int sl = n.lastIndexOf('/');
            if (sl >= 0) n = n.substring(sl + 1);
            m.put(n, p[0].toLowerCase(Locale.ROOT));
        }
        return m;
    }

    /** Kurztext fuer die Anzeige. */
    public String summary() {
        if (running) return "Backup läuft: " + (status.isEmpty() ? "…" : status);
        if (dump == null) return "Kein geprüfter fs0-Dump auf der Karte" + (status.isEmpty() ? "" : " (letzter Stand: " + status + ")");
        return "Dump vorhanden: backup/" + dump + " (" + files.size() + " Dateien, " + (totalBytes() / 1048576) + " MiB)";
    }
}
