package aaradio;

import aahmi.Log;
import de.vw.mib.asl.internal.radio.RadioData;
import de.vw.mib.asl.internal.radio.amfm.common.AmFmStation;
import de.vw.mib.asl.internal.radio.amfm.lists.AmFmStationListAM;
import de.vw.mib.asl.internal.radio.amfm.lists.AmFmStationListFM;
import de.vw.mib.asl.internal.radio.amfm.presets.AmFmPreset;
import de.vw.mib.asl.internal.radio.amfm.presets.AmFmPresetApi;
import de.vw.mib.genericevents.EventGeneric;
import java.io.File;
import java.lang.reflect.Method;
import org.dsi.ifc.radio.Station;

/**
 * aaradio v4: radio page "Radio" of the phone app AppConnect+ (Daniel 09.12.2026 "Radio Tab:
 * Favoriten bearbeiten, Senderliste, Sender aendern, Slider fuer Frequenz").
 *
 * Transport like aasound/aasetup: the app writes "rad <cmd>" into /ramdisk/sdmods/aaapp/cmd.txt
 * (AA tunnel or WLAN direct), aaapp v7 calls {@link #command(String)} and returns the answer in
 * res.txt. While the app asked within the last 30 s, the aaradio thread writes
 * /ramdisk/sdmods/aaapp/radio.txt (rad.* keys) every second (on change, at least every 5 s).
 *
 * Every write is READ BACK before the answer (Daniel 09.12. 23:07 "Anzeige wenn ein Wert erfolgreich
 * geschrieben wurde"): "OK <text>" = the radio shows the wanted state again, "OK? <text>" = sent, but
 * the radio did not show it within {@link #VERIFY_MS}, "ERR <text>" = not sent / refused.
 *
 * Commands:
 *   get                         keep radio.txt fresh (no change)
 *   tune <kHz>                  VW tuner to that frequency (FM 87500..108000, AM 144..30000); same
 *                               path as the AA radio app (aaradio.request: source switch, direct
 *                               selectStation, view guard), check: tuner active and station == kHz
 *   play / pause                tuner on (last station) / source back to Android Auto
 *   fav <kHz> [name]            store the station on the first free preset of its band
 *   pset <band> <idx> <kHz>     store the station on preset idx (band 1 FM, 0 AM)
 *   pdel <band> <idx>           delete preset idx (OEM event ASL_RADIO_DELETE_PRESET)
 *   pname <band> <idx> <name>   rename preset idx (AmFmPreset.setName(name, true) by reflection)
 *   pmove <band> <from> <to>    move a preset, the ones between shift by one (reorder)
 *
 * MIBHMI findings behind pset/pname/pmove (RE repo docs/radio-hmi/vw-radio-favoriten.md):
 * AmFmPresetApi.storeFmStationOnPreset(idx, station, true, true) / storeAmStationOnPreset(idx,
 * station, true) store ANY AmFmStation on ANY preset of that band (model.setStation(wb, idx, ..) ->
 * AmFmPreset.setStation -> updateDsi, updatePresetOnChange (GUI), AmFmPresetApi.toPersistence(wb)),
 * not only the current station like the OEM event 1073743071. AmFmPreset.setName(String, boolean) is
 * package-private; with true it updates DSI + GUI and persists. The OEM only renames through "fix
 * station name" (StateAmFmActive -> AmFmPresetApi.changeName = frozen RDS PS name); RDS syncName only
 * fills presets whose name is empty, so an own name stays until the preset is overwritten or the OEM
 * "fix name" is used on that station.
 */
public final class App {
    static final String DIR = "/ramdisk/sdmods/aaapp";
    static final String FILE = "radio.txt";
    static final long VERIFY_MS = 4000, POLL_MS = 30000;
    static final int MAX_LIST = 80;

    static volatile long lastPoll;
    static volatile String queued;      /* request line for the aaradio thread ("app<n> tune 98400") */
    static int seq;
    private static String last;
    private static long lastWrite;

    /** Called by aaapp for every "rad" command. */
    public static String command(String args) {
        lastPoll = System.currentTimeMillis();
        String[] a = split(args, 4);
        String verb = a[0];
        if (verb.equals("get")) return "OK";
        if (!Component.running) return "ERR aaradio laeuft nicht (Schalter HMI_OFF_aaradio.Component?)";
        try {
            if (verb.equals("tune")) return tune(Component.toInt(a[1]));
            if (verb.equals("play")) return play(true);
            if (verb.equals("pause")) return play(false);
            if (verb.equals("fav")) return fav(Component.toInt(a[1]));
            if (verb.equals("pset")) return pset(Component.toInt(a[1]), Component.toInt(a[2]), Component.toInt(a[3]));
            if (verb.equals("pdel")) return pdel(Component.toInt(a[1]), Component.toInt(a[2]));
            if (verb.equals("pname")) return pname(Component.toInt(a[1]), Component.toInt(a[2]), a[3]);
            if (verb.equals("pmove")) return pmove(Component.toInt(a[1]), Component.toInt(a[2]), Component.toInt(a[3]));
        } catch (Throwable e) {
            Log.w("aaradio app", e);
            return c("ERR ", String.valueOf(e), "");
        }
        return c("ERR unbekannt: rad ", args, "");
    }

    /* ---------- commands ---------- */

    static String tune(int k) {
        if (Component.band(k) < 0) return c("ERR keine UKW/MW-Frequenz: ", String.valueOf(k), "");
        queue("tune", k);
        long end = System.currentTimeMillis() + VERIFY_MS;
        while (System.currentTimeMillis() < end) {
            sleep(200);
            if (Component.tunerReady(Component.band(k)) && Component.currentKhz() == k) return c("OK Sender ", mhzText(k), " eingestellt");
        }
        return c("OK? gesendet, Radio meldet ", mhzText(Component.currentKhz()), Component.context() == Component.CTX_TUNER ? "" : " (Quelle nicht Radio)");
    }

    static String play(boolean on) {
        queue(on ? "play" : "pause", on ? 0 : Component.currentKhz());
        long end = System.currentTimeMillis() + VERIFY_MS;
        while (System.currentTimeMillis() < end) {
            sleep(200);
            if (playing() == on) return on ? "OK Radio spielt" : "OK Radio pausiert (Quelle Android Auto)";
        }
        return on ? "OK? gesendet, Radio ist noch nicht die Quelle" : "OK? gesendet, Radio ist noch die Quelle";
    }

    static String fav(int k) {
        int wb = Component.band(k);
        if (wb < 0) return c("ERR keine UKW/MW-Frequenz: ", String.valueOf(k), "");
        AmFmPreset[] p = Component.presets(wb);
        if (p == null) return "ERR Speicherliste nicht verfuegbar";
        int had = find(p, k);
        if (had >= 0) return c("OK schon auf Speicherplatz ", String.valueOf(had + 1), "");
        int idx = Component.freePreset(p);
        if (idx < 0) return "ERR alle Speicherplaetze belegt";
        return pset(wb, idx, k);
    }

    static String pset(int wb, int idx, int k) {
        String bad = check(wb, idx);
        if (bad != null) return bad;
        if (Component.band(k) != wb) return c("ERR Frequenz passt nicht zum Band: ", String.valueOf(k), "");
        AmFmStation st = station(k);
        store(wb, idx, st);
        return verifyPreset(wb, idx, k, null, c("Speicherplatz ", String.valueOf(idx + 1), c(" = ", mhzText(k), "")));
    }

    static String pdel(int wb, int idx) throws Exception {
        String bad = check(wb, idx);
        if (bad != null) return bad;
        EventGeneric ev = Component.event(AmFmPresetApi.getTarget().getTargetId(), Component.EV_DELETE_PRESET);
        ev.setInt(0, wb);
        ev.setInt(1, idx);
        Component.send(ev);
        log("pdel", wb, idx, 0);
        return verifyPreset(wb, idx, 0, null, c("Speicherplatz ", String.valueOf(idx + 1), " geloescht"));
    }

    static String pname(int wb, int idx, String name) throws Exception {
        String bad = check(wb, idx);
        if (bad != null) return bad;
        String n = Component.clean(name);
        if (n.length() == 0) return "ERR leerer Name";
        AmFmPreset p = preset(wb, idx);
        if (p == null || p.isEmpty()) return "ERR Speicherplatz ist leer";
        Method m = AmFmPreset.class.getDeclaredMethod("setName", new Class[] { String.class, Boolean.TYPE });
        m.setAccessible(true);
        m.invoke(p, new Object[] { n, Boolean.TRUE });
        Log.i(c("aaradio app: pname ", String.valueOf(idx), c(" ", n, "")));
        return verifyPreset(wb, idx, -1, n, c("Speicherplatz ", String.valueOf(idx + 1), c(" heisst ", n, "")));
    }

    /** Reorder: the preset at from goes to to, the ones in between move by one. Only changed slots are written. */
    static String pmove(int wb, int from, int to) throws Exception {
        String bad = check(wb, from);
        if (bad == null) bad = check(wb, to);
        if (bad != null) return bad;
        AmFmPreset[] p = Component.presets(wb);
        if (p == null) return "ERR Speicherliste nicht verfuegbar";
        int n = p.length;
        AmFmStation[] old = new AmFmStation[n];
        int[] oldK = new int[n];
        for (int i = 0; i < n; i++) {
            AmFmPreset x = preset(wb, i);
            if (x != null && !x.isEmpty() && x.getPresetStation() != null) {
                old[i] = new AmFmStation(x.getPresetStation());
                oldK[i] = Component.khz(x.getFrequency());
            }
        }
        int[] order = moveOrder(n, from, to);
        int[] want = new int[n];
        for (int i = 0; i < n; i++) want[i] = oldK[order[i]];
        int writes = 0;
        for (int i = 0; i < n; i++) {
            if (want[i] == oldK[i] && order[i] == i) continue;
            AmFmStation s = old[order[i]];
            if (s == null) {
                EventGeneric ev = Component.event(AmFmPresetApi.getTarget().getTargetId(), Component.EV_DELETE_PRESET);
                ev.setInt(0, wb);
                ev.setInt(1, i);
                Component.send(ev);
            } else {
                store(wb, i, new AmFmStation(s));
            }
            writes++;
        }
        log("pmove", wb, from, to);
        long end = System.currentTimeMillis() + VERIFY_MS;
        for (;;) {
            boolean ok = true;
            for (int i = 0; i < n && ok; i++) {
                AmFmPreset x = preset(wb, i);
                int k = x == null || x.isEmpty() ? 0 : Component.khz(x.getFrequency());
                if (k != want[i]) ok = false;
            }
            if (ok) return c("OK Speicherplatz ", String.valueOf(from + 1), c(" nach ", String.valueOf(to + 1), c(" verschoben (", String.valueOf(writes), " Plaetze neu)")));
            if (System.currentTimeMillis() >= end) return "OK? gesendet, Reihenfolge im Radio noch nicht bestaetigt";
            sleep(200);
        }
    }

    /** Index mapping of a move (host-tested): new slot i gets old slot order[i]. */
    static int[] moveOrder(int n, int from, int to) {
        int[] o = new int[n];
        int k = 0;
        for (int i = 0; i < n; i++) {
            if (i == to) o[i] = from;
            else {
                if (k == from) k++;
                o[i] = k++;
            }
        }
        return o;
    }

    /* ---------- helpers ---------- */

    static void queue(String verb, int v) {
        StringBuffer s = new StringBuffer("app");
        s.append(++seq);
        s.append(' ');
        s.append(verb);
        s.append(' ');
        s.append(v);
        queued = s.toString();
    }

    static boolean playing() {
        int wb = Component.waveband();
        return Component.context() == Component.CTX_TUNER && (wb == Component.WB_FM || wb == Component.WB_AM);
    }

    static String check(int wb, int idx) {
        if (wb != Component.WB_FM && wb != Component.WB_AM) return "ERR Band muss 1 (UKW) oder 0 (MW) sein";
        AmFmPreset[] p = Component.presets(wb);
        if (p == null) return "ERR Speicherliste nicht verfuegbar";
        if (idx < 0 || idx >= p.length) return c("ERR Speicherplatz ausserhalb 1..", String.valueOf(p.length), "");
        return null;
    }

    static AmFmPreset preset(int wb, int idx) {
        try {
            return AmFmPresetApi.getPresetByIndex(wb, idx);
        } catch (Throwable e) {
            AmFmPreset[] p = Component.presets(wb);
            for (int i = 0; p != null && i < p.length; i++) if (p[i] != null && p[i].getIndex() == idx) return p[i];
            return null;
        }
    }

    static int find(AmFmPreset[] p, int k) {
        for (int i = 0; p != null && i < p.length; i++)
            if (p[i] != null && !p[i].isEmpty() && Component.khz(p[i].getFrequency()) == k) return p[i].getIndex();
        return -1;
    }

    /** Station object for a frequency: the entry of the VW station list (name, PI) if there is one, else bare. */
    static AmFmStation station(int k) {
        Station[] l = Component.band(k) == Component.WB_FM ? AmFmStationListFM.currentFmStationList : AmFmStationListAM.currentAmStationList;
        for (int i = 0; l != null && i < l.length; i++) {
            if (l[i] != null && Component.khz(l[i].frequency) == k) {
                try {
                    return new AmFmStation(l[i]);
                } catch (Throwable e) {
                    break;
                }
            }
        }
        AmFmStation s = new AmFmStation((long) k);
        s.setServiceId(0);
        return s;
    }

    static void store(int wb, int idx, AmFmStation st) {
        if (wb == Component.WB_FM) AmFmPresetApi.storeFmStationOnPreset(idx, st, true, true);
        else AmFmPresetApi.storeAmStationOnPreset(idx, st, true);
        log("pset", wb, idx, Component.khz(st.getFrequency()));
    }

    /** Wait until preset idx shows kHz k (0 = empty, -1 = any) and name n (null = any). */
    static String verifyPreset(int wb, int idx, int k, String n, String what) {
        long end = System.currentTimeMillis() + VERIFY_MS;
        for (;;) {
            AmFmPreset p = preset(wb, idx);
            int got = p == null || p.isEmpty() ? 0 : Component.khz(p.getFrequency());
            boolean ok = (k < 0 || got == k) && (n == null || (p != null && n.equals(Component.clean(p.getName()))));
            if (ok) return c("OK ", what, "");
            if (System.currentTimeMillis() >= end) return c("OK? gesendet, Radio zeigt noch ", got == 0 ? "leer" : mhzText(got), "");
            sleep(200);
        }
    }

    static void log(String what, int wb, int a, int b) {
        StringBuffer m = new StringBuffer("aaradio app: ");
        m.append(what);
        m.append(" band=");
        m.append(wb);
        m.append(' ');
        m.append(a);
        m.append(' ');
        m.append(b);
        Log.i(m.toString());
    }

    /** "98,4 MHz" / "1440 kHz" (German decimal comma, as in the VW menu) */
    static String mhzText(int k) {
        int wb = Component.band(k);
        if (wb == Component.WB_AM) return c(String.valueOf(k), " kHz", "");
        if (wb != Component.WB_FM) return "?";
        return c(Component.mhz(k).replace('.', ','), " MHz", "");
    }

    /* ---------- radio.txt (aaradio thread) ---------- */

    /** Called once per second by the aaradio thread. */
    static void publish(long now) {
        if (now - lastPoll > POLL_MS) return;
        String s = snapshot();
        if (s.equals(last) && now - lastWrite < 5000) return;
        new File(DIR).mkdirs();
        if (Component.write(c(DIR, "/", FILE), s)) {
            last = s;
            lastWrite = now;
        }
    }

    static String snapshot() {
        StringBuffer s = new StringBuffer();
        line(s, "rad.ok", "1");
        line(s, "rad.play", playing() ? "1" : "0");
        line(s, "rad.ctx", String.valueOf(Component.context()));
        int k = Component.currentKhz();
        line(s, "rad.khz", String.valueOf(Component.band(k) < 0 ? 0 : k));
        line(s, "rad.band", String.valueOf(Component.waveband()));
        String name = null;
        try {
            name = RadioData.getAmfmDatabase().getCurrentStation().getName();
        } catch (Throwable e) {
        }
        line(s, "rad.name", Component.clean(name));
        int n = list(s, 0, AmFmStationListFM.currentFmStationList);
        n = list(s, n, AmFmStationListAM.currentAmStationList);
        line(s, "rad.ln", String.valueOf(n));
        presets(s, Component.WB_FM);
        presets(s, Component.WB_AM);
        return s.toString();
    }

    static int list(StringBuffer s, int n, Station[] l) {
        for (int i = 0; l != null && i < l.length && n < MAX_LIST; i++) {
            if (l[i] == null) continue;
            int f = Component.khz(l[i].frequency);
            if (Component.band(f) < 0) continue;
            line(s, c("rad.l.", String.valueOf(n), ""), c(String.valueOf(f), " ", Component.clean(l[i].name)));
            n++;
        }
        return n;
    }

    static void presets(StringBuffer s, int wb) {
        AmFmPreset[] p = Component.presets(wb);
        if (p == null) return;
        String b = String.valueOf(wb);
        line(s, c("rad.pn.", b, ""), String.valueOf(p.length));
        for (int i = 0; i < p.length; i++) {
            AmFmPreset x = p[i];
            String key = c("rad.p.", b, c(".", String.valueOf(x == null ? i : x.getIndex()), ""));
            if (x == null || x.isEmpty()) line(s, key, "-");
            else line(s, key, c(String.valueOf(Component.khz(x.getFrequency())), " ", Component.clean(x.getName())));
        }
    }

    static void line(StringBuffer s, String k, String v) {
        s.append(k);
        s.append('=');
        s.append(v == null ? "" : v.replace('\n', ' ').replace('=', ' '));
        s.append('\n');
    }

    /** First max-1 words split on single blanks, the rest (name with blanks) in the last field. */
    static String[] split(String t, int max) {
        String[] r = new String[max];
        for (int i = 0; i < max; i++) r[i] = "";
        t = t.trim();
        int i = 0;
        while (t.length() > 0 && i < max - 1) {
            int sp = t.indexOf(' ');
            if (sp < 0) break;
            r[i++] = t.substring(0, sp);
            t = t.substring(sp + 1).trim();
        }
        r[i] = t;
        return r;
    }

    static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (Throwable e) {
        }
    }

    static String c(String a, String b, String d) {
        StringBuffer s = new StringBuffer(a);
        s.append(b);
        s.append(d);
        return s.toString();
    }
}
