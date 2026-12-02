package de.vw.mib.asl.framework.internal.framework;
public class GenericCollector { int[] i = new int[4]; String s;
  public void setIntItem(int k, int v) { i[k] = v; } public void setStringItem(int k, String v) { s = v; }
  public String toString() { return i[0] + "," + i[1] + "," + i[2] + "," + s; } }
