import ghidra.app.script.GhidraScript;
import ghidra.program.model.address.*;
import ghidra.program.model.mem.*;
import ghidra.app.cmd.disassemble.*;
import ghidra.app.cmd.function.*;
import ghidra.program.model.lang.*;
import java.math.BigInteger;
public class MkFuncs extends GhidraScript {
  public void run() throws Exception {
    Memory m=currentProgram.getMemory();
    Address cs=toAddr(0x80000000L), ce=toAddr(0x801efba8L);
    Register tmode=currentProgram.getRegister("TMode");
    int made=0;
    for(MemoryBlock b: m.getBlocks()){ if(!b.isInitialized()) continue;
      Address a=b.getStart();
      while(a.compareTo(b.getEnd())<0){
        long v; try{ v=m.getInt(a)&0xffffffffL; }catch(Exception e){break;}
        if((v&1)==1 && v>=0x80000000L && v<0x801efba8L){
          Address t=toAddr(v-1);
          if(getFunctionAt(t)==null && getFunctionContaining(t)==null && getInstructionContaining(t)==null && getDataContaining(t)==null){
            DisassembleCommand dc=new DisassembleCommand(t,null,true);
            dc.setInitialContext(new RegisterValue(tmode,BigInteger.ONE));
            dc.applyTo(currentProgram,monitor);
            if(getInstructionAt(t)!=null){ new CreateFunctionCmd(t).applyTo(currentProgram,monitor); made++; }
          } else if(getFunctionAt(t)==null && getInstructionAt(t)!=null && getFunctionContaining(t)==null){
            new CreateFunctionCmd(t).applyTo(currentProgram,monitor); made++;
          }
        }
        a=a.add(4);
      }
    }
    println("MADE "+made);
    analyzeChanges(currentProgram);
  }
}
