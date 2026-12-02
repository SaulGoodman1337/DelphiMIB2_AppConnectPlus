import java.nio.file.*;
import org.objectweb.asm.*;
/** Deliberately narrow converter for these simple, reviewed project sources, not arbitrary Java 8 bytecode. */
public final class LegacyClassfile {
    static void fail(String s) { throw new IllegalArgumentException(s); }
    public static void main(String[] args) throws Exception {
        if(args.length!=2)fail("input directory output directory");
        Path in=Paths.get(args[0]),out=Paths.get(args[1]);
        try(var stream=Files.walk(in)) {
            for(Path p:stream.filter(x->x.toString().endsWith(".class")).toList()){
                ClassReader r=new ClassReader(Files.readAllBytes(p)); ClassWriter w=new ClassWriter(0);
                r.accept(new ClassVisitor(Opcodes.ASM9,w){
                    public void visit(int v,int a,String n,String s,String sup,String[] i){
                        if(v!=Opcodes.V1_8 || (a&(Opcodes.ACC_ENUM|Opcodes.ACC_ANNOTATION|Opcodes.ACC_MODULE|Opcodes.ACC_SYNTHETIC))!=0)fail(n+": unsupported class");
                        super.visit(Opcodes.V1_2,a,n,null,sup,i);
                    }
                    public FieldVisitor visitField(int a,String n,String d,String s,Object v){
                        if((a&(Opcodes.ACC_ENUM|Opcodes.ACC_SYNTHETIC))!=0)fail(n+": field flags");
                        return super.visitField(a,n,d,null,v);
                    }
                    public MethodVisitor visitMethod(int a,String n,String d,String s,String[] e){
                        if((a&(Opcodes.ACC_BRIDGE|Opcodes.ACC_VARARGS|Opcodes.ACC_SYNTHETIC))!=0)fail(n+": method flags");
                        return new MethodVisitor(Opcodes.ASM9,super.visitMethod(a,n,d,null,e)){
                            public void visitInvokeDynamicInsn(String n,String d,Handle h,Object... v){fail("invokedynamic");}
                            public void visitLdcInsn(Object v){ if(!(v instanceof String || v instanceof Integer || v instanceof Long || v instanceof Float || v instanceof Double))fail("modern LDC"); super.visitLdcInsn(v); }
                            public void visitMethodInsn(int op,String owner,String name,String desc,boolean itf){
                                if(itf && op!=Opcodes.INVOKEINTERFACE)fail("modern interface call");
                                if(owner.startsWith("java/lang/invoke/")||owner.equals("java/lang/StringBuilder"))fail("modern dependency");
                                super.visitMethodInsn(op,owner,name,desc,itf);
                            }
                        };
                    }
                },ClassReader.SKIP_FRAMES|ClassReader.SKIP_DEBUG);
                byte[] b=w.toByteArray(); Path dest=out.resolve(in.relativize(p)); Files.createDirectories(dest.getParent()); Files.write(dest,b);
                System.out.println("major=46 "+in.relativize(p));
            }
        }
    }
}
