package com.ghzzz.bmw.m

import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager

/** Public launcher routing only. No root, intents with private extras, permission grants or installation. */
internal object InstalledShortcut {
    const val BAKASU="com.resukisu.resukisu"
    const val WEAR_DIRTY_FRAG="cc.star0.wear.dirtyfrag"
    data class Route(val component:ComponentName,val uid:Int,val updateTime:Long,val actualLabel:String)
    fun allowed(pkg:String)=pkg==BAKASU||pkg==WEAR_DIRTY_FRAG
    fun matches(a:ActivityInfo?,pkg:String,uid:Int):Boolean=
        allowed(pkg)&&uid>0&&a!=null&&a.packageName==pkg&&a.name?.isNotBlank()==true&&
            a.enabled&&a.exported&&a.permission.isNullOrEmpty()&&a.applicationInfo?.uid==uid&&a.applicationInfo?.enabled==true
    @Suppress("DEPRECATION")
    fun resolve(pm:PackageManager,pkg:String):Route? {
        if(!allowed(pkg))return null
        return try{
            val installed=pm.getPackageInfo(pkg,0)
            val a=installed.applicationInfo?:return null
            if(installed.packageName!=pkg||a.packageName!=pkg||!a.enabled||
                a.flags and ApplicationInfo.FLAG_SUSPENDED!=0)return null
            val query=Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(pkg)
            val routes=pm.queryIntentActivities(query,0)
            if(routes.size!=1)return null
            val actual=routes[0].activityInfo
            if(!matches(actual,pkg,a.uid))return null
            Route(ComponentName(pkg,actual.name),a.uid,installed.lastUpdateTime,a.loadLabel(pm).toString().take(80))
        }catch(_:Exception){null}
    }
    fun open(pm:PackageManager,pkg:String,shown:Route):Intent? {
        if(resolve(pm,pkg)!=shown)return null
        return Intent.makeMainActivity(shown.component).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}