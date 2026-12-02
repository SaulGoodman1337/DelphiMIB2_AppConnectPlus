package research.aa.metadata;

public final class MediaViewTest {
    private static void check(boolean value) { if (!value) throw new AssertionError(); }
    public static void main(String[] args) {
        MediaView v = new MediaView();
        check(!v.begin(1, false)); check(v.snapshot() == null);
        check(v.begin(1, true)); v.track(1, 1, "  Titel  ", "\u00c4rtist", null);
        check(v.snapshot() == null); v.setDisplayOwner(1, true);
        check(v.snapshot().trackValid && v.snapshot().title.equals("Titel"));
        check(v.snapshot().artist.equals("\u00c4rtist") && v.snapshot().album.equals(""));
        v.playback(1, 1, MediaView.PLAYING, "App");
        check(v.snapshot().playbackValid && v.snapshot().state == MediaView.PLAYING);
        v.setDisplayOwner(1, false); check(v.snapshot() == null);
        v.setDisplayOwner(1, true); check(v.snapshot().trackValid);
        v.playback(1, 1, MediaView.PAUSED, "Other"); check(!v.snapshot().trackValid);
        v.track(1, 1, "New", "Artist", "Album");
        v.track(1, 0, "Invalid", "", ""); check(!v.snapshot().trackValid);
        v.track(1, 1, "bad\u0000", "", ""); check(!v.snapshot().trackValid);
        v.track(1, 1, "\ud800", "", ""); check(!v.snapshot().trackValid);
        v.track(1, 1, "\ud83c\udfb5", "", ""); check(v.snapshot().trackValid);
        v.playback(1, 1, 99, "Other"); check(!v.snapshot().playbackValid && !v.snapshot().trackValid);
        v.end(1); check(v.snapshot() == null); check(v.begin(2, true));
        v.setDisplayOwner(2, true); v.track(1, 1, "stale", "", ""); v.end(1);
        check(v.snapshot() != null && !v.snapshot().trackValid);
        v.track(2, 1, "Fresh", "", ""); check(v.snapshot().title.equals("Fresh"));
        System.out.println("MediaView: all checks passed");
    }
}
