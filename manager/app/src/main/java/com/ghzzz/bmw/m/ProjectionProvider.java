package com.ghzzz.bmw.m;
import android.app.ActivityManager;
import android.os.SystemClock;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Binder;

/** No write methods, generic query, or public configuration. */
public final class ProjectionProvider extends ContentProvider {
    @Override public boolean onCreate(){return true;}
    private boolean authenticated(){
        try{
            Context c=getContext();if(c==null||!BuildConfig.HOME_EXPERIMENT)return false;
            PackageManager pm=c.getPackageManager();int uid=Binder.getCallingUid();
            if(Binder.getCallingPid()<=0||!ScopeReloadProtocol.HOME.equals(getCallingPackage())
                ||c.checkCallingPermission(ScopeReloadProtocol.HOME_RECEIVER_PERMISSION)!=PackageManager.PERMISSION_GRANTED
                ||!ScopeReloadProtocol.homeAvailable(pm))return false;
            int expected=pm.getApplicationInfo(ScopeReloadProtocol.HOME,0).uid;
            return ScopeReloadProtocol.homeMainProcess(ScopeReloadProtocol.HOME,ScopeReloadProtocol.HOME,
                uid,expected,pm.getPackagesForUid(uid));
        }catch(Exception denied){return false;}
    }
    @Override public Cursor query(Uri uri,String[] projection,String selection,String[] args,String order){
        boolean revision=BuildConfig.HOME_RELOAD_UI&&projection!=null&&projection.length==2&&
            ProjectionConfig.COLUMN.equals(projection[0])&&ProjectionConfig.REVISION_COLUMN.equals(projection[1]);
        boolean multi=BuildConfig.HOME_MULTI&&projection!=null&&projection.length==2&&
            ProjectionConfig.SET_COLUMN.equals(projection[0])&&ProjectionConfig.REVISION_COLUMN.equals(projection[1]);
        boolean legacy=projection!=null&&projection.length==1&&ProjectionConfig.COLUMN.equals(projection[0]);
        if(!authenticated()||!ProjectionConfig.URI.equals(uri)||selection!=null||args!=null||order!=null||(!revision&&!legacy&&!multi))
            throw new SecurityException("Not an authorized fixed Home configuration request");
        Context context=getContext();
        ProjectionConfig.Snapshot s=ProjectionConfig.snapshotForExport(context);
        String component=s.selected()==null?"":s.selected().flattenToString();
        MatrixCursor cursor=new MatrixCursor(projection.clone(),1);
        if(revision||multi){
            String payload=multi?ProjectionSelections.encode(s.effective()):component;
            long served=s.servesCurrent()&&(multi||s.effective().size()<=1)?s.revision():-1;
            if(payload==null){payload="";served=-1;}
            cursor.addRow(new Object[]{payload,served});
            // A fixed trusted query is only a revision receipt, never proof the UI was filtered.
            int pid=Binder.getCallingPid(),uid=Binder.getCallingUid();long at=SystemClock.elapsedRealtimeNanos();
            try{
                if(served>=0)ProjectionConfig.recordReceipt(context,served,pid,at,visibleMain(context,pid,uid));
            }catch(Exception advisoryUnavailable){/* Receipt must never disrupt the actual Home read. */}
        }else cursor.addRow(new Object[]{component});
        return cursor;
    }
    /** If Android restricts process visibility, do not infer or fabricate completion. */
    private boolean visibleMain(Context context,int pid,int uid){
        final long identity=Binder.clearCallingIdentity();
        try{
            ActivityManager manager=context.getSystemService(ActivityManager.class);
            if(manager==null)return false;
            java.util.List<ActivityManager.RunningAppProcessInfo> list=manager.getRunningAppProcesses();
            if(list==null)return false;
            int matches=0;
            for(ActivityManager.RunningAppProcessInfo p:list)
                if(p!=null&&p.pid==pid&&p.uid==uid&&ScopeReloadProtocol.HOME.equals(p.processName)&&
                        p.pkgList!=null&&p.pkgList.length==1&&ScopeReloadProtocol.HOME.equals(p.pkgList[0]))matches++;
            return matches==1;
        }catch(Exception denied){return false;}
        finally{Binder.restoreCallingIdentity(identity);}
    }
    @Override public String getType(Uri uri){return null;}
    @Override public Uri insert(Uri u,ContentValues v){throw new SecurityException("Read only");}
    @Override public int delete(Uri u,String s,String[] a){throw new SecurityException("Read only");}
    @Override public int update(Uri u,ContentValues v,String s,String[] a){throw new SecurityException("Read only");}
}