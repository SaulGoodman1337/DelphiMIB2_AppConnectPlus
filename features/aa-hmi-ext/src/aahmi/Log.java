package aahmi;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;

/**
 * Tiny logger: appends to <card>/mods/log/hmi-ext.log (card root from
 * /ramdisk/sdmods/card, written by the SD overlay). No card, no log.
 * Switch files: <card>/mods/config/schalter/HMI_OFF_<component> (old place mods/ still read) disables a component.
 */
public final class Log {
    private static String root;
    private static long t0 = System.currentTimeMillis();

    private Log() {
    }

    static synchronized String card() {
        if (root != null) return root;
        FileInputStream in = null;
        try {
            in = new FileInputStream("/ramdisk/sdmods/card");
            byte[] b = new byte[128];
            int n = in.read(b);
            while (n > 0 && (b[n - 1] == '\n' || b[n - 1] == '\r' || b[n - 1] == ' ' || b[n - 1] == '/')) n--;
            if (n > 1 && b[0] == '/') root = new String(b, 0, n, "ISO-8859-1");
        } catch (Throwable e) {
        } finally {
            try { if (in != null) in.close(); } catch (Throwable e) { }
        }
        return root;
    }

    /** Card root (e.g. /fs/sda0) or null; for other components' files. */
    public static String cardRoot() {
        return card();
    }

    /**
     * SD layout 03.12. (docs/sd-karte-struktur.md): switches live in mods/config/schalter,
     * the old place mods/ is still honoured (fallback for older cards).
     */
    public static boolean disabled(String component) {
        String r = card();
        if (r == null) return false;
        StringBuffer p = new StringBuffer(r);
        p.append("/mods/config/schalter/HMI_OFF_");
        p.append(component);
        if (new File(p.toString()).exists()) return true;
        p = new StringBuffer(r);
        p.append("/mods/HMI_OFF_");
        p.append(component);
        return new File(p.toString()).exists();
    }

    /**
     * Settings file of a component: <card>/mods/config/<name> (new layout), else the
     * old place <card>/mods/<name>. Returns the new path when neither exists; null without card.
     */
    public static String configPath(String name) {
        String r = card();
        if (r == null) return null;
        StringBuffer p = new StringBuffer(r);
        p.append("/mods/config/");
        p.append(name);
        String neu = p.toString();
        if (new File(neu).exists()) return neu;
        p = new StringBuffer(r);
        p.append("/mods/");
        p.append(name);
        String alt = p.toString();
        return new File(alt).exists() ? alt : neu;
    }

    /*
     * Lines are collected in RAM and written by one low-priority thread at
     * most every FLUSH_MS or from FLUSH_BYTES on (one open/append/close per
     * batch), so no HMI, BAP or DSI thread waits for a slow SD card.
     */
    static final long FLUSH_MS = 2000;
    static final int FLUSH_BYTES = 8192, MAX_BYTES = 65536;
    private static final Object lock = new Object();
    private static StringBuffer pending = new StringBuffer();
    private static int dropped;
    private static Thread writer;

    public static void i(String msg) {
        StringBuffer s = new StringBuffer();
        s.append((System.currentTimeMillis() - t0) / 1000);
        s.append(' ');
        s.append(msg);
        s.append('\n');
        synchronized (lock) {
            if (pending.length() + s.length() > MAX_BYTES) {
                dropped++;
                return;
            }
            pending.append(s.toString());
            if (writer == null) {
                writer = new Thread(new Runnable() {
                    public void run() {
                        loop();
                    }
                }, "aahmi-log");
                try { writer.setPriority(Thread.MIN_PRIORITY); } catch (Throwable e) { }
                writer.setDaemon(true);
                writer.start();
            }
            if (pending.length() >= FLUSH_BYTES) lock.notify();
        }
    }

    private static void loop() {
        for (;;) {
            String chunk;
            synchronized (lock) {
                try {
                    if (pending.length() < FLUSH_BYTES) lock.wait(FLUSH_MS);
                } catch (Throwable e) {
                }
                if (pending.length() == 0) continue;
                if (dropped > 0) {
                    pending.append("W log: ").append(dropped).append(" lines dropped (buffer full)\n");
                    dropped = 0;
                }
                chunk = pending.toString();
                pending = new StringBuffer();
            }
            append(chunk);
        }
    }

    private static void append(String chunk) {
        String r = card();
        if (r == null) return;
        FileOutputStream out = null;
        try {
            StringBuffer p = new StringBuffer(r);
            p.append("/mods/log/hmi-ext.log");
            out = new FileOutputStream(p.toString(), true);
            out.write(chunk.getBytes("UTF-8"));
        } catch (Throwable e) {
        } finally {
            try { if (out != null) out.close(); } catch (Throwable e) { }
        }
    }

    public static void i2(String a, String b) {
        StringBuffer s = new StringBuffer(a);
        s.append(b);
        i(s.toString());
    }

    public static void w(String where, Throwable e) {
        StringBuffer s = new StringBuffer("W ");
        s.append(where);
        s.append(": ");
        s.append(String.valueOf(e));
        i(s.toString());
    }
}
