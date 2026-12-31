package com.ghzzz.bmw.nativeprefs;

import com.ghzzz.bmw.ql.nativeprefs.AttachGuard;
import java.lang.reflect.Method;

/** The verified Quick Launch guard owns the exact method match and invokes the actual binder. */
public final class Install implements HookRegistry.Feature {
    public interface Callback { void created(Object page, boolean failed); }
    public interface Bind { HookRegistry.Binding after(Method method, Callback callback) throws Throwable; }
    private final ClassLoader loader;
    private final String scope, pkg, process, fragment;
    private final boolean first;
    private final NativeRows.Profile profile;
    private final Bind bind;
    private NativeRows.Contract contract;

    public Install(String scope, String pkg, String process, boolean first, ClassLoader loader,
                   String fragment, NativeRows.Profile profile, Bind bind) {
        this.scope = scope; this.pkg = pkg; this.process = process; this.first = first;
        this.loader = loader; this.fragment = fragment; this.profile = profile; this.bind = bind;
    }

    public static boolean eligible(boolean first, String expected, String pkg, String process, ClassLoader loader) {
        return first && expected.equals(pkg) && expected.equals(process) && loader != null;
    }

    @Override public boolean supported() throws Exception {
        if (!eligible(first, scope, pkg, process, loader)) return false;
        contract = new NativeRows.Contract(Class.forName(fragment, false, loader), profile);
        return true;
    }

    @Override public HookRegistry.Binding install() {
        // A new lifecycle after stop needs a new one-shot guard. Registry prevents parallel starts.
        NativeRows.Pages pages = new NativeRows.Pages(contract);
        HookRegistry.Binding[] hook = new HookRegistry.Binding[1];
        boolean registered = new AttachGuard().install(scope, pkg, process, first, loader, fragment,
                method -> hook[0] = bind.after(method, pages::created));
        if (!registered || hook[0] == null) { pages.close(); return null; }
        return () -> {
            try { pages.close(); } finally { hook[0].close(); }
        };
    }
}
