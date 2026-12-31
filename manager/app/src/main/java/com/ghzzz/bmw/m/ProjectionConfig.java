package com.ghzzz.bmw.m;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.PackageInfo;
import android.content.pm.Signature;
import java.security.MessageDigest;
import android.net.Uri;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Explicit ordinary launchable third-party components, pinned to their current signer. */
public final class ProjectionConfig {
    public static final String AUTHORITY="com.ghzzz.bmw.m.home_projection";
    public static final Uri URI=Uri.parse("content://"+AUTHORITY+"/v1");
    public static final String COLUMN="component", SET_COLUMN="selection_set";
    public static final String REVISION_COLUMN="revision";
    private static final String REV="desired_revision", CONFIRMED="confirmed_revision", ROOT_SEEN="root_confirmed_revision";
    // Process-local proofs never survive a manager process restart. Durable pending revision does.
    private static Receipt lastReceipt;
    private static Proof proof;
    public record Snapshot(List<ProjectionSelections.Entry> entries,boolean valid,long revision,long confirmed,long rootConfirmed) {
        public boolean pending(){return revision<0||revision!=confirmed;}
        public boolean rootConfirmedCurrent(){return revision>=0&&pending()&&revision==rootConfirmed;}
        public ComponentName selected(){return valid&&entries.size()==1?entries.get(0).component():null;}
        public boolean contains(ComponentName c){for(var e:entries)if(e.component().equals(c))return true;return false;}
    }
    public record RootAttempt(long revision,int previousPid){}
    private record Receipt(long revision,int pid,long at){}
    private record Proof(RootAttempt attempt,long exitedAt){}
    private static final String PREF="home_projection_v1", KEY="selected", MULTI="selected_set_v2";
    private static final Set<String> PROTECTED=Set.of("android","com.topjohnwu.magisk",
        "me.weishu.kernelsu","com.rifsxd.ksunext","me.bmax.apatch","org.lsposed.manager",
        "moe.shizuku.privileged.api","rikka.appops");
    private ProjectionConfig(){}
    public static boolean packageAllowed(String p){
        if(p==null||p.isEmpty()||p.length()>200||PROTECTED.contains(p))return false;
        if(OwnProjectionRoutes.own(p))return true;
        String s=p.toLowerCase(Locale.ROOT);
        return !(s.startsWith("com.ghzzz.")||s.startsWith("com.android.")||s.startsWith("com.xiaomi.")
            ||s.startsWith("com.miui.")||s.startsWith("com.google.android.")||s.startsWith("org.lsposed.")
            ||s.contains("kernelsu")||s.contains("magisk")||s.contains("shizuku")||s.contains("apatch")
            ||s.contains("lsposed")||s.contains("rootmanager")||s.contains("xposed"));
    }
    private static Intent query(String p){
        Intent i=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        if(p!=null)i.setPackage(p);return i;
    }
    @SuppressWarnings("deprecation")
    public static String identity(PackageManager pm,ComponentName c){return identity(pm,c,null);}
    private static String identity(PackageManager pm,ComponentName c,List<ResolveInfo> knownRoutes){
        if(c==null||!packageAllowed(c.getPackageName()))return null;
        try{
            PackageInfo installed=pm.getPackageInfo(c.getPackageName(),PackageManager.GET_SIGNING_CERTIFICATES);
            ApplicationInfo a=installed.applicationInfo;
            if(a==null||!c.getPackageName().equals(installed.packageName)||!a.enabled||a.uid<10000||a.uid>=100000||
                (a.flags&(ApplicationInfo.FLAG_SYSTEM|ApplicationInfo.FLAG_UPDATED_SYSTEM_APP|ApplicationInfo.FLAG_SUSPENDED))!=0)return null;
            String[] pkgs=pm.getPackagesForUid(a.uid);
            if(pkgs==null||pkgs.length!=1||!c.getPackageName().equals(pkgs[0]))return null;
            List<ResolveInfo> routes=knownRoutes!=null?knownRoutes:pm.queryIntentActivities(query(c.getPackageName()),0);
            if(routes==null||routes.size()!=1)return null;
            ActivityInfo r=routes.get(0).activityInfo;
            if(r==null||!r.enabled||!r.exported||r.targetActivity!=null||!OwnProjectionRoutes.launcherPermissionAllowed(c,r.permission)||
                r.applicationInfo==null||r.applicationInfo.uid!=a.uid||!c.getPackageName().equals(r.packageName)||
                !c.getClassName().equals(r.name)||installed.signingInfo==null||installed.signingInfo.hasMultipleSigners())return null;
            Signature[] signers=installed.signingInfo.getApkContentsSigners();
            if(signers==null||signers.length!=1||signers[0]==null)return null;
            byte[] hash=MessageDigest.getInstance("SHA-256").digest(signers[0].toByteArray());
            final char[] hex="0123456789ABCDEF".toCharArray(), out=new char[64];
            for(int i=0;i<hash.length;i++){int v=hash[i]&255;out[i*2]=hex[v>>>4];out[i*2+1]=hex[v&15];}
                        String signer=new String(out);
            if(OwnProjectionRoutes.own(c.getPackageName())&&(!OwnProjectionRoutes.storedIdentityAllowed(c,signer)||
                !OwnProjectionRoutes.recoveryAvailable(pm,c,a.uid)))return null;
            return signer;
        }catch(Exception denied){return null;}
    }
    public static boolean eligible(PackageManager pm,ComponentName c){return identity(pm,c)!=null;}
    public static boolean verify(PackageManager pm,List<ProjectionSelections.Entry> entries){
        if(ProjectionSelections.encode(entries)==null)return false;
        if(entries.isEmpty())return true;
        if(entries.size()==1){var e=entries.get(0);return e.signer().equals(identity(pm,e.component()));}
        try{
            // One launcher query instead of repeating it for every selected app. Only selected package routes are retained.
            java.util.HashMap<String,List<ResolveInfo>> routes=new java.util.HashMap<>();
            for(var e:entries)routes.put(e.component().getPackageName(),new ArrayList<>());
            List<ResolveInfo> all=pm.queryIntentActivities(query(null),0);
            if(all==null)return false;
            for(ResolveInfo r:all)if(r!=null&&r.activityInfo!=null){
                List<ResolveInfo> bucket=routes.get(r.activityInfo.packageName);
                if(bucket!=null)bucket.add(r);
            }
            for(var e:entries)if(!e.signer().equals(identity(pm,e.component(),routes.get(e.component().getPackageName()))))return false;
            return true;
        }catch(Exception denied){return false;}
    }
    /** A deliberate in-app click only. Revalidate the exact pinned normal launcher; no bypass, no hidden component state. */
    public static Intent launch(PackageManager pm,ProjectionSelections.Entry e){
        if(e==null||e.signer()==null||!e.signer().equals(identity(pm,e.component())))return null;
        return OwnProjectionRoutes.openIntent(e.component());
    }
    public record Candidate(ComponentName component,String label){}
    @SuppressWarnings("deprecation")
    public static List<Candidate> choices(Context context){
        ArrayList<Candidate> out=new ArrayList<>();
        try{
            PackageManager pm=context.getPackageManager();HashSet<String> seen=new HashSet<>();
            List<ResolveInfo> list=pm.queryIntentActivities(query(null),0);
            if(list==null)return out;
            for(ResolveInfo info:list){
                ActivityInfo a=info.activityInfo;
                if(a==null||!packageAllowed(a.packageName)||!seen.add(a.packageName))continue;
                ComponentName c=new ComponentName(a.packageName,a.name);
                if(eligible(pm,c))out.add(new Candidate(c,String.valueOf(info.loadLabel(pm))));
            }
            out.sort((a,b)->String.CASE_INSENSITIVE_ORDER.compare(a.label(),b.label()));
        }catch(Exception denied){out.clear();}
        return out;
    }
    private static SharedPreferences prefs(Context context){return context.getSharedPreferences(PREF,Context.MODE_PRIVATE);}
    private static long revision(SharedPreferences p,String raw){return p.getLong(REV,raw.isEmpty()?0:1);}
    public static synchronized Snapshot snapshot(Context context){
        try{
            SharedPreferences p=prefs(context);String legacy=p.getString(KEY,"");
            if(legacy==null||legacy.length()>512)return new Snapshot(List.of(),false,-1,-2,-2);
            long rev=revision(p,legacy), confirmed=p.getLong(CONFIRMED,0), root=p.getLong(ROOT_SEEN,-1);
            PackageManager pm=context.getPackageManager();
            List<ProjectionSelections.Entry> entries;
            if(p.contains(MULTI)){
                entries=ProjectionSelections.decode(p.getString(MULTI,null));
                if(entries==null)return new Snapshot(List.of(),false,rev,confirmed,root);
            }else if(legacy.isEmpty())entries=List.of();
            else{
                ComponentName c=ComponentName.unflattenFromString(legacy);
                String signer=identity(pm,c);
                if(signer==null)return new Snapshot(c==null?List.of():List.of(new ProjectionSelections.Entry(c,null)),false,rev,confirmed,root);
                entries=List.of(new ProjectionSelections.Entry(c,signer));
                // Legacy selection is explicit. Pin the currently verified identity once, keep revision unchanged.
                if(!p.edit().putString(MULTI,ProjectionSelections.encode(entries)).commit())
                    return new Snapshot(entries,false,rev,confirmed,root);
            }
            return new Snapshot(entries,verify(pm,entries),rev,confirmed,root);
        }catch(Exception denied){return new Snapshot(List.of(),false,-1,-2,-2);}
    }
    public static ComponentName selected(Context context){return snapshot(context).selected();}
    public static boolean managerSettingsMustRemain(Context c){
        if(!BuildConfig.HOME_EXPERIMENT)return false;
        Snapshot s=snapshot(c);
        return !s.valid()||s.pending()||s.contains(OwnProjectionRoutes.MANAGER_MAIN);
    }
    private static boolean store(Context c,List<ProjectionSelections.Entry> next){
        String encoded=ProjectionSelections.encode(next);
        if(encoded==null)return false;
        try{
            SharedPreferences p=prefs(c);String old=p.getString(KEY,"");
            if(old==null)return false;
            if(p.contains(MULTI)&&encoded.equals(p.getString(MULTI,null)))return true;
            if(!p.contains(MULTI)&&old.isEmpty()&&encoded.isEmpty())return true;
            long rev=revision(p,old);
            if(rev<0||rev==Long.MAX_VALUE)return false;
            // Legacy readers see a single safe choice or full display, never a partial multi-set.
            String compat=next.size()==1?next.get(0).component().flattenToString():"";
            boolean ok=p.edit().putString(MULTI,encoded).putString(KEY,compat).putLong(REV,rev+1).remove(ROOT_SEEN).commit();
            if(ok)proof=null;
            return ok;
        }catch(Exception denied){return false;}
    }
    public static synchronized boolean set(Context context,ComponentName c){
        if(c==null)return store(context,List.of());
        String signer=identity(context.getPackageManager(),c);
        if(signer==null)return false;
        return store(context,List.of(new ProjectionSelections.Entry(c,signer)));
    }
    public static synchronized boolean toggle(Context context,ComponentName c){
        Snapshot s=snapshot(context);
        ArrayList<ProjectionSelections.Entry> next=new ArrayList<>(s.entries());
        boolean removed=next.removeIf(e->e.component().equals(c));
        if(!removed){
            if(!s.valid())return false;
            String signer=identity(context.getPackageManager(),c);
            if(signer==null)return false;
            next.add(new ProjectionSelections.Entry(c,signer));
        }
        // If remaining invalid entries cannot be encoded (legacy unknown signer), require explicit restore all.
        return store(context,next);
    }
    public static synchronized RootAttempt beginRoot(Context context){
        Snapshot s=snapshot(context);
        if(!s.pending()||s.revision()<0)return null;
        proof=null; // never re-use an earlier attempt's exit proof
        return new RootAttempt(s.revision(),lastReceipt==null?0:lastReceipt.pid());
    }
    public static synchronized void selfExited(Context context,RootAttempt attempt,int oldPid,long exitedAt){
        if(attempt==null||oldPid<=1||oldPid==android.os.Process.myPid()||
            (attempt.previousPid()>0&&attempt.previousPid()!=oldPid))return;
        // The verified remote Binder's death pins the OLD Home process. The new query must have a different PID.
        rootExited(context,new RootAttempt(attempt.revision(),oldPid),exitedAt);
    }
    public static synchronized void rootExited(Context context,RootAttempt attempt,long exitedAt){
        if(attempt==null||exitedAt<=0)return;
        Snapshot s=snapshot(context);
        if(!s.pending()||s.revision()!=attempt.revision())return;
        // A verified old-process exit (native Root or exact remote Binder death) is not proof of a new config read.
        try{
            if(!prefs(context).edit().putLong(ROOT_SEEN,s.revision()).commit())return;
            proof=new Proof(attempt,exitedAt);
            maybeConfirm(context);
        }catch(Exception unavailable){proof=null;}
    }
    public static synchronized void recordReceipt(Context context,long rev,int pid,long at,boolean mainVerified){
        if(!mainVerified||rev<0||pid<=0||at<=0)return;
        lastReceipt=new Receipt(rev,pid,at);
        maybeConfirm(context);
    }
    private static void maybeConfirm(Context context){
        if(proof==null||lastReceipt==null)return;
        Snapshot s=snapshot(context);
        if(!s.pending()||!s.valid())return;
        if(!ProjectionReloadEvidence.matches(s.revision(),proof.attempt().revision(),
                proof.attempt().previousPid(),proof.exitedAt(),lastReceipt.revision(),lastReceipt.pid(),lastReceipt.at()))return;
        if(prefs(context).edit().putLong(CONFIRMED,s.revision()).commit())proof=null;
    }
    public static void listen(Context c,SharedPreferences.OnSharedPreferenceChangeListener l){prefs(c).registerOnSharedPreferenceChangeListener(l);}
    public static void unlisten(Context c,SharedPreferences.OnSharedPreferenceChangeListener l){prefs(c).unregisterOnSharedPreferenceChangeListener(l);}
}