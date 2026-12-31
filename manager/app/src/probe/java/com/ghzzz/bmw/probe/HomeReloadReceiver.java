package com.ghzzz.bmw.probe;

import android.app.Activity;
import android.app.Application;
import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Binder;
import android.os.Bundle;
import android.os.Parcel;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.Process;
import com.ghzzz.bmw.m.ScopeReloadProtocol;
import com.ghzzz.bmw.nativeprefs.Bridge;
import com.ghzzz.bmw.nativeprefs.Xiaomi;

/** Fixed authorized Home main-process self-exit. Never runs root, signals a foreign PID or force-stops a package. */
final class HomeReloadReceiver extends BroadcastReceiver {
    private static HomeReloadReceiver registered;
    private final Context app;
    private boolean accepted;
    // Death observation only. No transactions, API, commands or exported component.
    private final Binder exitWitness=new Binder(){
        @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags){return false;}
    };
    private HomeReloadReceiver(Context app){this.app=app;}

    @SuppressWarnings("deprecation")
    private static boolean own(Context app) {
        try {
            PackageManager pm=app.getPackageManager();
            ApplicationInfo info=pm.getApplicationInfo(ScopeReloadProtocol.HOME,0);
            return Build.VERSION.SDK_INT>=35 && Xiaomi.platform()
                    && ScopeReloadProtocol.homeMainProcess(app.getPackageName(),Application.getProcessName(),
                        Process.myUid(),info.uid,pm.getPackagesForUid(Process.myUid()))
                    && ScopeReloadProtocol.homeAvailable(pm)
                    && app.checkSelfPermission(ScopeReloadProtocol.HOME_RECEIVER_PERMISSION)==PackageManager.PERMISSION_GRANTED;
        }catch(Throwable unavailable){return false;}
    }

    private static boolean unlocked(Context app) {
        try{
            KeyguardManager lock=app.getSystemService(KeyguardManager.class);
            PowerManager power=app.getSystemService(PowerManager.class);
            return lock!=null && !lock.isDeviceLocked() && power!=null && power.isInteractive();
        }catch(Throwable unavailable){return false;}
    }

    static boolean install(Activity a) {
        if(registered!=null) return true;
        if(Build.VERSION.SDK_INT<35 || a==null || a.isFinishing() || a.isDestroyed()
                || Looper.myLooper()!=Looper.getMainLooper()
                || !"com.xiaomi.miwear.home.launcher.AllAppsLauncherActivity".equals(a.getClass().getName())) return false;
        try {
            Context app=a.getApplicationContext();
            if(app==null || !own(app)||!ScopeReloadProtocol.ownsPermission(app.getPackageManager()))return false;
            Bridge.manager(app.getPackageManager(),Bridge.MANAGER,Bridge.PERMISSION);
            HomeReloadReceiver receiver=new HomeReloadReceiver(app);
            app.registerReceiver(receiver,new IntentFilter(ScopeReloadProtocol.HOME_ACTION),
                    ScopeReloadProtocol.PERMISSION,null,Context.RECEIVER_EXPORTED);
            registered=receiver;
            return true;
        }catch(Throwable unavailable){return false;}
    }

    private boolean sender(int uid,String pkg){
        try {
            PackageManager pm=app.getPackageManager();
            if(!ScopeReloadProtocol.ownsPermission(pm))return false;
            PackageInfo verified=Bridge.manager(pm,Bridge.MANAGER,Bridge.PERMISSION);
            return verified.applicationInfo!=null && verified.getLongVersionCode()>=10 &&
                    ScopeReloadProtocol.senderMatches(uid,pkg,verified.applicationInfo.uid,pm.getPackagesForUid(uid));
        }catch(Throwable unavailable){return false;}
    }

    @Override public void onReceive(Context context,Intent intent){
        if(Build.VERSION.SDK_INT<35 || accepted || !isOrderedBroadcast() || isInitialStickyBroadcast()
                || Looper.myLooper()!=Looper.getMainLooper()) return;
        try{
            final int uid=getSentFromUid();
            final String pkg=getSentFromPackage();
            if(!ScopeReloadProtocol.acceptsHome(intent)||!own(app)||!unlocked(app)||!sender(uid,pkg))return;
            Bundle evidence=new Bundle();
            evidence.putInt(ScopeReloadProtocol.HOME_EXIT_PID,Process.myPid());
            evidence.putBinder(ScopeReloadProtocol.HOME_EXIT_TOKEN,exitWitness);
            setResult(ScopeReloadProtocol.ACCEPTED,null,evidence);
            accepted=true;
            // Deliver the one-shot ordered acknowledgement before exiting THIS process. Recheck trust,
            // lock state and current sender; no package stop, no shell, no foreign PID.
            boolean scheduled=new Handler(Looper.getMainLooper()).postDelayed(()->{
                try{
                    if(accepted && own(app) && unlocked(app) && sender(uid,pkg))
                        Process.killProcess(Process.myPid());
                }catch(Throwable ignored){} finally {accepted=false;}
            },500L);
            if(!scheduled){accepted=false;setResult(0,null,null);}
        }catch(Throwable unavailable){
            accepted=false;
            try{setResult(0,null,null);}catch(Throwable ignored){}
        }
    }
}