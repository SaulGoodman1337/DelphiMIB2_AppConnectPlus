package aamedia;

import de.vw.mib.bap.datatypes.BAPEntity;
import de.vw.mib.bap.functions.BAPFunction;
import de.vw.mib.bap.functions.Property;
import de.vw.mib.bap.functions.PropertyListener;
import de.vw.mib.bap.mqbab2.generated.audiosd.serializer.CurrentStationInfo_Status;

/** Host test against the real OEM CurrentStationInfo_Status class. */
public class HostTest {
    static int checks;

    static void check(boolean c, String what) {
        checks++;
        if (!c) throw new RuntimeException("FAILED: " + what);
    }

    static String now(int seq, int conn, String title, String artist, String album) {
        return "seq=" + seq + "\nconn=" + conn + "\nstate=2\npos=1\ndur=200\nshuffle=0\nrepeat=0\nrepeat_one=0\nrating=0\n"
            + "title=" + title + "\nartist=" + artist + "\nalbum=" + album + "\nplaylist=\napp=Spotify\n"
            + "cover=cover1\ncoverlen=10\ncovergen=1\nend=" + seq + "\n";
    }

    static CurrentStationInfo_Status aa() {
        CurrentStationInfo_Status s = new CurrentStationInfo_Status();
        s.primaryInformation.setContent("Android Auto");
        s.pi_Type = 72;
        s.secondaryInformation.setContent("");
        s.tertiaryInformation.setContent("");
        return s;
    }

    public static void main(String[] a) {
        NowPlaying np = NowPlaying.parse(now(5, 1, "Für Elise", "Beethoven", "Klavier"));
        check(np != null && np.usable() && np.title.equals("Für Elise") && np.app.equals("Spotify") && np.cover.equals("cover1"), "parse");
        check(NowPlaying.parse(now(5, 1, "x", "y", "z").replace("end=5", "end=4")) == null, "seq/end mismatch");
        check(NowPlaying.parse("seq=1\nconn=1\ntitle=a") == null, "truncated");
        check(NowPlaying.parse("") == null && NowPlaying.parse(null) == null, "empty");
        check(!NowPlaying.parse(now(6, 0, "", "", "")).usable(), "disconnected not usable");
        check(!NowPlaying.parse(now(6, 1, "", "a", "b")).usable(), "no title not usable");

        CurrentStationInfo_Status s = aa();
        check(ClusterHook.rewrite(s, np), "rewrite AA");
        check(String.valueOf(s.primaryInformation).equals("Für Elise") && s.pi_Type == 72, "title " + s.primaryInformation);
        check(String.valueOf(s.secondaryInformation).equals("Beethoven") && s.si_Type == 73, "artist");
        check(String.valueOf(s.tertiaryInformation).equals("Klavier") && s.ti_Type == 74, "album");

        CurrentStationInfo_Status radio = new CurrentStationInfo_Status();
        radio.primaryInformation.setContent("SWR3");
        radio.pi_Type = 1;
        check(!ClusterHook.rewrite(radio, np) && String.valueOf(radio.primaryInformation).equals("SWR3"), "radio untouched");
        CurrentStationInfo_Status cp = aa();
        cp.primaryInformation.setContent("Apple CarPlay");
        check(!ClusterHook.rewrite(cp, np), "CarPlay untouched");
        CurrentStationInfo_Status usb = aa();
        usb.primaryInformation.setContent("Track 1");
        check(!ClusterHook.rewrite(usb, np), "USB title untouched");
        CurrentStationInfo_Status s2 = aa();
        check(!ClusterHook.rewrite(s2, NowPlaying.parse(now(7, 0, "", "", ""))), "no data -> OEM text");
        check(String.valueOf(s2.primaryInformation).equals("Android Auto"), "OEM text kept");
        check(!ClusterHook.rewrite(aa(), null), "null snapshot");
        CurrentStationInfo_Status s3 = aa();
        ClusterHook.rewrite(s3, NowPlaying.parse(now(8, 1, "Nur Titel", "", "")));
        check(s3.si_Type == 0 && s3.ti_Type == 0, "empty artist/album types 0");
        CurrentStationInfo_Status s4 = aa();
        StringBuffer longt = new StringBuffer();
        for (int i = 0; i < 300; i++) longt.append('x');
        ClusterHook.rewrite(s4, NowPlaying.parse(now(9, 1, longt.toString(), "a", "b")));
        check(String.valueOf(s4.primaryInformation).length() <= 300, "long title handled by BAPString limit: " + String.valueOf(s4.primaryInformation).length());

        final BAPEntity[] got = new BAPEntity[1];
        ClusterHook.Filter f = new ClusterHook.Filter();
        f.target = new PropertyListener() {
            public boolean statusProperty(BAPEntity e, Property p) { got[0] = e; return true; }
            public boolean statusAckProperty(BAPEntity e, Property p) { return true; }
            public void requestError(int c, BAPFunction fn) { }
        };
        ClusterHook.current = np;
        CurrentStationInfo_Status s5 = aa();
        check(f.statusProperty(s5, null) && got[0] == s5 && String.valueOf(s5.primaryInformation).equals("Für Elise"), "filter path");
        ClusterHook.current = null;
        CurrentStationInfo_Status s6 = aa();
        f.statusProperty(s6, null);
        check(String.valueOf(s6.primaryInformation).equals("Android Auto"), "filter passthrough");
        System.out.println("aa-hmi-ext host test: " + checks + " checks passed, BAPString max=" + String.valueOf(s4.primaryInformation).length());
    }
}
