package de.mib2mods.aafahrzeug;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

public class DongleHttpTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        if (!ok) { fails++; System.out.println("FAIL " + what); }
    }

    static DongleHttp.Response parse(String raw) throws Exception {
        return DongleHttp.parse(new ByteArrayInputStream(raw.getBytes(StandardCharsets.UTF_8)));
    }

    public static void main(String[] a) throws Exception {
        DongleHttp.Response r = parse("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: 11\r\n\r\n{\"a\":true}\nXX");
        check(r.status == 200 && r.body.equals("{\"a\":true}\n"), "content-length " + r.body);
        r = parse("HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n4\r\n{\"b\"\r\n3;x=y\r\n:1}\r\n0\r\n\r\n");
        check(r.ok() && r.body.equals("{\"b\":1}"), "chunked " + r.body);
        r = parse("HTTP/1.1 500 Internal Server Error\r\n\r\nboom");
        check(r.status == 500 && !r.ok() && r.body.equals("boom"), "close-delimited " + r.body);
        check(DongleHttp.configEntry("phone_keepawake_ms", "25").equals("{\"key\":\"phone_keepawake_ms\",\"value\":25}"), "configEntry");
        check(DongleHttp.jsonString("a\"b\\c").equals("\"a\\\"b\\\\c\""), "jsonString");
        String req = new String(DongleHttp.request("POST", "/config-entry", "{}"), StandardCharsets.UTF_8);
        check(req.startsWith("POST /config-entry HTTP/1.1\r\n") && req.contains("Content-Length: 2\r\n") && req.endsWith("\r\n\r\n{}"), "request " + req);

        // over the reverse bridge: a fake "dongle" connects to the listener and answers
        ReverseBridge b = new ReverseBridge(39999);
        b.start();
        Thread.sleep(300);
        Thread dongle = new Thread(() -> {
            try (Socket s = new Socket("127.0.0.1", 39999)) {
                InputStream in = s.getInputStream();
                StringBuilder sb = new StringBuilder();
                while (!sb.toString().endsWith("\r\n\r\n")) sb.append((char) in.read());
                String body = "{\"enabled\":true}";
                String resp = sb.toString().startsWith("GET /latency-stats ")
                    ? "HTTP/1.1 200 OK\r\nContent-Length: " + body.length() + "\r\n\r\n" + body
                    : "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\n\r\n";
                s.getOutputStream().write(resp.getBytes(StandardCharsets.UTF_8));
            } catch (Exception e) { System.out.println("dongle: " + e); }
        });
        dongle.start();
        Socket s = b.take(2000);
        check(s != null, "bridge socket");
        if (s != null) {
            r = DongleHttp.exchange(s, "GET", "/latency-stats", null, 2000);
            check(r.ok() && r.body.contains("enabled"), "exchange " + r.status + " " + r.body);
        }
        b.shutdown();
        System.out.println(fails == 0 ? "DongleHttp host test OK" : "DongleHttp host test FAILED " + fails);
        System.exit(fails == 0 ? 0 : 1);
    }
}
