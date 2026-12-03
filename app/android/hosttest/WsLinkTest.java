package de.mib2mods.aafahrzeug;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/** Host test of WsLink against a small in-process WebSocket server that behaves like aa-proxy-rs /ws. */
public final class WsLinkTest {
    static int n;

    static void check(boolean ok, String what) {
        n++;
        if (!ok) throw new AssertionError("FAIL " + n + ": " + what);
    }

    static final List<String> got = new ArrayList<>();
    static volatile boolean masked = true, hookInstalled = true;

    static void sendFrame(OutputStream o, int op, byte[] d, boolean fin) throws Exception {
        ByteArrayOutputStream f = new ByteArrayOutputStream();
        f.write((fin ? 0x80 : 0) | op);
        if (d.length < 126) f.write(d.length);
        else {
            f.write(126);
            f.write(d.length >> 8);
            f.write(d.length);
        }
        f.write(d);
        o.write(f.toByteArray());
        o.flush();
    }

    static byte[] readFrame(InputStream in, int[] op) throws Exception {
        int b0 = in.read(), b1 = in.read();
        if (b0 < 0 || b1 < 0) return null;
        if ((b1 & 0x80) == 0) masked = false;
        int len = b1 & 0x7f;
        if (len == 126) len = (in.read() << 8) | in.read();
        byte[] m = new byte[4];
        for (int i = 0; i < 4; i++) m[i] = (byte) in.read();
        byte[] d = new byte[len];
        for (int i = 0; i < len; i++) d[i] = (byte) (in.read() ^ m[i & 3]);
        op[0] = b0 & 15;
        return d;
    }

    static void serve(Socket s) {
        try (Socket c = s) {
            InputStream in = c.getInputStream();
            OutputStream o = c.getOutputStream();
            StringBuilder head = new StringBuilder();
            while (!head.toString().endsWith("\r\n\r\n")) head.append((char) in.read());
            String key = null;
            for (String l : head.toString().split("\r\n")) if (l.startsWith("Sec-WebSocket-Key: ")) key = l.substring(19);
            if (!head.toString().startsWith("GET /ws HTTP/1.1\r\n") || key == null) {
                o.write("HTTP/1.1 404 Not Found\r\n\r\n".getBytes());
                return;
            }
            String acc = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1")
                .digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").getBytes()));
            o.write(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: " + acc + "\r\n\r\n").getBytes());
            sendFrame(o, 1, "{\"type\":\"event\",\"topic\":\"system\",\"payload\":\"connected\"}".getBytes(), true);
            int[] op = new int[1];
            for (;;) {
                byte[] d = readFrame(in, op);
                if (d == null || op[0] == 8) return;
                if (op[0] == 10) {
                    got.add("pong:" + new String(d));
                    continue;
                }
                String m = new String(d, StandardCharsets.UTF_8);
                synchronized (got) {
                    got.add(m);
                }
                if (!hookInstalled) continue;       // aa-proxy-rs without the hook: nothing comes back
                String p = WsLink.jsonField(m, "payload");
                sendFrame(o, 9, "hb".getBytes(), true);                                    // ping in between
                sendFrame(o, 1, "{\"type\":\"event\",\"topic\":\"other\",\"payload\":\"x\"}".getBytes(), true);
                byte[] a = ("{\"type\":\"event\",\"topic\":\"mib2link\",\"payload\":\"ok aa=1 q=1 echo=" + p.replace("\"", "\\\"") + "\"}").getBytes(StandardCharsets.UTF_8);
                sendFrame(o, 1, java.util.Arrays.copyOfRange(a, 0, 10), false);            // fragmented answer
                sendFrame(o, 0, java.util.Arrays.copyOfRange(a, 10, a.length), true);
            }
        } catch (Exception e) {
            // client went away
        }
    }

    public static void main(String[] args) throws Exception {
        check(WsLink.scriptEvent("mib2link", "limit=80 osm").equals("{\"type\":\"script_event\",\"topic\":\"mib2link\",\"payload\":\"limit=80 osm\"}"), "envelope");
        check(WsLink.jsonString("a\"b\\c\n").equals("\"a\\\"b\\\\c\\u000a\""), "json escaping");
        check("x y".equals(WsLink.jsonField("{\"type\":\"event\",\"topic\":\"t\",\"payload\":\"x y\"}", "payload")), "field");
        check("a\"b".equals(WsLink.jsonField("{\"payload\": \"a\\\"b\"}", "payload")), "escaped quote");
        check(WsLink.jsonField("{\"type\":\"event\"}", "payload") == null, "missing field");

        ServerSocket srv = new ServerSocket(0, 5, java.net.InetAddress.getLoopbackAddress());
        Thread t = new Thread(() -> {
            for (;;) {
                try {
                    final Socket s = srv.accept();
                    new Thread(() -> serve(s)).start();
                } catch (Exception e) {
                    return;
                }
            }
        });
        t.setDaemon(true);
        t.start();
        int port = srv.getLocalPort();
        final boolean[] prepared = new boolean[1];
        try (WsLink w = new WsLink("127.0.0.1", port, "/ws", 2000, s -> prepared[0] = !s.isConnected())) {
            check(prepared[0], "socket setup runs before connect");
            String r = w.request("mib2link", "limit=80 osm", 2000);
            check(r.equals("ok aa=1 q=1 echo=limit=80 osm"), "answer through greeting, ping, foreign topic and fragments: " + r);
            check(masked, "client frames are masked");
            check(got.contains("{\"type\":\"script_event\",\"topic\":\"mib2link\",\"payload\":\"limit=80 osm\"}"), "server got the envelope");
            r = w.request("mib2link", "limit=frei osm", 2000);
            check(r.endsWith("echo=limit=frei osm"), "second request on the same connection");
            Thread.sleep(100);
            check(got.contains("pong:hb"), "ping answered with pong");
            String big = "k=" + new String(new char[198]).replace('\0', 'x');
            check(w.request("mib2link", big, 2000).endsWith(big), "200 character message (16 bit length)");
            hookInstalled = false;
            boolean timeout = false;
            long t0 = System.currentTimeMillis();
            try {
                w.request("mib2link", "limit=30 osm", 400);
            } catch (java.net.SocketTimeoutException e) {
                timeout = true;
            }
            check(timeout && System.currentTimeMillis() - t0 < 1500, "no hook: timeout");
        }
        boolean refused = false;
        try {
            new WsLink("127.0.0.1", port, "/nope", 1000, null).close();
        } catch (java.io.IOException e) {
            refused = e.getMessage().contains("kein WebSocket");
        }
        check(refused, "non-WebSocket answer rejected");
        srv.close();
        System.out.println("WsLinkTest OK (" + n + " checks)");
    }
}
