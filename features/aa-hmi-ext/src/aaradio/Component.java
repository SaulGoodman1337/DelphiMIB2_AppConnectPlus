package aaradio;

import aahmi.Log;
import de.vw.mib.asl.api.radio.ASLRadioFactory;
import de.vw.mib.asl.api.radio.ASLRadioTargetIds;
import de.vw.mib.asl.framework.api.entertainmentmanager.ASLEntertainmentmanagerFactory;
import de.vw.mib.asl.internal.radio.RadioCurrentWaveband;
import de.vw.mib.asl.framework.api.framework.ASLFrameworkFactory;
import de.vw.mib.asl.internal.radio.amfm.lists.AmFmStationListFM;
import de.vw.mib.genericevents.EventGeneric;
import de.vw.mib.genericevents.GenericEvents;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import org.dsi.ifc.radio.Station;

/**
 * VW tuner bridge for the AA radio channel (RC34 radio=2).
 *
 * Station list: the FM list the VW HMI keeps (AmFmStationListFM
 * .currentFmStationList, read only) goes to /ramdisk/sdmods/aa_radio.list,
 * one line "<kHz> <name>", rewritten only when it changes (tmp + rename).
 *
 * Tuning: RC34 writes /ramdisk/sdmods/aa_radio.req ("<n> tune <kHz>",
 * truncated on every request). A new request is handed to the AM/FM target
 * exactly like a speech command "tune to 98.4": HMI event 1073743036 with
 * the frequency in MHz as string 0, sent to ASLRadioTargetIds
 * .ASL_RADIO_HSMTARGET_AMFM (StateAmFmActive -> tuneFrequencyTriggered
 * BySpeechControl -> AmFmDsiApi.selectStation). The event runs in the radio
 * target's own thread; nothing here touches DSI or persistence directly.
 * The VW path accepts it only while the current waveband is FM and the
 * frequency is a multiple of 100 kHz.
 *
 * Audio (v2, 2026-12-04): the AA radio only shows stations; the sound has to
 * come from the VW tuner. If the VW source is not the tuner on FM when a
 * tune request arrives (normally it is "Android Auto", context 8), the
 * component first does exactly what the FM button of the VW radio tile does:
 * ASLRadioFactory.getRadioApi().activateWaveband(1) (-> entertainment
 * manager weakRequest, context C0_TUNER=1, waveband FM=1). The tune event is
 * held back until the tuner context is active and the waveband is FM (max
 * 4 s, then it is sent anyway), plus 400 ms settle time. "source <x>" only
 * switches to FM; other verbs (mute) are logged.
 */
public final class Component implements Runnable {
    static final String REQ = "/ramdisk/sdmods/aa_radio.req";
    static final String LIST = "/ramdisk/sdmods/aa_radio.list";
    static final int EV_TUNE_FREQUENCY = 1073743036;
    static final int FM_LO = 87500, FM_HI = 108000;
    static final int CTX_TUNER = 1, WB_FM = 1;
    static final long WAIT_MS = 4000, SETTLE_MS = 400;

    private int pendingKhz;             /* tune held back until tuner/FM is up */
    private long pendingUntil, readySince;

    private String lastReq;
    private String lastList;
    private int fails;

    public void run() {
        Log.i("aaradio v2 running (tuner source switch)");
        lastReq = read(REQ);            /* never replay a request from before this start */
        long nextList = 0;
        for (;;) {
            try {
                Thread.sleep(250);
            } catch (Throwable e) {
            }
            try {
                String r = read(REQ);
                if (r != null && !r.equals(lastReq)) {
                    lastReq = r;
                    request(r.trim());
                }
                long now = System.currentTimeMillis();
                if (pendingKhz != 0) pending(now);
                if (now >= nextList) {
                    nextList = now + 2000;
                    publishList();
                }
            } catch (Throwable e) {
                if (fails++ < 20) Log.w("aaradio", e);
            }
        }
    }

    /** "<n> <verb> <value>" */
    void request(String line) {
        int a = line.indexOf(' ');
        int b = a < 0 ? -1 : line.indexOf(' ', a + 1);
        if (a < 0 || b < 0) {
            Log.i2("aaradio: bad request ", line);
            return;
        }
        String verb = line.substring(a + 1, b);
        int v = toInt(line.substring(b + 1).trim());
        if (verb.equals("source")) {
            if (!tunerReady()) activateFm(line);
            return;
        }
        if (!verb.equals("tune")) {
            Log.i2("aaradio: ignored ", line);
            return;
        }
        if (v < FM_LO || v > FM_HI) {
            Log.i2("aaradio: not FM ", line);
            return;
        }
        if (tunerReady()) {
            pendingKhz = 0;
            tune(v);
            return;
        }
        activateFm(line);
        pendingKhz = v;
        pendingUntil = System.currentTimeMillis() + WAIT_MS;
        readySince = 0;
    }

    int pendingKhz() { return pendingKhz; }

    /** Held-back tune: send once tuner + FM are up for SETTLE_MS, or on timeout. */
    void pending(long now) {
        if (tunerReady()) {
            if (readySince == 0) readySince = now;
            if (now - readySince < SETTLE_MS) return;
        } else if (now < pendingUntil) {
            return;
        } else {
            Log.i(state("aaradio: tuner not ready after 4 s, tuning anyway "));
        }
        int k = pendingKhz;
        pendingKhz = 0;
        tune(k);
    }

    static boolean tunerReady() {
        return context() == CTX_TUNER && waveband() == WB_FM;
    }

    static int context() {
        try {
            return ASLEntertainmentmanagerFactory.getEntertainmentmanagerApi().getCurrentContext();
        } catch (Throwable e) {
            return -1;
        }
    }

    static int waveband() {
        try {
            return RadioCurrentWaveband.get();
        } catch (Throwable e) {
            return -1;
        }
    }

    static String state(String head) {
        StringBuffer m = new StringBuffer(head);
        m.append("context=");
        m.append(context());
        m.append(" waveband=");
        m.append(waveband());
        return m.toString();
    }

    /** Same call as the FM button of the VW radio tile (TunerTileLAdapter). */
    static void activateFm(String why) {
        try {
            Log.i(state("aaradio: switch VW source to tuner FM, before: "));
            ASLRadioFactory.getRadioApi().activateWaveband(WB_FM);
            Log.i2("aaradio: activateWaveband(1) sent for ", why);
        } catch (Throwable e) {
            Log.w("aaradio activateFm", e);
        }
    }

    static void tune(int khz) {
        String mhz = mhz(khz);
        try {
            GenericEvents ge = ASLFrameworkFactory.getASLFrameworkAPI().getServices().getGenericEvents();
            EventGeneric ev = ge.getEventFactory().newEvent();
            ev.setReceiverTargetId(ASLRadioTargetIds.ASL_RADIO_HSMTARGET_AMFM);
            ev.setReceiverEventId(EV_TUNE_FREQUENCY);
            ev.setString(0, mhz);
            ge.getEventDispatcher().sendSafe(ev);
            StringBuffer m = new StringBuffer("aaradio: tune ");
            m.append(mhz);
            m.append(' ');
            Log.i(state(m.toString()).concat(" (want context=1 waveband=1)"));
        } catch (Throwable e) {
            Log.w("aaradio tune", e);
        }
    }

    /** 98400 -> "98.4", 98450 -> "98.45" (speech path: Float * 1000) */
    static String mhz(int khz) {
        StringBuffer s = new StringBuffer();
        s.append(khz / 1000);
        int r = khz % 1000;
        if (r != 0) {
            s.append('.');
            s.append((char) ('0' + r / 100));
            r %= 100;
            if (r != 0) {
                s.append((char) ('0' + r / 10));
                if (r % 10 != 0) s.append((char) ('0' + r % 10));
            }
        }
        return s.toString();
    }

    void publishList() {
        Station[] l = AmFmStationListFM.currentFmStationList;
        if (l == null) return;
        String t = format(l);
        if (t.length() == 0 || t.equals(lastList)) return;
        if (write(LIST, t)) {
            lastList = t;
            StringBuffer m = new StringBuffer("aaradio: station list ");
            m.append(count(t));
            Log.i(m.toString());
        }
    }

    static String format(Station[] l) {
        StringBuffer s = new StringBuffer();
        for (int i = 0; i < l.length; i++) {
            Station st = l[i];
            if (st == null) continue;
            long f = st.frequency;
            if (f > 1000000L) f /= 1000L;          /* Hz -> kHz, just in case */
            if (f < FM_LO || f > FM_HI) continue;
            s.append(f);
            s.append(' ');
            s.append(clean(st.name));
            s.append('\n');
        }
        return s.toString();
    }

    static String clean(String n) {
        if (n == null) return "";
        StringBuffer s = new StringBuffer();
        for (int i = 0; i < n.length() && s.length() < 40; i++) {
            char c = n.charAt(i);
            s.append(c < 0x20 || c == 0x7f ? ' ' : c);
        }
        return s.toString().trim();
    }

    static int count(String t) {
        int n = 0;
        for (int i = 0; i < t.length(); i++) if (t.charAt(i) == '\n') n++;
        return n;
    }

    static int toInt(String s) {
        int v = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9' || v > 10000000) return -1;
            v = v * 10 + (c - '0');
        }
        return s.length() == 0 ? -1 : v;
    }

    static String read(String path) {
        FileInputStream in = null;
        try {
            File f = new File(path);
            if (!f.exists()) return null;
            in = new FileInputStream(f);
            byte[] b = new byte[256];
            int n = in.read(b);
            return n <= 0 ? "" : new String(b, 0, n, "ISO-8859-1");
        } catch (Throwable e) {
            return null;
        } finally {
            try { if (in != null) in.close(); } catch (Throwable e) { }
        }
    }

    static boolean write(String path, String text) {
        File tmp = new File(path.concat(".tmp")), dst = new File(path);
        FileOutputStream out = null;
        try {
            out = new FileOutputStream(tmp);
            out.write(text.getBytes("UTF-8"));
            out.close();
            out = null;
            if (tmp.renameTo(dst)) return true;
            dst.delete();
            return tmp.renameTo(dst);
        } catch (Throwable e) {
            return false;
        } finally {
            try { if (out != null) out.close(); } catch (Throwable e) { }
        }
    }
}
