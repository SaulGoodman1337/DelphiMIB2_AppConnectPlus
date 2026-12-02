package aareboot;

import java.io.File;

/** Host test: a request is consumed (renamed away) so it fires once per file. */
public final class HostTest {
    public static void main(String[] a) throws Exception {
        File dir = new File(a[0]);
        File req = new File(dir, "hmi_reboot.req"), done = new File(dir, "hmi_reboot.done");
        new java.io.FileOutputStream(req).close();
        boolean first = Component.consume(req, done);
        boolean gone = !req.exists() && done.exists();
        new java.io.FileOutputStream(req).close();
        boolean again = Component.consume(req, done) && !req.exists() && done.exists();
        if (!first || !gone || !again) throw new AssertionError(first + " " + gone + " " + again);
        System.out.println("aareboot host test: 3 checks ok");
    }
}
