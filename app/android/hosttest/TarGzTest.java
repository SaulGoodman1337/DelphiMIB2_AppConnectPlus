package de.mib2mods.aafahrzeug;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/** Host test TarGz: tar.gz (GNU tar, wie logpack.sh) -> ZIP. Args: <ok.tar.gz> <src-dir> <kaputt.tar.gz> */
public class TarGzTest {
    static void check(boolean c, String m) { if (!c) throw new AssertionError(m); }

    public static void main(String[] a) throws Exception {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        TarGz.Result r;
        try (ZipOutputStream z = new ZipOutputStream(bo); InputStream in = new FileInputStream(a[0])) {
            r = TarGz.toZip(in, z, "radio/", null);
        }
        Map<String, byte[]> got = new HashMap<>();
        try (ZipInputStream zi = new ZipInputStream(new ByteArrayInputStream(bo.toByteArray()))) {
            for (ZipEntry e; (e = zi.getNextEntry()) != null; ) got.put(e.getName(), zi.readAllBytes());
        }
        Path src = Paths.get(a[1]);
        int n = 0;
        try (var w = Files.walk(src.resolve("log"))) {
            for (Path p : (Iterable<Path>) w::iterator) {
                if (!Files.isRegularFile(p)) continue;
                String rel = "radio/" + src.relativize(p).toString().replace('\\', '/');
                check(got.containsKey(rel), "fehlt in ZIP: " + rel + " (hat " + got.keySet() + ")");
                check(Arrays.equals(got.get(rel), Files.readAllBytes(p)), "Inhalt falsch: " + rel);
                n++;
            }
        }
        check(r.files == n && got.size() == n, "Anzahl " + r.files + "/" + got.size() + " statt " + n);
        check(TarGz.clean("../x") == null && TarGz.clean("a/../b") == null && "a/b".equals(TarGz.clean("./a/b")), "clean");
        boolean failed = false;
        try (ZipOutputStream z = new ZipOutputStream(new ByteArrayOutputStream()); InputStream in = new FileInputStream(a[2])) {
            TarGz.toZip(in, z, "", null);
        } catch (IOException e) { failed = true; }
        check(failed, "kaputtes Archiv nicht erkannt");
        System.out.println("TarGzTest ok: " + n + " Dateien, " + r.bytes + " Byte");
    }
}
