package de.robv.android.xposed.callbacks;

/** Stub der Xposed-API 82 (nur Kompilieren). */
public abstract class XC_LoadPackage {
    public static final class LoadPackageParam {
        public String packageName;
        public String processName;
        public ClassLoader classLoader;
        public boolean isFirstApplication;
    }
}
