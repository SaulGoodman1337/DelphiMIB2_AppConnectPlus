package de.mib2mods.aafahrzeug;

import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/**
 * End-to-end: RadioFiles over DirectTransport against the real aaappd v3
 * (built for the host by run.sh, fake /ramdisk/sdmods and card in a temp dir).
 *   java DirectTransportTest <aaappd> <tmpdir>
 */
public class DirectTransportTest {
    static int fail;

    static void chk(boolean c, String what) {
        if (!c) { System.out.println("FAIL " + what); fail = 1; }
    }

    public static void main(String[] a) throws Exception {
        File t = new File(a[1]), ram = new File(t, "ram"), card = new File(t, "card");
        new File(ram, "aaapp").mkdirs();
        new File(card, "mods/log").mkdirs();
        Files.write(new File(ram, "card").toPath(), (card.getPath() + "\n").getBytes());
        ProcessBuilder pb = new ProcessBuilder(a[0], "-p", "27313", "-r", "27315", "-b", "0", "-d", new File(ram, "aaapp").getPath());
        pb.environment().put("AAAPPD_RAM", ram.getPath() + "/");
        pb.redirectErrorStream(true).redirectOutput(new File(t, "aaappd.log"));
        Process p = pb.start();
        try {
            Thread.sleep(600);
            String wl = new String(Files.readAllBytes(new File(ram, "aaapp/wlan.txt").toPath()));
            DirectTransport.WlanInfo wi = DirectTransport.WlanInfo.parse(wl);
            chk(wi != null && wi.rport == 27315 && wi.ips.length >= 1, "wlan.txt " + wl);
            DirectTransport d = new DirectTransport("127.0.0.1", 27315, 1500, null);
            chk(d.hello.startsWith("aaappd 3"), "hello " + d.hello);
            RadioFiles f = new RadioFiles(d);
            f.pollMs = 2;
            chk(f.info().contains("direkt"), "info");
            byte[] blob = new byte[300_000];
            new Random(7).nextBytes(blob);
            long t0 = System.nanoTime();
            f.write("mods/x/big.bin", blob);
            byte[] back = f.read("mods/x/big.bin", null);
            long ms = (System.nanoTime() - t0) / 1_000_000;
            chk(Arrays.equals(blob, back), "write+read 300 kB");
            System.out.println("300 kB schreiben + lesen: " + ms + " ms");
            List<String> l = f.list("mods/x");
            chk(l.contains("big.bin"), "list " + l);
            chk(d.request("limit=50 osm").startsWith("ok"), "limit");
            chk(new String(Files.readAllBytes(new File(ram, "aaapp/limit.txt").toPath())).equals("50 osm\n"), "limit.txt");
            chk(d.request("?").startsWith("ok aa=1 direct"), "probe");
            // radio gone -> IOException, link closed
            p.destroy();
            p.waitFor();
            boolean threw = false;
            try {
                Thread.sleep(200);
                d.request("?");
            } catch (java.io.IOException e) {
                threw = true;
            }
            chk(threw && !d.isOpen(), "drop detected");
        } finally {
            p.destroy();
        }
        System.out.println(fail == 0 ? "OK DirectTransport + aaappd v3" : "FAIL");
        System.exit(fail);
    }
}
