package com.ghzzz.bmw.nativeprefs;

import android.app.Activity;
import android.app.Application;
import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.Process;
import com.ghzzz.bmw.m.ScopeReloadProtocol;

/** Runs ONLY inside the authenticated Settings main process. A one-shot request exits itself. */
final class ScopeReloadReceiver extends BroadcastReceiver {
    private static ScopeReloadReceiver registered;
    private final Context app;
    private boolean accepted;
    private ScopeReloadReceiver(Context app) { this.app = app; }

    private static boolean mainProcess(Context app) {
        try {
            return Build.VERSION.SDK_INT >= 35
                    && ScopeReloadProtocol.ownMainProcess(app.getPackageName(), Application.getProcessName(), Process.myUid())
                    && Xiaomi.valid(app.getPackageManager(), Process.myUid());
        } catch (Exception unavailable) { return false; }
    }

    private static boolean unlocked(Context app) {
        try {
            KeyguardManager keyguard = app.getSystemService(KeyguardManager.class);
            PowerManager power = app.getSystemService(PowerManager.class);
            return keyguard != null && !keyguard.isDeviceLocked() && power != null && power.isInteractive();
        } catch (Exception unavailable) { return false; }
    }

    static void install(Object page) {
        // Called only from the existing API102 callback after the protected original method.
        if (Build.VERSION.SDK_INT < 35 || registered != null || page == null || !Xiaomi.FRAGMENT.equals(page.getClass().getName())
                || Looper.myLooper() != Looper.getMainLooper()) return;
        try {
            Object owner = page.getClass().getMethod("getActivity").invoke(page);
            if (!(owner instanceof Activity a) || a.isDestroyed() || a.isFinishing()
                    || !Xiaomi.HOME.equals(a.getClass().getName())) return;
            Context app = a.getApplicationContext();
            if (app == null || !mainProcess(app) || !ScopeReloadProtocol.ownsPermission(app.getPackageManager())) return;
            // Same exact current manager signer and protected entry already used by NativeRows.
            Bridge.manager(app.getPackageManager(), Bridge.MANAGER, Bridge.PERMISSION);
            ScopeReloadReceiver receiver = new ScopeReloadReceiver(app);
            app.registerReceiver(receiver, new IntentFilter(ScopeReloadProtocol.ACTION),
                    ScopeReloadProtocol.PERMISSION, null, Context.RECEIVER_EXPORTED);
            registered = receiver;
            Trace.note("reload-receiver-ready");
        } catch (Throwable unavailable) { Trace.note("reload-receiver-unavailable"); }
    }

    private boolean trustedSender(int uid, String name) {
        try {
            PackageManager pm = app.getPackageManager();
            if (!ScopeReloadProtocol.ownsPermission(pm) ||
                    pm.checkPermission(ScopeReloadProtocol.PERMISSION, Bridge.MANAGER) != PackageManager.PERMISSION_GRANTED)
                return false;
            PackageInfo manager = Bridge.manager(pm, Bridge.MANAGER, Bridge.PERMISSION);
            return manager.applicationInfo != null && manager.getLongVersionCode() >= 9
                    && ScopeReloadProtocol.senderMatches(uid, name, manager.applicationInfo.uid,
                        pm.getPackagesForUid(uid));
        } catch (Exception unavailable) { return false; }
    }

    @Override public void onReceive(Context context, Intent intent) {
        if (Build.VERSION.SDK_INT < 35 || accepted || !isOrderedBroadcast() || isInitialStickyBroadcast()
                || Looper.myLooper() != Looper.getMainLooper()) return;
        try {
            final int senderUid = getSentFromUid();
            final String senderName = getSentFromPackage();
            if (!ScopeReloadProtocol.accepts(intent) || !mainProcess(app) || !unlocked(app)
                    || !trustedSender(senderUid, senderName)) return;
            setResult(ScopeReloadProtocol.ACCEPTED, null, null);
            accepted = true;
            // Delay ONLY this one confirmed exit so AMS can deliver the ordered result. Recheck
            // identity/lock state before action. Never force-stop a package or signal a foreign PID.
            boolean scheduled = new Handler(Looper.getMainLooper()).postDelayed(() -> {
                try {
                    if (accepted && mainProcess(app) && unlocked(app)
                            && trustedSender(senderUid, senderName)) {
                        Trace.note("reload-self");
                        Process.killProcess(Process.myPid());
                    }
                } catch (Throwable ignored) { Trace.note("reload-self-failed"); }
                finally { accepted = false; }
            }, 500L);
            if (!scheduled) { accepted = false; setResult(0, null, null); return; }
            Trace.note("reload-accepted");
        } catch (Throwable unavailable) {
            // No privileged action or successful reply from malformed/untrusted requests.
            accepted = false;
            try { setResult(0, null, null); } catch (Throwable ignored) {}
            Trace.note("reload-rejected");
        }
    }
}