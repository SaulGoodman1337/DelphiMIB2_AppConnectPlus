package sdruntime;
/** Fixed allowlist. Loads only the reviewed demo class from the explicit SD classpath. */
public final class Runtime {
    public static void main(String[] args) throws Exception {
        if (args.length != 1 || !"demo".equals(args[0])) throw new IllegalArgumentException("demo only");
        Module module = (Module)Class.forName("vehiclemonitor.Demo").newInstance();
        module.runDemo();
        System.out.println("SDRT_PASS_ISOLATED");
    }
}
