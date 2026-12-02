package aamedia;

/**
 * Immutable snapshot of /ramdisk/sdmods/media/now.txt (written by
 * AndroidAuto RC20-Media). parse() returns null unless the file is complete
 * (first line seq=N, last line end=N).
 */
public final class NowPlaying {
    public final int seq, conn, state, pos, dur;
    public final String title, artist, album, app, cover;

    private NowPlaying(int seq, int conn, int state, int pos, int dur,
                       String title, String artist, String album, String app, String cover) {
        this.seq = seq; this.conn = conn; this.state = state; this.pos = pos; this.dur = dur;
        this.title = title; this.artist = artist; this.album = album; this.app = app; this.cover = cover;
    }

    /** True when there is a title worth showing for a connected phone. */
    public boolean usable() {
        return conn == 1 && title.length() > 0;
    }

    public boolean sameText(NowPlaying o) {
        return o != null && title.equals(o.title) && artist.equals(o.artist) && album.equals(o.album)
            && conn == o.conn;
    }

    public static NowPlaying parse(String text) {
        if (text == null) return null;
        int seq = -1, end = -2, conn = 0, state = 0, pos = 0, dur = 0;
        String title = "", artist = "", album = "", app = "", cover = "";
        int i = 0, n = text.length();
        boolean first = true;
        while (i < n) {
            int nl = text.indexOf('\n', i);
            if (nl < 0) return null;            /* last line must be complete */
            String line = text.substring(i, nl);
            i = nl + 1;
            int eq = line.indexOf('=');
            if (eq <= 0) return null;
            String k = line.substring(0, eq), v = line.substring(eq + 1);
            if (first) {
                if (!k.equals("seq")) return null;
                first = false;
            }
            if (k.equals("seq")) seq = num(v);
            else if (k.equals("end")) end = num(v);
            else if (k.equals("conn")) conn = num(v);
            else if (k.equals("state")) state = num(v);
            else if (k.equals("pos")) pos = num(v);
            else if (k.equals("dur")) dur = num(v);
            else if (k.equals("title")) title = v;
            else if (k.equals("artist")) artist = v;
            else if (k.equals("album")) album = v;
            else if (k.equals("app")) app = v;
            else if (k.equals("cover")) cover = v;
        }
        if (seq < 0 || seq != end) return null;
        return new NowPlaying(seq, conn, state, pos, dur, title, artist, album, app, cover);
    }

    static int num(String v) {
        int r = 0;
        if (v.length() == 0 || v.length() > 9) return -1;
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            if (c < '0' || c > '9') return -1;
            r = r * 10 + (c - '0');
        }
        return r;
    }
}
