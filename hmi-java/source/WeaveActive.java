import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.*;
import org.objectweb.asm.*;

/** Offline bytecode rewrite of exact converted H29.319.115 classes. No device I/O. */
public final class WeaveActive {
 static final String ROOT="de/vw/mib/asl/internal/";
 static final String LOCK=ROOT+"system/keypanel/lock/KeyLockServiceImpl",UTIL=ROOT+"system/util/SystemKeyUtil";
 static final String AA=ROOT+"androidauto/target/AndroidAutoTarget",CP=ROOT+"carplay/target/HsmTarget";
 static final String START=ROOT+"androidauto/target/StartupHandler",PROP=ROOT+"carplay/common/CarPlayGlobalProperies";
 static final String SMI=ROOT+"smartphoneintegration/common/SmartPhoneIntegrationGlobalProperyAccessor";
 static final String DISP="de/vw/mib/asl/framework/internal/impl/displaymanagement/DisplayableServiceImpl",POP=ROOT+"androidauto/target/PopupHandler";
 static final String HOOK="projectionkeys/active/ActiveHook", HOST="projectionkeys/active/ActiveHook";
 static final String[] N={LOCK,UTIL,AA,CP,START,PROP,SMI,DISP,POP};
 static final String[] H={"f28b415dd30757afb8557b74823d6bd6a4383abf37a79afbd7533a93a9d8d46b","f479ded5c963493de6d228dd5ad81991da422aff8af110e20c8d838ed6d94909","4014ee64fb2be86cd319528486a259544dccc7a8d834f9116932bc6b0423afcf","50891513446dad0b751e2effe2e2a14b1513525753aa5f26cccadf4292d7b19e","f71c72ac196ac3b5087234021e02118ca5f7bb34d759645c452e142679304098","87e8faf6172ef2b7f205905e550df75ed0637a166c43c3e948f2927919508f9e","03d35e50e3d4b84cdbafc2da3a07b037e181f06ab85835e7c1038e96a1113fd4","36d84a5582443347c6b515f27129f7e7b244c253367164a978e5c5b37bdee3a7","01c3a5c311ea9e59671b0488dde673336a634cfeeeaab48cee20592fa7b4ea89"};
 static void call(MethodVisitor m,String owner,String n,String d){m.visitMethodInsn(Opcodes.INVOKESTATIC,owner,n,d,false);}
 static boolean is(String n,String d,String en,String ed){return n.equals(en)&&d.equals(ed);}
 static String keyDesc="(L"+UTIL+";III)V";
 static byte[] read(String file,String n)throws Exception{try(ZipFile z=new ZipFile(file)){ZipEntry e=z.getEntry(n+".class");return e==null?null:z.getInputStream(e).readAllBytes();}}
 public static void main(String[] args)throws Exception{
  if(args.length!=3)throw new IllegalArgumentException("target.jar extra.jar output-dir");
  for(int i=0;i<N.length;i++){
   final String cl=N[i];byte[] b=read(args[0],cl);if(b==null)b=read(args[1],cl);if(b==null)throw new IllegalStateException("missing "+cl);
   String h=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));if(!h.equals(H[i]))throw new IllegalStateException("wrong fingerprint "+cl+" "+h);
   final List<String> entries=new ArrayList<>();final int[] replacements={0,0};
   ClassReader r=new ClassReader(b);ClassWriter w=new ClassWriter(r,ClassWriter.COMPUTE_MAXS);
   r.accept(new ClassVisitor(Opcodes.ASM9,w){
    public void visitEnd(){super.visitField(Opcodes.ACC_PUBLIC|Opcodes.ACC_STATIC|Opcodes.ACC_FINAL,"PK_ACTIVE_OVERLAY_VERSION","I",null,10).visitEnd();super.visitEnd();}
    public MethodVisitor visitMethod(int a,String n,String d,String s,String[] e){
     MethodVisitor m=super.visitMethod(a,n,d,s,e);
     final boolean keyPhys=cl.equals(LOCK)&&is(n,d,"processKeyEvent","(III)V");
     final boolean keySynth=cl.equals(LOCK)&&is(n,d,"simulateReleaseEvent","(L"+ROOT+"system/keypanel/lock/DsiKeyDescriptor;I)V");
     final boolean bnse=cl.equals(UTIL)&&is(n,d,"releaseLastSentKeyInBnseCase","()V");
     final boolean aaEvent=cl.equals(AA)&&is(n,d,"gotEvent","(Lde/vw/mib/genericevents/EventGeneric;)V");
     final boolean cpEvent=cl.equals(CP)&&is(n,d,"gotEvent","(Lde/vw/mib/genericevents/EventGeneric;)V");
     final boolean aaCall=cl.equals(AA)&&is(n,d,"dsiAndroidAuto2UpdateCallState","([Lorg/dsi/ifc/androidauto2/CallState;I)V");
     final boolean cpCall=cl.equals(CP)&&is(n,d,"dsiCarplayUpdateCallState","([Lorg/dsi/ifc/carplay/CallState;I)V");
     final boolean invalidate=(cl.equals(AA)||cl.equals(CP))&&(is(n,d,"initializeDSI","()V")||is(n,d,"deInitializeDSI","()V"))
       ||cl.equals(START)&&(is(n,d,"setDeviceConnected","(Z)V")||is(n,d,"setDSI2Registered","(Z)V"))
       ||cl.equals(PROP)&&is(n,d,"setConnectionState","(I)V")
       ||cl.equals(SMI)&&(is(n,d,"setCurrentConnectionState","(I)V")||is(n,d,"setDsiConnectionState","(I)V")||is(n,d,"setCurrentConnectedDeviceASLExtended","(L"+ROOT+"smartphoneintegration/common/DeviceASLExtended;)V")||is(n,d,"setCurrentConnectedDeviceAslExtended","(I)V")||is(n,d,"resetCurrentSelectedAndConnectedDevice","()V")||is(n,d,"resetCurrentConnectedDeviceOnly","()V")||is(n,d,"setConnectionSwitchActive","(Z)V")||is(n,d,"setBusResetActive","(Z)V"));
     final boolean guard=cl.equals(DISP)&&is(n,d,"updateDisplayables","([I)V")||cl.equals(SMI)&&(is(n,d,"setInternalHFPCallActive","(Z)V")||is(n,d,"setInternalOCUCallActive","(Z)V"));
     final boolean pop=cl.equals(POP)&&is(n,d,"onPopupInformationChanged","(I)V");
     if(!(keyPhys||keySynth||bnse||aaEvent||cpEvent||aaCall||cpCall||invalidate||guard||pop))return m;
     entries.add(n+d);
     return new MethodVisitor(Opcodes.ASM9,m){
      public void visitCode(){super.visitCode();
       if(bnse)call(m,HOOK,"cancel","()V");
       if(invalidate)call(m,HOST,"invalidate","()V");
       if(guard)call(m,HOST,"invalidateGuard","()V");
       if(aaEvent||aaCall){m.visitVarInsn(Opcodes.ALOAD,0);call(m,HOST,"onAAEvent","(Ljava/lang/Object;)V");}
       if(cpEvent||cpCall){m.visitVarInsn(Opcodes.ALOAD,0);call(m,HOST,"onCPEvent","(Ljava/lang/Object;)V");}
       if(aaCall){m.visitVarInsn(Opcodes.ALOAD,0);m.visitVarInsn(Opcodes.ALOAD,1);m.visitVarInsn(Opcodes.ILOAD,2);call(m,HOST,"aaCalls","(Ljava/lang/Object;[Lorg/dsi/ifc/androidauto2/CallState;I)V");}
       if(pop){m.visitVarInsn(Opcodes.ILOAD,1);call(m,HOST,"aaPopup","(I)V");}
      }
      public void visitInsn(int op){if(cpCall&&op==Opcodes.RETURN){m.visitVarInsn(Opcodes.ALOAD,0);m.visitVarInsn(Opcodes.ALOAD,1);m.visitVarInsn(Opcodes.ILOAD,2);call(m,HOST,"cpCalls","(Ljava/lang/Object;[Lorg/dsi/ifc/carplay/CallState;I)V");}super.visitInsn(op);}
      public void visitMethodInsn(int op,String owner,String name,String desc,boolean itf){
       if((keyPhys||keySynth||bnse)&&op==Opcodes.INVOKEVIRTUAL&&owner.equals(UTIL)&&is(name,desc,"createAndSubmitHardkeyEvent","(III)V")){
        replacements[keyPhys?0:1]++;call(m,HOOK,keyPhys?"physical":"synthetic",keyDesc);
       }else super.visitMethodInsn(op,owner,name,desc,itf);
      }
     };
    }
   },0);
   int expected=cl.equals(LOCK)?2:cl.equals(UTIL)?1:cl.equals(AA)||cl.equals(CP)?4:cl.equals(START)?2:cl.equals(PROP)?1:cl.equals(SMI)?10:1;
   if(entries.size()!=expected)throw new IllegalStateException(cl+" expected="+expected+" got="+entries);
   if(cl.equals(LOCK)&&(replacements[0]!=1||replacements[1]!=1)||cl.equals(UTIL)&&(replacements[0]!=0||replacements[1]!=2))throw new IllegalStateException("wrong key callsite count");
   byte[] out=w.toByteArray();if(out[6]!=0||out[7]!=46)throw new IllegalStateException("classfile major not 46");
   Path p=Paths.get(args[2],cl+".class");Files.createDirectories(p.getParent());Files.write(p,out,StandardOpenOption.CREATE_NEW);
   System.out.println("PASS "+cl+" "+entries+" replacements="+Arrays.toString(replacements));
  }
 }
}
