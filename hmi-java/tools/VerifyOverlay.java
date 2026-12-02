import java.io.*;
import java.util.*;
import java.util.zip.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;

/** Bytecode data-flow verification (ASM SimpleVerifier) of every method in the overlay JAR, with the class
 * hierarchy taken from the real firmware jars. J9 runs the HMI with -noverify, so broken weaving would not be
 * rejected on the car; this catches stack/type errors on the host instead. */
public final class VerifyOverlay {
  static final Map<String,String[]> h=new HashMap<>(); // name -> {super, isInterface, itf...}
  static void index(String jar,Map<String,byte[]> keep)throws IOException{
    try(ZipFile z=new ZipFile(jar)){for(Enumeration<? extends ZipEntry> e=z.entries();e.hasMoreElements();){ZipEntry x=e.nextElement();
      if(!x.getName().endsWith(".class"))continue;byte[] b=z.getInputStream(x).readAllBytes();ClassReader r=new ClassReader(b);
      String n=r.getClassName();if(keep!=null)keep.put(n,b);
      if(keep!=null||!h.containsKey(n)){String[] i=r.getInterfaces();String[] v=new String[2+i.length];v[0]=r.getSuperName();v[1]=(r.getAccess()&Opcodes.ACC_INTERFACE)!=0?"I":"C";System.arraycopy(i,0,v,2,i.length);h.put(n,v);}}}
  }
  static final class V extends SimpleVerifier {
    V(){super(Opcodes.ASM9,null,null,null,false);}
    protected boolean isInterface(Type t){String[] v=h.get(t.getInternalName());return v!=null&&v[1].equals("I");}
    protected Type getSuperClass(Type t){String[] v=h.get(t.getInternalName());return v==null||v[0]==null?null:Type.getObjectType(v[0]);}
    protected boolean isAssignableFrom(Type a,Type b){
      if(a.equals(b))return true;
      if(b.getSort()==Type.OBJECT&&b.getInternalName().equals("null"))return a.getSort()==Type.OBJECT||a.getSort()==Type.ARRAY; // aconst_null
      if(a.getSort()==Type.ARRAY){
        if(b.getSort()!=Type.ARRAY)return false;
        Type ea=Type.getType(a.getDescriptor().substring(1)),eb=Type.getType(b.getDescriptor().substring(1));
        if(ea.getSort()<Type.ARRAY||eb.getSort()<Type.ARRAY)return ea.equals(eb);
        return isAssignableFrom(ea,eb);
      }
      if(b.getSort()==Type.ARRAY){String n=a.getInternalName();return n.equals("java/lang/Object")||n.equals("java/lang/Cloneable")||n.equals("java/io/Serializable");}
      if(a.getInternalName().equals("java/lang/Object"))return true;
      if(isInterface(a))return true; // the old J9/JDK verifier treats interface targets as Object as well
      Deque<String> q=new ArrayDeque<>();q.add(b.getInternalName());Set<String> s=new HashSet<>();
      while(!q.isEmpty()){String n=q.poll();if(!s.add(n))continue;if(n.equals(a.getInternalName()))return true;String[] v=h.get(n);if(v==null)continue;if(v[0]!=null)q.add(v[0]);for(int i=2;i<v.length;i++)q.add(v[i]);}
      return false;
    }
    protected Class<?> getClass(Type t){
      // primitive arrays only (BALOAD/BASTORE checks); everything else must go through the firmware hierarchy
      if(t.getSort()==Type.ARRAY&&t.getElementType().getSort()<Type.ARRAY)try{return Class.forName(t.getDescriptor());}catch(ClassNotFoundException e){}
      throw new UnsupportedOperationException(t.toString());}
  }
  public static void main(String[] a)throws Exception{
    Map<String,byte[]> mine=new TreeMap<>();index(a[0],mine);
    for(String j:a[1].split(File.pathSeparator))index(j,null);
    int methods=0,bad=0;
    for(Map.Entry<String,byte[]> e:mine.entrySet()){
      ClassNode c=new ClassNode();new ClassReader(e.getValue()).accept(c,0);
      for(MethodNode m:c.methods){if((m.access&(Opcodes.ACC_ABSTRACT|Opcodes.ACC_NATIVE))!=0)continue;methods++;
        try{new Analyzer<>(new V()).analyze(c.name,m);}catch(AnalyzerException x){bad++;System.out.println("VERIFY_FAIL "+c.name+"."+m.name+m.desc+": "+x.getMessage());}}
    }
    System.out.println("VERIFY classes="+mine.size()+" methods="+methods+" failures="+bad);
    System.exit(bad==0?0:1);
  }
}
