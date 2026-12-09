package aaradio;

import aahmi.Log;
import de.vw.mib.asl.api.radio.ASLRadioFactory;
import de.vw.mib.asl.api.radio.ASLRadioTargetIds;
import de.vw.mib.asl.framework.api.entertainmentmanager.ASLEntertainmentmanagerFactory;
import de.vw.mib.asl.framework.api.framework.ASLFrameworkFactory;
import de.vw.mib.asl.framework.internal.entertainmentmanager.api.impl.EntertainmentManagerServiceImpl;
import de.vw.mib.asl.internal.radio.RadioCurrentWaveband;
import de.vw.mib.asl.internal.radio.RadioData;
import de.vw.mib.asl.internal.radio.amfm.AmFmFactory;
import de.vw.mib.asl.internal.radio.amfm.common.AmFmStation;
import de.vw.mib.asl.internal.radio.amfm.dsi.AmFmDsiApi;
import de.vw.mib.asl.internal.radio.amfm.lists.AmFmStationListAM;
import de.vw.mib.asl.internal.radio.amfm.lists.AmFmStationListFM;
import de.vw.mib.asl.internal.radio.amfm.presets.AmFmPreset;
import de.vw.mib.asl.internal.radio.amfm.presets.AmFmPresetApi;
import de.vw.mib.asl.internal.radio.amfm.presets.AmFmPresetList;
import de.vw.mib.genericevents.EventGeneric;
import de.vw.mib.genericevents.GenericEvents;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import org.dsi.ifc.radio.Station;

/**
 * VW tuner bridge for the AA radio channel (RC34 radio=2, RC51/RC52 radio=3).
 *
 * Files (all on the RAM disk, written with tmp + rename, only on change):
 *   /ramdisk/sdmods/aa_radio.list  station list FM + AM (MW/LW), "<kHz> <name>",
 *       from AmFmStationListFM/AM.current*StationList (read only).
 *   /ramdisk/sdmods/aa_radio.fav   the VW presets (Speicherplaetze) FM + AM,
 *       "<kHz> <name>", from AmFmPresetApi.getList(1 FM / 0 AM) (read only).
 *       RC52 shows them as AA favorites.
 *   /ramdisk/sdmods/aa_radio.req   written by the AA blob, one line
 *       "<n> <verb> <value>", truncated on every request:
 *         tune <kHz>    tune FM (87500..108000) or AM (144..30000)
 *         fav <kHz>     store that station on the first free VW preset
 *         unfav <kHz>   delete every VW preset with that frequency
 *         source <x>    only switch the VW source to tuner FM
 *         play <kHz>    RC53: AA play button with the station AA shows:
 *                       switch to the tuner and tune it
 *         pause <kHz>   RC53: AA pause button: if the VW source is the
 *                       tuner, give the source back to Android Auto (context
 *                       8), so the radio really goes quiet
 *         mute <0|1>    AA play/pause button (v3.1, drive 2026-12-04: the
 *                       phone sends 0x801C mute=0 for play). 0 = play: switch
 *                       the VW source to the tuner on the band of the last
 *                       AA station and tune it again; 1 = pause: logged only.
 *
 *   /ramdisk/sdmods/aa_radio.state  "<playing> <kHz>\n", rewritten on change
 *       (v3.2): playing = 1 while the VW source is the tuner (context 1) on
 *       AM or FM, kHz = current VW station. RC53 reports it to the phone as
 *       is_muted / current station, so AA shows play/pause correctly even when
 *       the radio was started in the VW menu.
 *
 * Source switch (v3.2, test 2026-12-04 evening: play after start gave no
 * sound): activateWaveband alone is only a weakRequest to the entertainment
 * manager and does not take the source away from Android Auto. First
 * EntertainmentManagerService.requestContext(1) (event 1400025
 * ACTIVATE_CONTEXT, the call of the speech command "Radio" in
 * EntertainmentSourceHandler and of the tuner tile), then activateWaveband.
 *
 * Sound (v2): the AA radio only shows stations; the sound comes from the VW
 * tuner. If the VW source is not the tuner on the needed waveband, the
 * component first does what the VW radio tile buttons do:
 * ASLRadioFactory.getRadioApi().activateWaveband(1 FM / 0 AM)
 * (TunerTileLAdapter, entertainment manager weakRequest, context C0_TUNER=1).
 * The tune is held back until context 1 + the waveband are up for 400 ms
 * (max 4 s, then sent anyway).
 *
 * Tuning: HMI event 1073743036 to ASL_RADIO_HSMTARGET_AMFM, string 0 = the
 * frequency like a speech command (StateAmFmActive
 * .tuneFrequencyTriggeredBySpeechControl: FM "98.4" = Float * 1000, AM "1440"
 * = Integer kHz) -> AmFmDsiApi.selectStation.
 *
 * Presets (v3), both handled by AmFmPresetTarget in the radio's own thread:
 *   store:  1073743012 to ASL_RADIO_HSMTARGET_AMFM (StateAmFmActive:
 *           AmFmPresetApi.setFreezedStation(current station), as on a long
 *           press of a preset button), then 1073743071
 *           ASL_RADIO_STORE_CURRENT_STATION_PRESET, int 0 = preset index,
 *           to AmFmPresetApi.getTarget(). Only when the current VW station is
 *           the wanted frequency (waits for a pending tune).
 *   delete: 1073743004 ASL_RADIO_DELETE_PRESET, int 0 = waveband (0 AM,
 *           1 FM), int 1 = preset index.
 * Editing a favorite = delete + store. v4 (phone app page Radio, see App.java): any station on any
 * preset (AmFmPresetApi.storeFm/AmStationOnPreset), rename (AmFmPreset.setName by reflection) and
 * reorder, each read back before the answer; the AA radio API itself still has no rename/reorder.
 */
public final class Component implements Runnable {
    static final String REQ = "/ramdisk/sdmods/aa_radio.req";
    static final String LIST = "/ramdisk/sdmods/aa_radio.list";
    static final String FAV = "/ramdisk/sdmods/aa_radio.fav";
    static final String STATE = "/ramdisk/sdmods/aa_radio.state";
    static final int CTX_AA = 8;
    static final int EV_TUNE_FREQUENCY = 1073743036;
    static final int EV_FREEZE_CURRENT = 1073743012;
    static final int EV_STORE_PRESET = 1073743071;
    static final int EV_DELETE_PRESET = 1073743004;
    static final int FM_LO = 87500, FM_HI = 108000, AM_LO = 144, AM_HI = 30000;
    static final int CTX_TUNER = 1, WB_AM = 0, WB_FM = 1;
    static final long WAIT_MS = 4000, SETTLE_MS = 400, FAV_WAIT_MS = 6000;

    private String lastReq;
    private String lastList;
    private String lastFav;
    private String lastState;
    private int fails;
    private int pendingKhz;             /* tune held back until tuner + waveband are up */
    private long pendingUntil, readySince;
    /* v3.3: bring the AA picture back after the source switch */
    static final String VIS = "/ramdisk/sdmods/aa_vis";
    static final int EV_AA_SHOW_PROJECTED = 6100018;  /* AA ASL RequestHandler: video focus projected -> HMI shows the AA canvas */
    static final long REFOCUS_MS = 6000;
    static long refocusUntil;            /* 0 = nothing to do */
    private int lastKhz;                /* last station AA asked for (for play) */
    private int favKhz;                 /* store held back until the station is current */
    private long favUntil;

    /** v4: set while the loop runs (App.command answers ERR otherwise). */
    static volatile boolean running;

    public void run() {
        Log.i("aaradio v4 running (app page Radio: tune/presets with read back, AA start does not steal the tuner, direct tune, view guard window, play/pause, state)");
        lastReq = read(REQ);            /* never replay a request from before this start */
        running = true;
        long nextList = 0, nextApp = 0;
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
                String q = App.queued;  /* v4: request from the phone app page Radio */
                if (q != null) {
                    App.queued = null;
                    request(q);
                }
                long now = System.currentTimeMillis();
                if (pendingKhz != 0) pending(now);
                if (favKhz != 0 && pendingKhz == 0) favPending(now);
                publishState();
                watchStart(now);
                if (refocusUntil != 0) refocus(now);
                if (now >= nextApp) {
                    nextApp = now + 1000;
                    App.publish(now);
                }
                if (now >= nextList) {
                    nextList = now + 2000;
                    ViewGuard.check();
                    publishList();
                    publishFav();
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
        if (verb.equals("pause") || (verb.equals("mute") && v != 0)) aaOwner = 0;
        else if (verb.equals("play") || verb.equals("tune") || verb.equals("source") || verb.equals("mute")) aaOwner = 1;
        if (verb.equals("source")) {
            if (!tunerReady(WB_FM)) activate(WB_FM, line);
            return;
        }
        if (verb.equals("pause")) {
            pause(line);
            return;
        }
        if (verb.equals("play")) {
            if (band(v) < 0) v = lastKhz;
            if (v == 0) {
                if (!tunerReady(WB_FM)) activate(WB_FM, line);
                return;
            }
            verb = "tune";
        }
        if (verb.equals("mute")) {
            if (v != 0) {
                Log.i2("aaradio: pause from AA (VW tuner keeps playing) ", line);
                return;
            }
            if (lastKhz == 0) {
                if (!tunerReady(WB_FM)) activate(WB_FM, line);
                return;
            }
            v = lastKhz;
            verb = "tune";
        }
        int wb = band(v);
        if (wb < 0) {
            Log.i2("aaradio: no AM/FM frequency ", line);
            return;
        }
        if (verb.equals("tune")) {
            lastKhz = v;
            if (tunerReady(wb)) {
                pendingKhz = 0;
                if (currentKhz() == v) {
                    /* v3.6: play / tap on the station that already plays (each AA session start) */
                    Log.i2("aaradio: play ignored, already on ", String.valueOf(v));
                    return;
                }
                tune(v);
                return;
            }
            activate(wb, line);
            pendingKhz = v;
            pendingUntil = System.currentTimeMillis() + WAIT_MS;
            readySince = 0;
        } else if (verb.equals("fav")) {
            favKhz = v;
            favUntil = System.currentTimeMillis() + FAV_WAIT_MS;
            favPending(System.currentTimeMillis());
        } else if (verb.equals("unfav")) {
            if (favKhz == v) favKhz = 0;
            deletePresets(v);
        } else {
            Log.i2("aaradio: ignored ", line);
        }
    }

    /*
     * v3.7 (Daniel 05.12. 23:55 "radio pausiert und wieder gestartet als AA ready war"):
     * logs 23:5x: at AA connect the phone asks AUDIOFOCUS_GAIN for ~150 ms
     * (media.log 534.855 "A req=1 vw=3", 535.002 "A req=4"). The VW
     * entertainment manager answers with a source change to Android Auto
     * (context 1 -> 8, radio.log 535.407 "V vw playing=0"), the tuner stops.
     * ~7.5 s later the phone sends 801C play for the AA radio app and aaradio
     * takes context 1 back -> audible gap. Now: if the tuner was playing and the
     * context goes 1 -> 8 within RECLAIM_WINDOW_MS of a new AA session
     * (aahmi.AaSession.videoUp from aakeys, fallback aa_vis 0->1), and the last
     * AA radio action was not "pause", request context 1 again at once.
     * Once per session; off with switch mods/config/schalter/AARADIO_NO_RECLAIM.
     */
    static final String NO_RECLAIM = "AARADIO_NO_RECLAIM";
    static final long RECLAIM_WINDOW_MS = 10000, OWN_PAUSE_MS = 3000;
    private boolean visWas;
    private long visEdge, sessionSeen, flipAt, pauseAt;
    private int lastCtx = -1, playBand = -1, flipBand = -1;
    private int aaOwner = -1;           /* -1 unknown, 1 last AA radio action played, 0 paused */
    private boolean reclaimDone;

    void watchStart(long now) {
        int ctx = context();
        int wb = step(now, aaVisible(), ctx, ctx == CTX_TUNER ? waveband() : -1, aahmi.AaSession.videoUp);
        if (wb >= 0) activate(wb, "AA start reclaim");
    }

    /** Decision core (host-testable). Returns the waveband to take back, else -1. */
    int step(long now, boolean vis, int ctx, int wb, long videoUp) {
        if (vis && !visWas) visEdge = now;
        visWas = vis;
        long start = videoUp != 0 ? videoUp : visEdge;  /* aakeys off: picture edge */
        if (start != sessionSeen) {
            sessionSeen = start;
            reclaimDone = false;
        }
        if (ctx == CTX_TUNER) {
            playBand = (wb == WB_FM || wb == WB_AM) ? wb : -1;
        } else if (ctx == CTX_AA && lastCtx == CTX_TUNER && playBand >= 0) {
            flipAt = now;
            flipBand = playBand;
        }
        if (ctx != -1) lastCtx = ctx;
        if (flipAt == 0) return -1;
        if (now - flipAt > RECLAIM_WINDOW_MS || ctx != CTX_AA) {
            flipAt = 0;
            return -1;
        }
        if (reclaimDone || start == 0) return -1;
        long d = flipAt - start;
        if (d < -RECLAIM_WINDOW_MS || d > RECLAIM_WINDOW_MS) return -1;
        reclaimDone = true;
        long f = flipAt;
        flipAt = 0;
        StringBuffer m = new StringBuffer("aaradio: AA start took the source from the tuner (");
        m.append(f - start);
        m.append(" ms after session start) ");
        int r = -1;
        if (f - pauseAt < OWN_PAUSE_MS) {
            m.append("- own pause, kept");
        } else if (aaOwner == 0) {
            m.append("- last AA radio action was pause, kept");
        } else if (switchOn(NO_RECLAIM)) {
            m.append("- switch AARADIO_NO_RECLAIM, kept");
        } else {
            m.append("- tuner requested back");
            r = flipBand;
        }
        Log.i(m.toString());
        return r;
    }

    static boolean switchOn(String name) {
        String r = Log.cardRoot();
        if (r == null) return false;
        StringBuffer p = new StringBuffer(r);
        p.append("/mods/config/schalter/");
        p.append(name);
        return new File(p.toString()).exists();
    }

    int pendingKhz() { return pendingKhz; }
    int favKhz() { return favKhz; }

    /** 1 FM, 0 AM, -1 neither */
    static int band(int khz) {
        if (khz >= FM_LO && khz <= FM_HI) return WB_FM;
        if (khz >= AM_LO && khz <= AM_HI) return WB_AM;
        return -1;
    }

    /** Held-back tune: send once tuner + waveband are up for SETTLE_MS, or on timeout. */
    void pending(long now) {
        int wb = band(pendingKhz);
        if (tunerReady(wb)) {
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

    /** Held-back preset store: only when the VW station is the wanted one. */
    void favPending(long now) {
        int k = favKhz, wb = band(k);
        if (tunerReady(wb) && currentKhz() == k) {
            favKhz = 0;
            storePreset(k, wb);
        } else if (now >= favUntil) {
            favKhz = 0;
            StringBuffer m = new StringBuffer("aaradio: preset not stored, VW station ");
            m.append(currentKhz());
            m.append(" is not ");
            m.append(k);
            m.append(' ');
            Log.i(state(m.toString()));
        }
    }

    static boolean tunerReady(int wb) {
        return context() == CTX_TUNER && waveband() == wb;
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

    static int currentKhz() {
        try {
            return khz(RadioData.getAmfmDatabase().getCurrentStation().getFrequency());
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

    /** requestContext(1) like the speech command "Radio", then the FM/AM tile button call. */
    static void activate(int wb, String why) {
        if (aaVisible()) refocusUntil = System.currentTimeMillis() + REFOCUS_MS;
        Log.i(state(wb == WB_FM ? "aaradio: switch VW source to tuner FM, before: "
                                : "aaradio: switch VW source to tuner AM, before: "));
        try {
            if (context() != CTX_TUNER) {
                ViewGuard.arm();                                          /* v3.4: no radio screen */
                EntertainmentManagerServiceImpl.getInstance().requestContext(CTX_TUNER);
            }
        } catch (Throwable e) {
            Log.w("aaradio requestContext", e);
        }
        try {
            ASLRadioFactory.getRadioApi().activateWaveband(wb);
            Log.i2("aaradio: requestContext(1) + activateWaveband sent for ", why);
        } catch (Throwable e) {
            Log.w("aaradio activate", e);
        }
    }

    /** 1 when RC48+ reports the AA picture on the display (/ramdisk/sdmods/aa_vis "vis=1"). */
    static boolean aaVisible() {
        String v = read(VIS);
        return v != null && v.startsWith("vis=1");
    }

    /**
     * v3.3 (Daniel 04.12. evening): requestContext(1) makes the VW HMI jump to
     * the radio screen and stay there. Once the tuner context is active, send
     * the event the AA ASL sends when the phone takes the screen
     * (RequestHandler.performVideoFocusRequestNotification: service event
     * 6100018 = video focus projected), so the HMI shows the AA canvas again.
     * Only if AA was on the display before the switch, once, within 6 s.
     */
    static void refocus(long now) {
        if (context() == CTX_TUNER) {
            refocusUntil = 0;
            if (aaVisible()) {
                Log.i("aaradio: AA still in front, no refocus needed");
                return;
            }
            try {
                GenericEvents ge = ASLFrameworkFactory.getASLFrameworkAPI().getServices().getGenericEvents();
                ge.getEventDispatcher().sendSafe(ge.getEventFactory().newEvent(EV_AA_SHOW_PROJECTED));
                Log.i("aaradio: tuner active, AA canvas requested again (event 6100018)");
            } catch (Throwable e) {
                Log.w("aaradio refocus", e);
            }
        } else if (now >= refocusUntil) {
            refocusUntil = 0;
            Log.i(state("aaradio: refocus given up, tuner not active after 6 s "));
        }
    }

    /** AA pause: hand the source back to Android Auto, only if the tuner has it. */
    void pause(String why) {
        pendingKhz = 0;
        pauseAt = System.currentTimeMillis();
        if (context() != CTX_TUNER) {
            Log.i2("aaradio: pause, tuner not active ", why);
            return;
        }
        try {
            EntertainmentManagerServiceImpl.getInstance().requestContext(CTX_AA);
            Log.i(state("aaradio: pause -> requestContext(8) Android Auto, before: "));
        } catch (Throwable e) {
            Log.w("aaradio pause", e);
        }
    }

    static String stateLine() {
        int wb = waveband();
        StringBuffer t = new StringBuffer();
        t.append(context() == CTX_TUNER && (wb == WB_FM || wb == WB_AM) ? '1' : '0');
        t.append(' ');
        int k = currentKhz();
        t.append(band(k) < 0 ? 0 : k);
        t.append('\n');
        return t.toString();
    }

    void publishState() {
        String t = stateLine();
        if (t.equals(lastState)) return;
        if (write(STATE, t)) {
            lastState = t;
            Log.i2("aaradio: state ", t.trim());
        }
    }

    static EventGeneric event(int target, int id) throws Exception {
        GenericEvents ge = ASLFrameworkFactory.getASLFrameworkAPI().getServices().getGenericEvents();
        EventGeneric ev = ge.getEventFactory().newEvent();
        ev.setReceiverTargetId(target);
        ev.setReceiverEventId(id);
        return ev;
    }

    static void send(EventGeneric ev) throws Exception {
        ASLFrameworkFactory.getASLFrameworkAPI().getServices().getGenericEvents().getEventDispatcher().sendSafe(ev);
    }

    /**
     * v3.5 (Daniel 05.12.: play/stop still jumps to the VW radio screen with
     * ViewGuard installed). The jump came from the tune itself: the speech
     * event 1073743036 ends in StateAmFmActive.tuneFrequencyTriggeredBySpeechControl,
     * which after AmFmDsiApi.selectStation submits HMI event 218 (speech
     * feedback, opens the radio screen) or 217 on a bad frequency. aaradio now
     * does the same three steps without the HMI event: new AmFmStation(kHz),
     * setServiceId(0), AmFmDsiApi.selectStation, updateCurrentStationInfo.
     * Speech event only as a fallback if the direct call throws.
     */
    static void tune(int khz) {
        try {
            AmFmStation st = new AmFmStation((long) khz);
            st.setServiceId(0);
            AmFmDsiApi.selectStation(st);
            try {
                AmFmFactory.getAslAmfmModelController().updateCurrentStationInfo(RadioData.getAmfmDatabase().getCurrentStation());
            } catch (Throwable e) {
                Log.w("aaradio station info", e);
            }
            StringBuffer m = new StringBuffer("aaradio: tune direct ");
            m.append(khz);
            m.append(' ');
            Log.i(state(m.toString()));
            return;
        } catch (Throwable e) {
            Log.w("aaradio direct tune, fallback speech event", e);
        }
        tuneSpeech(khz);
    }

    static void tuneSpeech(int khz) {
        String f = band(khz) == WB_FM ? mhz(khz) : String.valueOf(khz);
        try {
            EventGeneric ev = event(ASLRadioTargetIds.ASL_RADIO_HSMTARGET_AMFM, EV_TUNE_FREQUENCY);
            ev.setString(0, f);
            send(ev);
            StringBuffer m = new StringBuffer("aaradio: tune (speech event) ");
            m.append(f);
            m.append(' ');
            Log.i(state(m.toString()));
        } catch (Throwable e) {
            Log.w("aaradio tune", e);
        }
    }

    static AmFmPreset[] presets(int wb) {
        try {
            AmFmPresetList l = AmFmPresetApi.getList(wb);
            return l == null ? null : l.getPresets();
        } catch (Throwable e) {
            return null;
        }
    }

    /** index of the first empty preset, -1 if all are used */
    static int freePreset(AmFmPreset[] p) {
        if (p == null) return -1;
        for (int i = 0; i < p.length; i++) if (p[i] != null && p[i].isEmpty()) return p[i].getIndex();
        return -1;
    }

    static void storePreset(int k, int wb) {
        AmFmPreset[] p = presets(wb);
        for (int i = 0; p != null && i < p.length; i++)
            if (p[i] != null && !p[i].isEmpty() && khz(p[i].getFrequency()) == k) {
                Log.i2("aaradio: already a preset ", String.valueOf(k));
                return;
            }
        int idx = freePreset(p);
        StringBuffer m = new StringBuffer("aaradio: store preset ");
        m.append(k);
        m.append(" on index ");
        m.append(idx);
        if (idx < 0) {
            m.append(" -> all presets used, nothing stored");
            Log.i(m.toString());
            return;
        }
        try {
            send(event(ASLRadioTargetIds.ASL_RADIO_HSMTARGET_AMFM, EV_FREEZE_CURRENT));
            EventGeneric ev = event(AmFmPresetApi.getTarget().getTargetId(), EV_STORE_PRESET);
            ev.setInt(0, idx);
            send(ev);
            Log.i(m.toString());
        } catch (Throwable e) {
            Log.w("aaradio store", e);
        }
    }

    static void deletePresets(int k) {
        int wb = band(k), n = 0;
        AmFmPreset[] p = presets(wb);
        for (int i = 0; p != null && i < p.length; i++) {
            if (p[i] == null || p[i].isEmpty() || khz(p[i].getFrequency()) != k) continue;
            try {
                EventGeneric ev = event(AmFmPresetApi.getTarget().getTargetId(), EV_DELETE_PRESET);
                ev.setInt(0, wb);
                ev.setInt(1, p[i].getIndex());
                send(ev);
                n++;
            } catch (Throwable e) {
                Log.w("aaradio delete", e);
            }
        }
        StringBuffer m = new StringBuffer("aaradio: delete preset ");
        m.append(k);
        m.append(" count=");
        m.append(n);
        Log.i(m.toString());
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

    /** Hz -> kHz, just in case a value comes in Hz */
    static int khz(long f) {
        if (f > 1000000L) f /= 1000L;
        return (int) f;
    }

    void publishList() {
        Station[] fm = AmFmStationListFM.currentFmStationList;
        Station[] am = AmFmStationListAM.currentAmStationList;
        if (fm == null && am == null) return;
        String t = format(fm).concat(format(am));
        if (t.length() == 0 || t.equals(lastList)) return;
        if (write(LIST, t)) {
            lastList = t;
            StringBuffer m = new StringBuffer("aaradio: station list ");
            m.append(count(t));
            Log.i(m.toString());
        }
    }

    void publishFav() {
        AmFmPreset[] fm = presets(WB_FM), am = presets(WB_AM);
        if (fm == null && am == null) return;
        String t = formatPresets(fm).concat(formatPresets(am));
        if (t.equals(lastFav)) return;
        if (write(FAV, t)) {
            lastFav = t;
            StringBuffer m = new StringBuffer("aaradio: presets ");
            m.append(count(t));
            Log.i(m.toString());
        }
    }

    static String format(Station[] l) {
        StringBuffer s = new StringBuffer();
        for (int i = 0; l != null && i < l.length; i++) {
            Station st = l[i];
            if (st == null) continue;
            line(s, khz(st.frequency), st.name);
        }
        return s.toString();
    }

    static String formatPresets(AmFmPreset[] p) {
        StringBuffer s = new StringBuffer();
        for (int i = 0; p != null && i < p.length; i++) {
            if (p[i] == null || p[i].isEmpty()) continue;
            line(s, khz(p[i].getFrequency()), p[i].getName());
        }
        return s.toString();
    }

    static void line(StringBuffer s, int f, String name) {
        if (band(f) < 0) return;
        s.append(f);
        s.append(' ');
        s.append(clean(name));
        s.append('\n');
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
