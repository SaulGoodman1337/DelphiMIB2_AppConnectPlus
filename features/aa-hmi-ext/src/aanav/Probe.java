package aanav;

import aahmi.Log;
import de.vw.mib.asl.framework.api.framework.ASLFrameworkFactory;
import de.vw.mib.bap.datatypes.BAPEntity;
import de.vw.mib.bap.functions.ArrayListener;
import de.vw.mib.bap.functions.BAPFunction;
import de.vw.mib.bap.functions.BAPFunctionController;
import de.vw.mib.bap.functions.MethodListener;
import de.vw.mib.bap.functions.Property;
import de.vw.mib.bap.functions.PropertyListener;
import de.vw.mib.bap.mqbab2.common.api.APIFactory;
import de.vw.mib.bap.mqbab2.common.api.BAPFunctionControlUnitExt;
import de.vw.mib.bap.mqbab2.common.api.adapter.AbstractBAPDataPool;
import de.vw.mib.bap.mqbab2.common.api.navigation.NavigationService;
import de.vw.mib.bap.mqbab2.common.api.navigation.datatypes.iterator.elements.NavigationManeuverDescriptorElement;
import de.vw.mib.bap.mqbab2.common.api.stages.BAPStage;
import de.vw.mib.bap.mqbab2.common.api.stages.BAPStageContext;
import de.vw.mib.bap.mqbab2.common.api.stages.Function;
import de.vw.mib.bap.mqbab2.generated.navsd.serializer.ActiveRgType_Status;
import de.vw.mib.bap.mqbab2.generated.navsd.serializer.DistanceToDestination_Status;
import de.vw.mib.bap.mqbab2.generated.navsd.serializer.DistanceToNextManeuver_Status;
import de.vw.mib.bap.mqbab2.generated.navsd.serializer.TimeToDestination_Status;
import de.vw.mib.bap.mqbab2.generated.navsd.serializer.InfoStates_Status;
import de.vw.mib.bap.mqbab2.generated.navsd.serializer.ManeuverDescriptor_Status;
import de.vw.mib.bap.mqbab2.generated.navsd.serializer.RG_Status_Status;
import de.vw.mib.bap.mqbab2.generated.navsd.serializer.TurnToInfo_Status;
import de.vw.mib.bap.mqbab2.navsd.controller.NavSdTarget;
import de.vw.mib.genericevents.Target;
import java.util.Iterator;

/**
 * NAVSD hook (BAP thread).
 *
 * Why: NAVSD RGStatus sends RG_Status = RG_NOT_ACTIVE whenever the nav operation state for BAP
 * (datapool 733) is not 0. On units without navigation map data 733 stays 1, so the cluster never
 * leaves its compass page even though aanav fills 732/741/744/751 correctly (probe: rg732=1 nav733=1).
 * InfoStates (38) likewise reports "no navigation data medium" (1) or "navigation in mobile device" (6).
 *
 * What: wraps the outgoing status path of the NAVSD functions with a pass-through context. While aanav
 * owns the cluster and the OEM navigation does not guide (decided by the caller), RG_Status is sent as
 * RG_ACTIVE (force_rg) and InfoStates as NO_ERROR (force_info). Nothing else is changed, no datapool is
 * written; on release the functions recompute and the OEM values go out again.
 * With probe=1 it also reads back NavigationService and logs every status sent (on change, with fields).
 */
final class Probe {
    static final int NAVSD_TARGET = 1540003;
    static final int F_RG_STATUS = 17, F_INFO_STATES = 38;
    static final int[] FUNCS = {17, 18, 20, 21, 22, 23, 38, 39};

    /** Read by the taps on the BAP thread. */
    static volatile boolean forceRg, forceInfo, log = true;

    private final BAPStage[] hooked = new BAPStage[FUNCS.length];
    private String lastRead;
    private int fails;

    /**
     * @param rg   send RG_Status = active while true
     * @param info send InfoStates = no error while true
     * @param logOn probe logging
     */
    void run(String why, boolean rg, boolean info, boolean logOn, boolean again) {
        boolean changed = rg != forceRg || info != forceInfo;
        forceRg = rg;
        forceInfo = info;
        log = logOn;
        if (changed) Log.i2("navsd: force ", rg ? (info ? "rg=1 info=0" : "rg=1") : (info ? "info=0" : "off"));
        if (logOn) {
            try {
                readBack(why);
            } catch (Throwable e) {
                if (fails++ < 10) Log.w("probe read", e);
            }
        }
        try {
            hookAndRefresh(changed, again);
        } catch (Throwable e) {
            if (fails++ < 10) Log.w("navsd hook", e);
        }
    }

    private void readBack(String why) {
        NavigationService ns = APIFactory.getAPIFactory().getNavigationService();
        StringBuffer s = new StringBuffer("probe ");
        s.append(why).append(": rg732=").append(ns.getRouteGuidanceState());
        s.append(" nav733=").append(ns.getNavigationStatus());
        Iterator it = ns.getManeuverDescriptor();
        if (it != null && it.hasNext()) {
            Object o = it.next();
            if (o instanceof NavigationManeuverDescriptorElement) {
                NavigationManeuverDescriptorElement m = (NavigationManeuverDescriptorElement) o;
                s.append(" md=").append(m.getMainelement()).append('/').append(m.getDirection());
            } else {
                s.append(" md?=").append(String.valueOf(o));
            }
        } else {
            s.append(" md=none");
        }
        String r = s.toString();
        if (!r.equals(lastRead)) {
            lastRead = r;
            Log.i(r);
        }
    }

    /**
     * Installs missing taps (and lets those send once); on a force change NAVSD recomputes 17 and 38;
     * with again (resend) all hooked NAVSD functions recompute and send their current status.
     */
    private void hookAndRefresh(boolean changed, boolean again) {
        Target t = ASLFrameworkFactory.getASLFrameworkAPI().getServices().getGenericEvents()
            .getEventDispatcher().getTarget(NAVSD_TARGET);
        if (!(t instanceof NavSdTarget)) {
            if (fails++ < 10) Log.i2("probe: NavSD target missing: ", String.valueOf(t));
            return;
        }
        BAPFunctionControlUnitExt lcu = ((NavSdTarget) t).getLogicalControlUnit();
        AbstractBAPDataPool pool = lcu.getContextDataPool();
        for (int i = 0; i < FUNCS.length; i++) {
            BAPStage st = pool.getStage(FUNCS[i]);
            if (!(st instanceof Function)) {
                if (fails++ < 10) Log.i2("probe: stage missing ", String.valueOf(FUNCS[i]));
                continue;
            }
            boolean fresh = st != hooked[i];
            if (fresh) {
                ((Function) st).setDelegate(new Tap(pool, st, FUNCS[i]));
                hooked[i] = st;
                Log.i2("navsd: tap on function ", String.valueOf(FUNCS[i]));
            }
            if (fresh || again || (changed && (FUNCS[i] == F_RG_STATUS || FUNCS[i] == F_INFO_STATES))) st.process(-1);
        }
    }

    /** Pass-through BAPStageContext that logs outgoing statuses of one stage. */
    static final class Tap implements BAPStageContext, PropertyListener {
        private final BAPStageContext pool;
        private final BAPStage stage;
        private final int fid;
        private PropertyListener target;
        private String last;

        Tap(BAPStageContext pool, BAPStage stage, int fid) {
            this.pool = pool;
            this.stage = stage;
            this.fid = fid;
        }

        public void updateStages(BAPStage s, int[] ids, Object data) {
            pool.updateStages(s, ids, data);
        }

        public BAPEntity dequeueBAPEntity(BAPStage s, Class c) {
            return pool.dequeueBAPEntity(s, c);
        }

        public int getLogicalControlUnitID() {
            return pool.getLogicalControlUnitID();
        }

        public ArrayListener getArrayListener(BAPFunctionController fc) {
            return pool.getArrayListener(fc);
        }

        public MethodListener getMethodListener(BAPFunctionController fc) {
            return pool.getMethodListener(fc);
        }

        public PropertyListener getPropertyListener(BAPFunctionController fc) {
            PropertyListener l = pool.getPropertyListener(fc);
            if (fc != stage || l == null) return l;
            target = l;
            return this;
        }

        public boolean statusProperty(BAPEntity e, Property p) {
            String forced = null;
            try {
                forced = patch(e);
            } catch (Throwable t) {
                /* never break the OEM send path */
            }
            if (log) {
                try {
                    String s = describe(e);
                    if (forced != null) {
                        StringBuffer f = new StringBuffer(s);
                        s = f.append(" (forced from ").append(forced).append(')').toString();
                    }
                    if (!s.equals(last)) {
                        last = s;
                        StringBuffer b = new StringBuffer("navsd f");
                        b.append(fid).append(" -> ").append(s.length() > 300 ? s.substring(0, 300) : s);
                        Log.i(b.toString());
                    }
                } catch (Throwable t) {
                    /* never break the OEM send path */
                }
            }
            return target.statusProperty(e, p);
        }

        /** Returns the original value as text when it was changed, else null. */
        private String patch(BAPEntity e) {
            if (fid == F_RG_STATUS && forceRg && e instanceof RG_Status_Status) {
                RG_Status_Status r = (RG_Status_Status) e;
                if (r.rg_Status != 1) {
                    String was = String.valueOf(r.rg_Status);
                    r.rg_Status = 1;
                    return was;
                }
            } else if (fid == F_INFO_STATES && forceInfo && e instanceof InfoStates_Status) {
                InfoStates_Status r = (InfoStates_Status) e;
                if (r.states != 0) {
                    String was = String.valueOf(r.states);
                    r.states = 0;
                    return was;
                }
            }
            return null;
        }

        public boolean statusAckProperty(BAPEntity e, Property p) {
            return target.statusAckProperty(e, p);
        }

        public void requestError(int code, BAPFunction f) {
            target.requestError(code, f);
        }
    }

    /** Field values of the statuses we care about; class name otherwise (OEM toString is empty). */
    static String describe(BAPEntity e) {
        StringBuffer b = new StringBuffer();
        if (e instanceof RG_Status_Status) {
            b.append("rg_Status=").append(((RG_Status_Status) e).rg_Status);
        } else if (e instanceof InfoStates_Status) {
            b.append("infoStates=").append(((InfoStates_Status) e).states);
        } else if (e instanceof ActiveRgType_Status) {
            b.append("rgType=").append(((ActiveRgType_Status) e).rgtype);
        } else if (e instanceof ManeuverDescriptor_Status) {
            ManeuverDescriptor_Status m = (ManeuverDescriptor_Status) e;
            b.append("main=").append(m.maneuver_1.mainElement).append(" dir=").append(m.maneuver_1.direction);
            b.append(" z=").append(m.maneuver_1.zLevelGuidance).append(" side='").append(m.maneuver_1.sidestreets).append('\'');
        } else if (e instanceof DistanceToNextManeuver_Status) {
            DistanceToNextManeuver_Status d = (DistanceToNextManeuver_Status) e;
            b.append("dist=").append(d.distanceToNextManeuver.distance).append(" unit=").append(d.distanceToNextManeuver.unit);
            b.append(" valid=").append(d.validityInformation.distanceToNextManeuverValid);
        } else if (e instanceof DistanceToDestination_Status) {
            DistanceToDestination_Status d = (DistanceToDestination_Status) e;
            b.append("destDist=").append(d.distanceToDestination.distance).append(" unit=").append(d.distanceToDestination.unit);
            b.append(" valid=").append(d.validityInformation.distanceToDestinationValid);
        } else if (e instanceof TimeToDestination_Status) {
            TimeToDestination_Status t = (TimeToDestination_Status) e;
            b.append("destTime=").append(t.timeInfo.hour).append(':').append(t.timeInfo.minute);
            b.append(" type=").append(t.timeInfo.timeInfoType);
        } else if (e instanceof TurnToInfo_Status) {
            TurnToInfo_Status t = (TurnToInfo_Status) e;
            b.append("turnTo='").append(t.turnToInfo).append("' sign='").append(t.signPost).append('\'');
        } else {
            String s = String.valueOf(e);
            int dot = s.lastIndexOf('.');
            b.append(dot >= 0 ? s.substring(dot + 1) : s);
        }
        return b.toString();
    }
}
