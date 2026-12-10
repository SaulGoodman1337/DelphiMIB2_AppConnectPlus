package de.mib2mods.aafahrzeug;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Random;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Host test of RadioFiles against a simulation of the dongle hook (mib2link
 * 0.2: queue of 48, "?", "get", "b:") and of the radio side (RC43 link.c
 * link_bin semantics: card files, ram/ prefix, READ 4000, WRITE offset check,
 * no answer for good WRITEs, LIST paging with "more").
 */
public final class RadioFilesTest {
    static int n;

    static void check(boolean ok, String what) {
        n++;
        if (!ok) throw new AssertionError("FAIL " + n + ": " + what);
    }

    /** Hook + radio. Frames are delivered a few per request, like phone packets. */
    static final class Sim implements RadioFiles.Transport {
        final TreeMap<String, byte[]> fs = new TreeMap<>();
        final ArrayDeque<byte[]> bin = new ArrayDeque<>();
        final ArrayDeque<byte[]> out = new ArrayDeque<>();
        int maxFrame = 8200, dropEvery = 0, frames, perRequest = 3;
        boolean aa = true, aareboot = false, plainNoAck = false;
        String rd = null;   // Dongle-4 plain_link field rd= (null = field absent, older dongle / WASM hook)   // plainNoAck: dongle plain_link, radio older than RC59
        String corruptOnce;   // path whose first CLOSE silently loses the last byte (verify must catch it)
        String wpath, lastWritten = "";
        ByteArrayOutputStream wbuf;
        long wpos;
        int requests, writes;

        String status(String head) {
            return head + " aa=" + (aa ? 1 : 0) + " q=0 rx=0 tx=0 old=0 md=1 hu=1 bq=" + bin.size() + " btx=0 ob=" + out.size() + " brx=0 blost=0" + (plainNoAck ? " pl=1 pr=0 ss=1" : "") + (rd != null ? " rd=" + rd : "");
        }

        @Override
        public String request(String p) {
            requests++;
            if (aareboot && fs.containsKey("/ramdisk/sdmods/hmi_reboot.req")) fs.put("/ramdisk/sdmods/hmi_reboot.done", fs.remove("/ramdisk/sdmods/hmi_reboot.req"));
            for (int i = 0; i < perRequest && !bin.isEmpty(); i++) {
                byte[] r = bin.poll();
                if (!plainNoAck) radio(r);   // plain_link holds binary requests until the radio confirmed clear text answers
            }
            if (p.equals("?")) return status("ok");
            if (p.equals("get")) {
                StringBuilder b = new StringBuilder();
                int k = 0;
                while (!out.isEmpty() && k < 10) {
                    b.append('\n').append(Base64.getEncoder().encodeToString(out.poll()));
                    k++;
                }
                return "r " + k + " more=" + out.size() + b;
            }
            if (p.startsWith("b:")) {
                byte[] d = Base64.getDecoder().decode(p.substring(2));
                if (bin.size() >= 48) return status("err queue-full");
                bin.add(d);
                return status("ok");
            }
            return status("err bad-message");
        }

        boolean isDir(String path) {
            String pre = path + "/";
            String k = fs.ceilingKey(pre);
            return k != null && k.startsWith(pre);
        }

        void answer(int op, int seq, int st, byte[] d) {
            byte[] a = new byte[4 + d.length];
            a[0] = (byte) op; a[1] = (byte) (seq >> 8); a[2] = (byte) seq; a[3] = (byte) st;
            System.arraycopy(d, 0, a, 4, d.length);
            out.add(a);
        }

        static long be32(byte[] p, int o) {
            return (long) (p[o] & 0xff) << 24 | (p[o + 1] & 0xff) << 16 | (p[o + 2] & 0xff) << 8 | (p[o + 3] & 0xff);
        }

        String path(byte[] p, int o) {
            String r = new String(p, o, p.length - o, StandardCharsets.US_ASCII);
            if (r.isEmpty() || r.length() > 120 || r.startsWith("/") || r.contains("..")) return null;
            return r.startsWith("ram/") ? "/ramdisk/sdmods/" + r.substring(4) : "/sdc1/" + r;
        }

        void radio(byte[] p) {
            frames++;
            if (p.length > maxFrame) return;                       // too big for the receive path
            if (dropEvery > 0 && frames % dropEvery == 0) return;  // lost on the way
            int op = p[0] & 0xff, seq = (p[1] & 0xff) << 8 | (p[2] & 0xff);
            byte[] e = new byte[0];
            String path;
            switch (op) {
            case 1:
                answer(op, seq, 0, "RC43-AA6M card=/sdc1 link=1 nav=1 wopen=0".getBytes(StandardCharsets.US_ASCII));
                break;
            case 2: {
                path = path(p, 9);
                long off = be32(p, 3);
                int len = Math.min(4000, (p[7] & 0xff) << 8 | (p[8] & 0xff));
                byte[] f = path == null ? null : fs.get(path);
                if (path == null) { answer(op, seq, -1, e); break; }
                if (f == null) { answer(op, seq, -2, e); break; }
                int s = (int) Math.min(off, f.length), k = Math.min(len, f.length - s);
                answer(op, seq, k < len ? 1 : 0, Arrays.copyOfRange(f, s, s + k));
                break;
            }
            case 3:
                path = path(p, 4);
                if (path == null) { answer(op, seq, -1, e); break; }
                if (wpath != null) fs.put(wpath, wbuf.toByteArray());
                wpath = path;
                wbuf = new ByteArrayOutputStream();
                if (p[3] == 1 && fs.containsKey(path)) wbuf.write(fs.get(path), 0, fs.get(path).length);
                wpos = 0;
                answer(op, seq, 0, e);
                break;
            case 4:
                if (wpath == null) { answer(op, seq, -4, e); break; }
                if (be32(p, 3) != wpos) { answer(op, seq, -5, e); break; }
                wbuf.write(p, 7, p.length - 7);
                wpos += p.length - 7;
                writes++;
                break;
            case 5: {
                long a = wpos;
                int st = 0;
                if (wpath != null) {
                    byte[] d = wbuf.toByteArray();
                    if (wpath.endsWith("/" + corruptOnce) && d.length > 0) { d = Arrays.copyOf(d, d.length - 1); corruptOnce = null; }
                    fs.put(wpath, d);
                    lastWritten = wpath;
                    wpath = null;
                } else st = -4;
                answer(op, seq, st, new byte[] { (byte) (a >> 24), (byte) (a >> 16), (byte) (a >> 8), (byte) a });
                break;
            }
            case 6:
                path = path(p, 3);
                answer(op, seq, path != null && fs.remove(path) != null ? 0 : -2, e);
                break;
            case 7: {
                path = path(p, 5);
                int start = (p[3] & 0xff) << 8 | (p[4] & 0xff);
                if (path == null || !isDir(path)) { answer(op, seq, fs.containsKey(path) ? -6 : -2, e); break; }
                List<String> names = new ArrayList<>();
                for (String k : fs.keySet()) {
                    if (!k.startsWith(path + "/")) continue;
                    String r = k.substring(path.length() + 1);
                    int sl = r.indexOf('/');
                    String nm = sl < 0 ? r : r.substring(0, sl);
                    if (!names.contains(nm)) names.add(nm);
                }
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                b.write(0);
                byte[] more = { 0 };
                for (int i = start; i < names.size(); i++) {
                    byte[] nb = (names.get(i) + "\n").getBytes(StandardCharsets.US_ASCII);
                    if (b.size() + nb.length > 4000) { more[0] = 1; break; }
                    b.write(nb, 0, nb.length);
                }
                byte[] d = b.toByteArray();
                d[0] = more[0];
                answer(op, seq, 0, d);
                break;
            }
            case 8:
                answer(op, seq, path(p, 3) == null ? -1 : 0, e);
                break;
            default:
                answer(op, seq, -7, e);
            }
        }
    }

    static byte[] rnd(int len, long seed) {
        byte[] b = new byte[len];
        new Random(seed).nextBytes(b);
        return b;
    }

    static byte[] zip(String[] names, byte[][] data) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(b)) {
            for (int i = 0; i < names.length; i++) {
                z.putNextEntry(new ZipEntry(names[i]));
                if (data[i] != null) z.write(data[i]);
                z.closeEntry();
            }
        }
        return b.toByteArray();
    }

    public static void main(String[] a) throws Exception {
        Sim s = new Sim();
        RadioFiles f = new RadioFiles(s);
        f.pollMs = 0;
        f.timeoutMs = 200;
        byte[] big = rnd(123457, 1), exact = rnd(8000, 2);
        s.fs.put("/sdc1/mods/log/aa6.log", big);
        s.fs.put("/sdc1/mods/log/exact.log", exact);
        s.fs.put("/sdc1/mods/log/empty.log", new byte[0]);
        s.fs.put("/sdc1/mods/log/core/AndroidAuto.core", rnd(10, 3));
        s.fs.put("/sdc1/VERSION.txt", "gesamttest RC43\n".getBytes(StandardCharsets.US_ASCII));
        s.fs.put("/sdc1/delphi.sh", "#!/bin/sh\n".getBytes(StandardCharsets.US_ASCII));

        check(f.info().startsWith("RC43-AA6M card=/sdc1"), "INFO");
        check(Arrays.equals(f.read("mods/log/aa6.log", null), big), "read 123457 bytes in 4000-byte pieces, window 6");
        check(Arrays.equals(f.read("mods/log/exact.log", null), exact), "read a file of exactly 2 x 4000 bytes");
        check(f.read("mods/log/empty.log", null).length == 0, "read an empty file");
        check(f.readText("VERSION.txt").equals("gesamttest RC43\n"), "readText");
        try { f.read("mods/log/none.log", null); check(false, "missing file"); } catch (FileNotFoundException e) { check(true, "missing file -> FileNotFoundException"); }
        try { f.read("../etc/rc", null); check(false, "dotdot"); } catch (IOException e) { check(e.getMessage().contains("nicht erlaubt"), "'..' refused in the app"); }
        try { f.read("mods/a b.txt", null); check(false, "space"); } catch (IOException e) { check(e.getMessage().contains("Leer"), "space refused in the app"); }
        List<String> l = f.list("mods/log");
        check(l.size() == 4 && l.contains("aa6.log") && l.contains("core"), "LIST mods/log " + l);
        for (int i = 0; i < 400; i++) s.fs.put(String.format("/sdc1/many/file-number-%04d.log", i), new byte[1]);
        check(f.list("many").size() == 400, "LIST pages with more=1 (400 names)");
        try { f.list("mods/log/aa6.log"); check(false, "list file"); } catch (IOException e) { check(!(e instanceof FileNotFoundException), "LIST of a file -> error -6"); }

        // live log: size by probing, readAt for the new part
        check(f.size("mods/log/aa6.log") == big.length, "size() of 123457 bytes by probing");
        check(f.size("mods/log/exact.log") == 8000, "size() of exactly 8000 bytes");
        check(f.size("mods/log/empty.log") == 0, "size() of an empty file");
        s.fs.put("/sdc1/mods/log/one.log", new byte[] { 'x' });
        check(f.size("mods/log/one.log") == 1, "size() of 1 byte");
        check(f.size("mods/log/core/AndroidAuto.core") == 10, "size() of 10 bytes");
        try { f.size("mods/log/none.log"); check(false, "size missing"); } catch (FileNotFoundException e) { check(true, "size() of a missing file -> FileNotFoundException"); }
        check(Arrays.equals(f.readAt("mods/log/aa6.log", 123000, 4000), Arrays.copyOfRange(big, 123000, 123457)), "readAt tail piece");
        check(f.readAt("mods/log/aa6.log", 123457, 4000).length == 0 && f.readAt("mods/log/aa6.log", 999999, 10).length == 0, "readAt at/after EOF -> empty");
        byte[] w = rnd(50001, 4);
        f.write("mods/aa/test.bin", w);
        check(Arrays.equals(s.fs.get("/sdc1/mods/aa/test.bin"), w), "write 50001 bytes (8000-byte frames)");
        f.write("ram/aa_battery", "84 laedt\n".getBytes(StandardCharsets.US_ASCII));
        check(new String(s.fs.get("/ramdisk/sdmods/aa_battery"), StandardCharsets.US_ASCII).equals("84 laedt\n"), "ram/ prefix");
        f.write("mods/zero", new byte[0]);
        check(s.fs.get("/sdc1/mods/zero").length == 0, "write an empty file");
        check(f.remove("mods/zero") && !s.fs.containsKey("/sdc1/mods/zero"), "REMOVE");
        check(!f.remove("mods/zero"), "REMOVE of a missing file -> false");

        // lost frames: every 7th frame vanishes -> offset error / missing answers -> file written again
        s.dropEvery = 7;
        byte[] w2 = rnd(70000, 5);
        f.write("mods/aa/lossy.bin", w2);
        check(Arrays.equals(s.fs.get("/sdc1/mods/aa/lossy.bin"), w2), "write survives lost frames");
        check(Arrays.equals(f.read("mods/log/aa6.log", null), big), "read survives lost frames");
        s.dropEvery = 0;

        // radio cannot take 8000-byte frames -> falls back to 4000
        s.maxFrame = 4200;
        RadioFiles g = new RadioFiles(s);
        g.pollMs = 0;
        g.timeoutMs = 100;
        byte[] w3 = rnd(20000, 6);
        g.write("mods/aa/small.bin", w3);
        check(Arrays.equals(s.fs.get("/sdc1/mods/aa/small.bin"), w3) && g.writeChunk == 4000, "falls back to 4000-byte frames");
        s.maxFrame = 8200;

        // queue pressure: radio takes one frame per request
        s.perRequest = 1;
        byte[] w4 = rnd(400000, 7);
        f.write("mods/aa/slow.bin", w4);
        check(Arrays.equals(s.fs.get("/sdc1/mods/aa/slow.bin"), w4), "write with a slow radio (queue full handling)");
        s.perRequest = 3;

        // aa=0: clear error
        s.aa = false;
        try { f.info(); check(false, "aa=0"); } catch (IOException e) { check(e.getMessage().contains("aa=0"), "aa=0 -> clear message"); }
        s.aa = true;

        // Dongle-4 rd= field: aa=0 on a quiet session (VW menu, no audio) but rd=1 -> requests go through
        s.aa = false; s.rd = "1";
        check(f.info().startsWith("RC43-AA6M"), "aa=0 rd=1 (quiet AA session, Dongle-4) -> request works");
        s.rd = "0";
        try { f.info(); check(false, "rd=0"); } catch (IOException e) { check(e.getMessage().contains("rd=0"), "rd=0 -> clear message: " + e.getMessage()); }
        s.aa = true;
        try { f.info(); check(false, "aa=1 rd=0"); } catch (IOException e) { check(e.getMessage().contains("rd=0"), "rd present decides alone (aa=1 rd=0)"); }
        s.rd = null;

        // dongle without MITM (plain_link), radio older than RC59: clear message instead of a bare timeout
        s.plainNoAck = true;
        try { f.info(); check(false, "pr=0"); } catch (IOException e) { check(e.getMessage().contains("RC59-AA7D") && e.getMessage().contains("pr=0"), "plain_link pr=0 -> names RC59: " + e.getMessage()); }
        s.plainNoAck = false;
        s.bin.clear();
        check(f.info().startsWith("RC43-AA6M"), "after pr=0 the next request works again");

        // packages
        final byte[] pkg = zip(new String[] { "gesamttest/", "gesamttest/delphi.sh", "gesamttest/VERSION.txt", "gesamttest/mods/boot.sh",
            "gesamttest/mods/aa/AndroidAuto.RC43-AA6M", "gesamttest/mods/log/old.log", "__MACOSX/._x" },
            new byte[][] { null, "#!/bin/sh\n".getBytes(), "gesamttest RC44\n".getBytes(), "echo\n".getBytes(), rnd(30000, 8), "x".getBytes(), "y".getBytes() });
        RadioFiles.Plan p = RadioFiles.scan(() -> new ByteArrayInputStream(pkg));
        check(p.prefix.equals("gesamttest/") && p.files.size() == 4 && p.version.equals("gesamttest RC44"), "scan: folder prefix stripped, logs/junk skipped " + p.files);
        String dir = f.flash(() -> new ByteArrayInputStream(pkg), "20261202140000", null);
        check(dir.equals("aaflash/up_20261202140000/"), "flash dir");
        check(Arrays.equals(s.fs.get("/sdc1/aaflash/up_20261202140000/mods/aa/AndroidAuto.RC43-AA6M"), rnd(30000, 8))
            && s.fs.containsKey("/sdc1/aaflash/up_20261202140000/READY")
            && !s.fs.containsKey("/sdc1/aaflash/up_20261202140000/mods/log/old.log"), "flash: files + READY, no logs");
        check(f.flashState().contains("wartet auf den naechsten Start"), "flashState: package waiting");
        check(f.lastVerified == 4, "flash: 4 files verified on the card");
        s.fs.keySet().removeIf(k -> k.contains("up_2026"));
        s.corruptOnce = "mods/aa/AndroidAuto.RC43-AA6M";
        f.flash(() -> new ByteArrayInputStream(pkg), "20261202150000", null);
        check(Arrays.equals(s.fs.get("/sdc1/aaflash/up_20261202150000/mods/aa/AndroidAuto.RC43-AA6M"), rnd(30000, 8))
            && s.fs.containsKey("/sdc1/aaflash/up_20261202150000/READY"), "verify finds a short file and uploads it again");
        s.aareboot = true;
        check(f.reboot("test") && s.fs.containsKey("/ramdisk/sdmods/hmi_reboot.done") && !s.fs.containsKey("/sdc1/mods/log/reboot.pending"), "reboot: aareboot takes hmi_reboot.req");
        s.aareboot = false;
        s.fs.remove("/ramdisk/sdmods/hmi_reboot.done");
        check(!f.reboot("test") && !s.fs.containsKey("/ramdisk/sdmods/hmi_reboot.req"), "reboot without aareboot: false, request removed");
        s.fs.keySet().removeIf(k -> k.contains("up_2026"));
        s.fs.put("/sdc1/aaflash/old/VERSION.txt", "v1".getBytes());
        String st = f.flashState();
        check(st.contains("aaflash/old") && !st.contains("Probelauf"), "flashState (delphi.sh v3, ohne Probelauf): " + st);
        f.flashLog("App: Test");
        String fl = new String(s.fs.getOrDefault("/sdc1/mods/log/flash.log", new byte[0]));
        check(fl.contains("App: Test") && fl.contains("App: Paket aaflash/up_"), "flash/flashLog write flash.log: " + fl);
        final byte[] bad = zip(new String[] { "mods/aa/aa.cfg" }, new byte[][] { "x=1".getBytes() });
        try { RadioFiles.scan(() -> new ByteArrayInputStream(bad)); check(false, "no boot.sh"); } catch (IOException e) { check(e.getMessage().contains("boot.sh"), "ZIP with mods/ but without boot.sh refused"); }
        final byte[] sp = zip(new String[] { "mods/boot.sh", "mods/a b.txt" }, new byte[][] { "x".getBytes(), "y".getBytes() });
        try { RadioFiles.scan(() -> new ByteArrayInputStream(sp)); check(false, "space"); } catch (IOException e) { check(e.getMessage().contains("Leer"), "ZIP name with space refused before upload"); }
        final byte[] cfg = zip(new String[] { "VERSION.txt" }, new byte[][] { "nur Version".getBytes() });
        check(RadioFiles.scan(() -> new ByteArrayInputStream(cfg)).files.size() == 1, "small package without mods/ allowed");

        // empty card: straight into the root, delphi.sh last, no READY
        s.fs.clear();
        String where = f.flash(() -> new ByteArrayInputStream(pkg), "20261202170000", null);
        check(f.freshCard && where.contains("leer") && Arrays.equals(s.fs.get("/sdc1/mods/aa/AndroidAuto.RC43-AA6M"), rnd(30000, 8))
            && s.fs.containsKey("/sdc1/delphi.sh") && s.fs.containsKey("/sdc1/mods/boot.sh")
            && s.fs.keySet().stream().noneMatch(k -> k.contains("aaflash")), "empty card: files in the root, no aaflash/READY");
        String[] order = s.fs.keySet().toArray(new String[0]);
        check(s.lastWritten.equals("/sdc1/delphi.sh"), "empty card: delphi.sh written last (" + s.lastWritten + ")");
        f.flash(() -> new ByteArrayInputStream(pkg), "20261202170100", null);
        check(!f.freshCard && s.fs.containsKey("/sdc1/aaflash/up_20261202170100/READY"), "card with delphi.sh: staged in aaflash as before");

        System.out.println("RadioFilesTest OK (" + n + " checks, " + s.requests + " requests)");
    }
}
