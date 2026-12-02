package de.vw.mib.asl.internal.carplay.common;
/** Necessary conditions only; NOT permission to change focus or consume a key. */
public final class ProjectionReadiness {
    private ProjectionReadiness(){}
    public static boolean videoCandidate(boolean connected,boolean visible,boolean dimmed,boolean borrowed,int source){
        return connected&&visible&&!dimmed&&!borrowed&&source==2;
    }
    public static boolean callIdle(boolean known,int ocuCalls,int callCount){return known&&ocuCalls==0&&callCount==0;}
    public static boolean read(CarPlayGlobalProperies p){
        return p!=null&&videoCandidate(p.isConnected(),p.isCanvasVisible(),p.isCanvasDimed(),p.isVideoBorrowState(),p.getCurrentScreenSource());
    }
    public static boolean readCallIdle(CarPlayGlobalProperies p,boolean freshCallSnapshot){
        return p!=null&&p.isConnected()&&callIdle(freshCallSnapshot,p.getOcuCallState(),p.getCurrentCallStates().size());
    }
}
