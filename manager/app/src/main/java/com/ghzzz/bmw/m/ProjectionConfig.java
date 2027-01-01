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
    public record Snapshot(List<ProjectionSelections.Entry> entries,boolean valid,long revision,long confirmed,long rootConfirmed,
                           boolean enabled,boolean coherent,boolean legacyConflict) {
        public boolean pending(){return !coherent||revision<0||revision!=confirmed;}
        public boolean rootConfirmedCurrent(){return revision>=0&&pending()&&revision==rootConfirmed;}
        public boolean servesCurrent(){return coherent&&revision>=0&&(!enabled||valid);}
        public List<ProjectionSelections.Entry> effective(){return servesCurrent()&&enabled?entries:List.of();}
        public ComponentName selected(){List<ProjectionSelections.Entry> active=effective();return active.size()==1?active.get(0).component():null;}
        public boolean contains(ComponentName c){for(var e:entries)if(e.component().equals(c))return true;return false;}
        public boolean mustKeepSettings(){return !servesCurrent()||pending()||(enabled&&contains(OwnProjectionRoutes.MANAGER_MAIN));}
    }
    public record RootAttempt(long revision,int previousPid){}
    private record Receipt(long revision,int pid,long at){}
    private record Proof(RootAttempt attempt,long exitedAt){}
    private static final String PREF="home_projection_v1", KEY="selected", MULTI="selected_set_v2";
    private static final String SAVED="saved_selection_set_v3", ENABLED="projection_enabled_v3";
    // Platform package stays protected; unrelated own packages stay with their own app. Everything
    // else - privileged managers, preinstalled OEM/system tools, alias or multi-entry launchers -
    // is a candidate and must still pass the signer and exported-launcher checks in identity().
    private static final Set<String> PROTECTED=Set.of("android");
    private ProjectionConfig(){}
    public static boolean packageAllowed(String p){
        if(p==null||p.isEmpty()||p.length()>200||PROTECTED.contains(p))return false;
        if(OwnProjectionRoutes.own(p))return true;
        return !p.toLowerCase(Locale.ROOT).startsWith("com.ghzzz.");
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
            if(a==null||!c.getPackageName().equals(installed.packageName)||!a.enabled||
                (a.flags&ApplicationInfo.FLAG_SUSPENDED)!=0)return null;
            String[] pkgs=pm.getPackagesForUid(a.uid);
            if(pkgs==null||!java.util.Arrays.asList(pkgs).contains(c.getPackageName()))return null;
            List<ResolveInfo> routes=knownRoutes!=null?knownRoutes:pm.queryIntentActivities(query(c.getPackageName()),0);
            if(routes==null)return null;
            ActivityInfo r=null;
            for(ResolveInfo route:routes){
                if(route==null)continue;
                ActivityInfo activity=route.activityInfo;
                if(activity!=null&&c.getPackageName().equals(activity.packageName)&&c.getClassName().equals(activity.name))r=activity;
            }
            if(r==null||!r.enabled||!r.exported||
                (OwnProjectionRoutes.own(c.getPackageName())&&!OwnProjectionRoutes.launcherPermissionAllowed(c,r.permission))||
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
                if(a==null||!packageAllowed(a.packageName)||seen.contains(a.packageName))continue;
                ComponentName c=new ComponentName(a.packageName,a.name);
                if(eligible(pm,c)){
                    seen.add(a.packageName);
                    out.add(new Candidate(c,String.valueOf(info.loadLabel(pm))));
                }
            }
            out.sort((a,b)->String.CASE_INSENSITIVE_ORDER.compare(a.label(),b.label()));
        }catch(Exception denied){out.clear();}
        return out;
    }
    private static SharedPreferences prefs(Context context){return context.getSharedPreferences(PREF,Context.MODE_PRIVATE);}
    private static long revision(SharedPreferences p,String raw){return p.getLong(REV,raw.isEmpty()?0:1);}
    private static String compat(List<ProjectionSelections.Entry> entries){
        return entries.size()==1?entries.get(0).component().flattenToString():"";
    }
    private static Snapshot unavailable(){
        return new Snapshot(List.of(),false,-1,-2,-2,false,false,false);
    }
    public static synchronized Snapshot snapshot(Context context){return readSnapshot(context,true);}
    static synchronized Snapshot snapshotForExport(Context context){return readSnapshot(context,false);}
    private static Snapshot readSnapshot(Context context,boolean validateSavedWhileOff){
        try{
            SharedPreferences p=prefs(context);String legacy=p.getString(KEY,"");
            if(legacy==null||legacy.length()>512)return unavailable();
            long rev=revision(p,legacy), confirmed=p.getLong(CONFIRMED,0), root=p.getLong(ROOT_SEEN,-1);
            PackageManager pm=context.getPackageManager();
            List<ProjectionSelections.Entry> entries;
            if(p.contains(SAVED)||p.contains(ENABLED)){
                String saved=p.getString(SAVED,null);
                entries=ProjectionSelections.decode(saved);
                boolean enabled=p.getBoolean(ENABLED,false);
                boolean known=p.contains(SAVED)&&p.contains(ENABLED)&&entries!=null;
                // The legacy export is only the effective selection. Old versions must not see
                // disabled saved entries. Never silently adopt an older user's differing edits.
                boolean match=known&&(enabled?saved:"").equals(p.getString(MULTI,null))
                    &&(enabled?compat(entries):"").equals(legacy);
                boolean conflict=known&&!match;
                if(!known)return new Snapshot(entries==null?List.of():entries,false,rev,confirmed,root,false,false,false);
                return new Snapshot(entries,match&&(enabled||validateSavedWhileOff)&&verify(pm,entries),rev,confirmed,root,enabled,match,conflict);
            }
            // Legacy packages had no master switch: nonempty selections meant enabled.
            if(p.contains(MULTI)){
                String raw=p.getString(MULTI,null);
                entries=ProjectionSelections.decode(raw);
                if(entries==null)return new Snapshot(List.of(),false,rev,confirmed,root,
                    raw!=null&&!raw.isEmpty(),false,false);
            }else if(legacy.isEmpty())entries=List.of();
            else{
                ComponentName c=ComponentName.unflattenFromString(legacy);
                String signer=identity(pm,c);
                if(signer==null)return new Snapshot(c==null?List.of():List.of(new ProjectionSelections.Entry(c,null)),
                    false,rev,confirmed,root,true,false,false);
                entries=List.of(new ProjectionSelections.Entry(c,signer));
                // Legacy selection is explicit. Pin the currently verified identity once, keep revision unchanged.
                if(!p.edit().putString(MULTI,ProjectionSelections.encode(entries)).commit())
                    return new Snapshot(entries,false,rev,confirmed,root,true,false,false);
            }
            return new Snapshot(entries,verify(pm,entries),rev,confirmed,root,!entries.isEmpty(),true,false);
        }catch(Exception denied){return unavailable();}
    }
    public static ComponentName selected(Context context){return snapshot(context).selected();}
    public static boolean managerSettingsMustRemain(Context c){
        if(!BuildConfig.HOME_EXPERIMENT)return false;
        Snapshot s=snapshot(c);
        return s.mustKeepSettings();
    }
    /** Atomic three representations: saved list, switch, legacy effective export. Only changes to the
     * effective configuration (or a deliberate master change) invalidate the current Home proof. */
    private static boolean write(Context c,Snapshot previous,List<ProjectionSelections.Entry> next,boolean enabled,boolean newRevision){
        String encoded=ProjectionSelections.encode(next);
        if(encoded==null||previous.revision()<0||(newRevision&&previous.revision()==Long.MAX_VALUE))return false;
        try{
            SharedPreferences p=prefs(c);
            SharedPreferences.Editor edit=p.edit().putString(SAVED,encoded).putBoolean(ENABLED,enabled)
                .putString(MULTI,enabled?encoded:"").putString(KEY,enabled?compat(next):"")
                .putLong(REV,previous.revision()+(newRevision?1:0));
            if(newRevision)edit.remove(ROOT_SEEN);
            boolean ok=edit.commit();
            if(ok&&newRevision)proof=null;
            return ok;
        }catch(Exception denied){return false;}
    }
    private static boolean store(Context c,List<ProjectionSelections.Entry> next,boolean explicitClear){
        Snapshot s=snapshot(c);
        if(!s.coherent()&&!explicitClear)return false;
        String encoded=ProjectionSelections.encode(next);
        if(encoded==null)return false;
        String old=ProjectionSelections.encode(s.entries());
        if(s.coherent()&&encoded.equals(old))return true;
        // Editing the saved list while off does NOT change what Home receives; preserve any
        // existing pending revision/exit proof. A malformed/conflicting state requires a new proof.
        return write(c,s,next,s.enabled()&&s.coherent(),s.enabled()||!s.coherent());
    }
    public static synchronized boolean set(Context context,ComponentName c){
        if(c==null)return store(context,List.of(),true);
        String signer=identity(context.getPackageManager(),c);
        if(signer==null)return false;
        return store(context,List.of(new ProjectionSelections.Entry(c,signer)),false);
    }
    public static synchronized boolean setEnabled(Context context,boolean enabled){
        Snapshot s=snapshot(context);
        if(!s.coherent()||(enabled&&!s.valid()))return false;
        if(s.enabled()==enabled)return true;
        // On -> off remains allowed with stale package identities, because no app will be hidden.
        // Off -> on must revalidate every pinned identity, including BMW's recovery entrances.
        return write(context,s,s.entries(),enabled,true);
    }
    public static synchronized boolean toggle(Context context,ComponentName c){
        Snapshot s=snapshot(context);
        if(!s.coherent())return false;
        ArrayList<ProjectionSelections.Entry> next=new ArrayList<>(s.entries());
        boolean removed=next.removeIf(e->e.component().equals(c));
        if(!removed){
            if(!s.valid())return false;
            String signer=identity(context.getPackageManager(),c);
            if(signer==null)return false;
            next.add(new ProjectionSelections.Entry(c,signer));
        }
        return store(context,next,false);
    }
    /** The only time a changed old-version export may be adopted is an explicit user choice,
     * after verifying every stored component/signer and both legacy export representations. */
    private static List<ProjectionSelections.Entry> verifiedLegacy(Context c){
        try{
            SharedPreferences p=prefs(c);
            List<ProjectionSelections.Entry> entries=ProjectionSelections.decode(p.getString(MULTI,null));
            if(entries==null||!compat(entries).equals(p.getString(KEY,null))||!verify(c.getPackageManager(),entries))return null;
            return entries;
        }catch(Exception denied){return null;}
    }
    public static synchronized boolean legacyChoiceAvailable(Context context){
        return snapshot(context).legacyConflict()&&verifiedLegacy(context)!=null;
    }
    public static synchronized boolean resolveLegacy(Context context,boolean adoptLegacy){
        Snapshot s=snapshot(context);
        if(!s.legacyConflict())return false;
        List<ProjectionSelections.Entry> next=adoptLegacy?verifiedLegacy(context):s.entries();
        // Keep the chosen list intact and explicitly make effective output empty in both versions.
        return next!=null&&write(context,s,next,false,true);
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
        Snapshot s=snapshotForExport(context);
        if(!s.pending()||!s.servesCurrent())return;
        if(!ProjectionReloadEvidence.matches(s.revision(),proof.attempt().revision(),
                proof.attempt().previousPid(),proof.exitedAt(),lastReceipt.revision(),lastReceipt.pid(),lastReceipt.at()))return;
        if(prefs(context).edit().putLong(CONFIRMED,s.revision()).commit())proof=null;
    }
    public static void listen(Context c,SharedPreferences.OnSharedPreferenceChangeListener l){prefs(c).registerOnSharedPreferenceChangeListener(l);}
    public static void unlisten(Context c,SharedPreferences.OnSharedPreferenceChangeListener l){prefs(c).unregisterOnSharedPreferenceChangeListener(l);}
}