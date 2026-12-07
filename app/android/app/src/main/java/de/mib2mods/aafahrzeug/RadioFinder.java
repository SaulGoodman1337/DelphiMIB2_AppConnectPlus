package de.mib2mods.aafahrzeug;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Finds aaappd v3 on the radio in a WLAN WITHOUT the dongle tunnel (ab App 1.0.41,
 * Thread "Tunnel App zum Radio ohne MITM", 07.12.2026).
 *
 * Until 1.0.40 the app learned the radio address only from ram/aaapp/wlan.txt, read
 * through the dongle tunnel, and the tunnel needs aa-proxy-rs with mitm=true (WASM hook).
 * Without MITM the direct WLAN path could therefore never start. Two ways that need
 * neither the dongle nor the tunnel:
 *
 * 1. UDP beacon (passive, instant): aaappd has always sent "AAAPP 1 <http>" every 2 s to
 *    255.255.255.255:7314 (aaappd.c beacon()); from the next SD build also to the directed
 *    broadcast of each interface and with " r=<rport>". The phone is the access point of
 *    its hotspot, so the broadcast reaches its AP interface; a socket on 0.0.0.0:7314
 *    receives it, no permission besides INTERNET needed. Old beacons without r= mean
 *    rport 7315 (aaappd default, wlan.sh -r 7315).
 * 2. Scan (active, fallback): TCP connect to port 7315 on every host of each local IPv4
 *    /24 (hotspot interface, e.g. 10.33.143.0/24), 32 in parallel, 400 ms each, so a
 *    full /24 takes about 3 s. The caller checks every hit with the "P" ping of
 *    DirectTransport ("aaappd 3"), so another device with an open 7315 is harmless.
 *
 * Pure Java (hosttest/RadioFinderTest.java); the Android part (which network a socket
 * uses) is passed in as {@link DirectTransport.Binder} chooser.
 */
public final class RadioFinder {
    public static final int BEACON_PORT = 7314;
    public static final int DEFAULT_RPORT = 7315;

    /** One radio seen by beacon. */
    public static final class Seen {
        public final String ip;
        public final int http;
        public final int rport;
        public final long at;

        Seen(String ip, int http, int rport, long at) {
            this.ip = ip;
            this.http = http;
            this.rport = rport;
            this.at = at;
        }

        @Override
        public String toString() {
            return ip + ":" + rport;
        }
    }

    /** Chooses the socket binding per target address (null = unbound, normal routing). */
    public interface BinderFor {
        DirectTransport.Binder binderFor(String ip);
    }

    private final int port;
    private final Map<String, Seen> seen = Collections.synchronizedMap(new LinkedHashMap<String, Seen>());
    private volatile DatagramSocket sock;
    private volatile String status = "aus";
    private volatile int beacons;
    private volatile boolean stop;

    public RadioFinder(int port) {
        this.port = port;
    }

    /**
     * Parses a beacon line: "AAAPP &lt;v&gt; &lt;http&gt;[ r=&lt;rport&gt;][ ...]".
     * Returns {http, rport} or null when it is not an aaappd beacon.
     */
    public static int[] parseBeacon(String s) {
        if (s == null) return null;
        String[] w = s.trim().split("\\s+");
        if (w.length < 3 || !"AAAPP".equals(w[0])) return null;
        int v = num(w[1]);
        int http = num(w[2]);
        if (v < 1 || http <= 0 || http > 65535) return null;
        int rp = DEFAULT_RPORT;
        for (int i = 3; i < w.length; i++) {
            if (w[i].startsWith("r=")) {
                int r = num(w[i].substring(2));
                if (r > 0 && r <= 65535) rp = r;
            }
        }
        return new int[] { http, rp };
    }

    private static int num(String v) {
        try {
            return Integer.parseInt(v);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** Starts the UDP listener (idempotent). */
    public synchronized void start() {
        if (sock != null && !sock.isClosed()) return;
        stop = false;
        try {
            DatagramSocket s = new DatagramSocket(null);
            s.setReuseAddress(true);
            s.setBroadcast(true);
            s.bind(new InetSocketAddress(port));
            sock = s;
            status = "lauscht auf UDP " + port;
        } catch (SocketException e) {
            status = "UDP " + port + " nicht nutzbar: " + e.getMessage();
            return;
        }
        Thread t = new Thread(this::loop, "radio-beacon-" + port);
        t.setDaemon(true);
        t.start();
    }

    public synchronized void shutdown() {
        stop = true;
        if (sock != null) sock.close();
        sock = null;
        status = "aus";
    }

    private void loop() {
        byte[] buf = new byte[256];
        DatagramSocket s = sock;
        while (!stop && s != null && !s.isClosed()) {
            DatagramPacket p = new DatagramPacket(buf, buf.length);
            try {
                s.receive(p);
            } catch (IOException e) {
                if (!stop) status = "UDP-Fehler: " + e.getMessage();
                return;
            }
            InetAddress a = p.getAddress();
            if (!(a instanceof Inet4Address)) continue;
            int[] b = parseBeacon(new String(p.getData(), 0, p.getLength(), StandardCharsets.US_ASCII));
            if (b == null) continue;
            String ip = a.getHostAddress();
            seen.put(ip, new Seen(ip, b[0], b[1], System.currentTimeMillis()));
            beacons++;
            status = "Beacon von " + ip + " (" + beacons + " empfangen)";
        }
    }

    public String status() {
        return status;
    }

    /** Radios whose beacon arrived within maxAgeMs, newest first. */
    public List<Seen> fresh(long maxAgeMs) {
        long now = System.currentTimeMillis();
        List<Seen> out = new ArrayList<>();
        synchronized (seen) {
            for (Seen s : seen.values()) if (now - s.at <= maxAgeMs) out.add(s);
        }
        Collections.sort(out, (x, y) -> Long.compare(y.at, x.at));
        return out;
    }

    /** Test hook: pretend a beacon arrived. */
    void remember(String ip, int http, int rport) {
        seen.put(ip, new Seen(ip, http, rport, System.currentTimeMillis()));
    }

    /**
     * The "a.b.c" prefixes of all local IPv4 interfaces with a /24 or smaller network
     * (larger nets are scanned only in their own /24), without loopback and the
     * addresses in skip. Order: as reported by the system.
     */
    public static List<String> localPrefixes(Iterable<String> skipPrefixes) {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        try {
            Enumeration<NetworkInterface> e = NetworkInterface.getNetworkInterfaces();
            while (e != null && e.hasMoreElements()) {
                NetworkInterface ni = e.nextElement();
                try {
                    if (!ni.isUp() || ni.isLoopback()) continue;
                } catch (SocketException ignored) {
                    continue;
                }
                for (InterfaceAddress ia : ni.getInterfaceAddresses()) {
                    if (!(ia.getAddress() instanceof Inet4Address)) continue;
                    if (ia.getNetworkPrefixLength() < 16) continue;   // mobile data /8 etc. are not a WLAN
                    String p = prefix(ia.getAddress().getHostAddress());
                    if (p != null) out.add(p);
                }
            }
        } catch (SocketException ignored) {
        }
        if (skipPrefixes != null) for (String s : skipPrefixes) out.remove(s);
        return new ArrayList<>(out);
    }

    /** "10.33.143.7" -> "10.33.143"; null for anything that is not dotted IPv4. */
    public static String prefix(String ip) {
        if (ip == null) return null;
        int k = ip.lastIndexOf('.');
        if (k <= 0 || ip.split("\\.").length != 4) return null;
        return ip.substring(0, k);
    }

    /**
     * Scans hosts first..last of each prefix for an open TCP port. Returns the addresses
     * that accepted a connection (the caller verifies them with the aaappd ping).
     */
    public static List<String> scan(List<String> prefixes, int first, int last, int port, int timeoutMs,
                                    int threads, Iterable<String> exclude, BinderFor binders) {
        LinkedHashSet<String> ex = new LinkedHashSet<>();
        if (exclude != null) for (String s : exclude) ex.add(s);
        List<String> targets = new ArrayList<>();
        for (String p : prefixes) for (int h = first; h <= last; h++) {
            String ip = p + "." + h;
            if (!ex.contains(ip)) targets.add(ip);
        }
        List<String> hits = Collections.synchronizedList(new ArrayList<String>());
        if (targets.isEmpty()) return hits;
        ExecutorService pool = Executors.newFixedThreadPool(Math.max(1, Math.min(threads, targets.size())), r -> {
            Thread t = new Thread(r, "radio-scan");
            t.setDaemon(true);
            return t;
        });
        List<Future<?>> fs = new ArrayList<>();
        for (String ip : targets) {
            fs.add(pool.submit(() -> {
                Socket s = new Socket();
                try {
                    DirectTransport.Binder b = binders == null ? null : binders.binderFor(ip);
                    if (b != null) b.bind(s);
                    s.connect(new InetSocketAddress(ip, port), timeoutMs);
                    hits.add(ip);
                } catch (IOException ignored) {
                } finally {
                    try { s.close(); } catch (IOException ignored) { }
                }
            }));
        }
        pool.shutdown();
        try {
            pool.awaitTermination((long) timeoutMs * (targets.size() / Math.max(1, threads) + 2) + 2000, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        pool.shutdownNow();
        // keep the order of the targets (deterministic for tests and logs)
        List<String> ordered = new ArrayList<>();
        for (String ip : targets) if (hits.contains(ip)) ordered.add(ip);
        return ordered;
    }
}
