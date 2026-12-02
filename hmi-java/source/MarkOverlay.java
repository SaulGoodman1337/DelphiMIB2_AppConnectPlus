import java.nio.file.*;
import org.objectweb.asm.*;
public class MarkOverlay {
 public static void main(String[] args) throws Exception {
  ClassReader r = new ClassReader(Files.readAllBytes(Paths.get(args[0])));
  if(r.readShort(6)!=46)throw new IllegalArgumentException("Expected version 46");
  ClassWriter w=new ClassWriter(r,0);
  r.accept(new ClassVisitor(Opcodes.ASM9,w){
   public void visit(int v,int a,String n,String s,String sup,String[] i){String[] next=java.util.Arrays.copyOf(i,i.length+1);next[i.length]="projectionkeys/probe/PassiveMarker";super.visit(v,a,n,s,sup,next);}
  },0);
  Path out=Paths.get(args[1],r.getClassName()+".class");Files.createDirectories(out.getParent());Files.write(out,w.toByteArray());System.out.println(out);
 }
}
