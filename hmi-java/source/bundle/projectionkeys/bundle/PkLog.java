package projectionkeys.bundle;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;

/** Background SD log and mode-file cache. The key thread never touches the SD card.
 * Writes only to /sdc1/projectionkeys/pk.log (FAT SD card), capped at 256 KiB. */
final class PkLog implements Runnable {
    static final String DIR = "/sdc1/projectionkeys";
    private static final String[] q = new String[128];
    private static int head, tail, count, dropped;
    static volatile boolean armed;
    static volatile boolean stop;

    static String s(Object a, Object b) { return new StringBuffer().append(a).append(b).toString(); }

    private static final PkLog I = new PkLog();
    static void log(String s) { I.put(s); }
    static Runnable runner() { return I; }

    private synchronized void put(String s) {
        if (count == q.length) { dropped++; return; }
        q[tail] = new StringBuffer().append(System.currentTimeMillis()).append(' ').append(s).toString();
        tail = (tail + 1) % q.length; count++;
        notify();
    }

    /** Next queued line or null after at most one second. Synchronized method: no monitor blocks in this class. */
    private synchronized String take() throws InterruptedException {
        if (count == 0) wait(1000);
        if (count == 0) return null;
        String line = q[head]; q[head] = null; head = (head + 1) % q.length; count--;
        return line;
    }

    private synchronized int lost() { int n = dropped; dropped = 0; return n; }

    public void run() {
        long nextMode = 0; boolean lastArmed = false;
        try {
            while (!stop) {
                String line = I.take();
                long now = System.currentTimeMillis();
                if (now >= nextMode) {
                    boolean a = readMode(); armed = a; nextMode = now + 2000;
                    if (a != lastArmed) { lastArmed = a; write(a ? "MODE ACTIVE" : "MODE OFF"); }
                }
                int n = I.lost();
                if (n > 0) write(s("LOG_DROPPED ", String.valueOf(n)));
                if (line != null) write(line);
            }
        } catch (Throwable e) { armed = false; }
    }

    static boolean readMode() {
        FileInputStream f = null;
        try {
            f = new FileInputStream(DIR.concat("/mode.txt"));
            byte[] b = new byte[8]; int n = f.read(b);
            if (n < 6 || b[0] != 'A' || b[1] != 'C' || b[2] != 'T' || b[3] != 'I' || b[4] != 'V' || b[5] != 'E') return false;
            return n == 6 || b[6] == '\n' || b[6] == '\r';
        } catch (Throwable e) { return false; }
        finally { if (f != null) try { f.close(); } catch (Throwable e) { } }
    }

    private static void write(String line) {
        FileOutputStream o = null;
        try {
            File d = new File(DIR);
            if (!d.isDirectory()) return;
            File f = new File(d, "pk.log");
            if (f.length() > 262144) return;
            o = new FileOutputStream(f.getPath(), true);
            o.write(line.concat("\n").getBytes());
        } catch (Throwable e) {
        } finally { if (o != null) try { o.close(); } catch (Throwable e) { } }
    }
}
