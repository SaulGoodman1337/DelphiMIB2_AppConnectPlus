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

        // swupdate upload (Dongle-Update 1.0.49): fake "swupdate" behind bridge 39997 reads exactly
        // Content-Length bytes, checks the multipart frame and the payload, answers like mongoose.
        byte[] payload = new byte[200_000];
        for (int i = 0; i < payload.length; i++) payload[i] = (byte) (i * 31 + 7);
        final String[] seen = new String[1];
        ReverseBridge sb2 = new ReverseBridge(39997);
        sb2.start();
        Thread.sleep(300);
        Thread swu = new Thread(() -> {
            try (Socket c = new Socket("127.0.0.1", 39997)) {
                InputStream in = c.getInputStream();
                StringBuilder h = new StringBuilder();
                while (!h.toString().endsWith("\r\n\r\n")) h.append((char) in.read());
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("Content-Length: (\\d+)").matcher(h);
                int len = m.find() ? Integer.parseInt(m.group(1)) : -1;
                byte[] body = new byte[len];
                int got = 0;
                while (got < len) { int r2 = in.read(body, got, len - got); if (r2 < 0) break; got += r2; }
                String bs = new String(body, StandardCharsets.ISO_8859_1);
                int start = bs.indexOf("\r\n\r\n") + 4;
                int end = bs.lastIndexOf("\r\n--" + DongleHttp.BOUNDARY + "--\r\n");
                boolean same = got == len && start > 4 && end - start == payload.length;
                for (int i = 0; same && i < payload.length; i++) same = body[start + i] == payload[i];
                seen[0] = h.toString().split("\r\n")[0] + "|" + (h.indexOf("boundary=" + DongleHttp.BOUNDARY) > 0) + "|"
                    + bs.contains("filename=\"aaw1-cs317-dongle-1.swu\"") + "|" + same + "|" + (bs.indexOf("\r\n--" + DongleHttp.BOUNDARY + "--\r\n") == end);
                c.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\nConnection: close\r\n\r\nOk, aaw1-cs317-dongle-1.swu - " + payload.length + " bytes.\r\n").getBytes(StandardCharsets.UTF_8));
            } catch (Exception e) { System.out.println("swupdate: " + e); }
        });
        swu.start();
        Socket us = sb2.take(2000);
        check(us != null, "swupdate bridge socket");
        if (us != null) {
            final long[] last = {0};
            r = DongleHttp.upload(us, new ByteArrayInputStream(payload), payload.length, "aaw1-cs317-dongle-1.swu", 3000, (d, tot) -> last[0] = d);
            swu.join(3000);
            check(r.ok() && r.body.startsWith("Ok, aaw1-cs317-dongle-1.swu - 200000"), "upload answer " + r.status + " " + r.body);
            check("POST /upload HTTP/1.1|true|true|true|true".equals(seen[0]), "upload frame " + seen[0]);
            check(last[0] == payload.length, "upload progress " + last[0]);
        }
        boolean shortFile = false;
        try { DongleHttp.upload(new Socket() { @Override public java.io.OutputStream getOutputStream() { return new java.io.ByteArrayOutputStream(); } @Override public void setSoTimeout(int t) { } },
                new ByteArrayInputStream(new byte[10]), 20, "x.swu", 100, null); }
        catch (java.io.IOException e) { shortFile = e.getMessage().contains("kuerzer"); }
        check(shortFile, "upload short file rejected");
        sb2.shutdown();

        // swupdate 2025.05 broken /upload reply (bytes captured from the real swupdate, 10.12.2026)
        DongleHttp.Response sw = parse("HTTP/1.1 200 OK\r\n%sContent-Length: 43          \r\n\r\nContent-Type: text/plain\r\nConnection: close\r\nOk, d3.swu - 6 bytes.\r\n");
        check(sw.ok(), "swupdate reply status 200");
        check("Ok, d3.swu - 6 bytes.".equals(DongleHttp.uploadText(sw.body)), "swupdate reply cleaned: " + DongleHttp.uploadText(sw.body));
        check("Ok, plain".equals(DongleHttp.uploadText("Ok, plain\n")), "plain reply kept");

        // A/B status (ab.json written by /usr/sbin/ab-boot on the dongle)
        String ab = "{\"slot\":\"2\",\"bootpart\":\"2\",\"other\":\"1\",\"version\":\"dongle-4-20261211 dev def5678\","
            + "\"other_version\":\"dongle-3-20261210 dev abc1234\",\"upgrade_available\":\"0\",\"bootcount\":\"0\",\"bootlimit\":\"3\","
            + "\"state\":\"ok\",\"detail\":\"neuer Stand laeuft, bestaetigt\",\"last\":\"x \\\"q\\\"\",\"uptime\":\"21\"}";
        check("dongle-4-20261211 dev def5678".equals(DongleHttp.abField(ab, "version")), "ab field version");
        check("x \"q\"".equals(DongleHttp.abField(ab, "last")), "ab field with escaped quotes: " + DongleHttp.abField(ab, "last"));
        check("".equals(DongleHttp.abField(ab, "nix")), "ab missing field");
        String sum = DongleHttp.abSummary(ab);
        check(sum.contains("Aktive Partition: 2 (dongle-4-20261211") && sum.contains("Andere Partition: 1 (dongle-3") && sum.contains("bestätigt"), "ab summary ok: " + sum);
        String trial = ab.replace("\"state\":\"ok\"", "\"state\":\"trial\"").replace("\"upgrade_available\":\"0\"", "\"upgrade_available\":\"1\"").replace("\"bootcount\":\"0\"", "\"bootcount\":\"2\"");
        check(DongleHttp.abSummary(trial).contains("Startversuch 2 von 3"), "ab summary trial: " + DongleHttp.abSummary(trial));
        String fb = ab.replace("\"state\":\"ok\"", "\"state\":\"fallback\"").replace("neuer Stand laeuft, bestaetigt", "Slot 2 startete nicht, zurueck auf Slot 1");
        check(DongleHttp.abSummary(fb).contains("Rückfall: Slot 2 startete nicht"), "ab summary fallback");

        System.out.println(fails == 0 ? "DongleHttp host test OK" : "DongleHttp host test FAILED " + fails);
        System.exit(fails == 0 ? 0 : 1);
    }
}
