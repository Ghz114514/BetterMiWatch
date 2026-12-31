package com.ghzzz.bmw.probe;

import android.app.Application;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.os.CancellationSignal;
import android.os.Looper;
import android.os.Process;
import android.util.Log;
import android.view.View;
import com.ghzzz.bmw.m.BuildConfig;
import com.ghzzz.bmw.m.ProjectionConfig;
import com.ghzzz.bmw.m.ProjectionSelections;
import java.util.HashMap;
import com.ghzzz.bmw.m.ScopeReloadProtocol;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

/** Experimental: original AllApps display model only. No adapter replacement or persistent order mutation. */
final class HomeFilter {
    private static final String TAG="BMWHomeProbe";
    private final XposedModule module;
    private final Profile p;
    private final ArrayList<XposedInterface.HookHandle> hooks=new ArrayList<>();
    private final ThreadLocal<Object> ownerCall=new ThreadLocal<>();
    private final ArrayList<Session> sessions=new ArrayList<>();
    private boolean configRead, failed;
    private List<ProjectionSelections.Entry> selected;
    private int blockedNotes;

    static void install(XposedModule module,ClassLoader loader){
        if(!BuildConfig.HOME_EXPERIMENT)return;
        HomeFilter filter=null;
        try{
            filter=new HomeFilter(module,new Profile(loader));
            filter.bind();
            Log.i(TAG,"native_filter capability=bound; default_visible");
        }catch(Throwable unavailable){
            if(filter!=null)filter.remove();
            Log.i(TAG,"native_filter capability=unavailable; original_display");
        }
    }
    private HomeFilter(XposedModule m,Profile p){module=m;this.p=p;}
    private static boolean main(){return Looper.myLooper()==Looper.getMainLooper();}
    private void hook(Method method,XposedInterface.Hooker handler){
        XposedInterface.HookHandle handle=module.hook(method)
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(handler);
        if(handle==null)throw new IllegalStateException("hook");hooks.add(handle);
    }
    private void remove(){for(XposedInterface.HookHandle h:hooks)try{h.unhook();}catch(Throwable ignored){}hooks.clear();}
    private void bind(){
        // Bind every safety boundary before enabling the filter or reading any configuration.
        hook(p.toggle,c->{
            if(blocksField(c.getArg(0),p.layout)){blocked("edit");return null;}
            return c.proceed();
        });
        hook(p.select,c->{
            if(Integer.valueOf(2).equals(c.getArg(1))&&blocksField(c.getThisObject(),p.helper)){
                blocked("drag");return null;
            }
            return c.proceed();
        });
        for(int i=0;i<p.selectItem.length;i++){
            final Field field=p.selectOwner[i];
            hook(p.selectItem[i],c->{
                if(blocksOwner(field.get(c.getThisObject()))){blocked("uninstall_selection");return null;}
                return c.proceed();
            });
        }
        hook(p.uninstall,c->{
            if(p.uninstallMode.getInt(c.getThisObject())==0&&blocksOwner(p.uninstallOwner.get(c.getThisObject()))){
                blocked("uninstall");return null;
            }
            return c.proceed();
        });
        hook(p.refresh,c->{
            Object o=c.getThisObject();
            if(!main()||o==null||o.getClass()!=p.owner||ownerCall.get()!=null)return c.proceed();
            ownerCall.set(o);
            try{return c.proceed();}finally{ownerCall.remove();}
        });
        hook(p.factory,c->{
            Object original=c.proceed(); // OEM full snapshot/persist dispatch, exactly once.
            Object o=ownerCall.get();
            if(o==null||!main()||failed)return original;
            try{
                if(p.ownerFactory.get(o)!=c.getThisObject())return original;
                Context context=(Context)c.getArg(0);
                if(context==null||!ScopeReloadProtocol.HOME.equals(context.getPackageName()))return original;
                return project(o,context,original);
            }catch(Throwable uncertain){
                fail("model_exception");
                return original;
            }
        });
    }
    private void blocked(String reason){
        if(blockedNotes++<8)Log.i(TAG,"native_filter edit_restricted="+reason);
    }
    private synchronized boolean blocksOwner(Object owner){
        if(owner==null)return false;
        for(Session s:sessions)if(s.active&&s.owner.get()==owner)return true;
        return false;
    }
    private synchronized boolean blocksField(Object target,Field field)throws IllegalAccessException{
        if(target==null)return false;
        for(Session s:sessions){
            Object owner=s.owner.get();
            if(s.active&&owner!=null&&field.get(owner)==target)return true;
        }
        return false;
    }
    private static final class Session{
        final WeakReference<Object> owner;
        boolean attempted,active;
        Session(Object o){owner=new WeakReference<>(o);}
    }
    private synchronized Session session(Object o){
        sessions.removeIf(s->s.owner.get()==null);
        for(Session s:sessions)if(s.owner.get()==o)return s;
        if(sessions.size()>=4)return null;
        Session s=new Session(o);sessions.add(s);return s;
    }
    private void fail(String why){
        if(!failed){failed=true;Log.i(TAG,"native_filter fail_open="+why+"; original_display");}
    }
    private boolean trusted(Context ctx)throws Exception{
        PackageManager pm=ctx.getPackageManager();
        int uid=pm.getApplicationInfo(ScopeReloadProtocol.HOME,0).uid;
        return ScopeReloadProtocol.homeAvailable(pm)&&ScopeReloadProtocol.homeMainProcess(ctx.getPackageName(),
            Application.getProcessName(),Process.myUid(),uid,pm.getPackagesForUid(uid));
    }
    private List<ProjectionSelections.Entry> readConfig(Context ctx){
        if(configRead)return selected;
        configRead=true;
        CancellationSignal signal=new CancellationSignal();
        FutureTask<List<ProjectionSelections.Entry>> task=new FutureTask<>(()->{
            if(!trusted(ctx))return null;
            PackageManager pm=ctx.getPackageManager();
            ProviderInfo provider=pm.resolveContentProvider(ProjectionConfig.AUTHORITY,0);
            if(provider==null||provider.applicationInfo==null||!provider.exported||provider.grantUriPermissions||
                !ScopeReloadProtocol.OWNER.equals(provider.packageName)||
                !ProjectionConfig.AUTHORITY.equals(provider.authority)||
                !ScopeReloadProtocol.HOME_RECEIVER_PERMISSION.equals(provider.readPermission)||
                !ScopeReloadProtocol.PERMISSION.equals(provider.writePermission)||
                !ScopeReloadProtocol.rootOwnerTrusted(pm,provider.applicationInfo.uid))return null;
            String[] cols=BuildConfig.HOME_MULTI?new String[]{ProjectionConfig.SET_COLUMN,ProjectionConfig.REVISION_COLUMN}:
                BuildConfig.HOME_RELOAD_UI?new String[]{ProjectionConfig.COLUMN,ProjectionConfig.REVISION_COLUMN}:new String[]{ProjectionConfig.COLUMN};
            try(Cursor cursor=ctx.getContentResolver().query(ProjectionConfig.URI,cols,null,null,null,signal)){
                if(cursor==null||cursor.getColumnCount()!=cols.length||cursor.getCount()!=1||!cursor.moveToFirst())return null;
                if(BuildConfig.HOME_RELOAD_UI&&(cursor.isNull(1)||cursor.getLong(1)<0))return null;
                String value=cursor.getString(0);
                if(BuildConfig.HOME_MULTI){
                    List<ProjectionSelections.Entry> entries=ProjectionSelections.decode(value);
                    return entries; // Trusted provider validated the set; project() revalidates against the live PM before hiding.
                }
                if(value==null||value.length()>512)return null;
                ComponentName component=ComponentName.unflattenFromString(value);
                String signer=ProjectionConfig.identity(pm,component);
                return signer==null?null:List.of(new ProjectionSelections.Entry(component,signer));
            }
        });
        Thread worker=new Thread(task,"BMWHomeConfig");worker.setDaemon(true);worker.start();
        try{selected=task.get(350,TimeUnit.MILLISECONDS);}
        catch(Throwable unavailable){task.cancel(true);try{signal.cancel();}catch(Throwable ignored){}selected=null;}
        Log.i(TAG,selected==null||selected.isEmpty()?"native_filter config=off_or_unavailable":"native_filter configured_count="+selected.size());
        return selected;
    }
    private Collection<?> rows(Object data)throws Exception{
        if(data==null||data.getClass()!=p.data||p.dataKind.getInt(data)!=14)return null;
        Object v=p.dataRows.get(data);
        return v instanceof Collection<?> c?c:null;
    }
    private boolean fresh(Object owner)throws Exception{
        Object adapter=p.adapter.get(owner), layout=p.layout.get(owner), rv=p.recycler.get(owner);
        if(adapter==null||rv==null||layout==null||!p.isSupportedLayout(layout)||
            (adapter.getClass()!=p.gridAdapter&&adapter.getClass()!=p.listAdapter)||
            p.rvAdapter.invoke(rv)!=adapter||p.rvLayout.invoke(rv)!=layout||
            !Boolean.TRUE.equals(p.stable.invoke(adapter))||p.selectedIndex.getInt(owner)>=0||
            ((Float)p.mode.invoke(layout))<0.99f||p.animator.invoke(layout)!=null)return false;
        Object ownerRows=p.ownerRows.get(owner), current=(adapter.getClass()==p.gridAdapter?p.gridRows:p.listRows).get(adapter);
        if(!(current instanceof List<?> list)||!(ownerRows instanceof List<?> ownerList))return false;
        if(!list.isEmpty()&&ownerRows!=current)return false;
        for(Object row:list)if(row==null||row.getClass()!=p.placeholder)return false;
        for(Object row:ownerList)if(row==null||row.getClass()!=p.placeholder)return false;
        return list.size()<=6&&ownerList.size()<=6;
    }
    private Object project(Object owner,Context context,Object original)throws Exception{
        Collection<?> source=rows(original);
        if(source==null){fail("unknown_model");return original;}
        Session session=session(owner);
        if(session==null){fail("owner_limit");return original;}
        if(source.isEmpty())return original;
        boolean placeholders=true;
        for(Object item:source)if(item==null||item.getClass()!=p.placeholder){placeholders=false;break;}
        if(placeholders)return original; // Native loading cells contain no launchable app.
        List<ProjectionSelections.Entry> choices=readConfig(context.getApplicationContext());
        if(choices==null||choices.isEmpty())return original;
        if(!session.active){
            if(session.attempted)return original;
            session.attempted=true;
            if(!fresh(owner)){Log.i(TAG,"native_filter initial_state=visible");return original;}
        }
        if(!ProjectionConfig.verify(context.getPackageManager(),choices)){
            if(session.active)fail("membership_changed");return original;
        }
        HashMap<String,String> targets=new HashMap<>();
        for(var choice:choices)targets.put(choice.component().flattenToString(),choice.component().getPackageName());
        ArrayList<ProjectionPlan.Row> plan=new ArrayList<>(source.size());
        for(Object item:source){
            if(item==null){fail("unknown_row");return original;}
            long id=(Long)p.id.invoke(item);
            if(item.getClass()==p.special){plan.add(new ProjectionPlan.Row(item,null,null,id,true));continue;}
            if(item.getClass()!=p.app){fail("unknown_row");return original;}
            Object raw=p.appData.get(item);
            ComponentName c=raw==null?null:(ComponentName)p.component.invoke(raw);
            if(c==null){fail("missing_component");return original;}
            if(targets.containsKey(c.flattenToString())&&raw.getClass()!=p.activityApp){fail("not_plain_activity");return original;}
            plan.add(new ProjectionPlan.Row(item,c.flattenToString(),c.getPackageName(),id,false));
        }
        ArrayList<Object> projected=ProjectionPlan.filter(plan,targets);
        if(projected==null){if(session.active)fail("model_identity");return original;}
        Object replacement=p.makeData.invoke(null,projected);
        Collection<?> verified=rows(replacement);
        if(verified==null||verified.size()!=projected.size()){fail("copy_rejected");return original;}
        Iterator<?> it=verified.iterator();
        for(Object row:projected)if(!it.hasNext()||row!=it.next()){fail("copy_identity");return original;}
        if(it.hasNext()){fail("copy_length");return original;}
        if(!session.active){
            session.active=true;
            Log.i(TAG,"native_filter active; hidden_count="+choices.size()+"; edit_restricted; canonical_persist_unchanged");
        }
        return replacement;
    }

    private static final class Profile{
        final Class<?> owner,app,special,placeholder,data,activityApp,gridAdapter,listAdapter,grid,gridLabels,list;
        final Field ownerFactory,adapter,ownerRows,gridRows,listRows,layout,recycler,helper,selectedIndex,dataKind,dataRows,appData,
            uninstallOwner,uninstallMode;
        final Field[] selectOwner=new Field[3];
        final Method[] selectItem=new Method[3];
        final Method refresh,factory,makeData,id,component,rvAdapter,rvLayout,stable,mode,animator,toggle,select,uninstall;
        Profile(ClassLoader l)throws Exception{
            owner=c(l,"pa.e0");app=c(l,"pa.b");special=c(l,"pa.c2");placeholder=c(l,"pa.y1");
            data=c(l,"c4.a");activityApp=c(l,"ua.a");gridAdapter=c(l,"pa.v");listAdapter=c(l,"pa.u");
            grid=c(l,"com.xiaomi.miwear.home.launcher.chiplistview.GridLayoutManager");
            gridLabels=c(l,"com.xiaomi.miwear.home.launcher.chiplistview.GridWithLabelLayoutManager");
            list=c(l,"com.xiaomi.miwear.home.launcher.chiplistview.ListLayoutManager");
            Class<?> model=c(l,"com.google.common.collect.t0"),h1=c(l,"pa.h1"),
                rv=c(l,"androidx.recyclerview.widget.RecyclerView"),rvAdapterClass=c(l,"androidx.recyclerview.widget.RecyclerView$Adapter"),
                lm=c(l,"androidx.recyclerview.widget.RecyclerView$LayoutManager"),vh=c(l,"androidx.recyclerview.widget.RecyclerView$ViewHolder"),
                item=c(l,"pa.p1"), raw=c(l,"ua.b"), drag=c(l,"oa.u"), click=c(l,"pa.k");
            if(!owner.getSuperclass().equals(c(l,"pa.h")))throw new IllegalStateException();
            ownerFactory=f(owner.getSuperclass(),"a",c(l,"pa.q1"));
            refresh=m(owner,"n",void.class,model);
            factory=m(c(l,"pa.s1"),"b",data,Context.class,model);
            makeData=m(data,"l",data,ArrayList.class);
            if(!Modifier.isStatic(makeData.getModifiers()))throw new IllegalStateException();
            dataKind=f(data,"n",int.class);dataRows=f(data,"o",Object.class);
            id=m(item,"h",long.class);appData=f(app,"a",raw);component=m(raw,"k",ComponentName.class);
            adapter=f(owner,"t",c(l,"pa.i1"));ownerRows=f(owner,"i",ArrayList.class);
            gridRows=f(c(l,"pa.a1"),"v",ArrayList.class);listRows=f(c(l,"pa.x1"),"v",ArrayList.class);
            layout=f(owner,"u",lm);recycler=f(owner,"y",c(l,"com.xiaomi.miwear.home.launcher.FixedRecyclerView"));
            helper=f(owner,"k",drag);selectedIndex=f(owner,"s",int.class);
            rvAdapter=m(rv,"getAdapter",rvAdapterClass);rvLayout=m(rv,"getLayoutManager",lm);stable=m(rvAdapterClass,"hasStableIds",boolean.class);
            mode=m(h1,"n",float.class);animator=m(h1,"B",android.animation.ValueAnimator.class);
            toggle=m(c(l,"pa.f1"),"c",void.class,h1,vh);
            select=m(drag,"select",void.class,vh,int.class);
            uninstall=m(click,"onClick",void.class,View.class);uninstallMode=f(click,"n",int.class);uninstallOwner=f(click,"o",owner);
            String[] targets={"pa.w","pa.x","pa.y"};
            for(int i=0;i<targets.length;i++){Class<?> target=c(l,targets[i]);selectItem[i]=m(target,"d",void.class,item,View.class,Integer.class);selectOwner[i]=f(target,"n",owner);}
        }
        boolean isSupportedLayout(Object v){Class<?> t=v.getClass();return t==grid||t==gridLabels||t==list;}
        private static Class<?> c(ClassLoader l,String n)throws Exception{return Class.forName(n,false,l);}
        private static Field f(Class<?> c,String n,Class<?> t)throws Exception{
            Field f=c.getDeclaredField(n);if(f.getType()!=t)throw new NoSuchFieldException();f.setAccessible(true);return f;
        }
        private static Method m(Class<?> c,String n,Class<?> r,Class<?>...a)throws Exception{
            Method m=c.getDeclaredMethod(n,a);if(m.getReturnType()!=r)throw new NoSuchMethodException();m.setAccessible(true);return m;
        }
    }
}