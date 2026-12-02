import ghidra.app.script.GhidraScript;
import ghidra.app.decompiler.*;
import ghidra.program.model.listing.*;
import ghidra.program.model.data.*;
import ghidra.program.model.symbol.*;
import java.io.*;
public class Export extends GhidraScript {
  public void run() throws Exception {
    String out="/tmp/mib2-test/vip/out/";
    new File(out).mkdirs();
    PrintWriter st=new PrintWriter(out+"strings_xref.txt");
    DataIterator it=currentProgram.getListing().getDefinedData(true);
    while(it.hasNext()){ Data d=it.next(); if(!(d.getDataType() instanceof AbstractStringDataType)) continue;
      String v=String.valueOf(d.getValue()).replace("\n","\\n");
      StringBuilder sb=new StringBuilder();
      for(Reference r: getReferencesTo(d.getAddress())){ Function f=getFunctionContaining(r.getFromAddress());
        if(f==null){ for(Reference r2: getReferencesTo(r.getFromAddress())){ Function f2=getFunctionContaining(r2.getFromAddress()); sb.append(" ").append(f2==null?("@"+r2.getFromAddress()):f2.getEntryPoint().toString()); } }
        else sb.append(" ").append(f.getEntryPoint()); }
      st.println(d.getAddress()+"\t"+v+"\t"+sb);
    }
    st.close();
    DecompInterface di=new DecompInterface(); di.openProgram(currentProgram);
    PrintWriter dc=new PrintWriter(out+"decomp.c");
    PrintWriter fl=new PrintWriter(out+"functions.txt");
    for(Function f: currentProgram.getFunctionManager().getFunctions(true)){
      fl.println(f.getEntryPoint()+"\t"+f.getBody().getNumAddresses()+"\t"+f.getName());
      DecompileResults r=di.decompileFunction(f,60,monitor);
      dc.println("// ===== "+f.getName()+" @ "+f.getEntryPoint());
      if(r!=null && r.decompileCompleted()) dc.println(r.getDecompiledFunction().getC()); else dc.println("// decompile failed");
    }
    dc.close(); fl.close();
  }
}
