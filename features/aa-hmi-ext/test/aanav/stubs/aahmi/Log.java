package aahmi;
public final class Log { public static void i(String s) { System.out.println("LOG " + s); } public static void i2(String a, String b) { i(a + b); }
  public static String configPath(String n) { return null; }
  public static void w(String a, Throwable e) { i("W " + a + ": " + e); e.printStackTrace(); } }
