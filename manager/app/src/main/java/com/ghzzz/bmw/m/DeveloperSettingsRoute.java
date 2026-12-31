package com.ghzzz.bmw.m;

import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.provider.Settings;
import java.util.List;

/** OS4.0.202's verified exported Xiaomi MainSettingsActivity registers this action. No privileged write. */
public final class DeveloperSettingsRoute {
    private DeveloperSettingsRoute(){}
    static final ComponentName TARGET=new ComponentName(ScopeReloadProtocol.TARGET,
        ScopeReloadProtocol.TARGET+".MainSettingsActivity");
    static boolean routeMatches(ActivityInfo a,int uid){
        return a!=null&&uid==1000&&TARGET.getPackageName().equals(a.packageName)&&
            TARGET.getClassName().equals(a.name)&&a.exported&&a.enabled&&a.targetActivity==null&&
            (a.permission==null||a.permission.isEmpty())&&a.applicationInfo!=null&&
            a.applicationInfo.uid==uid&&a.applicationInfo.enabled;
    }
    public static Intent resolve(PackageManager pm){
        try{
            // This method only validates the actual platform-signed Settings identity; it performs no root call.
            int uid=ScopeReloadProtocol.rootTargetUid(pm,false);
            if(uid!=1000)return null;
            Intent action=new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).setPackage(TARGET.getPackageName());
            List<ResolveInfo> matches=pm.queryIntentActivities(action,PackageManager.MATCH_DEFAULT_ONLY);
            if(matches==null||matches.size()!=1||!routeMatches(matches.get(0).activityInfo,uid))return null;
            ResolveInfo best=pm.resolveActivity(action,PackageManager.MATCH_DEFAULT_ONLY);
            if(best==null||!routeMatches(best.activityInfo,uid))return null;
            return action.setComponent(TARGET);
        }catch(Exception unavailable){return null;}
    }
}