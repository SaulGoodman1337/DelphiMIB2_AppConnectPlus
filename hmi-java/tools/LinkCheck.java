import java.io.*;
import java.util.*;
import java.util.zip.*;
import org.objectweb.asm.*;

/** Static linkage check of the overlay against the real firmware class path (OEM jars + J9 Foundation 1.1).
 * Every class, method and field referenced by overlay classes must resolve, walking superclasses and interfaces.
 * Reflection names used by OemHost are checked separately (args after "--reflect": Class#member). */
public final class LinkCheck {
  static final Map<String,byte[]> cls=new HashMap<>();
  static final Map<String,ClassNode> nodes=new HashMap<>();
  static final class ClassNode{String sup;String[] itf;Set<String> m=new HashSet<>(),f=new HashSet<>();Map<String,String> fieldDesc=new HashMap<>();}
  static void load(String jar,boolean overlay,Set<String> mine)throws IOException{
    try(ZipFile z=new ZipFile(jar)){for(Enumeration<? extends ZipEntry> e=z.entries();e.hasMoreElements();){ZipEntry x=e.nextElement();
      if(!x.getName().endsWith(".class"))continue;String n=x.getName().substring(0,x.getName().length()-6);
      byte[] b=z.getInputStream(x).readAllBytes();if(overlay){cls.put(n,b);mine.add(n);}else cls.putIfAbsent(n,b);}}
  }
  static ClassNode node(String n){
    if(nodes.containsKey(n))return nodes.get(n);byte[] b=cls.get(n);if(b==null){nodes.put(n,null);return null;}
    final ClassNode c=new ClassNode();
    new ClassReader(b).accept(new ClassVisitor(Opcodes.ASM9){
      public void visit(int v,int a,String name,String s,String sup,String[] i){c.sup=sup;c.itf=i;}
      public MethodVisitor visitMethod(int a,String name,String d,String s,String[] e){c.m.add(name+d);return null;}
      public FieldVisitor visitField(int a,String name,String d,String s,Object v){c.f.add(name+":"+d);c.fieldDesc.put(name,d);return null;}
    },ClassReader.SKIP_CODE);
    nodes.put(n,c);return c;
  }
  static boolean has(String owner,String key,boolean method){
    Deque<String> q=new ArrayDeque<>();q.add(owner);Set<String> seen=new HashSet<>();
    while(!q.isEmpty()){String o=q.poll();if(o==null||!seen.add(o))continue;ClassNode c=node(o);if(c==null)continue;
      if((method?c.m:c.f).contains(key))return true;if(c.sup!=null)q.add(c.sup);if(c.itf!=null)q.addAll(Arrays.asList(c.itf));}
    return false;
  }
  public static void main(String[] a)throws Exception{
    // usage: LinkCheck overlay.jar cp1.jar[:cp2...] [--reflect Class#field Class#method() ...]
    Set<String> mine=new TreeSet<>();
    load(a[0],true,mine);
    for(String j:a[1].split(File.pathSeparator))load(j,false,new HashSet<>());
    final List<String> bad=new ArrayList<>();final int[] refs={0};
    for(final String n:mine){
      new ClassReader(cls.get(n)).accept(new ClassVisitor(Opcodes.ASM9){
        void type(String t){if(t==null)return;Type ty=Type.getObjectType(t);while(ty.getSort()==Type.ARRAY)ty=ty.getElementType();
          if(ty.getSort()==Type.OBJECT){refs[0]++;if(node(ty.getInternalName())==null)bad.add(n+" -> missing class "+ty.getInternalName());}}
        void desc(String d){Type t=Type.getType(d);if(t.getSort()==Type.METHOD){for(Type x:t.getArgumentTypes())desc(x.getDescriptor());desc(t.getReturnType().getDescriptor());return;}
          while(t.getSort()==Type.ARRAY)t=t.getElementType();if(t.getSort()==Type.OBJECT)type(t.getInternalName());}
        public void visit(int v,int ac,String name,String s,String sup,String[] i){if((v&0xFFFF)>46)bad.add(n+" classfile major "+(v&0xFFFF));type(sup);if(i!=null)for(String x:i)type(x);}
        public MethodVisitor visitMethod(int ac,String name,String d,String s,String[] e){desc(d);return new MethodVisitor(Opcodes.ASM9){
          public void visitTypeInsn(int op,String t){type(t);}
          public void visitFieldInsn(int op,String o,String fn,String fd){if(o.startsWith("["))return;refs[0]++;if(node(o)==null)bad.add(n+" -> missing class "+o);else if(!has(o,fn+":"+fd,false))bad.add(n+" -> missing field "+o+"."+fn+":"+fd);}
          public void visitMethodInsn(int op,String o,String mn,String md,boolean itf){if(o.startsWith("["))return;refs[0]++;desc(md);if(node(o)==null)bad.add(n+" -> missing class "+o);else if(!has(o,mn+md,true))bad.add(n+" -> missing method "+o+"."+mn+md);}
          public void visitLdcInsn(Object v){if(v instanceof Type)desc(((Type)v).getDescriptor());}
          public void visitTryCatchBlock(Label s,Label e,Label h,String t){type(t);}
        };}
      },0);
    }
    int i=2;if(a.length>2&&a[2].equals("--reflect"))for(i=3;i<a.length;i++){
      String[] p=a[i].split("#");String o=p[0].replace('.','/');refs[0]++;boolean found=false;
      ClassNode c=node(o);if(c==null){bad.add("reflect missing class "+o);continue;}
      if(p[1].endsWith("()")){String mn=p[1].substring(0,p[1].length()-2);for(String m:c.m)if(m.startsWith(mn+"()"))found=true;}
      else found=c.fieldDesc.containsKey(p[1]);
      if(!found)bad.add("reflect missing "+a[i]+" (declared, not inherited)");
    }
    for(String b:bad)System.out.println("LINK_FAIL "+b);
    System.out.println("LINK classes="+mine.size()+" refs="+refs[0]+" failures="+bad.size());
    System.exit(bad.isEmpty()?0:1);
  }
}
