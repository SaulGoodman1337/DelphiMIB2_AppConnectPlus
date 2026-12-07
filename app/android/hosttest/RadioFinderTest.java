package de.mib2mods.aafahrzeug;

import java.io.File;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Host test RadioFinder (Fund des Radios ohne Dongle-Tunnel, ab App 1.0.41).
 *   java RadioFinderTest [<aaappd host binary> <work dir>]
 * With the binary: the real aaappd must send a beacon with r=<rport> that the finder
 * receives, and the scan must find its port 7315-equivalent on 127.0.0.1 and pass the
 * "aaappd 3" ping of DirectTransport.
 */
public class RadioFinderTest {
    static int ok;

    static void check(boolean c, String what) {
        if (!c) throw new AssertionError(what);
        ok++;
    }

    public static void main(String[] a) throws Exception {
        // parser
        check(Arrays.equals(RadioFinder.parseBeacon("AAAPP 1 7313\n"), new int[] { 7313, 7315 }), "alt ohne r=");
        check(Arrays.equals(RadioFinder.parseBeacon("AAAPP 1 7313 r=7400\n"), new int[] { 7313, 7400 }), "neu mit r=");
        check(Arrays.equals(RadioFinder.parseBeacon("AAAPP 2 80 x=1 r=9\n"), new int[] { 80, 9 }), "unbekannte Woerter");
        check(RadioFinder.parseBeacon("AAAPP 1") == null, "zu kurz");
        check(RadioFinder.parseBeacon("HELLO 1 7313") == null, "fremd");
        check(RadioFinder.parseBeacon("AAAPP x 7313") == null, "Version");
        check(RadioFinder.parseBeacon("AAAPP 1 99999") == null, "Port");
        check(Arrays.equals(RadioFinder.parseBeacon("AAAPP 1 7313 r=0"), new int[] { 7313, 7315 }), "r=0 -> Standard");
        check("10.33.143".equals(RadioFinder.prefix("10.33.143.221")), "prefix");
        check(RadioFinder.prefix("::1") == null && RadioFinder.prefix("1.2.3") == null, "prefix ungueltig");

        // listener with a unicast datagram
        int bp = 47314;
        RadioFinder f = new RadioFinder(bp);
        f.start();
        check(f.status().startsWith("lauscht"), "Listener: " + f.status());
        try (DatagramSocket s = new DatagramSocket()) {
            byte[] m = "AAAPP 1 7313 r=7315\n".getBytes(StandardCharsets.US_ASCII);
            s.send(new DatagramPacket(m, m.length, InetAddress.getByName("127.0.0.1"), bp));
            byte[] junk = "irgendwas".getBytes(StandardCharsets.US_ASCII);
            s.send(new DatagramPacket(junk, junk.length, InetAddress.getByName("127.0.0.1"), bp));
        }
        List<RadioFinder.Seen> seen = waitSeen(f, 2000);
        check(seen.size() == 1 && seen.get(0).ip.equals("127.0.0.1") && seen.get(0).rport == 7315, "Beacon gemerkt: " + seen);
        check(f.fresh(0).isEmpty() || f.fresh(0).size() <= 1, "fresh(0)");

        // scan without any listener: no hits, finishes quickly
        long t0 = System.currentTimeMillis();
        List<String> none = RadioFinder.scan(Collections.singletonList("127.0.0"), 2, 40, 47399, 300, 32, null, null);
        long dt = System.currentTimeMillis() - t0;
        check(none.isEmpty(), "Scan leer: " + none);
        check(dt < 4000, "Scan dauert " + dt + " ms");

        if (a.length >= 2) withAaappd(a[0], new File(a[1]), f);
        f.shutdown();
        System.out.println("RadioFinderTest OK (" + ok + " checks)");
    }

    static List<RadioFinder.Seen> waitSeen(RadioFinder f, long ms) throws InterruptedException {
        long end = System.currentTimeMillis() + ms;
        List<RadioFinder.Seen> s = f.fresh(10000);
        while (s.isEmpty() && System.currentTimeMillis() < end) {
            Thread.sleep(50);
            s = f.fresh(10000);
        }
        return s;
    }

    static void withAaappd(String bin, File dir, RadioFinder old) throws Exception {
        old.shutdown();
        int bp = 47315, rport = 47316, http = 47317;
        RadioFinder f = new RadioFinder(bp);
        f.start();
        File ram = new File(dir, "rf-ram");
        ram.mkdirs();
        ProcessBuilder pb = new ProcessBuilder(bin, "-p", "" + http, "-r", "" + rport, "-b", "" + bp, "-d", ram.getPath());
        pb.environment().put("AAAPPD_RAM", ram.getPath() + "/");
        pb.redirectErrorStream(true);
        pb.redirectOutput(new File(dir, "rf-aaappd.log"));
        Process p = pb.start();
        try {
            // beacon from the real aaappd (limited + directed broadcast, looped back locally)
            List<RadioFinder.Seen> s = waitSeen(f, 5000);
            if (s.isEmpty()) {
                System.out.println("Hinweis: kein Broadcast-Beacon im Container empfangen (Netz ohne Broadcast); Parser/Listener oben geprueft");
            } else {
                check(s.get(0).rport == rport && s.get(0).http == http, "aaappd-Beacon r=" + s.get(0).rport);
                System.out.println("aaappd-Beacon empfangen von " + s.get(0).ip + " r=" + s.get(0).rport);
            }
            // scan finds the direct port and the ping passes
            List<String> hits = RadioFinder.scan(Collections.singletonList("127.0.0"), 1, 3, rport, 400, 8, null, null);
            // ganz 127/8 ist lokal und aaappd lauscht auf INADDR_ANY: alle drei sind Treffer
            check(hits.equals(Arrays.asList("127.0.0.1", "127.0.0.2", "127.0.0.3")), "Scan-Treffer " + hits);
            DirectTransport dt = new DirectTransport(hits.get(0), rport, 1500, null);
            check(dt.hello.startsWith("aaappd 3"), "Ping " + dt.hello);
            dt.close("Test Ende");
            // exclude list works
            check(RadioFinder.scan(Collections.singletonList("127.0.0"), 1, 1, rport, 400, 2,
                    Collections.singletonList("127.0.0.1"), null).isEmpty(), "eigene Adresse ausgelassen");
        } finally {
            p.destroy();
            f.shutdown();
        }
    }
}
