package vehiclemonitor;
import sdruntime.Module;
/** Synthetic data only. No HMI, DSI or CAN calls. */
public final class Demo implements Module {
    private static void check(boolean ok) { if(!ok)throw new IllegalStateException("telemetry assertion"); }
    public void runDemo() {
        Telemetry t=new Telemetry(2000);
        check("--".equals(t.display(Telemetry.RPM,0)));
        t.update(Telemetry.RPM,2450,true,100);
        check("2450.0".equals(t.display(Telemetry.RPM,100)));
        check("2450.0".equals(t.display(Telemetry.RPM,2100)));
        check("--".equals(t.display(Telemetry.RPM,2101)));
        check("--".equals(t.display(Telemetry.RPM,99)));
        t.update(Telemetry.RPM,0,false,200);check("--".equals(t.display(Telemetry.RPM,200)));
        t.update(Telemetry.RPM,Double.NaN,true,200);check("--".equals(t.display(Telemetry.RPM,200)));
        t.update(Telemetry.RPM,Double.POSITIVE_INFINITY,true,200);check("--".equals(t.display(Telemetry.RPM,200)));
        t.update(Telemetry.RPM,0,true,200);check("0.0".equals(t.display(Telemetry.RPM,200)));
        t.invalidate();check("--".equals(t.display(Telemetry.RPM,200)));
        t.update(Telemetry.RPM,2450,true,300);
        t.update(Telemetry.BOOST_RAW,1.4,true,300);
        t.update(Telemetry.VOLTAGE_RAW,14.3,true,300);
        System.out.println("VehicleMonitor SYNTHETIC DEMO (not vehicle data)");
        System.out.println("RPM demo: ".concat(t.display(Telemetry.RPM,300)));
        System.out.println("Boost demo: ".concat(t.display(Telemetry.BOOST_RAW,300)));
        System.out.println("Voltage demo: ".concat(t.display(Telemetry.VOLTAGE_RAW,300)));
        System.out.println("SDRT_TELEMETRY_ASSERTIONS=10");
    }
}
