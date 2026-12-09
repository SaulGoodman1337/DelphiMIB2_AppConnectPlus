package aanotif;

import aamedia.ClusterHookAccess;

/** Host test for the pure part of aanotif (file formats, popup layout). */
public class HostTest {
    static int checks;

    static void check(boolean c, String what) {
        checks++;
        if (!c) throw new RuntimeException("FAILED: " + what);
    }

    public static void main(String[] a) {
        Store.Notes n = Store.parseNotes("n 17\nWhatsApp\tAnna\tBin gleich da\nGmail\tBank\tKontoauszug\n");
        check(n != null && n.seq == 17 && n.age == 0 && n.size() == 2, "notes parse");
        Store.Notes ag = Store.parseNotes("n 18 345\nA\tB\tC\n");
        check(ag != null && ag.seq == 18 && ag.age == 345, "notes age");
        check(n.app[0].equals("WhatsApp") && n.title[0].equals("Anna") && n.text[0].equals("Bin gleich da"), "notes fields");
        check(Store.parseNotes("17\nx") == null && Store.parseNotes(null) == null && Store.parseNotes("n x\n") == null, "notes bad header");
        Store.Notes e = Store.parseNotes("n 3\n");
        check(e != null && e.size() == 0, "notes empty list");
        Store.Notes m = Store.parseNotes("n 4\r\nApp\tNur Titel\r\n\r\nApp2\r\n");
        check(m.size() == 2 && m.title[0].equals("Nur Titel") && m.text[0].equals("") && m.app[1].equals("App2") && m.title[1].equals(""), "notes CRLF/missing fields");

        Store.Queue q = Store.parseQueue("q 5 42\tSpotify\n41\tSong A\tBand A\n42\tSong B\tBand B\nxx\tkaputt\t-\n43\tSong C\t\n");
        check(q != null && q.seq == 5 && q.active == 42 && q.app.equals("Spotify"), "queue head");
        check(q.size() == 3 && q.id[2] == 43 && q.artist[2].equals("") && q.activeIndex() == 1, "queue rows (bad id skipped)");
        check(Store.parseQueue("q 6\n") != null && Store.parseQueue("q 6\n").active == -1, "queue without active id");
        check(Store.parseQueue("n 1\n") == null, "queue bad header");

        String[] p = Store.popup("WhatsApp", "Anna", "Bin gleich da", true, 0, 4);
        check(p.length == 2 && p[0].equals("WhatsApp: Anna") && p[1].equals("Bin gleich da"), "popup no wrap: " + p.length);
        String[] w = Store.popup("SMS", "", "Das ist ein langer Text der umgebrochen werden muss weil er lang ist", true, 20, 4);
        check(w[0].equals("SMS") && w.length == 4, "popup wrap lines " + w.length);
        for (int i = 1; i < w.length; i++) check(w[i].length() <= 20 && w[i].length() > 0, "wrap width line " + i + " '" + w[i] + "'");
        check(w[1].equals("Das ist ein langer"), "wrap at space '" + w[1] + "'");
        String[] x = Store.popup("App", "Anna", "kurz", false, 20, 3);
        check(x[0].equals("Anna") && x.length == 2, "popup app=0");
        String lng = "ääääääääääääääääääääääääääääääääääääääääääääääääääääää";
        check(Store.fit(lng).length() == 35, "fit utf-8 70 bytes");
        check(Store.track("Song", "Band", true).equals("> Song - Band") && Store.track("", "", false).equals("?"), "track text");
        check(Store.entry("WhatsApp", "Anna", "Hallo").equals("Anna: Hallo") && Store.entry("Gmail", "", "").equals("Gmail"), "entry text");
        check(ClusterHookAccess.ok(), "cluster hook notify wins");
        System.out.println("aanotif host test: " + checks + " checks ok");
    }
}
