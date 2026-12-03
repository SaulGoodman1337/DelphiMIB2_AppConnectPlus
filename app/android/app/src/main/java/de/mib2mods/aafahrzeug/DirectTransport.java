package de.mib2mods.aafahrzeug;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Base64;

/**
 * Direct WLAN link to aaappd v3 on the radio (TCP port 7315), used when the
 * radio is a client in the aa-proxy WLAN, the same network as the phone.
 *
 * It speaks to RadioFiles exactly like the dongle hook does, so every file
 * operation, the flash and the "key=value" messages work unchanged:
 *   "?"           -> 'P' ping frame, answer "ok aa=1 direct bq=0 <text>"
 *   "b:<base64>"  -> 'B' frame with the raw RadioFiles request, answer "ok aa=1 bq=0"
 *   "get"         -> "r more=0\n" + one base64 line per 'B' answer received so far
 *   "key=value"   -> 'M' frame, waits for 'M' "ok" (answer "ok aa=1") or "err .."
 * Frames on the wire (both directions): u16 length big endian, type byte, data.
 *
 * A reader thread collects answers. Any I/O error, a dead reader or a ping
 * without answer within the timeout closes the link; the caller then falls back
 * to the dongle tunnel. Pure Java (hosttest/DirectTransportTest.java).
 */
public final class DirectTransport implements RadioFiles.Transport {
    /** Hook for Android: binds the socket to the WLAN network before connect. */
    public interface Binder {
        void bind(Socket s) throws IOException;
    }

    public final String host;
    public final int port;
    private final Socket sock;
    private final OutputStream out;
    private final ArrayDeque<byte[]> answers = new ArrayDeque<>();
    private final ArrayDeque<String> texts = new ArrayDeque<>();   // 'P' and 'M' replies
    private volatile boolean closed;
    private volatile String closeReason = "";
    public volatile String hello = "";
    public volatile long lastRx;
    int replyTimeoutMs = 2500;

    public DirectTransport(String host, int port, int connectTimeoutMs, Binder binder) throws IOException {
        this.host = host;
        this.port = port;
        Socket s = new Socket();
        try {
            if (binder != null) binder.bind(s);
            s.setTcpNoDelay(true);
            s.setKeepAlive(true);
            s.connect(new InetSocketAddress(host, port), connectTimeoutMs);
            sock = s;
            out = s.getOutputStream();
        } catch (IOException e) {
            try { s.close(); } catch (IOException ignored) { }
            throw e;
        }
        Thread t = new Thread(this::readLoop, "direct-rx");
        t.setDaemon(true);
        t.start();
        String h = text('P', new byte[0]);
        if (!h.startsWith("aaappd 3")) {
            close("unerwartete Antwort: " + h);
            throw new IOException("kein aaappd 3 auf " + host + ":" + port + " (" + h + ")");
        }
        hello = h;
    }

    public boolean isOpen() {
        return !closed;
    }

    public String closeReason() {
        return closeReason;
    }

    public void close(String why) {
        if (closed) return;
        closeReason = why;
        closed = true;
        try { sock.close(); } catch (IOException ignored) { }
        synchronized (this) { notifyAll(); }
    }

    private void readLoop() {
        try {
            DataInputStream in = new DataInputStream(sock.getInputStream());
            for (;;) {
                int len = in.readUnsignedShort();
                if (len < 1) throw new IOException("leerer Rahmen");
                byte[] f = new byte[len];
                in.readFully(f);
                lastRx = System.currentTimeMillis();
                byte[] d = new byte[len - 1];
                System.arraycopy(f, 1, d, 0, d.length);
                synchronized (this) {
                    if (f[0] == 'B') answers.add(d);
                    else texts.add((char) f[0] + new String(d, StandardCharsets.US_ASCII));
                    notifyAll();
                }
            }
        } catch (IOException e) {
            close("WLAN-Verbindung getrennt (" + e.getClass().getSimpleName() + ")");
        }
    }

    private synchronized void send(char type, byte[] d) throws IOException {
        if (closed) throw new IOException(closeReason);
        if (d.length + 1 > 9000) throw new IOException("Rahmen zu gross");
        byte[] f = new byte[d.length + 3];
        f[0] = (byte) ((d.length + 1) >> 8);
        f[1] = (byte) (d.length + 1);
        f[2] = (byte) type;
        System.arraycopy(d, 0, f, 3, d.length);
        try {
            out.write(f);
            out.flush();
        } catch (IOException e) {
            close("Senden fehlgeschlagen (" + e.getMessage() + ")");
            throw e;
        }
    }

    /** Sends a 'P' or 'M' frame and waits for the reply of the same type. */
    private String text(char type, byte[] d) throws IOException {
        synchronized (this) { texts.clear(); }
        send(type, d);
        long end = System.currentTimeMillis() + replyTimeoutMs;
        synchronized (this) {
            for (;;) {
                while (!texts.isEmpty()) {
                    String t = texts.poll();
                    if (t.charAt(0) == type) return t.substring(1);
                }
                if (closed) throw new IOException(closeReason);
                long w = end - System.currentTimeMillis();
                if (w <= 0) {
                    close("keine Antwort in " + replyTimeoutMs + " ms");
                    throw new IOException("Radio antwortet nicht ueber WLAN");
                }
                try {
                    wait(w);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IOException("unterbrochen");
                }
            }
        }
    }

    @Override
    public String request(String p) throws IOException {
        if (closed) throw new IOException(closeReason);
        if (p.equals("?")) return "ok aa=1 direct bq=0 " + text('P', new byte[0]);
        if (p.equals("get")) {
            StringBuilder b = new StringBuilder("r more=0\n");
            synchronized (this) {
                while (!answers.isEmpty()) b.append(Base64.getEncoder().encodeToString(answers.poll())).append('\n');
            }
            return b.toString();
        }
        if (p.startsWith("b:")) {
            send('B', Base64.getDecoder().decode(p.substring(2)));
            return "ok aa=1 bq=0 direct";
        }
        String r = text('M', p.getBytes(StandardCharsets.US_ASCII));
        return r.equals("ok") ? "ok aa=1 direct" : "err " + r;
    }

    /** Parses wlan.txt ("ip=a,b rport=7315 http=7313 v=3 t=..."): addresses, port. */
    public static final class WlanInfo {
        public final String[] ips;
        public final int rport;
        public final long t;

        WlanInfo(String[] ips, int rport, long t) {
            this.ips = ips;
            this.rport = rport;
            this.t = t;
        }

        public static WlanInfo parse(String s) {
            String ip = "";
            int rp = 0;
            long t = 0;
            for (String w : s.trim().split("\\s+")) {
                if (w.startsWith("ip=")) ip = w.substring(3);
                else if (w.startsWith("rport=")) rp = parseInt(w.substring(6));
                else if (w.startsWith("t=")) t = parseInt(w.substring(2));
            }
            if (ip.isEmpty() || rp <= 0) return null;
            return new WlanInfo(ip.split(","), rp, t);
        }

        private static int parseInt(String v) {
            try {
                return Integer.parseInt(v);
            } catch (NumberFormatException e) {
                return 0;
            }
        }
    }
}
