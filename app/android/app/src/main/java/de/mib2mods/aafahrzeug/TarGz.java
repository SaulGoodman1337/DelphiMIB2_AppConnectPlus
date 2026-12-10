package de.mib2mods.aafahrzeug;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Packt ein tar.gz vom Radio (logpack.sh: GNU tar | gzip) auf dem Handy in eine ZIP um.
 * Das Radio komprimiert mit gzip (Deflate, wie ZIP), die App setzt die Eintraege nur um,
 * damit der Export eine normale ZIP bleibt, die jedes Handy/Windows ohne 7-Zip oeffnet.
 *
 * Unterstuetzt: ustar/GNU-Kopf (Name 100 + Praefix 155), GNU-Langnamen ('L'),
 * pax-Erweiterung ('x', path=), Groesse oktal oder GNU base-256. Nur normale Dateien
 * ('0' bzw. NUL) werden uebernommen; Ordner, Links und Geraete werden uebersprungen.
 * CRC32 und Laenge des gzip-Stroms prueft GZIPInputStream am Ende (IOException bei Defekt).
 */
public final class TarGz {
    private TarGz() {}

    public interface Progress {
        void entry(int count, String name, long bytes);
    }

    public static final class Result {
        public int files;
        public long bytes;
    }

    /** Liest das tar.gz aus [gz] und schreibt jede Datei als [prefix]+name in [z]. */
    public static Result toZip(InputStream gz, ZipOutputStream z, String prefix, Progress pr) throws IOException {
        InputStream in = new GZIPInputStream(gz, 65536);
        Result r = new Result();
        byte[] h = new byte[512];
        byte[] buf = new byte[65536];
        String longName = null;
        int zeros = 0;
        while (true) {
            if (!readFully(in, h, true)) break;            // Ende ohne Nullbloecke: tolerieren
            if (allZero(h)) {
                if (++zeros >= 2) break;
                continue;
            }
            zeros = 0;
            if (!checksumOk(h)) throw new IOException("tar: Kopf-Pruefsumme falsch nach " + r.files + " Dateien");
            long size = size(h);
            char type = (char) (h[156] & 0xff);
            long pad = (512 - (size % 512)) % 512;
            if (type == 'L' || type == 'x') {
                if (size > 1 << 20) throw new IOException("tar: Erweiterungskopf zu gross");
                byte[] d = new byte[(int) size];
                readFully(in, d, false);
                skip(in, pad);
                if (type == 'L') longName = cstr(d, 0, d.length);
                else {
                    String p = paxPath(d);
                    if (p != null) longName = p;
                }
                continue;
            }
            String name = longName != null ? longName : headerName(h);
            longName = null;
            if (type == '0' || type == 0 || type == '7') {
                String n = clean(name);
                if (n == null) {
                    skip(in, size + pad);
                    continue;
                }
                z.putNextEntry(new ZipEntry(prefix + n));
                long left = size;
                while (left > 0) {
                    int k = in.read(buf, 0, (int) Math.min(buf.length, left));
                    if (k < 0) throw new EOFException("tar: Datei " + n + " abgeschnitten");
                    z.write(buf, 0, k);
                    left -= k;
                }
                z.closeEntry();
                skip(in, pad);
                r.files++;
                r.bytes += size;
                if (pr != null) pr.entry(r.files, n, r.bytes);
            } else {
                skip(in, size + pad);                      // Ordner, Links, Geraete
            }
        }
        // Rest bis zum gzip-Ende lesen, damit GZIPInputStream den Trailer (CRC32, Laenge) prueft
        while (in.read(buf) >= 0) { /* Fuellbloecke */ }
        return r;
    }

    /** Kein absoluter Pfad, kein "..", fuehrendes "./" weg; null = ueberspringen. */
    static String clean(String n) {
        while (n.startsWith("./")) n = n.substring(2);
        while (n.startsWith("/")) n = n.substring(1);
        if (n.isEmpty() || n.endsWith("/")) return null;
        for (String part : n.split("/")) if (part.equals("..")) return null;
        return n;
    }

    static String headerName(byte[] h) {
        String name = cstr(h, 0, 100);
        String magic = cstr(h, 257, 6);
        if (magic.startsWith("ustar")) {
            // POSIX ustar: Praefix 345..499. GNU-Format ("ustar  ") nutzt das Feld anders.
            boolean gnu = h[262] == ' ';
            if (!gnu) {
                String pre = cstr(h, 345, 155);
                if (!pre.isEmpty()) name = pre + "/" + name;
            }
        }
        return name;
    }

    static long size(byte[] h) throws IOException {
        if ((h[124] & 0x80) != 0) {                      // GNU base-256
            long v = 0;
            for (int i = 125; i < 136; i++) v = (v << 8) | (h[i] & 0xff);
            return v;
        }
        return octal(h, 124, 12);
    }

    static long octal(byte[] h, int off, int len) throws IOException {
        long v = 0;
        int i = off, end = off + len;
        while (i < end && (h[i] == ' ' || h[i] == 0)) i++;
        for (; i < end; i++) {
            int c = h[i];
            if (c == 0 || c == ' ') break;
            if (c < '0' || c > '7') throw new IOException("tar: Zahl im Kopf ungueltig");
            v = v * 8 + (c - '0');
        }
        return v;
    }

    static boolean checksumOk(byte[] h) throws IOException {
        long want = octal(h, 148, 8);
        long u = 0, s = 0;
        for (int i = 0; i < 512; i++) {
            int b = (i >= 148 && i < 156) ? ' ' : h[i];
            u += b & 0xff;
            s += b;                                         // alte tar-Versionen: vorzeichenbehaftet
        }
        return want == u || want == s;
    }

    static String paxPath(byte[] d) {
        // Eintraege "<len> key=value\n"
        int i = 0;
        while (i < d.length) {
            int sp = i;
            while (sp < d.length && d[sp] != ' ') sp++;
            int len;
            try {
                len = Integer.parseInt(new String(d, i, sp - i, StandardCharsets.US_ASCII));
            } catch (NumberFormatException e) {
                return null;
            }
            if (len <= 0 || i + len > d.length) return null;
            String kv = new String(d, sp + 1, i + len - sp - 2, StandardCharsets.UTF_8);
            if (kv.startsWith("path=")) return kv.substring(5);
            i += len;
        }
        return null;
    }

    static String cstr(byte[] b, int off, int len) {
        int e = off;
        while (e < off + len && b[e] != 0) e++;
        return new String(b, off, e - off, StandardCharsets.UTF_8);
    }

    static boolean allZero(byte[] b) {
        for (byte x : b) if (x != 0) return false;
        return true;
    }

    /** true = voll gelesen; false = sauberes Ende vor dem ersten Byte (nur wenn [eofOk]). */
    static boolean readFully(InputStream in, byte[] b, boolean eofOk) throws IOException {
        int o = 0;
        while (o < b.length) {
            int k = in.read(b, o, b.length - o);
            if (k < 0) {
                if (o == 0 && eofOk) return false;
                throw new EOFException("tar: Archiv abgeschnitten");
            }
            o += k;
        }
        return true;
    }

    static void skip(InputStream in, long n) throws IOException {
        byte[] tmp = null;
        while (n > 0) {
            long k = in.skip(n);
            if (k <= 0) {
                if (tmp == null) tmp = new byte[8192];
                int r = in.read(tmp, 0, (int) Math.min(tmp.length, n));
                if (r < 0) throw new EOFException("tar: Archiv abgeschnitten");
                k = r;
            }
            n -= k;
        }
    }
}
