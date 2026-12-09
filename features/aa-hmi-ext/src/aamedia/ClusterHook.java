package aamedia;

import de.vw.mib.bap.datatypes.BAPEntity;
import de.vw.mib.bap.functions.ArrayListener;
import de.vw.mib.bap.functions.BAPFunction;
import de.vw.mib.bap.functions.BAPFunctionController;
import de.vw.mib.bap.functions.MethodListener;
import de.vw.mib.bap.functions.Property;
import de.vw.mib.bap.functions.PropertyListener;
import de.vw.mib.bap.mqbab2.common.api.stages.BAPStage;
import de.vw.mib.bap.mqbab2.common.api.stages.BAPStageContext;
import de.vw.mib.bap.mqbab2.generated.audiosd.serializer.CurrentStationInfo_Status;

/**
 * Presentation-only filter for the cluster (BAP AudioSD, function 21
 * CurrentStationInfo). The OEM function stays the only producer: when it
 * decides on its own that the active audio source is Android Auto (audio
 * component 6, connection type 3) it sends primary="Android Auto" with
 * pi_Type 72. Only that exact status is rewritten to title/artist/album
 * (pi 72 title, si 73 artist, ti 74 album, the types the OEM uses for media).
 * Every other status (radio, USB, BT, CarPlay, no data) passes unchanged.
 *
 * Installed by replacing the stage's BAPStageContext (Function.setDelegate,
 * public) with this wrapper around the original AbstractBAPDataPool.
 */
public final class ClusterHook implements BAPStageContext {
    static final String OEM_AA_NAME = "Android Auto";
    static final int PI_TITLE = 72, SI_ARTIST = 73, TI_ALBUM = 74;

    private final BAPStageContext pool;
    private final BAPStage stage;
    private final Filter filter = new Filter();
    static volatile NowPlaying current;
    /** aacar: when set, these lines (max. 4) replace the audio text for every source. */
    public static volatile String[] override;
    public static volatile int overrideType = PI_TITLE;
    /** aanotif: phone notification popup (max. 4 lines), wins over override and the AA text, every source. */
    public static volatile String[] notify;
    static final int MAX_BYTES = 70;   /* BAPString(73) keeps 70 (host test) */

    ClusterHook(BAPStageContext pool, BAPStage stage) {
        this.pool = pool;
        this.stage = stage;
    }

    public void updateStages(BAPStage s, int[] ids, Object data) {
        pool.updateStages(s, ids, data);
    }

    public BAPEntity dequeueBAPEntity(BAPStage s, Class c) {
        return pool.dequeueBAPEntity(s, c);
    }

    public int getLogicalControlUnitID() {
        return pool.getLogicalControlUnitID();
    }

    public ArrayListener getArrayListener(BAPFunctionController fc) {
        return pool.getArrayListener(fc);
    }

    public MethodListener getMethodListener(BAPFunctionController fc) {
        return pool.getMethodListener(fc);
    }

    public PropertyListener getPropertyListener(BAPFunctionController fc) {
        PropertyListener l = pool.getPropertyListener(fc);
        if (fc != stage || l == null) return l;
        filter.target = l;
        return filter;
    }

    /** Vehicle-value page (aacar). Pure, host-tested. Returns true when changed. */
    static boolean overrideAll(CurrentStationInfo_Status s, String[] l, int type) {
        if (l == null || l.length == 0) return false;
        s.primaryInformation.setContent(fit(l[0]));
        s.pi_Type = type;
        s.pi_Id = 0;
        String b = l.length > 1 ? fit(l[1]) : "", c = l.length > 2 ? fit(l[2]) : "", d = l.length > 3 ? fit(l[3]) : "";
        s.secondaryInformation.setContent(b);
        s.si_Type = b.length() > 0 ? SI_ARTIST : 0;
        s.tertiaryInformation.setContent(c);
        s.ti_Type = c.length() > 0 ? TI_ALBUM : 0;
        s.quaternaryInformation.setContent(d);
        s.qi_Type = d.length() > 0 ? TI_ALBUM : 0;
        return true;
    }

    /** Cuts to MAX_BYTES of UTF-8 without splitting a character. */
    static String fit(String t) {
        if (t == null) return "";
        int bytes = 0;
        for (int i = 0; i < t.length(); i++) {
            char ch = t.charAt(i);
            int n = ch < 0x80 ? 1 : ch < 0x800 ? 2 : 3;
            if (bytes + n > MAX_BYTES) return t.substring(0, i);
            bytes += n;
        }
        return t;
    }

    /** Pure rewrite rule, host-tested. Returns true when changed. */
    static boolean rewrite(CurrentStationInfo_Status s, NowPlaying np) {
        if (np == null || !np.usable()) return false;
        if (s.pi_Type != PI_TITLE || !OEM_AA_NAME.equals(String.valueOf(s.primaryInformation))) return false;
        s.primaryInformation.setContent(np.title);
        s.pi_Type = PI_TITLE;
        s.pi_Id = 0;
        s.secondaryInformation.setContent(np.artist);
        s.si_Type = np.artist.length() > 0 ? SI_ARTIST : 0;
        s.tertiaryInformation.setContent(np.album);
        s.ti_Type = np.album.length() > 0 ? TI_ALBUM : 0;
        return true;
    }

    static final class Filter implements PropertyListener {
        PropertyListener target;

        public boolean statusProperty(BAPEntity e, Property p) {
            try {
                if (e instanceof CurrentStationInfo_Status) {
                    String[] n = notify, o = override;
                    if (n != null) overrideAll((CurrentStationInfo_Status) e, n, PI_TITLE);
                    else if (o != null) overrideAll((CurrentStationInfo_Status) e, o, overrideType);
                    else rewrite((CurrentStationInfo_Status) e, current);
                }
            } catch (Throwable t) {
                /* never break the OEM send path */
            }
            return target.statusProperty(e, p);
        }

        public boolean statusAckProperty(BAPEntity e, Property p) {
            return target.statusAckProperty(e, p);
        }

        public void requestError(int code, BAPFunction f) {
            target.requestError(code, f);
        }
    }
}
