package de.vw.mib.asl.internal.list.impl;
public class GenericASLList { int id; public GenericASLList(int id) { this.id = id; }
  public void updateList(Object[] o) { de.vw.mib.asl.api.navbap.ASLNavBAPFactory.log.add(id + " " + o[0]); } }
