package de.robv.android.xposed.callbacks;

/** Compile-time stub; real implementation is provided by LSPosed at runtime. */
public abstract class XC_MethodHook {
    public static class Unhook {
        public void unhook() {}
    }
    public static class MethodHookParam {
        public Object thisObject;
        public Object[] args;
        public Object result;
        public Throwable throwable;
        public void setResult(Object result) { this.result = result; }
        public Object getResult() { return result; }
    }
    protected void beforeHookedMethod(MethodHookParam param) throws Throwable {}
    protected void afterHookedMethod(MethodHookParam param) throws Throwable {}
}
