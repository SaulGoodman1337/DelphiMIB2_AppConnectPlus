package de.mib2mods.aafahrzeug;
import java.io.*; import java.net.*;
public class RealSwupdateUpload {
    public static void main(String[] a) throws Exception {
        File f = new File(a[0]); int port = Integer.parseInt(a[1]);
        // 2) App-Code: DongleHttp.upload wie FlashService.dongle()
        long[] last = {0};
        try (Socket s = new Socket("127.0.0.1", port); InputStream in = new FileInputStream(f)) {
            DongleHttp.Response r = DongleHttp.upload(s, in, f.length(), f.getName(), 180_000, (d, t) -> last[0] = d);
            System.out.println("upload -> HTTP " + r.status + " ok=" + r.ok() + " body=" + r.body.trim() + " sent=" + last[0] + "/" + f.length());
            System.exit(r.ok() && last[0] == f.length() ? 0 : 1);
        }
    }
}
