package aanotif;

import aahmi.Log;
import java.io.File;
import java.io.FileOutputStream;

/**
 * Wunsch 1 + 2 (09.12.2026): phone notifications and the playlist of the
 * playing media app in the MFA, fed by AppConnect+ (NotificationListener +
 * MediaSession queue) over the existing app link (files under
 * /ramdisk/sdmods/aaapp/, see Store for the format). No AndroidAuto/RC change:
 * the Android Auto protocol services for this (generic_notification_service,
 * media_browser_service) are not served by current phones, the app path is.
 *
 * Output:
 *  - Popup: a new notification replaces the audio page text in the MFA for
 *    popup_s seconds (aamedia.ClusterHook.notify, highest priority, every
 *    audio source), then the normal text comes back.
 *  - Lists in the cluster phone menu (aacar phone=1): entries "@msg Name" and
 *    "@queue Name" in an aacar list open the last notifications resp. the
 *    playlist (aacar.Menu asks messages()/tracks()); selecting a track writes
 *    play.txt, the app jumps to that queue item (skipToQueueItem).
 *
 * mods/config/aanotif.cfg: on=1, popup=1, popup_s=8, lines=4, width=0, app=1,
 * max_age_s=120 (older files after a restart are not shown), log=1 (2 = with
 * text; texts are personal, so 1 logs only app and length).
 * Switch: mods/config/schalter/HMI_OFF_aanotif.Component.
 */
public final class Component implements Runnable {
    static final String DIR = "/ramdisk/sdmods/aaapp";
    static final String NOTIF = "/ramdisk/sdmods/aaapp/notif.txt", QUEUE = "/ramdisk/sdmods/aaapp/queue.txt";
    static final String PLAY = "play.txt";

    static volatile boolean on = true, popup = true, showApp = true;
    static volatile int popupS = 8, lines = 4, width = 0, maxAgeS = 120, log = 1;

    static volatile Store.Notes notes;
    static volatile Store.Queue queue;
    private static int fails;

    private long lastSeq = -1, lastQueueSeq = -1, cfgAt, popupUntil;
    private boolean first = true;

    public void run() {
        Log.i("aanotif v1 running");
        for (;;) {
            try {
                Thread.sleep(500);
                long now = System.currentTimeMillis();
                if (now - cfgAt > 10000 || now < cfgAt) {
                    cfgAt = now;
                    config();
                }
                if (!on) {
                    clearPopup();
                    continue;
                }
                notes(now);
                queue();
                if (popupUntil != 0 && now >= popupUntil) clearPopup();
            } catch (Throwable e) {
                if (fails++ < 20) Log.w("aanotif", e);
            }
        }
    }

    private void config() {
        String path = Log.configPath("aanotif.cfg");
        String cfg = path == null ? null : aamedia.Component.read(path);
        on = aaapp.Component.flag(cfg, "on", true);
        popup = aaapp.Component.flag(cfg, "popup", true);
        showApp = aaapp.Component.flag(cfg, "app", true);
        popupS = range(aaapp.Component.num(cfg, "popup_s", 8), 2, 60, 8);
        lines = range(aaapp.Component.num(cfg, "lines", 4), 2, 4, 4);
        width = range(aaapp.Component.num(cfg, "width", 0), 0, 70, 0);
        maxAgeS = range(aaapp.Component.num(cfg, "max_age_s", 120), 5, 3600, 120);
        log = range(aaapp.Component.num(cfg, "log", 1), 0, 2, 1);
    }

    private void notes(long now) {
        File f = new File(NOTIF);
        if (!f.exists()) return;
        Store.Notes n = Store.parseNotes(aamedia.Component.read(NOTIF));
        if (n == null) return;
        notes = n;
        if (n.seq == lastSeq) return;
        boolean wasFirst = first;
        first = false;
        long seq0 = lastSeq;
        lastSeq = n.seq;
        if (n.size() == 0) return;
        /* old message (written late, after a reconnect) or old file after an HMI restart: list only, no popup */
        boolean old = n.age > maxAgeS || wasFirst && seq0 < 0 && now - f.lastModified() > maxAgeS * 1000L;
        if (log > 0) {
            StringBuffer s = new StringBuffer("notif #");
            s.append(n.seq);
            s.append(" app=");
            s.append(n.app[0]);
            s.append(" len=");
            s.append(n.title[0].length() + n.text[0].length());
            if (old) s.append(" old");
            if (log > 1) {
                s.append(' ');
                s.append(n.title[0]);
                s.append(": ");
                s.append(n.text[0]);
            }
            Log.i(s.toString());
        }
        if (!popup || old) return;
        aamedia.ClusterHook.notify = Store.popup(n.app[0], n.title[0], n.text[0], showApp, width, lines);
        popupUntil = now + popupS * 1000L;
        if (popupUntil == 0) popupUntil = 1;
        aamedia.Component.kick();
    }

    private void queue() {
        if (!new File(QUEUE).exists()) {
            if (queue != null) {
                queue = null;
                aacarDirty();
            }
            return;
        }
        Store.Queue q = Store.parseQueue(aamedia.Component.read(QUEUE));
        if (q == null) return;
        Store.Queue old = queue;
        queue = q;
        if (q.seq != lastQueueSeq || old == null || old.active != q.active) {
            lastQueueSeq = q.seq;
            if (log > 0) {
                StringBuffer s = new StringBuffer("queue #");
                s.append(q.seq);
                s.append(" app=");
                s.append(q.app);
                s.append(" n=");
                s.append(q.size());
                s.append(" active=");
                s.append(q.activeIndex());
                Log.i(s.toString());
            }
            aacarDirty();
        }
    }

    private void clearPopup() {
        if (aamedia.ClusterHook.notify == null && popupUntil == 0) return;
        aamedia.ClusterHook.notify = null;
        popupUntil = 0;
        aamedia.Component.kick();
    }

    /** aacar rebuilds the phone menu list on its next pass. */
    private static void aacarDirty() {
        try {
            aacar.Hooks.listsChanged();
        } catch (Throwable e) {
            /* aacar not present */
        }
    }

    /** Entries for the "Nachrichten" list, newest first (empty when none). */
    public static String[] messages() {
        Store.Notes n = notes;
        if (!on || n == null) return new String[0];
        String[] r = new String[n.size()];
        for (int i = 0; i < r.length; i++) r[i] = Store.entry(n.app[i], n.title[i], n.text[i]);
        return r;
    }

    /** Entries for the "Playlist" list in queue order (empty when none). */
    public static String[] tracks() {
        Store.Queue q = queue;
        if (!on || q == null) return new String[0];
        String[] r = new String[q.size()];
        for (int i = 0; i < r.length; i++) r[i] = Store.track(q.title[i], q.artist[i], q.id[i] == q.active);
        return r;
    }

    /** Track idx (index into tracks()) selected in the cluster: tell the app. Returns a log text. */
    public static String play(int idx) {
        Store.Queue q = queue;
        if (q == null || idx < 0 || idx >= q.size()) return "play: no track";
        StringBuffer s = new StringBuffer();
        s.append(System.currentTimeMillis());
        s.append(' ');
        s.append(q.id[idx]);
        s.append('\n');
        write(PLAY, s.toString());
        return Store.c("play queue id ", String.valueOf(q.id[idx]), "");
    }

    static void write(String name, String text) {
        new File(DIR).mkdirs();
        File tmp = new File(DIR, Store.c(name, ".tmp", ""));
        FileOutputStream out = null;
        try {
            out = new FileOutputStream(tmp);
            out.write(text.getBytes("UTF-8"));
            out.close();
            out = null;
            File dst = new File(DIR, name);
            dst.delete();
            tmp.renameTo(dst);
        } catch (Throwable e) {
            if (fails++ < 20) Log.w("aanotif write", e);
        } finally {
            try { if (out != null) out.close(); } catch (Throwable e) { }
        }
    }

    static int range(int v, int min, int max, int def) {
        return v < min || v > max ? def : v;
    }
}
