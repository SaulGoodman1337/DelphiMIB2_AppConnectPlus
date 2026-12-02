package research.aa.metadata;
import org.dsi.ifc.androidauto2.TrackData;
import org.dsi.ifc.androidauto2.PlaybackInfo;

/** Compile-only boundary against original DSI types. No listener registration or OEM writes. */
public final class DsiAdapter {
    private final MediaView view;
    public DsiAdapter(MediaView view) { this.view = view; }
    public void updateNowPlayingData(long epoch, TrackData value, int validFlag) {
        if (value == null) view.track(epoch, 0, null, null, null);
        else view.track(epoch, validFlag, value.getTitle(), value.getArtist(), value.getAlbum());
    }
    public void updatePlaybackState(long epoch, PlaybackInfo value, int validFlag) {
        if (value == null) view.playback(epoch, 0, MediaView.UNKNOWN, null);
        else view.playback(epoch, validFlag, value.getStatus(), value.getPlaybackApp());
    }
}
