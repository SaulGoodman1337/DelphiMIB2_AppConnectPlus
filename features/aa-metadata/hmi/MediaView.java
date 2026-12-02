package research.aa.metadata;

/** Host-testable presentation state; never writes OEM properties or changes source. */
public final class MediaView {
    public static final int UNKNOWN = -1, STOPPED = 0, PLAYING = 1, PAUSED = 2;
    private long epoch;
    private boolean connected, ownsDisplay, trackValid, playbackValid;
    private String title = "", artist = "", album = "", app = "";
    private int state = UNKNOWN;

    public static final class Snapshot {
        public final boolean trackValid, playbackValid;
        public final String title, artist, album, app;
        public final int state;
        private Snapshot(MediaView v) {
            trackValid = v.trackValid; playbackValid = v.playbackValid;
            title = v.title; artist = v.artist; album = v.album;
            app = v.app; state = v.state;
        }
    }

    private void clearTrack() { trackValid = false; title = artist = album = ""; }
    private void clearPlayback() { playbackValid = false; app = ""; state = UNKNOWN; }
    private boolean current(long session) { return connected && session == epoch; }
    public boolean begin(long session, boolean authorized) {
        if (!authorized || session <= epoch) return false;
        epoch = session; connected = true; ownsDisplay = false;
        clearTrack(); clearPlayback(); return true;
    }
    public void end(long session) {
        if (!current(session)) return;
        connected = ownsDisplay = false; clearTrack(); clearPlayback();
    }
    // Caller must supply the actual OEM display/source owner, not inferred audio focus.
    public void setDisplayOwner(long session, boolean active) {
        if (current(session)) ownsDisplay = active;
    }
    public void track(long session, int validFlag, String t, String a, String l) {
        if (!current(session)) return;
        if (validFlag != 1 || !safe(t) || !safe(a) || !safe(l)) { clearTrack(); return; }
        title = normalized(t); artist = normalized(a); album = normalized(l);
        trackValid = title.length() != 0 || artist.length() != 0 || album.length() != 0;
    }
    public void playback(long session, int validFlag, int status, String sourceApp) {
        if (!current(session)) return;
        if (validFlag != 1 || status < STOPPED || status > PAUSED || !safe(sourceApp)) {
            clearPlayback(); clearTrack(); return;
        }
        String next = normalized(sourceApp);
        if (playbackValid && !app.equals(next)) clearTrack();
        app = next; state = status; playbackValid = true;
    }
    public Snapshot snapshot() { return connected && ownsDisplay ? new Snapshot(this) : null; }
    private static String normalized(String s) { return s == null ? "" : s.trim(); }
    private static boolean safe(String s) {
        if (s == null) return true;
        if (s.length() > 4096) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < 32 || c == 127) return false;
            if (c >= 0xd800 && c <= 0xdbff) {
                if (++i == s.length()) return false;
                c = s.charAt(i); if (c < 0xdc00 || c > 0xdfff) return false;
            } else if (c >= 0xdc00 && c <= 0xdfff) return false;
        }
        return true;
    }
}
