package aanav;
import de.vw.mib.asl.api.navbap.ASLNavBAPFactory;
import de.vw.mib.asl.api.navigation.guidance.ASLNavigationGuidanceFactory;
import java.io.*;
import java.util.List;
public class ComponentTest {
  static int fails;
  static void check(String what, boolean ok) { if (!ok) fails++; System.out.println((ok ? "ok   " : "FAIL ") + what); }
  static boolean has(String s) { return ASLNavBAPFactory.log.contains(s); }
  static boolean hasPrefix(String p) { for (int i = 0; i < ASLNavBAPFactory.log.size(); i++) if (((String) ASLNavBAPFactory.log.get(i)).startsWith(p)) return true; return false; }
  public static void main(String[] a) throws Exception {
    File log = File.createTempFile("nav", ".log");
    Component c = new Component();
    java.lang.reflect.Field fc = Component.class.getDeclaredField("cfg");
    fc.setAccessible(true);
    Config cfg = (Config) fc.get(c); cfg.log = log.getAbsolutePath(); cfg.staleMs = 6000;
    java.lang.reflect.Method tick = Component.class.getDeclaredMethod("tickForTest", new Class[] {long.class});
    tick.setAccessible(true);
    FileWriter w = new FileWriter(log, true);
    w.write("# aa-nav v1\n0.1 B mode=1\n0.2 S 1\n"); w.flush();
    tick.invoke(c, new Object[] {new Long(1000)});   // first read: old content only, nothing shown
    check("old content not shown", ASLNavBAPFactory.log.isEmpty());
    w.write("7.184 T side=2 ev=4 ang=0 num=0 img=0 rlen=7 road=52616d736c6f68\n7.184 D m=425 s=63 e3=450000 u=1\n"); w.flush();
    tick.invoke(c, new Object[] {new Long(1300)});
    System.out.println(ASLNavBAPFactory.log);
    check("DP 732=1", has("DP 732=1"));
    check("751 TURN right", has("751 13,64,0,"));
    check("838 TURN right", has("838 13,64,0,"));
    check("744 road", has("744 Ramsloh|"));
    check("741 dist", has("741 425 0 false 0"));
    check("navsd forced while AA guides", "show rg=true info=true".equals(Probe.last));
    check("1.3: no destination writes", !hasPrefix("749 ") && !hasPrefix("750 "));
    ASLNavBAPFactory.log.clear();
    w.write("8.0 D m=250 s=40 e3=250000 u=1\n"); w.flush();
    tick.invoke(c, new Object[] {new Long(1600)});
    check("only distance rewritten with bargraph", ASLNavBAPFactory.log.size() == 1 && has("741 250 0 true 83"));
    ASLNavBAPFactory.log.clear();
    tick.invoke(c, new Object[] {new Long(1900)});
    check("no change, no write", ASLNavBAPFactory.log.isEmpty());
    // resend (default on, 3000 ms): same maneuver pushed again, navsd statuses recomputed
    tick.invoke(c, new Object[] {new Long(1600 + 3000)});
    System.out.println(ASLNavBAPFactory.log);
    check("resend: arrow again", has("751 13,64,0,") && has("838 13,64,0,"));
    check("resend: road + distance again", has("744 Ramsloh|") && has("741 250 0 true 83"));
    check("resend: 732 again", has("DP 732=1"));
    check("resend: navsd recompute", Probe.resends == 1);
    ASLNavBAPFactory.log.clear();
    tick.invoke(c, new Object[] {new Long(1600 + 3200)});
    check("resend: not before resend_ms", ASLNavBAPFactory.log.isEmpty() && Probe.resends == 1);
    cfg.resend = false;
    tick.invoke(c, new Object[] {new Long(1600 + 5800)});
    check("resend=0: no write", ASLNavBAPFactory.log.isEmpty());
    cfg.resend = true;
    ASLNavBAPFactory.log.clear();
    // OEM navigation starts: stop without touching anything
    ASLNavigationGuidanceFactory.state = 1;
    w.write("9.0 D m=240 s=39 e3=250000 u=1\n"); w.flush();
    tick.invoke(c, new Object[] {new Long(2200)});
    check("OEM active: no writes", ASLNavBAPFactory.log.isEmpty());
    check("OEM active: navsd force off", "release rg=false info=false".equals(Probe.last));
    ASLNavigationGuidanceFactory.state = 0;
    w.write("10.0 D m=230 s=38 e3=200000 u=1\n"); w.flush();
    tick.invoke(c, new Object[] {new Long(2500)});
    check("OEM idle again: retake with 732", has("DP 732=1") && has("751 13,64,0,"));
    ASLNavBAPFactory.log.clear();
    // stale: no lines for > stale_ms -> release
    tick.invoke(c, new Object[] {new Long(2500 + 7000)});
    System.out.println(ASLNavBAPFactory.log);
    check("stale -> release incl. 732=0", has("DP 732=0") && has("751 0,0,0,") && has("744 |"));
    ASLNavBAPFactory.log.clear();
    // guidance status inactive -> release once
    w.write("11.0 T side=2 ev=4 ang=0 num=0 img=0 rlen=0 road=\n11.0 D m=200 s=30 e3=200000 u=1\n"); w.flush();
    tick.invoke(c, new Object[] {new Long(10000)});
    w.write("12.0 S 2\n"); w.flush();
    ASLNavBAPFactory.log.clear();
    tick.invoke(c, new Object[] {new Long(10300)});
    check("S 2 -> release", has("DP 732=0"));
    check("S 2 -> navsd force off", "release rg=false info=false".equals(Probe.last));
    // AA 1.7 (device log 30.11. 19:30, standing at departure): destination distance + remaining time
    w.write("# aa-nav v1\n0.6 B mode=1\n369.613 S 1\n"
      + "369.613 U type=8006 len=62 hex=0a2c0a02080112120a105269636874756e672052616d736c6f6822120a105269636874756e672052616d736c6f68120e0a0c4cc3bc64656e736368656964\n"
      + "369.613 U type=8007 len=33 hex=0a070a05120130180112160a0a08bd361203372c301803120532303a333818df05\n"); w.flush();
    ASLNavBAPFactory.log.clear();
    tick.invoke(c, new Object[] {new Long(11000)});
    System.out.println(ASLNavBAPFactory.log);
    check("1.7 dest distance 749", has("749 6973 255"));
    check("1.7 remaining time 0:12", has("750 0:12"));
    check("1.7 depart road", has("744 Richtung Ramsloh|L\u00fcdenscheid") || hasPrefix("744 Richtung Ramsloh"));
    ASLNavBAPFactory.log.clear();
    w.write("386.081 U type=8007 len=33 hex=0a070a05120130180112160a0a08a4361203362c391803120532303a333818db05\n"); w.flush();
    tick.invoke(c, new Object[] {new Long(11300)});
    System.out.println(ASLNavBAPFactory.log);
    check("1.7 dest distance update only", has("749 6948 255") && !hasPrefix("750 "));
    ASLNavBAPFactory.log.clear();
    w.write("390.0 S 2\n"); w.flush();
    tick.invoke(c, new Object[] {new Long(11600)});
    check("release clears destination", has("749 0 255") && has("750 -1:-1"));
    w.close(); log.delete();
    System.out.println(fails == 0 ? "ALL OK" : "FAILURES " + fails);
    System.exit(fails == 0 ? 0 : 1);
  }
}
