package de.robv.android.xposed;

import java.lang.reflect.Member;

/** Stub der Xposed-API 82 (nur Kompilieren). */
public final class XposedBridge {
    private XposedBridge() {}

    public static XC_MethodHook.Unhook hookMethod(Member hookMethod, XC_MethodHook callback) {
        throw new UnsupportedOperationException("stub");
    }

    public static void log(String text) { throw new UnsupportedOperationException("stub"); }
}
