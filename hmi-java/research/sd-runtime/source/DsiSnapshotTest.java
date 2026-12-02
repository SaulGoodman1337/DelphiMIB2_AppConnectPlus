package vehiclemonitor;
import org.dsi.ifc.carvehiclestates.*;
import org.dsi.ifc.global.CarViewOption;
/** PC test with original interface data structures; no real service. */
public final class DsiSnapshotTest {
    private static void eq(boolean b){if(!b)throw new IllegalStateException("DSI adapter assertion");}
    public static void main(String[] args){
        Telemetry t=new Telemetry(100); DsiSnapshot s=new DsiSnapshot(t);
        DynamicVehicleInfoHighFrequent d=new DynamicVehicleInfoHighFrequent();
        DynamicVehicleInfoHighFrequentViewOptions o=new DynamicVehicleInfoHighFrequentViewOptions();
        d.engineSpeed=1500;d.absChargingAirPressure=2;d.currentTorque=120;d.currentOutputPower=55;
        o.engineSpeed=new CarViewOption(2,0);o.absChargingAirPressure=new CarViewOption(1,0);
        o.currentTorque=new CarViewOption(2,0);s.high(d,1,o,1,1);
        eq("1500.0".equals(t.display(Telemetry.RPM,1)));
        eq("--".equals(t.display(Telemetry.BOOST_RAW,1)));
        eq("120.0".equals(t.display(Telemetry.TORQUE_RAW,1)));
        eq("--".equals(t.display(Telemetry.POWER_RAW,1)));
        s.high(d,2,o,1,2);eq("--".equals(t.display(Telemetry.RPM,2)));
        s.high(d,1,o,0,3);eq("--".equals(t.display(Telemetry.RPM,3)));
        DynamicVehicleInfoMidFrequent m=new DynamicVehicleInfoMidFrequent();m.batteryVoltage=14;
        DynamicVehicleInfoMidFrequentViewOptions mo=new DynamicVehicleInfoMidFrequentViewOptions();mo.batteryVoltage=new CarViewOption(2,0);
        s.mid(m,1,mo,1,4);eq("14.0".equals(t.display(Telemetry.VOLTAGE_RAW,4)));
        s.mid(null,1,mo,1,5);eq("--".equals(t.display(Telemetry.VOLTAGE_RAW,5)));
        System.out.println("SDRT_DSI_ASSERTIONS=8 (synthetic structs)");
    }
}
