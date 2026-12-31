package com.ghzzz.bmw.nativeprefs;

import android.app.Activity;
import android.os.Process;
import android.util.Log;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

/** One API 102 entry. Keep all host classes out of the module loader. */
public final class SettingsHook extends XposedModule {
    private final HookRegistry registry = new HookRegistry();
    private static final String ENTRY = "settings.home";
    private String process;

    @Override public void onModuleLoaded(ModuleLoadedParam param) {
        try {
            if (param.isSystemServer() || !Xiaomi.PKG.equals(param.getProcessName())) return;
            Trace.enable(message -> log(Log.INFO, Trace.TAG, message));
            int api = getApiVersion();
            Trace.note("loaded api=" + api);
            if (api < 102) return;
            process = Xiaomi.PKG;
        } catch (Throwable ignored) { Trace.note("load-error"); }
    }

    @Override public void onPackageReady(PackageReadyParam p) {
        try {
            if (process == null || !Xiaomi.PKG.equals(p.getPackageName())) return;
            Trace.note("ready");
            ClassLoader loader = p.getClassLoader();
            if (!Install.eligible(p.isFirstPackage(), Xiaomi.PKG, p.getPackageName(), process, loader)) {
                Trace.note("reject-first-or-loader"); return;
            }
            if (!Xiaomi.platform()) { Trace.note("reject-platform"); return; }
            if (!Xiaomi.systemApp(p.getApplicationInfo(), Process.myUid())) {
                Trace.note("reject-process-identity"); return;
            }
            NativeRows.Profile host = new NativeRows.Profile(Xiaomi.HOME, Bridge.MANAGER,
                    "androidx.preference.Preference", Xiaomi.PKG + ".RestrictedWearPreference",
                    null, Bridge.PERMISSION) {
                @Override public boolean trusted(Activity a) throws Exception {
                    return Xiaomi.valid(a.getPackageManager(), Process.myUid());
                }
            };
            registry.register(ENTRY, new Install(Xiaomi.PKG, p.getPackageName(), process,
                    p.isFirstPackage(), loader, Xiaomi.FRAGMENT, host, this::bind));
            Trace.note("registry-" + registry.start(ENTRY, true).name());
        } catch (Throwable ignored) { Trace.note("ready-error"); }
    }

    HookRegistry.Binding bind(Method create, Install.Callback callback) throws Throwable {
        XposedInterface.HookHandle primary;
        try {
            primary = after(create, "create", callback);
        } catch (Throwable e) {
            Trace.note("create-bind-error");
            throw e;
        }
        XposedInterface.HookHandle resume = null;
        try {
            Method method = create.getDeclaringClass().getDeclaredMethod("onResume");
            int mod = method.getModifiers();
            if (method.getReturnType() != void.class || !Modifier.isPublic(mod)
                    || !Modifier.isFinal(mod) || Modifier.isStatic(mod) || Modifier.isAbstract(mod))
                throw new NoSuchMethodException();
            resume = after(method, "resume", callback);
            Trace.note("resume-bound");
        } catch (Throwable unavailable) { Trace.note("resume-unavailable"); }
        XposedInterface.HookHandle secondary = resume;
        return () -> {
            try { if (secondary != null) secondary.unhook(); }
            finally { primary.unhook(); }
        };
    }

    private XposedInterface.HookHandle after(Method method, String stage, Install.Callback callback) {
        XposedInterface.HookHandle handle = hook(method)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    // The original result/exception belongs to Settings. Never retry the chain.
                    Object result = chain.proceed();
                    try {
                        Trace.note(stage);
                        callback.created(chain.getThisObject(), false);
                        ScopeReloadReceiver.install(chain.getThisObject());
                    } catch (Throwable ignored) { Trace.note("callback-error"); }
                    return result;
                });
        if (handle == null) throw new IllegalStateException();
        return handle;
    }
}
