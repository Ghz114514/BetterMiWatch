package com.ghzzz.bmw.hostfixture;

import android.app.Activity;
import android.app.ActivityOptions;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.preference.Preference;
import android.preference.PreferenceActivity;
import android.preference.PreferenceScreen;
import android.util.Log;
import com.ghzzz.bmw.nativeprefs.Bridge;
import com.ghzzz.bmw.nativeprefs.HookRegistry;
import com.ghzzz.bmw.nativeprefs.Install;
import com.ghzzz.bmw.nativeprefs.NativeRows;

/** SDK test widgets only. The production registry, contract resolution and lifecycle run unchanged. */
@SuppressWarnings("deprecation")
public final class Home extends PreferenceActivity {
    private static final String LAB = "com.ghzzz.bmw.m.lab", TAG = "ManagerFixture";
    private static final String KEY = "com.ghzzz.bmw.m.entry.v1";
    private String mode;
    private final HookRegistry registry = new HookRegistry();
    private Install.Callback callback;
    private int installs, unhooks;
    private boolean fault;
    private Preference reserved;

    public final class Screen {
        public Activity getActivity() { return Home.this; }
        public PreferenceScreen getPreferenceScreen() { return Home.this.getPreferenceScreen(); }
        public final void onCreatePreferences(Bundle unused, String key) {}
    }
    public static final class TestPreference extends Preference {
        public TestPreference(Context context) { super(context); }
        @Override protected void onAttachedToHierarchy(android.preference.PreferenceManager pm) {
            super.onAttachedToHierarchy(pm);
            Home a = (Home) getContext();
            if ("throw".equals(a.mode) && !a.fault) {
                a.fault = true;
                throw new IllegalStateException("after insert");
            }
        }
    }
    private NativeRows.Profile profile(String row, String home, String permission) {
        return new NativeRows.Profile(home, LAB, Preference.class.getName(), row, null, permission) {
            @Override public boolean trusted(Activity a) { return a == Home.this && !"reject".equals(mode); }
        };
    }

    private static void require(boolean ok, String msg) {
        if (!ok) throw new AssertionError(msg);
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        mode = getIntent().getStringExtra("mode");
        PreferenceScreen list = getPreferenceManager().createPreferenceScreen(this);
        setPreferenceScreen(list);
        getListView().setPadding(32, 78, 32, 78);
        getListView().setClipToPadding(false);
        Screen screen = new Screen();
        String pkg = getPackageName(), name = Home.class.getName(), row = TestPreference.class.getName();
        ClassLoader loader = getClassLoader();
        require(!Install.eligible(false,pkg,pkg,pkg,loader)
                && !Install.eligible(true,pkg,pkg,pkg+":other",loader)
                && !Install.eligible(true,pkg,"other",pkg,loader)
                && Install.eligible(true,pkg,pkg,pkg,loader), "process scope");
        require(!NativeRows.attach(screen,profile("missing.Row",name,null)), "missing row");
        require(!NativeRows.attach(screen,profile(row,"wrong.Home",null)), "wrong activity");
        require(!NativeRows.attach(screen,profile(row,name,"test.not.granted")), "permission");
        require(list.getPreferenceCount() == 0, "rejected probe mutated screen");

        NativeRows.Profile p = profile(row, name, null);
        Install.Bind bind = (method, after) -> { installs++; callback = after; return () -> unhooks++; };
        registry.register("missing", new Install(pkg,pkg,pkg,true,loader, "missing.Class", p, bind));
        require(registry.start("missing",true) == HookRegistry.Result.FAILED, "missing class");
        registry.register("entry", new Install(pkg,pkg,pkg,true,loader, Screen.class.getName(), p, bind));
        require(registry.start("entry",false) == HookRegistry.Result.DISABLED && installs == 0, "off");
        if ("off".equals(mode)) {
            Log.i(TAG,"PASS disabled before registration rows=0");
            return;
        }
        require(registry.start("entry",true) == HookRegistry.Result.STARTED, "install");
        require(registry.start("entry",true) == HookRegistry.Result.ALREADY_RUNNING && installs == 1, "once");
        callback.created(screen,true);
        callback.created(this,false);
        require(list.getPreferenceCount() == 0, "host exception or wrong object");
        if ("collision".equals(mode)) {
            reserved = new Preference(this);
            reserved.setPersistent(false);
            reserved.setKey(KEY);
            reserved.setTitle("保留原有项目");
            list.addPreference(reserved);
        }
        callback.created(screen,false);
        callback.created(screen,false);
        if ("throw".equals(mode)) {
            require(fault && list.getPreferenceCount() == 0, "rollback partial addition");
        }
        if ("throw".equals(mode) || "restart".equals(mode)) {
            Install.Callback old = callback;
            registry.stop("entry");
            old.created(screen,false);
            require(unhooks == 1 && list.getPreferenceCount() == 0,"stale callback");
            require(registry.start("entry",true) == HookRegistry.Result.STARTED && installs == 2,"restart");
            callback.created(screen,false);
        }
        boolean absent = "reject".equals(mode) || "disabledRoute".equals(mode);
        require(list.getPreferenceCount() == (absent ? 0 : 1), "row count " + mode);
        if (reserved != null) require(list.findPreference(KEY) == reserved, "foreign key");
        Log.i(TAG,"PASS scope/missing/permission/off/duplicate/host-error mode=" + mode + " rows=" + list.getPreferenceCount());
        if (mode != null && mode.startsWith("bad")) {
            Intent i = Bridge.open(LAB);
            switch(mode) {
                case "badLegacy": i.setAction(Bridge.MANAGER + ".REVIEW_GATES_V1").putExtra("gate","quick_launch"); break;
                case "badExtra": i.putExtra("expected",true); break;
                case "badUri": i.setData(android.net.Uri.parse("test:blocked")); break;
                case "badIdentity": break;
                default: throw new AssertionError(mode);
            }
            startActivityForResult(i, 9, ActivityOptions.makeBasic()
                    .setShareIdentityEnabled(!"badIdentity".equals(mode)).toBundle());
        }
    }

    @Override protected void onActivityResult(int request, int code, Intent data) {
        super.onActivityResult(request,code,data);
        require(code == RESULT_CANCELED && data == null, "unexpected configuration reply");
        Log.i(TAG,"empty result " + request + " mode=" + mode);
    }

    @Override protected void onResume() {
        super.onResume();
        getListView().post(() -> {
            if (isFinishing() || isDestroyed()) return;
            PreferenceScreen s = getPreferenceScreen();
            require(s.getPreferenceCount() <= 1, "multiple rows");
            if (s.getPreferenceCount() == 1) {
                Preference item = s.getPreference(0);
                require(KEY.equals(item.getKey()) && !item.isPersistent(), "host state");
            }
            Log.i(TAG,"resumed mode=" + mode + " rows=" + s.getPreferenceCount());
        });
    }
    @Override protected void onDestroy() { registry.close(); super.onDestroy(); }
}
