package de.mib2mods.aafahrzeug;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * Minimal WebSocket client (RFC 6455, text frames only, no TLS, no
 * extensions) for the aa-proxy-rs endpoint /ws. Pure Java, so the host test
 * (hosttest/WsLinkTest.java) runs it without Android.
 *
 * Protocol of aa-proxy-rs (src/web.rs): the client sends
 * {"type":"script_event","topic":T,"payload":P}; if a WASM hook handles the
 * topic, the server answers that client with {"type":"event","topic":T,
 * "payload":R}. Without a hook nothing comes back.
 */
public final class WsLink implements AutoCloseable {
    /** Lets Android bind the socket to the WLAN before it connects. */
    public interface SocketSetup {
        void prepare(Socket s) throws IOException;
    }

    private final Socket socket;
    private final InputStream in;
    private final OutputStream out;
    private final SecureRandom rnd = new SecureRandom();

    public WsLink(String host, int port, String path, int timeoutMs, SocketSetup setup) throws IOException {
        this(connect(host, port, timeoutMs, setup), host, path, timeoutMs);
    }

    private static Socket connect(String host, int port, int timeoutMs, SocketSetup setup) throws IOException {
        Socket s = new Socket();
        try {
            if (setup != null) setup.prepare(s);
            s.connect(new InetSocketAddress(host, port), timeoutMs);
            return s;
        } catch (IOException | RuntimeException e) {
            try { s.close(); } catch (IOException ignored) { }
            throw e;
        }
    }

    /**
     * WebSocket over an already connected socket, e.g. one the aa-proxy-rs
     * reverse bridge opened to the phone (dongle -> phone:9998 -> dongle 127.0.0.1:80).
     */
    public WsLink(Socket s, String host, String path, int timeoutMs) throws IOException {
        try {
            s.setSoTimeout(timeoutMs);
            s.setTcpNoDelay(true);
            in = s.getInputStream();
            out = s.getOutputStream();
            byte[] k = new byte[16];
            rnd.nextBytes(k);
            String key = Base64.getEncoder().encodeToString(k);
            out.write(("GET " + path + " HTTP/1.1\r\nHost: " + host + "\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
                + "Sec-WebSocket-Key: " + key + "\r\nSec-WebSocket-Version: 13\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            out.flush();
            String head = readHead();
            if (!head.startsWith("HTTP/1.1 101")) {
                int e = head.indexOf('\r');
                throw new IOException("kein WebSocket: " + (e > 0 ? head.substring(0, e) : head));
            }
        } catch (IOException | RuntimeException e) {
            try { s.close(); } catch (IOException ignored) { }
            throw e;
        }
        socket = s;
    }

    private String readHead() throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        int st = 0;
        while (st < 4) {
            int c = in.read();
            if (c < 0) throw new EOFException("Verbindung beim Aufbau geschlossen");
            b.write(c);
            st = (c == '\r' && (st == 0 || st == 2)) || (c == '\n' && (st == 1 || st == 3)) ? st + 1 : (c == '\r' ? 1 : 0);
            if (b.size() > 8192) throw new IOException("Antwortkopf zu lang");
        }
        return new String(b.toByteArray(), StandardCharsets.ISO_8859_1);
    }

    /** One masked frame; opcode 1 = text, 9 = ping, 10 = pong, 8 = close. */
    private synchronized void frame(int opcode, byte[] data) throws IOException {
        ByteArrayOutputStream f = new ByteArrayOutputStream(data.length + 14);
        f.write(0x80 | opcode);
        if (data.length < 126) f.write(0x80 | data.length);
        else if (data.length < 65536) {
            f.write(0x80 | 126);
            f.write(data.length >> 8);
            f.write(data.length);
        } else throw new IOException("Nachricht zu lang");
        byte[] m = new byte[4];
        rnd.nextBytes(m);
        f.write(m, 0, 4);
        for (int i = 0; i < data.length; i++) f.write(data[i] ^ m[i & 3]);
        out.write(f.toByteArray());
        out.flush();
    }

    public void sendText(String text) throws IOException {
        frame(1, text.getBytes(StandardCharsets.UTF_8));
    }

    private int need() throws IOException {
        int c = in.read();
        if (c < 0) throw new EOFException("Verbindung geschlossen");
        return c;
    }

    /**
     * Next text message. Pings are answered, other control frames skipped.
     * Throws java.net.SocketTimeoutException after timeoutMs without data.
     */
    public String readText(int timeoutMs) throws IOException {
        socket.setSoTimeout(timeoutMs);
        ByteArrayOutputStream msg = new ByteArrayOutputStream();
        for (;;) {
            int b0 = need(), b1 = need();
            long len = b1 & 0x7f;
            if (len == 126) len = (need() << 8) | need();
            else if (len == 127) {
                len = 0;
                for (int i = 0; i < 8; i++) len = (len << 8) | need();
            }
            if (len < 0 || len > (1 << 20)) throw new IOException("Frame zu gross");
            byte[] mask = null;
            if ((b1 & 0x80) != 0) {
                mask = new byte[4];
                for (int i = 0; i < 4; i++) mask[i] = (byte) need();
            }
            byte[] d = new byte[(int) len];
            for (int o = 0; o < d.length; ) {
                int n = in.read(d, o, d.length - o);
                if (n < 0) throw new EOFException("Verbindung geschlossen");
                o += n;
            }
            if (mask != null) for (int i = 0; i < d.length; i++) d[i] ^= mask[i & 3];
            int op = b0 & 0x0f;
            if (op == 8) throw new EOFException("vom Dongle geschlossen");
            if (op == 9) {
                frame(10, d);
                continue;
            }
            if (op == 10) continue;
            msg.write(d, 0, d.length);            // text, binary or continuation
            if ((b0 & 0x80) != 0) return new String(msg.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    @Override
    public void close() {
        try {
            frame(8, new byte[0]);
        } catch (IOException ignored) {
        }
        try {
            socket.close();
        } catch (IOException ignored) {
        }
    }

    // ---- message helpers for the aa-proxy-rs JSON envelope ----

    static String jsonString(String s) {
        StringBuilder b = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') b.append('\\').append(c);
            else if (c < 0x20 || c > 0x7e) b.append(String.format("\\u%04x", (int) c));
            else b.append(c);
        }
        return b.append('"').toString();
    }

    public static String scriptEvent(String topic, String payload) {
        return "{\"type\":\"script_event\",\"topic\":" + jsonString(topic) + ",\"payload\":" + jsonString(payload) + "}";
    }

    /** Value of a top level string member, or null. Enough for the flat objects aa-proxy-rs sends. */
    static String jsonField(String json, String name) {
        String k = "\"" + name + "\"";
        int i = json.indexOf(k);
        if (i < 0) return null;
        i = json.indexOf(':', i + k.length());
        if (i < 0) return null;
        i++;
        while (i < json.length() && json.charAt(i) == ' ') i++;
        if (i >= json.length() || json.charAt(i) != '"') return null;
        StringBuilder b = new StringBuilder();
        for (i++; i < json.length(); i++) {
            char c = json.charAt(i);
            if (c == '"') return b.toString();
            if (c == '\\' && i + 1 < json.length()) {
                char e = json.charAt(++i);
                if (e == 'n') b.append('\n');
                else if (e == 't') b.append('\t');
                else if (e == 'u' && i + 4 < json.length()) {
                    b.append((char) Integer.parseInt(json.substring(i + 1, i + 5), 16));
                    i += 4;
                } else b.append(e);
            } else b.append(c);
        }
        return null;
    }

    /**
     * Sends one script event and waits for the event answer with the same
     * topic (other messages, e.g. the "system connected" greeting, are
     * skipped). Returns the answer payload.
     */
    public String request(String topic, String payload, int timeoutMs) throws IOException {
        sendText(scriptEvent(topic, payload));
        long end = System.currentTimeMillis() + timeoutMs;
        for (;;) {
            long left = end - System.currentTimeMillis();
            if (left <= 0) throw new java.net.SocketTimeoutException("keine Antwort");
            String m = readText((int) left);
            if ("event".equals(jsonField(m, "type")) && topic.equals(jsonField(m, "topic"))) {
                String p = jsonField(m, "payload");
                return p == null ? "" : p;
            }
        }
    }
}
