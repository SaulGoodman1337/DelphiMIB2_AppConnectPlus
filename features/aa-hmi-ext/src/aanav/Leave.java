package aanav;

import aahmi.Log;
import de.vw.mib.asl.framework.api.framework.ASLFrameworkFactory;
import de.vw.mib.bap.mqbab2.common.api.APIFactory;
import de.vw.mib.bap.mqbab2.common.api.BAPFunctionControlUnitExt;
import de.vw.mib.bap.mqbab2.common.api.stages.BAPStage;
import de.vw.mib.bap.mqbab2.generated.navsd.serializer.FSG_OperationState_Status;
import de.vw.mib.bap.mqbab2.navsd.controller.NavSdTarget;
import de.vw.mib.bap.mqbab2.navsd.functions.FSGOperationStateHandling;
import de.vw.mib.genericevents.Target;
import java.lang.reflect.Method;

/**
 * Test function (leave=1 in aanav.cfg): after the AA route guidance ended,
 * report the NavSD FSG operation state (function 15) as OFF_STAND_BY for
 * leave_ms, hoping the cluster leaves the navigation page (it decides itself
 * which page it shows; BAP has no "switch page" request). Then the OEM
 * function recomputes and sends its real state (process(-1)). Display state
 * only, nothing else changes. Not used while the OEM navigation guides.
 */
final class Leave {
    static final int NAVSD_TARGET = 1540003, FSG_OPERATION_STATE = 15, OFF_STAND_BY = 1;
    private static int fails;

    static void run(final int ms) {
        enqueue(new Runnable() {
            public void run() {
                try {
                    BAPStage s = stage();
                    if (!(s instanceof FSGOperationStateHandling)) {
                        if (fails++ < 5) Log.i("aanav leave: NavSD operation state not found");
                        return;
                    }
                    FSG_OperationState_Status st = new FSG_OperationState_Status();
                    st.op_State = OFF_STAND_BY;
                    Method m = FSGOperationStateHandling.class.getDeclaredMethod("sendOperationStateStatus",
                        new Class[] { FSG_OperationState_Status.class });
                    m.setAccessible(true);
                    m.invoke(s, new Object[] { st });
                    Log.i("aanav leave: navigation reported off for the cluster page switch");
                } catch (Throwable e) {
                    if (fails++ < 5) Log.w("aanav leave", e);
                    return;
                }
                new Thread(new Runnable() {
                    public void run() {
                        try {
                            Thread.sleep(ms);
                        } catch (Throwable e) {
                        }
                        restore();
                    }
                }, "aanav-leave").start();
            }
        });
    }

    /** OEM recomputes and sends the real operation state. */
    static void restore() {
        enqueue(new Runnable() {
            public void run() {
                try {
                    BAPStage s = stage();
                    if (s != null) s.process(-1);
                    Log.i("aanav leave: navigation state restored");
                } catch (Throwable e) {
                    if (fails++ < 5) Log.w("aanav leave restore", e);
                }
            }
        });
    }

    private static void enqueue(Runnable r) {
        try {
            APIFactory.getAPIFactory().getThreadSwitchingService().enqueue(r);
        } catch (Throwable e) {
            if (fails++ < 5) Log.w("aanav leave enqueue", e);
        }
    }

    private static BAPStage stage() {
        Target t = ASLFrameworkFactory.getASLFrameworkAPI().getServices().getGenericEvents()
            .getEventDispatcher().getTarget(NAVSD_TARGET);
        if (!(t instanceof NavSdTarget)) return null;
        BAPFunctionControlUnitExt lcu = ((NavSdTarget) t).getLogicalControlUnit();
        return lcu.getContextDataPool().getStage(FSG_OPERATION_STATE);
    }
}
