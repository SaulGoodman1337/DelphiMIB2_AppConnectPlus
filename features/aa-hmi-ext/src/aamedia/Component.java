package aamedia;

import aahmi.Log;
import de.vw.mib.asl.framework.api.framework.ASLFrameworkFactory;
import de.vw.mib.bap.mqbab2.audiosd.controller.AudioSdTarget;
import de.vw.mib.bap.mqbab2.audiosd.functions.CurrentStationInfo;
import de.vw.mib.bap.mqbab2.common.api.APIFactory;
import de.vw.mib.bap.mqbab2.common.api.BAPFunctionControlUnitExt;
import de.vw.mib.bap.mqbab2.common.api.adapter.AbstractBAPDataPool;
import de.vw.mib.bap.mqbab2.common.api.stages.BAPStage;
import de.vw.mib.genericevents.Target;
import java.io.FileInputStream;

/**
 * Android Auto title/artist/album in the cluster (issue #4). Polls
 * now.txt once per second; on a text change it (re)installs the
 * ClusterHook on the BAP thread and asks the OEM CurrentStationInfo to
 * recompute (process(-1)), so the OEM logic decides what is shown.
 */
public final class Component implements Runnable {
    static final String NOW = "/ramdisk/sdmods/media/now.txt";
    static final int AUDIOSD_TARGET = 1540002, CURRENT_STATION_INFO = 21;

    private static BAPStage hooked;
    private static int fails;
    private NowPlaying last;

    public void run() {
        Log.i("aamedia v1 running");
        for (;;) {
            try {
                Thread.sleep(1000);
                NowPlaying np = NowPlaying.parse(read(NOW));
                if (np == null || np.sameText(last)) continue;
                last = np;
                ClusterHook.current = np;
                Log.i2(np.usable() ? "now: " : "no title ", np.title);
                kick();
            } catch (Throwable e) {
                if (fails++ < 20) Log.w("aamedia", e);
            }
        }
    }

    /**
     * Installs the hook if needed and lets the OEM recompute the cluster
     * text, on the BAP thread. Also used by aacar (vehicle values).
     */
    public static void kick() {
        try {
            APIFactory.getAPIFactory().getThreadSwitchingService().enqueue(new Runnable() {
                public void run() {
                    refresh();
                }
            });
        } catch (Throwable e) {
            if (fails++ < 20) Log.w("kick", e);
        }
    }

    /** BAP thread. */
    static void refresh() {
        try {
            Target t = ASLFrameworkFactory.getASLFrameworkAPI().getServices().getGenericEvents()
                .getEventDispatcher().getTarget(AUDIOSD_TARGET);
            if (!(t instanceof AudioSdTarget)) {
                if (fails++ < 20) Log.i("AudioSD target not found (not MQB AB2?)");
                return;
            }
            BAPFunctionControlUnitExt lcu = (BAPFunctionControlUnitExt) ((AudioSdTarget) t).getLogicalControlUnit();
            AbstractBAPDataPool pool = lcu.getContextDataPool();
            BAPStage stage = pool.getStage(CURRENT_STATION_INFO);
            if (!(stage instanceof CurrentStationInfo)) {
                if (fails++ < 20) Log.i("CurrentStationInfo stage missing");
                return;
            }
            CurrentStationInfo csi = (CurrentStationInfo) stage;
            if (stage != hooked) {
                csi.setDelegate(new ClusterHook(pool, stage));
                hooked = stage;
                Log.i("cluster hook installed");
            }
            csi.process(-1);
        } catch (Throwable e) {
            if (fails++ < 20) Log.w("refresh", e);
        }
    }

    public static String read(String path) {
        FileInputStream in = null;
        try {
            in = new FileInputStream(path);
            byte[] b = new byte[4096];
            int n = 0, r;
            while (n < b.length && (r = in.read(b, n, b.length - n)) > 0) n += r;
            return new String(b, 0, n, "UTF-8");
        } catch (Throwable e) {
            return null;
        } finally {
            try { if (in != null) in.close(); } catch (Throwable e) { }
        }
    }
}
