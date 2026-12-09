package aaradio;

import org.dsi.ifc.radio.Station;

/** Host test: list format, MHz strings, request parsing, held-back tune/preset. */
public final class HostTest {
    static int n;
    static void eq(String what, Object a, Object b) {
        if (!a.equals(b)) throw new AssertionError(what + ": " + a + " != " + b);
        n++;
    }
    static Integer I(int v) { return new Integer(v); }
    static String str(int[] a) { StringBuffer s = new StringBuffer(); for (int i = 0; i < a.length; i++) { if (i > 0) s.append(','); s.append(a[i]); } return s.toString(); }
    public static void main(String[] x) {
        eq("mhz", Component.mhz(98400), "98.4");
        eq("mhz2", Component.mhz(101000), "101");
        eq("mhz3", Component.mhz(87550), "87.55");
        Station a = new Station(), b = new Station(), c = new Station(), d = new Station();
        a.frequency = 98400; a.name = "SWR3    ";
        b.frequency = 101300000L; b.name = "Bayern\n3";
        c.frequency = 1440; c.name = "AM";
        d.frequency = 50; d.name = "bad";
        eq("list", Component.format(new Station[] { a, null, b, c, d }), "98400 SWR3\n101300 Bayern 3\n1440 AM\n");
        eq("list null", Component.format(null), "");
        eq("presets null", Component.formatPresets(null), "");
        eq("count", I(Component.count("1 a\n2 b\n")), I(2));
        eq("int", I(Component.toInt("98400")), I(98400));
        eq("int bad", I(Component.toInt("98x")), I(-1));
        eq("band fm", I(Component.band(98400)), I(1));
        eq("band am", I(Component.band(1440)), I(0));
        eq("band lw", I(Component.band(153)), I(0));
        eq("band none", I(Component.band(50000)), I(-1));
        eq("khz hz", I(Component.khz(98400000L)), I(98400));
        /* on the host there is no HMI: context/waveband unknown -> not ready,
           tune is held back and released on timeout without throwing */
        eq("ready", Boolean.valueOf(Component.tunerReady(1)), Boolean.FALSE);
        Component k = new Component();
        k.request("1 tune 98400");
        eq("held", I(k.pendingKhz()), I(98400));
        k.pending(System.currentTimeMillis());
        eq("still held", I(k.pendingKhz()), I(98400));
        k.pending(System.currentTimeMillis() + Component.WAIT_MS + 1);
        eq("released", I(k.pendingKhz()), I(0));
        k.request("2 source 1");
        eq("source no tune", I(k.pendingKhz()), I(0));
        k.request("3 tune 1440");
        eq("AM held", I(k.pendingKhz()), I(1440));
        k.pending(System.currentTimeMillis() + Component.WAIT_MS + 1);
        k.request("4 tune 50000");
        eq("bad ignored", I(k.pendingKhz()), I(0));
        k.request("5 fav 98400");
        eq("fav held", I(k.favKhz()), I(98400));
        k.favPending(System.currentTimeMillis() + Component.FAV_WAIT_MS + 1);
        eq("fav timeout", I(k.favKhz()), I(0));
        k.request("6 fav 98400");
        k.request("7 unfav 98400");
        eq("unfav cancels", I(k.favKhz()), I(0));
        Component m = new Component();
        m.request("1 mute 0");
        eq("play without station: no tune", I(m.pendingKhz()), I(0));
        m.request("2 tune 104700");
        m.pending(System.currentTimeMillis() + Component.WAIT_MS + 1);
        m.request("3 mute 1");
        eq("pause: nothing", I(m.pendingKhz()), I(0));
        m.request("4 mute 0");
        eq("play retunes last station", I(m.pendingKhz()), I(104700));
        Component q = new Component();
        q.request("1 play 98400");
        eq("play tunes the station AA shows", I(q.pendingKhz()), I(98400));
        q.request("2 pause 98400");
        eq("pause drops a held tune", I(q.pendingKhz()), I(0));
        q.request("3 play 0");
        eq("play 0 -> last station", I(q.pendingKhz()), I(98400));
        eq("state on host: not playing", Component.stateLine().substring(0, 2), "0 ");
        eq("aa not visible on host", Boolean.valueOf(Component.aaVisible()), Boolean.FALSE);
        Component.refocusUntil = 1;
        Component.refocus(System.currentTimeMillis());
        eq("refocus gives up without tuner", new Long(Component.refocusUntil), new Long(0));
        ViewGuard.check();   /* no HMI on the host: must not throw */
        final int[] views = new int[1];
        ViewGuard g = new ViewGuard(new de.vw.mib.asl.framework.api.entertainmentmanager.EntertainmentContext() {
            public int contextId() { return 1; }
            public boolean preActivate(int a, boolean b) { return true; }
            public int answer(int a) { return a; }
            public int skipSources(int a) { return a; }
            public int targetId() { return 7; }
            public boolean isDeactivateOnSubcontextSwitch() { return false; }
            public void changeView() { views[0]++; }
            public void setDatapoolValue(int v) { }
        });
        ViewGuard.suppressUntil = 0;
        g.changeView();
        eq("guard passes view change without request", I(views[0]), I(1));
        ViewGuard.arm();
        g.changeView();
        eq("guard skips the view change of our request", I(views[0]), I(1));
        g.changeView();
        eq("v3.5: second view change inside the window skipped too", I(views[0]), I(1));
        ViewGuard.suppressUntil = System.currentTimeMillis() - 1;
        g.changeView();
        eq("after the window tile/key pass again", I(views[0]), I(2));
        eq("guard delegates", I(g.targetId()), I(7));
        /* v3.7: AA start reclaim */
        long t = 1000000;
        Component r = new Component();
        eq("tuner plays", I(r.step(t, false, 1, 1, 0)), I(-1));
        eq("AA video up, ctx still 1", I(r.step(t + 1500, false, 1, 1, t + 1500)), I(-1));
        eq("ctx 1->8 at AA start -> FM back", I(r.step(t + 1700, true, 8, -1, t + 1500)), I(1));
        eq("only once per session", I(r.step(t + 2000, true, 1, 1, t + 1500)), I(-1));
        eq("second flip same session kept", I(r.step(t + 2500, true, 8, -1, t + 1500)), I(-1));
        Component r2 = new Component();
        r2.step(t, false, 1, 0, 0);
        eq("flip before video edge waits", I(r2.step(t + 200, false, 8, -1, 0)), I(-1));
        eq("video edge 1 s later -> AM back", I(r2.step(t + 1200, true, 8, -1, t + 1200)), I(0));
        Component r3 = new Component();
        r3.step(t, false, 1, 1, 0);
        r3.step(t + 100, true, 1, 1, t + 100);
        eq("flip 30 s after session start = user choice", I(r3.step(t + 30000, true, 8, -1, t + 100)), I(-1));
        Component r4 = new Component();
        r4.request("1 pause 98400");
        r4.step(t, false, 1, 1, 0);
        eq("last AA action pause -> kept", I(r4.step(t + 500, true, 8, -1, t + 400)), I(-1));
        Component r5 = new Component();
        r5.step(t, false, 2, -1, 0);
        eq("tuner not playing -> nothing", I(r5.step(t + 500, true, 8, -1, t + 400)), I(-1));
        Component r6 = new Component();
        r6.step(t, false, 1, 1, 0);
        r6.step(t + 100, false, 8, -1, 0);
        eq("flip without session, window over", I(r6.step(t + 100 + Component.RECLAIM_WINDOW_MS + 1, true, 8, -1, t + 100 + Component.RECLAIM_WINDOW_MS + 1)), I(-1));
        /* v4: app page Radio */
        eq("move 0->2", str(App.moveOrder(5, 0, 2)), "1,2,0,3,4");
        eq("move 3->1", str(App.moveOrder(5, 3, 1)), "0,3,1,2,4");
        eq("move same", str(App.moveOrder(3, 1, 1)), "0,1,2");
        eq("move last->first", str(App.moveOrder(4, 3, 0)), "3,0,1,2");
        String[] sp = App.split("pname 1 3 Radio  Regenbogen 2", 4);
        eq("split verb", sp[0], "pname"); eq("split idx", sp[2], "3"); eq("split name", sp[3], "Radio  Regenbogen 2");
        eq("split short", App.split("tune 98400", 4)[1], "98400");
        eq("split short rest", App.split("tune 98400", 4)[2], "");
        eq("mhz text", App.mhzText(98400), "98,4 MHz");
        eq("am text", App.mhzText(1440), "1440 kHz");
        eq("get", App.command("get"), "OK");
        eq("not running", App.command("tune 98400").startsWith("ERR aaradio laeuft nicht"), Boolean.TRUE);
        Component.running = true;
        eq("bad freq", App.command("tune 50000").startsWith("ERR keine"), Boolean.TRUE);
        eq("bad band", App.command("pdel 3 0").startsWith("ERR Band"), Boolean.TRUE);
        eq("no presets on host", App.command("pset 1 0 98400"), "ERR Speicherliste nicht verfuegbar");
        eq("unknown", App.command("foo"), "ERR unbekannt: rad foo");
        String snap = App.snapshot();
        eq("snapshot ok", snap.startsWith("rad.ok=1\nrad.play=0\n"), Boolean.TRUE);
        eq("snapshot list count", snap.indexOf("rad.ln=0\n") > 0, Boolean.TRUE);
        System.out.println("aaradio host test: " + n + " checks ok");
    }
}
