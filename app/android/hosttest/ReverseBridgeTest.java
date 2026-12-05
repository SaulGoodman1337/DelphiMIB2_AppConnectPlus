package de.mib2mods.aafahrzeug;

import java.net.Socket;

public class ReverseBridgeTest {
    public static void main(String[] a) throws Exception {
        int fails = 0;
        ReverseBridge b = new ReverseBridge(39998);
        b.start();
        Thread.sleep(300);
        if (b.take(200) != null) { fails++; System.out.println("FAIL take without dongle"); }
        // "dongle" connects to the phone
        Socket dongle = new Socket("127.0.0.1", 39998);
        Socket s = b.take(2000);
        if (s == null) { fails++; System.out.println("FAIL no accepted socket"); }
        else {
            dongle.getOutputStream().write('X');
            if (s.getInputStream().read() != 'X') { fails++; System.out.println("FAIL pipe"); }
        }
        if (!b.status().contains("verbunden")) { fails++; System.out.println("FAIL status " + b.status()); }
        // second listener on the same port -> "belegt"
        ReverseBridge c = new ReverseBridge(39998);
        c.start();
        Thread.sleep(500);
        if (!c.status().contains("belegt") && !c.status().contains("39998")) { fails++; System.out.println("FAIL busy status " + c.status()); }
        System.out.println("ReverseBridge status busy: " + c.status());
        b.shutdown(); c.shutdown(); dongle.close();
        System.out.println(fails == 0 ? "ReverseBridge host test OK" : "ReverseBridge host test FAILED " + fails);
        System.exit(fails == 0 ? 0 : 1);
    }
}
