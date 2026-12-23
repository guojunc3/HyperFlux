package de.robv.android.xposed;

import java.lang.reflect.Member;
import de.robv.android.xposed.callbacks.XC_MethodHook;

/** Compile-time stub; real implementation is provided by LSPosed at runtime. */
public final class XposedBridge {
    public static XC_MethodHook.Unhook hookMethod(Member hookMethod, XC_MethodHook callback) {
        throw new UnsupportedOperationException("stub");
    }
    public static void log(String text) { System.out.println(text); }
}
