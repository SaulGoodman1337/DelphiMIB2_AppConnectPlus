package de.mib2mods.aafahrzeug;

import java.util.Map;

/** Hosttest: Zustand des fs0-Backups aus ram/aaapp/backup.state (backup.sh writestate). */
public class BackupStateTest {
    static int n = 0;
    static void check(boolean ok, String what) { n++; if (!ok) throw new AssertionError("FAIL " + what); }

    public static void main(String[] a) {
        BackupState s = BackupState.parse("lauf=nein\ndump=20261209-0812-fs0\nstatus=FERTIG OK: backup/20261209-0812-fs0 (64 MiB Rohabbilder: fs0 fs0p0, alle Teile geprueft)\n"
            + "datei=backup/20261209-0812-fs0/fs0.000 67108864\ndatei=backup/20261209-0812-fs0/fs0p0.000 33554432\ndatei=backup/20261209-0812-fs0/ffs.tar 1048576\n");
        check(!s.running, "lauf=nein");
        check("20261209-0812-fs0".equals(s.dump), "dump-Ordner");
        check(s.files.size() == 3, "3 Dateien");
        check(s.totalBytes() == 67108864L + 33554432L + 1048576L, "Summe");
        check(s.extras().size() == 3 && s.extras().get(0).equals("backup/20261209-0812-fs0/SHA256SUMS.txt"), "Zusatzdateien");
        check(s.summary().startsWith("Dump vorhanden"), "Anzeige Dump");
        BackupState r = BackupState.parse("lauf=ja\ndump=keiner\nstatus=LAEUFT fs0 (12 von 64 MiB)\n");
        check(r.running && r.dump == null && r.files.isEmpty(), "laeuft, kein Dump");
        check(r.summary().startsWith("Backup läuft"), "Anzeige laeuft");
        BackupState e = BackupState.parse(null);
        check(!e.running && e.dump == null, "keine Datei");
        check(e.summary().startsWith("Kein"), "Anzeige ohne Dump");
        BackupState bad = BackupState.parse("datei=../etc/rc 5\ndatei=backup/x/../../y 3\ndatei=backup/ok/fs0.000 x\n");
        check(bad.files.size() == 1 && bad.sizes.get("backup/ok/fs0.000") == -1L, "unsichere Pfade verworfen, Groesse unbekannt");
        String h = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789ABCDEF";
        Map<String, String> m = BackupState.sums(h + "  fs0.000\n" + h + " *sub/ffs.tar\nkaputt\n");
        check(m.size() == 2 && m.get("fs0.000").endsWith("abcdef") && m.containsKey("ffs.tar"), "SHA256SUMS lesen");
        System.out.println("BackupStateTest: " + n + " ok");
    }
}
