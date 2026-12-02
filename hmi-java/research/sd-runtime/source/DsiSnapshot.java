package vehiclemonitor;
import org.dsi.ifc.carvehiclestates.DynamicVehicleInfoHighFrequent;
import org.dsi.ifc.carvehiclestates.DynamicVehicleInfoHighFrequentViewOptions;
import org.dsi.ifc.carvehiclestates.DynamicVehicleInfoMidFrequent;
import org.dsi.ifc.carvehiclestates.DynamicVehicleInfoMidFrequentViewOptions;
import org.dsi.ifc.global.CarViewOption;
import org.dsi.ifc.base.DSIListener;
/** Passive adapter only. No listener registration, service calls or unit conversion. */
public final class DsiSnapshot {
    private final Telemetry t;
    public DsiSnapshot(Telemetry t){if(t==null)throw new IllegalArgumentException();this.t=t;}
    private static boolean allowed(CarViewOption o,int dataValid,int optionsValid){
        // Conservative candidate based on OEM Sport HMI; per-signal semantics still need review.
        return dataValid==DSIListener.ATTRVALIDFLAG_VALID && optionsValid==DSIListener.ATTRVALIDFLAG_VALID && o!=null && o.state==2;
    }
    public void high(DynamicVehicleInfoHighFrequent d,int dv,DynamicVehicleInfoHighFrequentViewOptions o,int ov,long now){
        if(d==null||o==null){t.invalidate();return;}
        t.update(Telemetry.RPM,d.engineSpeed,allowed(o.engineSpeed,dv,ov),now);
        t.update(Telemetry.BOOST_RAW,d.absChargingAirPressure,allowed(o.absChargingAirPressure,dv,ov),now);
        t.update(Telemetry.POWER_RAW,d.currentOutputPower,allowed(o.currentOutputPower,dv,ov),now);
        t.update(Telemetry.TORQUE_RAW,d.currentTorque,allowed(o.currentTorque,dv,ov),now);
    }
    public void mid(DynamicVehicleInfoMidFrequent d,int dv,DynamicVehicleInfoMidFrequentViewOptions o,int ov,long now){
        if(d==null||o==null){t.invalidate();return;}
        t.update(Telemetry.VOLTAGE_RAW,d.batteryVoltage,allowed(o.batteryVoltage,dv,ov),now);
    }
}
