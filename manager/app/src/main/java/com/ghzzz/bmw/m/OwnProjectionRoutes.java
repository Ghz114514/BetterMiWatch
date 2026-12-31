package com.ghzzz.bmw.m;

import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.PermissionInfo;

/** Only the two exact known same-signer BMW apps; filter never changes their actual components. */
public final class OwnProjectionRoutes {
    private OwnProjectionRoutes(){}
    public static final String MANAGER="com.ghzzz.bmw.m", QUICK="com.ghzzz.bmw.ql";
    static final String SIGNER="4C04A837258EAF5C8793914BDFE6C042D2BF2CD200035EB29CCEDB659CC6BF33";
    static final String QUICK_PERMISSION=QUICK+".permission.OPEN_SETTINGS";
    static final String QUICK_CONTRACT="quicklaunch.settingsContract";
    static final ComponentName MANAGER_MAIN=new ComponentName(MANAGER,MANAGER+".ManagerActivity");
    static final ComponentName QUICK_MAIN=new ComponentName(QUICK,QUICK+".QuickEntryActivity");
    static final ComponentName QUICK_SETTINGS=new ComponentName(QUICK,QUICK+".QuickLaunchSettingsActivity");
    static final ComponentName MANAGER_SETTINGS=new ComponentName(MANAGER,MANAGER+".SettingsEntryActivity");
    static final ComponentName MANAGER_ALIAS=new ComponentName(MANAGER,MANAGER+".SettingsLauncher");
    public static boolean own(String pkg){return MANAGER.equals(pkg)||QUICK.equals(pkg);}
    public static boolean storedIdentityAllowed(ComponentName c,String signer){
        return c!=null&&(!own(c.getPackageName())||(SIGNER.equals(signer)&&(MANAGER_MAIN.equals(c)||QUICK_MAIN.equals(c))));
    }
    public static boolean launcherPermissionAllowed(ComponentName c,String permission){
        if(QUICK_MAIN.equals(c))return permission==null||permission.isEmpty()||
            ScopeReloadProtocol.HOME_RECEIVER_PERMISSION.equals(permission);
        return permission==null||permission.isEmpty();
    }
    private static boolean enabled(PackageManager pm,ComponentName c){
        int state=pm.getComponentEnabledSetting(c);
        return state==PackageManager.COMPONENT_ENABLED_STATE_ENABLED||state==PackageManager.COMPONENT_ENABLED_STATE_DEFAULT;
    }
    private static boolean route(PackageManager pm,ComponentName c,int uid,String permission,String aliasTarget){
        try{
            ActivityInfo a=pm.getActivityInfo(c,0);
            return a!=null&&c.getPackageName().equals(a.packageName)&&c.getClassName().equals(a.name)&&
                a.applicationInfo!=null&&a.applicationInfo.uid==uid&&a.applicationInfo.enabled&&a.enabled&&a.exported&&
                java.util.Objects.equals(permission,a.permission)&&java.util.Objects.equals(aliasTarget,a.targetActivity)&&enabled(pm,c);
        }catch(Exception denied){return false;}
    }
    static boolean recoveryAvailable(PackageManager pm,ComponentName c,int uid){
        try{
            if(MANAGER_MAIN.equals(c)){
                return ScopeReloadProtocol.rootTargetUid(pm,false)==1000&&
                    pm.checkPermission("android.permission.WRITE_SECURE_SETTINGS",ScopeReloadProtocol.TARGET)==PackageManager.PERMISSION_GRANTED&&
                    route(pm,MANAGER_SETTINGS,uid,"android.permission.WRITE_SECURE_SETTINGS",null)&&
                    route(pm,MANAGER_ALIAS,uid,null,MANAGER_MAIN.getClassName());
            }
            if(QUICK_MAIN.equals(c)){
                PermissionInfo pi=pm.getPermissionInfo(QUICK_PERMISSION,0);
                var app=pm.getApplicationInfo(QUICK,PackageManager.GET_META_DATA);
                return app!=null&&app.metaData!=null&&app.metaData.getInt(QUICK_CONTRACT,0)==1&&
                    pi!=null&&QUICK.equals(pi.packageName)&&pi.protectionLevel==PermissionInfo.PROTECTION_SIGNATURE&&
                    pm.checkSignatures(MANAGER,QUICK)==PackageManager.SIGNATURE_MATCH&&
                    pm.checkPermission(QUICK_PERMISSION,MANAGER)==PackageManager.PERMISSION_GRANTED&&
                    route(pm,QUICK_SETTINGS,uid,QUICK_PERMISSION,null);
            }
            return false;
        }catch(Exception denied){return false;}
    }
    static Intent openIntent(ComponentName c){
        // The A variant's physical-key launcher is OEM-signature protected. Never spend or bypass it.
        // The manager uses the existing identical-signer settings contract for either QuickLaunch variant.
        return QUICK_MAIN.equals(c)?new Intent().setComponent(QUICK_SETTINGS):
            new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(c);
    }
}