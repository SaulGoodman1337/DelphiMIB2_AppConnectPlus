package aanotif;

/**
 * Pure part of aanotif (host-tested): parses the two files AppConnect+ writes
 * into the radio's RAM over the tunnel / WLAN link and builds the MFA texts.
 *
 * /ramdisk/sdmods/aaapp/notif.txt (Wunsch 1, phone notifications):
 *   line 1  "n <seq> [<age s>]"            seq grows with every new notification, age = seconds
 *                                          since the newest one was posted (app clock)
 *   line 2+ "<app>\t<title>\t<text>"       newest first, at most MAX_MSG lines
 * /ramdisk/sdmods/aaapp/queue.txt (Wunsch 2, playlist of the playing media app):
 *   line 1  "q <seq> <active queue id>\t<app>"
 *   line 2+ "<queue id>\t<title>\t<artist>" in queue order, at most MAX_QUEUE lines
 * Tabs and line breaks inside the texts are removed by the app. Files are
 * written with one write of the whole text; a torn read (no header) is ignored.
 *
 * Selection back to the app: /ramdisk/sdmods/aaapp/play.txt "<ms> <queue id>"
 * (Component.play), the app polls it while the link is up and deletes it.
 *
 * J9 Foundation 1.1: no StringBuilder (no string '+'), no regex, no autoboxing.
 */
public final class Store {
    static final int MAX_MSG = 10, MAX_QUEUE = 20;
    /** BAPString of the audio page keeps 70 bytes (aamedia.ClusterHook.MAX_BYTES). */
    static final int LINE_BYTES = 70;

    /** Parsed notif.txt. */
    static final class Notes {
        long seq = -1, age = 0;
        String[] app = new String[0], title = new String[0], text = new String[0];

        int size() {
            return app.length;
        }
    }

    /** Parsed queue.txt. */
    static final class Queue {
        long seq = -1, active = -1;
        String app = "";
        long[] id = new long[0];
        String[] title = new String[0], artist = new String[0];

        int size() {
            return id.length;
        }

        int activeIndex() {
            for (int i = 0; i < id.length; i++) if (id[i] == active) return i;
            return -1;
        }
    }

    private Store() {
    }

    static Notes parseNotes(String t) {
        if (t == null || !t.startsWith("n ")) return null;
        String[] l = lines(t, MAX_MSG + 1);
        Notes n = new Notes();
        String head = l[0].substring(2).trim();
        int sp = head.indexOf(' ');
        n.seq = num(sp < 0 ? head : head.substring(0, sp), -1);
        n.age = sp < 0 ? 0 : num(head.substring(sp + 1).trim(), 0);
        if (n.seq < 0) return null;
        int c = l.length - 1;
        String[] a = new String[c], b = new String[c], x = new String[c];
        int m = 0;
        for (int i = 1; i < l.length; i++) {
            String[] f = fields(l[i], 3);
            if (f[0].length() == 0 && f[1].length() == 0 && f[2].length() == 0) continue;
            a[m] = f[0];
            b[m] = f[1];
            x[m] = f[2];
            m++;
        }
        n.app = cut(a, m);
        n.title = cut(b, m);
        n.text = cut(x, m);
        return n;
    }

    static Queue parseQueue(String t) {
        if (t == null || !t.startsWith("q ")) return null;
        String[] l = lines(t, MAX_QUEUE + 1);
        Queue q = new Queue();
        String[] h = fields(l[0].substring(2), 2);
        String head = h[0].trim();
        int sp = head.indexOf(' ');
        q.seq = num(sp < 0 ? head : head.substring(0, sp), -1);
        q.active = sp < 0 ? -1 : num(head.substring(sp + 1).trim(), -1);
        q.app = h[1];
        if (q.seq < 0) return null;
        int c = l.length - 1, m = 0;
        long[] id = new long[c];
        String[] a = new String[c], b = new String[c];
        for (int i = 1; i < l.length; i++) {
            String[] f = fields(l[i], 3);
            long v = num(f[0], -1);
            if (v < 0) continue;
            id[m] = v;
            a[m] = f[1];
            b[m] = f[2];
            m++;
        }
        q.id = new long[m];
        System.arraycopy(id, 0, q.id, 0, m);
        q.title = cut(a, m);
        q.artist = cut(b, m);
        return q;
    }

    /**
     * Popup on the MFA audio page: line 1 = sender (title, else app), the text
     * word-wrapped over the remaining lines with at most width characters
     * (0 = no wrap: whole text in line 2, the cluster cuts it). Each line is
     * kept within LINE_BYTES of UTF-8. lines = 2..4.
     */
    static String[] popup(String app, String title, String text, boolean showApp, int width, int lines) {
        if (lines < 2) lines = 2;
        if (lines > 4) lines = 4;
        String head = title != null && title.length() > 0 ? title : app;
        if (showApp && app != null && app.length() > 0 && title != null && title.length() > 0 && !app.equals(title)) head = c(app, ": ", title);
        String[] out = new String[lines];
        out[0] = fit(head);
        String rest = text == null ? "" : text.trim();
        for (int i = 1; i < lines; i++) {
            if (rest.length() == 0) {
                out[i] = "";
                continue;
            }
            if (width <= 0 || i == lines - 1 && rest.length() <= width) {
                out[i] = fit(rest);
                rest = width <= 0 ? "" : rest.substring(out[i].length()).trim();
                continue;
            }
            int cut = wrap(rest, width);
            out[i] = fit(rest.substring(0, cut).trim());
            rest = rest.substring(Math.min(rest.length(), Math.max(out[i].length(), cut))).trim();
        }
        int n = lines;
        while (n > 1 && out[n - 1].length() == 0) n--;
        String[] r = new String[n];
        System.arraycopy(out, 0, r, 0, n);
        return r;
    }

    /** End index of the first line of s with at most width characters, at a space if possible. */
    static int wrap(String s, int width) {
        if (s.length() <= width) return s.length();
        int sp = s.lastIndexOf(' ', width);
        return sp > width / 2 ? sp : width;
    }

    /** One entry of the "Nachrichten" list in the cluster phone menu. */
    static String entry(String app, String title, String text) {
        String who = title != null && title.length() > 0 ? title : app;
        if (text == null || text.length() == 0) return fit(who);
        return fit(c(who, ": ", text));
    }

    /** One entry of the "Playlist" list; the playing title gets a "> " in front. */
    static String track(String title, String artist, boolean playing) {
        String t = title == null || title.length() == 0 ? "?" : title;
        if (artist != null && artist.length() > 0) t = c(t, " - ", artist);
        return fit(playing ? c("> ", t, "") : t);
    }

    /** Cuts to LINE_BYTES of UTF-8 without splitting a character. */
    static String fit(String t) {
        if (t == null) return "";
        int bytes = 0;
        for (int i = 0; i < t.length(); i++) {
            char ch = t.charAt(i);
            int n = ch < 0x80 ? 1 : ch < 0x800 ? 2 : 3;
            if (bytes + n > LINE_BYTES) return t.substring(0, i);
            bytes += n;
        }
        return t;
    }

    /** Up to max lines without '\r'; never empty (first line may be ""). */
    static String[] lines(String t, int max) {
        String[] tmp = new String[max];
        int n = 0, p = 0;
        while (p <= t.length() && n < max) {
            int e = t.indexOf('\n', p);
            if (e < 0) e = t.length();
            String l = t.substring(p, e);
            if (l.length() > 0 && l.charAt(l.length() - 1) == '\r') l = l.substring(0, l.length() - 1);
            if (l.length() > 0 || n == 0) tmp[n++] = l;
            p = e + 1;
        }
        if (n == 0) return new String[] { "" };
        String[] r = new String[n];
        System.arraycopy(tmp, 0, r, 0, n);
        return r;
    }

    /** Exactly n tab-separated fields (missing ones ""), the last one takes the rest. */
    static String[] fields(String l, int n) {
        String[] r = new String[n];
        int p = 0;
        for (int i = 0; i < n; i++) {
            if (p > l.length()) {
                r[i] = "";
                continue;
            }
            int e = i == n - 1 ? -1 : l.indexOf('\t', p);
            if (e < 0) e = l.length();
            r[i] = l.substring(p, e).trim();
            p = e + 1;
        }
        return r;
    }

    static long num(String s, long def) {
        try {
            return s == null || s.length() == 0 ? def : Long.parseLong(s.trim());
        } catch (Throwable e) {
            return def;
        }
    }

    static String[] cut(String[] a, int m) {
        String[] r = new String[m];
        System.arraycopy(a, 0, r, 0, m);
        return r;
    }

    static String c(String a, String b, String d) {
        StringBuffer s = new StringBuffer(a);
        s.append(b);
        s.append(d);
        return s.toString();
    }
}
