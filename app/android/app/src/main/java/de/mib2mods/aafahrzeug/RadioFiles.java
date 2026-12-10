package de.mib2mods.aafahrzeug;

import java.io.ByteArrayOutputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * File access on the radio through the dongle tunnel (RC43 link.c "link_bin",
 * dongle hook mib2link 0.2). Pure Java, so hosttest/RadioFilesTest.java runs it
 * against a simulated hook and radio.
 *
 * Request (control message 0x4D34, sent by the hook): op u8, seq u16 BE, args.
 * The app hands it to the hook as WebSocket payload "b:<base64>".
 * Answer (0x4D33 from the radio, kept by the hook): op u8, seq u16, status s8,
 * data. The app collects answers with the payload "get".
 *
 *   1 INFO                         text
 *   2 READ off u32, len u16, path  up to 4000 bytes, status 1 = end of file
 *   3 OPENW mode u8, path          0 = new file, 1 = append; parent dirs created
 *   4 WRITE off u32, data          no answer on success (off must match)
 *   5 CLOSE                        u32 bytes written
 *   6 REMOVE path, 7 LIST start u16 path (more u8 + "name\n"...), 8 MKDIR path
 * Status: 0 ok, -1 bad path, -2 open/IO error, -3 seek, -4 no file open,
 * -5 wrong offset, -6 bad directory, -7 unknown op.
 *
 * Paths are relative to the card root ("mods/log/aa6.log") or "ram/<rel>" for
 * /ramdisk/sdmods/<rel>; no "..", no spaces, at most 120 characters.
 *
 * All calls block; one user at a time (synchronized).
 */
public final class RadioFiles {
    /** One WebSocket request to the hook, returns its answer payload. */
    public interface Transport {
        String request(String payload) throws IOException;
    }

    public interface Progress {
        void at(long done, long total);
    }

    public static final int OP_INFO = 1, OP_READ = 2, OP_OPENW = 3, OP_WRITE = 4, OP_CLOSE = 5,
        OP_REMOVE = 6, OP_LIST = 7, OP_MKDIR = 8;
    static final int READ_CHUNK = 4000;
    static final int READ_WINDOW = 6;
    static final int QUEUE_HIGH = 24;     // hook queue holds 48 requests

    public static final class Answer {
        public final int op, seq, status;
        public final byte[] data;

        Answer(int op, int seq, int status, byte[] data) {
            this.op = op;
            this.seq = seq;
            this.status = status;
            this.data = data;
        }

        public String text() {
            return new String(data, StandardCharsets.UTF_8);
        }
    }

    private final Transport t;
    private final Map<Integer, Answer> answers = new HashMap<>();
    private final List<Answer> writeErrors = new ArrayList<>();
    private int seq = (int) (System.nanoTime() & 0x7fff);
    int timeoutMs = 4000;
    public int pollMs = 40;
    /** Bytes per WRITE; falls back to 4000 when 8000-byte frames do not get through. */
    int writeChunk = 8000;
    public volatile String lastStatus = "";

    public RadioFiles(Transport t) {
        this.t = t;
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    static int field(String status, String key) {
        int i = status.indexOf(" " + key + "=");
        if (i < 0) return -1;
        int j = i + key.length() + 2, k = j;
        while (k < status.length() && Character.isDigit(status.charAt(k))) k++;
        return k > j ? Integer.parseInt(status.substring(j, k)) : -1;
    }

    private int nextSeq() {
        seq = (seq + 1) & 0xffff;
        return seq;
    }

    static byte[] path(String p) throws IOException {
        if (p.isEmpty() || p.length() > 120 || p.startsWith("/") || p.contains("..") || p.contains("\\"))
            throw new IOException("Pfad nicht erlaubt: " + p);
        for (int i = 0; i < p.length(); i++) {
            char c = p.charAt(i);
            if (c < 0x21 || c > 0x7e) throw new IOException("Pfad mit Leer- oder Sonderzeichen: " + p);
        }
        return p.getBytes(StandardCharsets.US_ASCII);
    }

    static byte[] req(int op, int seq, byte[]... parts) {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        b.write(op);
        b.write(seq >> 8);
        b.write(seq);
        for (byte[] p : parts) b.write(p, 0, p.length);
        return b.toByteArray();
    }

    static byte[] u32(long v) {
        return new byte[] { (byte) (v >> 24), (byte) (v >> 16), (byte) (v >> 8), (byte) v };
    }

    static byte[] u16(int v) {
        return new byte[] { (byte) (v >> 8), (byte) v };
    }

    /** Queues one request at the hook; waits while its queue is full. Returns the hook's bq value. */
    private int push(byte[] r) throws IOException {
        String p = "b:" + Base64.getEncoder().encodeToString(r);
        for (int tries = 0; ; tries++) {
            String a = t.request(p);
            lastStatus = a;
            if (a.startsWith("ok")) {
                // aa=1 = the phone sent an encrypted service frame in the last 3 s. On the VW menu without
                // audio the phone only pings and aa drops to 0 although the side channel stays open (the
                // dongle injects queued requests itself while the session is ready). Dongle-4 (aa-proxy-rs
                // patch 0010) reports that as rd=1; when the field is there it decides alone (same rule as
                // HookStatus). Older dongles / WASM hook: aa=1 as before. Found 10.12.2026 (Daniel: "AA=0").
                boolean live = a.contains(" rd=") ? a.contains(" rd=1") : a.contains(" aa=1");
                if (!live) throw new IOException(a.contains(" rd=")
                    ? "Android Auto laeuft nicht ueber den Dongle (rd=0: keine bereite AA-Sitzung am Dongle)"
                    : "Android Auto laeuft nicht ueber den Dongle (aa=0)");
                return Math.max(0, field(a, "bq"));
            }
            if (a.startsWith("err queue-full") && tries < 200) {
                sleep(50);
                continue;
            }
            throw new IOException("Dongle: " + a);
        }
    }

    /** Fetches the answers the hook collected. */
    private void poll() throws IOException {
        for (int round = 0; round < 20; round++) {
            String a = t.request("get");
            if (!a.startsWith("r ")) throw new IOException("Dongle-Hook zu alt (0.2 noetig): " + a);
            String[] l = a.split("\n");
            for (int i = 1; i < l.length; i++) {
                if (l[i].isEmpty()) continue;
                byte[] d = Base64.getDecoder().decode(l[i].trim());
                if (d.length < 4) continue;
                byte[] data = new byte[d.length - 4];
                System.arraycopy(d, 4, data, 0, data.length);
                Answer x = new Answer(d[0] & 0xff, (d[1] & 0xff) << 8 | (d[2] & 0xff), d[3], data);
                if (x.op == OP_WRITE) writeErrors.add(x);
                else answers.put(x.seq, x);
            }
            if (field(l[0], "more") <= 0) return;
        }
    }

    private Answer await(int s, long deadline) throws IOException {
        for (;;) {
            Answer a = answers.remove(s);
            if (a != null) return a;
            if (System.currentTimeMillis() > deadline) return null;
            sleep(pollMs);
            poll();
        }
    }

    /** One request with answer; idempotent requests are repeated on timeout. */
    public synchronized Answer call(int op, byte[]... args) throws IOException {
        for (int tries = 0; tries < 3; tries++) {
            int s = nextSeq();
            push(req(op, s, args));
            Answer a = await(s, System.currentTimeMillis() + timeoutMs);
            if (a != null) return a;
        }
        String why = lastStatus != null && field(lastStatus, "pl") == 1 && field(lastStatus, "pr") == 0
            ? "Dongle ohne MITM (plain_link): das Radio hat die Klartext-Antworten nicht bestaetigt (pr=0). RC59-AA7D oder neuer mit link=1 noetig. "
            : lastStatus != null && lastStatus.contains("btx=") && !lastStatus.contains("btx=0") && lastStatus.contains("brx=0")
            ? "Dongle hat die Anfragen ans Radio geschickt, das Radio antwortet nicht. Im GEM unter AA-Mods > Status 'AA-Hooks' und 'App-Link' pruefen. "
            : "RC43+ mit link=1 aktiv? ";
        throw new IOException("keine Antwort vom Radio (" + why + lastStatus + ")");
    }

    public String info() throws IOException {
        return call(OP_INFO).text();
    }

    /** INFO with its own timeout (DongleLink: active tunnel check while Android Auto is quiet, 1.0.52). */
    public synchronized String info(int timeout) throws IOException {
        int old = timeoutMs;
        timeoutMs = timeout;
        try {
            return call(OP_INFO).text();
        } finally {
            timeoutMs = old;
        }
    }

    private static IOException err(String what, String p, int st) {
        if (st == -2) return new FileNotFoundException(what + " " + p + ": nicht vorhanden oder nicht moeglich");
        return new IOException(what + " " + p + ": Status " + st);
    }

    /** Whole file. Several READs are in flight at once. */
    public synchronized byte[] read(String p, Progress pr) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        readTo(p, out, pr);
        return out.toByteArray();
    }

    /**
     * Whole file streamed into out, in order. After a full first piece several READs are in flight at once; every piece
     * that continues the already written part is written at once and dropped from memory, so
     * large files (fs0 backup, 1 GiB parts) need only READ_WINDOW x 4000 bytes of RAM.
     * Returns the number of bytes written.
     */
    public synchronized long readTo(String p, java.io.OutputStream out, Progress pr) throws IOException {
        byte[] bp = path(p);
        TreeMap<Long, byte[]> got = new TreeMap<>();
        Map<Integer, Long> inflight = new HashMap<>();
        Map<Integer, Long> sentAt = new HashMap<>();
        long next = 0, end = Long.MAX_VALUE, flushed = 0;
        int resend = 0;
        // 1.0.52 (Logs 10.12.: 3902x open.txt st=-2, je 6 READs): erst ein READ; das Fenster erst oeffnen,
        // wenn die erste Antwort volle READ_CHUNK Bytes brachte. Kleine/fehlende Dateien kosten so 1 Anfrage.
        int window = 1;
        while (true) {
            while (inflight.size() < window && next < end) {
                int s = nextSeq();
                push(req(OP_READ, s, u32(next), u16(READ_CHUNK), bp));
                inflight.put(s, next);
                sentAt.put(s, System.currentTimeMillis());
                next += READ_CHUNK;
            }
            sleep(pollMs);
            poll();
            for (Integer s : new ArrayList<>(inflight.keySet())) {
                Answer a = answers.remove(s);
                long off = inflight.get(s);
                if (a == null) {
                    if (System.currentTimeMillis() - sentAt.get(s) > timeoutMs) {
                        if (++resend > 20) throw new IOException("Lesen " + p + ": keine Antwort vom Radio");
                        inflight.remove(s);
                        sentAt.remove(s);
                        int s2 = nextSeq();
                        push(req(OP_READ, s2, u32(off), u16(READ_CHUNK), bp));
                        inflight.put(s2, off);
                        sentAt.put(s2, System.currentTimeMillis());
                    }
                    continue;
                }
                inflight.remove(s);
                sentAt.remove(s);
                if (a.status < 0) {
                    if (off > 0 && a.status == -3) { end = Math.min(end, off); continue; }   // seek past the end
                    throw err("Lesen", p, a.status);
                }
                if (off == 0 && a.status == 0 && a.data.length >= READ_CHUNK) window = READ_WINDOW;
                if (off < end && off >= flushed) got.put(off, a.data);
                if (a.status == 1 || a.data.length < READ_CHUNK) end = Math.min(end, off + a.data.length);
            }
            if (end != Long.MAX_VALUE) {
                final long e0 = end;
                inflight.values().removeIf(o -> o >= e0);
                got.keySet().removeIf(o -> o >= e0);
            }
            // contiguous pieces out, then forget them
            while (true) {
                byte[] d = got.get(flushed);
                if (d == null) break;
                got.remove(flushed);
                int n = (int) Math.min(d.length, end - flushed);
                if (n > 0) out.write(d, 0, n);
                flushed += Math.max(n, 0);
                if (n < READ_CHUNK) break;
            }
            if (pr != null) pr.at(flushed, end == Long.MAX_VALUE ? -1 : end);
            if (end != Long.MAX_VALUE && flushed >= end) break;
        }
        return flushed;
    }

    /**
     * Up to len (max 4000) bytes at off, one READ. Empty array at or past the end of the file
     * (aaappd answers status 1 with no data, link.c may answer -3 for a seek past the end).
     * Used by the live log (only the new part of a growing file is fetched).
     */
    public byte[] readAt(String p, long off, int len) throws IOException {
        Answer a = call(OP_READ, u32(off), u16(Math.max(1, Math.min(len, READ_CHUNK))), path(p));
        if (a.status == -3 && off > 0) return new byte[0];
        if (a.status < 0) throw err("Lesen", p, a.status);
        return a.data;
    }

    /**
     * File size without a stat operation in the protocol: probe single bytes at doubling
     * offsets, then bisect until less than one READ is left, then read that rest.
     * About 2 x log2(size / 4000) + 2 requests (a 256 KB log: about 14).
     */
    public long size(String p) throws IOException {
        if (readAt(p, 0, 1).length == 0) return 0;   // empty; a missing file throws
        long lo = 0, hi = READ_CHUNK;                 // byte at lo exists
        while (readAt(p, hi, 1).length > 0) {
            lo = hi;
            hi *= 2;
            if (hi > (1L << 33)) throw new IOException("Groesse " + p + ": unplausibel");
        }
        while (hi - lo > READ_CHUNK) {                // byte at hi does not exist
            long mid = lo + (hi - lo) / 2;
            if (readAt(p, mid, 1).length > 0) lo = mid; else hi = mid;
        }
        return lo + readAt(p, lo, READ_CHUNK).length;
    }

    public String readText(String p) throws IOException {
        return new String(read(p, null), StandardCharsets.UTF_8);
    }

    /** Names in a directory (no "." and ".."); directories are not marked. */
    public List<String> list(String p) throws IOException {
        byte[] bp = path(p);
        List<String> names = new ArrayList<>();
        for (int round = 0; round < 50; round++) {
            Answer a = call(OP_LIST, u16(names.size()), bp);
            if (a.status < 0) throw err("Ordner", p, a.status);
            if (a.data.length == 0) break;
            for (String n : new String(a.data, 1, a.data.length - 1, StandardCharsets.UTF_8).split("\n"))
                if (!n.isEmpty()) names.add(n);
            if (a.data[0] == 0) break;
        }
        return names;
    }

    public boolean remove(String p) throws IOException {
        return call(OP_REMOVE, path(p)).status == 0;
    }

    public void mkdir(String p) throws IOException {
        Answer a = call(OP_MKDIR, path(p));
        if (a.status < 0) throw err("Ordner anlegen", p, a.status);
    }

    /** One open..close session from data[from], append = continue the file. Returns bytes the radio wrote. */
    private long session(String p, byte[] bp, byte[] data, int from, boolean append, int chunk, Progress pr, long base, long total)
            throws IOException {
        writeErrors.clear();
        Answer a = call(OP_OPENW, new byte[] { (byte) (append ? 1 : 0) }, bp);
        if (a.status < 0) throw err("Schreiben", p, a.status);
        for (int off = from; off < data.length; off += chunk) {
            int n = Math.min(chunk, data.length - off);
            byte[] d = new byte[n];
            System.arraycopy(data, off, d, 0, n);
            int bq = push(req(OP_WRITE, nextSeq(), u32(off - from), d));   // offsets count from the open
            if (bq >= QUEUE_HIGH) {
                poll();
                while (field(lastStatus = t.request("?"), "bq") >= QUEUE_HIGH / 2) sleep(pollMs);
            }
            if ((off / chunk) % 16 == 15) poll();
            if (!writeErrors.isEmpty()) break;
            if (pr != null) pr.at(base + off + n, total);
        }
        Answer c = call(OP_CLOSE);     // a repeated CLOSE still reports the count (status -4)
        if (c.data.length < 4) throw err("Schliessen", p, c.status);
        return (long) (c.data[0] & 0xff) << 24 | (c.data[1] & 0xff) << 16 | (c.data[2] & 0xff) << 8 | (c.data[3] & 0xff);
    }

    /**
     * Writes a whole file (new or replaced). The radio reports how many bytes
     * it wrote; after a lost frame (offset error) the app continues from there
     * in append mode. Without progress it switches to 4000-byte frames.
     */
    public synchronized void write(String p, byte[] data, Progress pr, long base, long total) throws IOException {
        byte[] bp = path(p);
        int done = 0, stuck = 0;
        boolean append = false;
        for (int round = 0; round < 64; round++) {
            long w = session(p, bp, data, done, append, writeChunk, pr, base, total);
            if (w > data.length - done) throw new IOException("Schreiben " + p + ": Radio meldet zu viele Bytes");
            if (w == 0 && append) {
                if (++stuck >= 2) writeChunk = Math.min(writeChunk, READ_CHUNK);
                if (stuck > 4) break;
            } else stuck = 0;
            done += (int) w;
            append = true;
            if (done == data.length && writeErrors.isEmpty()) return;
            if (done == data.length) return;     // late error answer of an earlier frame, count is complete
        }
        throw new IOException("Schreiben " + p + ": kein Fortschritt (" + done + " von " + data.length + " Bytes)");
    }

    public void write(String p, byte[] data) throws IOException {
        write(p, data, null, 0, data.length);
    }
    // ---- packages (features/aa-flash/delphi.sh v2) ----

    /** Opens the ZIP again for every pass. */
    public interface ZipSource {
        java.io.InputStream open() throws IOException;
    }

    /** What a ZIP would put on the card. */
    public static final class Plan {
        public final List<String> files = new ArrayList<>();
        public long bytes;
        public String prefix = "";
        public String version = "";
    }

    static boolean skip(String n) {
        return n.isEmpty() || n.endsWith("/") || n.startsWith("__MACOSX/") || n.contains("/.DS_Store")
            || n.equals(".DS_Store") || n.toLowerCase(java.util.Locale.ROOT).startsWith("aaflash/")
            || n.toLowerCase(java.util.Locale.ROOT).startsWith("mods/log/");
    }

    /** Checks a ZIP: card layout (delphi.sh / mods at the top, or inside one folder), names the radio accepts. */
    public static Plan scan(ZipSource src) throws IOException {
        List<String> all = new ArrayList<>();
        Map<String, Long> size = new HashMap<>();
        String version = "";
        try (java.util.zip.ZipInputStream z = new java.util.zip.ZipInputStream(src.open())) {
            java.util.zip.ZipEntry e;
            byte[] buf = new byte[65536];
            while ((e = z.getNextEntry()) != null) {
                String n = e.getName().replace('\\', '/');
                while (n.startsWith("./")) n = n.substring(2);
                if (e.isDirectory() || n.endsWith("/")) continue;
                long k = 0;
                int r;
                ByteArrayOutputStream v = n.endsWith("VERSION.txt") ? new ByteArrayOutputStream() : null;
                while ((r = z.read(buf)) > 0) {
                    k += r;
                    if (v != null && v.size() < 400) v.write(buf, 0, Math.min(r, 400));
                }
                all.add(n);
                size.put(n, k);
                if (v != null) version = v.toString("UTF-8").trim();
            }
        }
        Plan p = new Plan();
        boolean top = false;
        for (String n : all) if (n.equals("delphi.sh") || n.startsWith("mods/")) top = true;
        if (!top && !all.isEmpty()) {
            int i = all.get(0).indexOf('/');
            String pre = i > 0 ? all.get(0).substring(0, i + 1) : "";
            boolean same = !pre.isEmpty();
            for (String n : all) if (!n.startsWith(pre) && !n.startsWith("__MACOSX/")) same = false;
            if (same) p.prefix = pre;
        }
        boolean mods = false, boot = false;
        for (String n : all) {
            if (!n.startsWith(p.prefix)) continue;
            String r = n.substring(p.prefix.length());
            if (skip(r)) continue;
            path("aaflash/up_00000000000000/" + r);
            if (r.startsWith("mods/")) mods = true;
            if (r.equals("mods/boot.sh")) boot = true;
            p.files.add(r);
            p.bytes += size.get(n);
        }
        if (p.files.isEmpty()) throw new IOException("ZIP ohne Dateien fuer die Karte");
        if (mods && !boot) throw new IOException("ZIP enthaelt mods/, aber kein mods/boot.sh: das Radio wuerde ohne Mods starten");
        p.version = version;
        return p;
    }

    /**
     * Uploads the ZIP into aaflash/up_<id>/ and marks it READY. The radio
     * activates it at the next start (delphi.sh v3, 09.12.2026: old version in aaflash/old,
     * no trial run and no rollback any more; going back = flashing an older package).
     */
    public synchronized String flash(ZipSource src, String id, Progress pr) throws IOException {
        Plan p = scan(src);
        // Empty card (no delphi.sh in the root, e.g. a blank card put in while
        // the radio runs): nothing to keep and no delphi.sh that would activate
        // aaflash/, so the files go straight into the root. delphi.sh comes
        // last, after all other files are verified, so a broken upload never
        // leaves a card that the radio starts from.
        freshCard = !exists("delphi.sh") && p.files.contains("delphi.sh");
        String dir = freshCard ? "" : "aaflash/up_" + id + "/";
        java.util.Set<String> all = new java.util.HashSet<>(p.files);
        if (freshCard) all.remove("delphi.sh");
        Map<String, long[]> sent = upload(src, p, dir, all, pr);
        List<String> bad = verify(dir, sent);
        for (int round = 0; round < 2 && !bad.isEmpty(); round++) {
            sent.putAll(upload(src, p, dir, new java.util.HashSet<>(bad), pr));
            bad = verify(dir, sent);
        }
        if (freshCard && bad.isEmpty()) {
            Map<String, long[]> last = upload(src, p, dir, java.util.Collections.singleton("delphi.sh"), pr);
            bad = verify(dir, last);
            sent.putAll(last);
        }
        if (!bad.isEmpty()) throw new IOException("Pruefung fehlgeschlagen, Paket NICHT freigegeben: " + bad);
        if (!freshCard) {
            write(dir + "READY", new byte[0]);
            flashLog("App: Paket " + dir + " hochgeladen und geprueft (" + sent.size() + " Dateien), wird beim naechsten Start eingespielt");
        }
        lastVerified = sent.size();
        return freshCard ? "Kartenwurzel (Karte war leer)" : dir;
    }

    /** The last flash() went straight into the root of an empty card. */
    public boolean freshCard;

    /** True if the file exists on the card (READ of 1 byte works). */
    public boolean exists(String p) throws IOException {
        Answer a = call(OP_READ, u32(0), u16(1), path(p));
        return a.status >= 0;
    }

    /** Files checked by the last flash(). */
    public int lastVerified;

    /** Uploads the files of the plan (or only those in "only"); returns path -> {size, last byte}. */
    private Map<String, long[]> upload(ZipSource src, Plan p, String dir, java.util.Set<String> only, Progress pr) throws IOException {
        Map<String, long[]> sent = new HashMap<>();
        long done = 0;
        try (java.util.zip.ZipInputStream z = new java.util.zip.ZipInputStream(src.open())) {
            java.util.zip.ZipEntry e;
            byte[] buf = new byte[65536];
            while ((e = z.getNextEntry()) != null) {
                String n = e.getName().replace('\\', '/');
                while (n.startsWith("./")) n = n.substring(2);
                if (e.isDirectory() || !n.startsWith(p.prefix)) continue;
                String r = n.substring(p.prefix.length());
                if (skip(r) || (only != null && !only.contains(r))) continue;
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                int k;
                while ((k = z.read(buf)) > 0) b.write(buf, 0, k);
                byte[] d = b.toByteArray();
                write(dir + r, d, pr, done, p.bytes);
                sent.put(r, new long[] { d.length, d.length > 0 ? d[d.length - 1] & 0xff : -1 });
                done += d.length;
                if (pr != null) pr.at(done, p.bytes);
            }
        }
        return sent;
    }

    /**
     * Checks every uploaded file on the card without checksums: reading 2
     * bytes at size-1 must give exactly the last byte of the file and end of
     * file (so the size on the card is right and the end is the right data);
     * an empty file must read 0 bytes. Returns the paths that failed.
     */
    public List<String> verify(String dir, Map<String, long[]> sent) throws IOException {
        List<String> bad = new ArrayList<>();
        for (Map.Entry<String, long[]> e : sent.entrySet()) {
            long size = e.getValue()[0];
            Answer a = call(OP_READ, u32(Math.max(0, size - 1)), u16(2), path(dir + e.getKey()));
            boolean ok;
            if (size == 0) ok = a.status == 1 && a.data.length == 0;
            else ok = a.status == 1 && a.data.length == 1 && (a.data[0] & 0xff) == e.getValue()[1];
            if (!ok) bad.add(e.getKey());
        }
        return bad;
    }

    /**
     * Asks the radio to reboot: /ramdisk/sdmods/hmi_reboot.req is picked up
     * within 2 s by the HMI extension aareboot, which calls
     * DSIPowerManagement.rebootSystem() (the VW software update path; works
     * on the device since 2026-12-02, mods/log/reboot.log). No
     * mods/log/reboot.pending: that would block the one AUTO_REBOOT boot.sh
     * needs when the new package installs an HMI jar. Returns true when
     * aareboot took the request.
     */
    public boolean reboot(String why) throws IOException {
        remove("ram/hmi_reboot.done");
        write("ram/hmi_reboot.req", ("app " + why + "\n").getBytes(StandardCharsets.US_ASCII));
        long end = System.currentTimeMillis() + 8000;
        while (System.currentTimeMillis() < end) {
            sleep(1000);
            try {
                read("ram/hmi_reboot.done", null);
                return true;
            } catch (FileNotFoundException e) {
                // not yet
            } catch (IOException e) {
                return true;   // tunnel gone: the radio is going down
            }
        }
        remove("ram/hmi_reboot.req");
        return false;
    }

    /** Pending upload, old version in aaflash/old (delphi.sh v3 has no trial run/rollback any more). */
    public String flashState() throws IOException {
        List<String> l;
        try {
            l = list("aaflash");
        } catch (FileNotFoundException e) {
            return "kein Paket eingespielt";
        }
        StringBuilder b = new StringBuilder();
        for (String n : l) if (n.startsWith("up_")) b.append("Paket ").append(n).append(" wartet auf den naechsten Start. ");
        if (l.contains("old")) b.append("Vorherige Version in aaflash/old. ");
        return b.length() == 0 ? "nichts offen" : b.toString().trim();
    }

    /**
     * One line appended to mods/log/flash.log (OPENW append mode), so that steps done from the app
     * show up next to the lines of delphi.sh (07.12.2026: lines from the app were missing).
     * Time = phone clock, because the radio clock starts at 07:00 after each boot. Best effort.
     */
    public synchronized void flashLog(String line) {
        String ts = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.ROOT).format(new java.util.Date());
        byte[] d = (ts + " " + line + " (Handyzeit)\n").getBytes(java.nio.charset.StandardCharsets.UTF_8);
        try {
            session("mods/log/flash.log", path("mods/log/flash.log"), d, 0, true, writeChunk, null, 0, d.length);
        } catch (IOException ignored) {
            // log only, never fail the action itself
        }
    }
}
