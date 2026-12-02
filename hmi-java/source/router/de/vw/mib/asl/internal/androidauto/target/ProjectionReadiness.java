package de.vw.mib.asl.internal.androidauto.target;
/** Necessary conditions only. Caller must independently confirm displayable 4 visibility,
 * no priority popup/camera/PDC and fresh session on owning thread. */
public final class ProjectionReadiness {
    private ProjectionReadiness(){}
    public static boolean videoCandidate(boolean connected,boolean registered,boolean stream,int focus,boolean shown){
        return connected&&registered&&stream&&focus==1&&shown;
    }
    static boolean read(AndroidAutoGlobalProperties p,StartupHandler h,boolean shown){
        return p!=null&&h!=null&&videoCandidate(h.isDeviceConnected(),h.isDSI2Registered(),p.isVideoStreamAvailable(),p.getVideoFocusState(),shown);
    }
}
