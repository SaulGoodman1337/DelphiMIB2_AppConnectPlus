package de.mib2mods.aafahrzeug;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/**
 * Minimal HTTP/1.1 client for the aa-proxy-rs web API (GET /version, /config, /latency-stats,
 * POST /config-entry, /restart, /reboot) over a socket that the DONGLE opened to the phone
 * (reverse bridge 9999 -> dongle 127.0.0.1:80, see ReverseBridge). OkHttp cannot use such a
 * socket, so this speaks one request per connection with "Connection: close"; the dongle's
 * tcp_bridge connects again right after the close. Reads Content-Length, chunked and
 * close-delimited bodies. Pure Java, host-tested (hosttest/DongleHttpTest.java).
 */
public final class DongleHttp {
    public static final class Response {
        public final int status;
        public final String body;
        Response(int status, String body) { this.status = status; this.body = body; }
        public boolean ok() { return status >= 200 && status < 300; }
    }

    private DongleHttp() { }

    /** Builds the request bytes (host header is irrelevant behind the bridge). */
    static byte[] request(String method, String path, String jsonBody) {
        StringBuilder sb = new StringBuilder();
        sb.append(method).append(' ').append(path).append(" HTTP/1.1\r\n");
        sb.append("Host: 127.0.0.1\r\nConnection: close\r\nAccept: application/json\r\n");
        byte[] body = jsonBody == null ? new byte[0] : jsonBody.getBytes(StandardCharsets.UTF_8);
        if (jsonBody != null) sb.append("Content-Type: application/json\r\n");
        sb.append("Content-Length: ").append(body.length).append("\r\n\r\n");
        byte[] head = sb.toString().getBytes(StandardCharsets.UTF_8);
        byte[] out = new byte[head.length + body.length];
        System.arraycopy(head, 0, out, 0, head.length);
        System.arraycopy(body, 0, out, head.length, body.length);
        return out;
    }

    /** Sends one request on {@code s} and reads the whole response; closes the socket. */
    public static Response exchange(Socket s, String method, String path, String jsonBody, int timeoutMs) throws IOException {
        try (Socket sock = s) {
            sock.setSoTimeout(timeoutMs);
            OutputStream o = sock.getOutputStream();
            o.write(request(method, path, jsonBody));
            o.flush();
            return parse(sock.getInputStream());
        }
    }

    static Response parse(InputStream in) throws IOException {
        String status = line(in);
        if (status == null || !status.startsWith("HTTP/")) throw new IOException("keine HTTP-Antwort: " + status);
        String[] parts = status.split(" ");
        int code = parts.length > 1 ? Integer.parseInt(parts[1].trim()) : 0;
        long length = -1;
        boolean chunked = false;
        for (String h; (h = line(in)) != null && !h.isEmpty(); ) {
            int c = h.indexOf(':');
            if (c <= 0) continue;
            String k = h.substring(0, c).trim().toLowerCase();
            String v = h.substring(c + 1).trim();
            if (k.equals("content-length")) length = Long.parseLong(v);
            else if (k.equals("transfer-encoding") && v.toLowerCase().contains("chunked")) chunked = true;
        }
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        if (chunked) {
            for (;;) {
                String sz = line(in);
                if (sz == null) break;
                int semi = sz.indexOf(';');
                int n = Integer.parseInt((semi >= 0 ? sz.substring(0, semi) : sz).trim(), 16);
                if (n == 0) { while (true) { String t = line(in); if (t == null || t.isEmpty()) break; } break; }
                copy(in, body, n);
                line(in); // CRLF after the chunk
            }
        } else if (length >= 0) {
            copy(in, body, length);
        } else {
            byte[] b = new byte[4096];
            for (int r; (r = in.read(b)) > 0; ) body.write(b, 0, r);
        }
        return new Response(code, new String(body.toByteArray(), StandardCharsets.UTF_8));
    }

    private static void copy(InputStream in, ByteArrayOutputStream out, long n) throws IOException {
        byte[] b = new byte[4096];
        while (n > 0) {
            int r = in.read(b, 0, (int) Math.min(b.length, n));
            if (r < 0) throw new IOException("Antwort zu kurz");
            out.write(b, 0, r);
            n -= r;
        }
    }

    private static String line(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        for (int c; (c = in.read()) >= 0; ) {
            if (c == '\n') {
                byte[] a = b.toByteArray();
                int len = a.length > 0 && a[a.length - 1] == '\r' ? a.length - 1 : a.length;
                return new String(a, 0, len, StandardCharsets.ISO_8859_1);
            }
            b.write(c);
        }
        return b.size() == 0 ? null : b.toString("ISO-8859-1");
    }

    /** JSON string literal for config-entry values. */
    public static String jsonString(String v) {
        StringBuilder sb = new StringBuilder("\"");
        for (char c : v.toCharArray()) {
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20) sb.append(String.format("\\u%04x", (int) c)); else sb.append(c);
            }
        }
        return sb.append('"').toString();
    }

    /** Body for POST /config-entry; value is raw JSON (true, 25, "text"). */
    public static String configEntry(String key, String rawJsonValue) {
        return "{\"key\":" + jsonString(key) + ",\"value\":" + rawJsonValue + "}";
    }
    // --- swupdate upload (Dongle-Update ueber die App, ab 1.0.49) ------------------------------
    // swupdate 2025.05 (buildroot 52ee2f5, mongoose_interface.c): POST /upload als multipart/form-data,
    // ein Teil mit filename; mp->len (Gesamtlaenge) kommt aus Content-Length, also MUSS sie stimmen.
    // Der Webserver streamt die Daten direkt in den Installer (IPC); scheitert die Installation
    // mittendrin, schliesst er die Verbindung ohne 200. "200 Ok, <name> - <n> bytes." kommt erst am
    // Ende des Teils. Danach fuehrt swupdate postupdatecmd aus ("(sleep 3 && reboot) &", run-postupdate
    // = true in /etc/swupdate.cfg des CS317), der Dongle startet von der neu beschriebenen Partition.

    /** Fortschritt beim Hochladen. */
    public interface Progress { void update(long done, long total) throws IOException; }

    static final String BOUNDARY = "----AppConnectPlusSwu7315";

    static byte[] multipartHead(String filename) {
        String f = filename.replace("\"", "").replace("\r", "").replace("\n", "");
        return ("--" + BOUNDARY + "\r\n"
            + "Content-Disposition: form-data; name=\"file\"; filename=\"" + f + "\"\r\n"
            + "Content-Type: application/octet-stream\r\n\r\n").getBytes(StandardCharsets.UTF_8);
    }

    static byte[] multipartTail() {
        return ("\r\n--" + BOUNDARY + "--\r\n").getBytes(StandardCharsets.UTF_8);
    }

    /** Request-Kopf fuer POST /upload mit exakter Content-Length (Kopf + Datei + Schluss). */
    static byte[] uploadRequest(String filename, long fileLen) {
        long len = multipartHead(filename).length + fileLen + multipartTail().length;
        return ("POST /upload HTTP/1.1\r\nHost: 127.0.0.1\r\nConnection: close\r\n"
            + "Content-Type: multipart/form-data; boundary=" + BOUNDARY + "\r\n"
            + "Content-Length: " + len + "\r\n\r\n").getBytes(StandardCharsets.UTF_8);
    }

    /**
     * Laedt eine .swu-Datei an swupdate hoch (Socket ueber Bruecke 9997 oder direkt 10.0.0.1:8080)
     * und liest die Antwort. Schliesst den Socket. Wartet nach dem letzten Byte bis zu
     * {@code answerMs} auf die Antwort (der Installer schreibt waehrenddessen die Partition).
     */
    public static Response upload(Socket s, InputStream file, long fileLen, String filename, int answerMs, Progress p) throws IOException {
        try (Socket sock = s) {
            sock.setSoTimeout(60_000);
            OutputStream o = new java.io.BufferedOutputStream(sock.getOutputStream(), 1 << 16);
            o.write(uploadRequest(filename, fileLen));
            o.write(multipartHead(filename));
            byte[] b = new byte[1 << 16];
            long done = 0;
            for (int r; (r = file.read(b)) > 0; ) {
                o.write(b, 0, r);
                done += r;
                if (p != null) p.update(done, fileLen);
            }
            if (done != fileLen) throw new IOException("Datei kuerzer als angegeben (" + done + " von " + fileLen + ")");
            o.write(multipartTail());
            o.flush();
            sock.setSoTimeout(answerMs);
            Response r = parse(sock.getInputStream());
            return new Response(r.status, uploadText(r.body));
        }
    }

    /**
     * swupdate 2025.05 answers POST /upload with a broken reply (mongoose_interface.c passes its
     * header lines as the BODY format: status line, a literal "%s", Content-Length, empty line, then
     * "Content-Type: text/plain", "Connection: close" and "Ok, file - n bytes."). Proven against the
     * real swupdate 10.12.2026. Keeps only the lines that are not header lines.
     */
    static String uploadText(String body) {
        StringBuilder sb = new StringBuilder();
        for (String l : body.split("\r?\n")) {
            String t = l.trim();
            if (t.isEmpty() || t.matches("(?i)(content-type|connection|content-length):.*")) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(t);
        }
        return sb.length() > 0 ? sb.toString() : body.trim();
    }

    // --- A/B status of the dongle (Dongle-4, /usr/sbin/ab-boot -> /run/ab.json) ----------------
    // Served by swupdate on :8080 as /ab.json (bridge 9997 or 10.0.0.1:8080), so it also works when
    // aa-proxy-rs on the new slot is broken. Flat JSON object, all values are strings.

    /** Value of a flat string field in the ab.json object, "" if missing. */
    static String abField(String json, String key) {
        java.util.regex.Matcher m = java.util.regex.Pattern
            .compile("\"" + java.util.regex.Pattern.quote(key) + "\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")
            .matcher(json);
        return m.find() ? m.group(1).replace("\\\"", "\"").replace("\\\\", "\\") : "";
    }

    /** German one-paragraph summary of ab.json for the Pakete tab. */
    public static String abSummary(String json) {
        String slot = abField(json, "slot"), other = abField(json, "other");
        String state = abField(json, "state"), detail = abField(json, "detail"), last = abField(json, "last");
        StringBuilder sb = new StringBuilder();
        sb.append("Aktive Partition: ").append(slot.isEmpty() ? "?" : slot)
          .append(" (").append(orUnknown(abField(json, "version"))).append(")\n");
        sb.append("Andere Partition: ").append(other.isEmpty() ? "?" : other)
          .append(" (").append(orUnknown(abField(json, "other_version"))).append(")\n");
        switch (state) {
            case "trial": sb.append("Probestart läuft: ").append(detail); break;
            case "ok": sb.append("Neuer Stand bestätigt, Rückfall nicht mehr nötig."); break;
            case "failed": sb.append("Probestart fehlgeschlagen (").append(detail).append("), der Dongle startet neu und fällt nach ")
                .append(orUnknown(abField(json, "bootlimit"))).append(" Fehlstarts auf die alte Partition zurück."); break;
            case "fallback": sb.append("Rückfall: ").append(detail).append('.'); break;
            case "error": sb.append("Fehler: ").append(detail); break;
            default: sb.append("Normaler Start, kein Update ausstehend.");
        }
        if ("1".equals(abField(json, "upgrade_available")))
            sb.append("\nStartversuch ").append(orUnknown(abField(json, "bootcount"))).append(" von ")
              .append(orUnknown(abField(json, "bootlimit"))).append(" (U-Boot).");
        if (!last.isEmpty() && !"ok".equals(state) && !"fallback".equals(state)) sb.append("\nZuletzt: ").append(last);
        return sb.toString();
    }

    private static String orUnknown(String v) { return v.isEmpty() ? "unbekannt" : v; }
}
