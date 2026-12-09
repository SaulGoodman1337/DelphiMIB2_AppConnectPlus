package aacar;

/** Dynamic phone menu lists (@msg / @queue) with a fake source. */
public class MenuTest {
    static int checks;
    static int played = -1;

    static void check(boolean c, String what) {
        checks++;
        if (!c) throw new RuntimeException("FAILED: " + what);
    }

    static String name(Object o) {
        return ((PresetElement) o).name;
    }

    static String num(Object o) {
        return ((PresetElement) o).number;
    }

    public static void main(String[] a) {
        final String[][] msgs = { new String[0] };
        Menu.source = new Menu.Source() {
            public String[] messages() { return msgs[0]; }
            public String[] tracks() { return new String[] { "Song A - Band", "> Song B - Band", "Song {oil} C" }; }
            public String play(int idx) { played = idx; return "play " + idx; }
        };
        Config c = Config.parse("list1=Oel {oil} C|@msg Nachrichten|@queue|>2 Mehr\nlist2=Volt {volt}\n");
        Values v = new Values();
        Menu m = new Menu();
        Object[] l = m.build(c, v, 1000);
        check(l.length == 4 && name(l[1]).equals("Nachrichten >") && name(l[2]).equals("Playlist >"), "list1 labels: " + name(l[2]));
        check(Menu.target("@msg x") == Menu.DYN_MSG && Menu.target("@queue") == Menu.DYN_QUEUE && Menu.target("Oel") == -1, "targets");

        check(m.select(c, num(l[2]), 2000).startsWith("open list"), "open playlist");
        Object[] q = m.build(c, v, 2000);
        check(q.length == 4 && name(q[0]).equals(Menu.BACK) && name(q[2]).equals("> Song B - Band"), "playlist entries");
        check(name(q[3]).equals("Song {oil} C"), "no placeholders in dynamic lists");
        check(m.select(c, num(q[3]), 3000).equals("play 2") && played == 2, "select track -> play index");
        check(m.current() == Menu.DYN_QUEUE, "list stays open after play");
        check(m.select(c, num(q[0]), 3500).startsWith("back"), "back");
        check(m.current() == 0, "back to list1");

        l = m.build(c, v, 4000);
        check(m.select(c, num(l[1]), 4000).startsWith("open list"), "open empty messages");
        Object[] e = m.build(c, v, 4000);
        check(e.length == 2 && name(e[1]).equals(Menu.EMPTY_MSG), "empty hint");
        check(m.select(c, num(e[1]), 4100).equals("message"), "select message does nothing");
        msgs[0] = new String[] { "Anna: Hallo", "Bank: Auszug" };
        e = m.build(c, v, 4200);
        check(e.length == 3 && name(e[1]).equals("Anna: Hallo"), "messages shown");
        for (int i = 0; i < e.length; i++) check(Menu.isMarker(num(e[i])) && num(e[i]).indexOf('1') < 0, "markers not dialable");
        System.out.println("aacar dynamic menu test: " + checks + " checks ok");
    }
}
