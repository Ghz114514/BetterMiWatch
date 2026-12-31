package com.ghzzz.bmw.probe;

import android.animation.Animator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.ComponentName;
import android.content.pm.ApplicationInfo;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;
import android.view.ViewTreeObserver;
import com.ghzzz.bmw.nativeprefs.Bridge;
import com.ghzzz.bmw.nativeprefs.Xiaomi;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Experimental observation only. Never calls a host mutator, changes arguments or returns a new result. */
public final class HomeProbe extends XposedModule {
    private static final String HOME = "com.xiaomi.miwear.home";
    private static final String ACT = HOME + ".launcher.AllAppsLauncherActivity";
    private static final String CERT = "ACD34B850C0F3D743E4E22F564A711AC4EF5DF9464296D490BFDCCE237C4E9FF";
    private static final String TAG = "BMWHomeProbe";
    private final ProbeBudget budget = new ProbeBudget(52);
    private final List<XposedInterface.HookHandle> bindings = new ArrayList<>();
    private boolean eligible, initialBound, initialized, stopped;
    private Model model;
    private WeakReference<Activity> activity = new WeakReference<>(null);
    private long editStart;
    private boolean dragging;
    private Barrier barrier;
    private ClickTrace clickTrace;

    @Override public void onModuleLoaded(ModuleLoadedParam p) {
        try {
            eligible = !p.isSystemServer() && HOME.equals(p.getProcessName()) && getApiVersion() >= 102;
        } catch (Throwable ignored) { eligible = false; }
    }
    @Override public void onPackageReady(PackageReadyParam p) {
        if (!eligible || initialBound || stopped) return;
        try {
            if (!HOME.equals(p.getPackageName()) || !p.isFirstPackage()
                    || !Xiaomi.platform() || !trustedApp(p.getApplicationInfo())) return;
            initialBound = true;
            ClassLoader loader = p.getClassLoader();
            if (loader == null) return;
            model = new Model(loader); // Resolve the entire profile first; no partially supported probe.
            bind(model.resume, null, (chain, token) -> resume((Activity) chain.getThisObject()));
            if (com.ghzzz.bmw.m.BuildConfig.HOME_EXPERIMENT) HomeFilter.install(this, loader);
            if (com.ghzzz.bmw.m.BuildConfig.HOME_CLICK_TRACE) CpcProbe.install(this, loader);
            note("ready", 1, "probe="+(com.ghzzz.bmw.m.BuildConfig.HOME_CLICK_TRACE?"0.1.15-experiment-probe":com.ghzzz.bmw.m.BuildConfig.HOME_EXPERIMENT?"0.1.14-experimental":"0.1.13")+" entry=bound; waiting_trusted_activity");
        } catch (Throwable ignored) { stop("capability_unavailable"); }
    }
    private static boolean trustedApp(ApplicationInfo a) {
        return a != null && a.uid == Process.myUid() && HOME.equals(a.packageName)
                && HOME.equals(a.processName) && a.enabled
                && (a.flags & ApplicationInfo.FLAG_SYSTEM) != 0
                && (a.flags & ApplicationInfo.FLAG_SUSPENDED) == 0;
    }
    private void resume(Activity a) throws Exception {
        if (stopped || !model.host.isInstance(a) || !HOME.equals(a.getPackageName())
                || !onMain()) return;
        if (!initialized) {
            try {
                if (!trustedApp(Bridge.signed(a.getPackageManager(), HOME, CERT).applicationInfo)
                        || !trustedApp(a.getApplicationInfo())) { stop("identity_rejected"); return; }
            } catch (Throwable ignored) { stop("identity_rejected"); return; }
            try {
                bind(model.pause, null, (c,t) -> {
                    if (activity.get() == c.getThisObject()) {
                        clearBarrier(); if(clickTrace!=null)clickTrace.pause(); activity.clear(); dragging = false; editStart = 0;
                    }
                });
                bind(model.rvOnLayout, null, this::afterLayout);
                bind(model.dispatchLayout, null, this::afterDispatch);
                bind(model.gridData, null, this::data);
                bind(model.listData, null, this::data);
                bind(model.scroll, null, (c,t) -> {
                    if (!budget.available("idle",6) || !onMain() || ((Integer)c.getArg(0)) != 0) return;
                    State s = state();
                    if (s != null && s.rv == c.getThisObject()) { snapshot("idle",6,s,null); if(clickTrace!=null)clickTrace.schedule(s); }
                });
                bind(model.toggle, this::editBegin, this::editAccepted);
                bind(model.animEnd, this::animationBefore, this::animationAfter);
                bind(model.autoDrag, (c) -> {
                    if (!budget.available("auto_drag",5)) return null;
                    State s = state();
                    if (s != null && model.dragOwner.get(c.getThisObject()) == s.owner)
                        snapshot("auto_drag",5,s,c.getArg(0));
                    return null;
                }, null);
                bind(model.select, null, this::dragState);
                if(com.ghzzz.bmw.m.BuildConfig.HOME_CLICK_TRACE)try{
                    clickTrace=new ClickTrace(a.getClassLoader());
                    clickTrace.install();
                }catch(Throwable unavailable){
                    clickTrace=null;Log.i(TAG,"identity_trace capability=unavailable");
                }
                initialized = true;
                note("trusted",1,"identity=verified; "+(com.ghzzz.bmw.m.BuildConfig.HOME_EXPERIMENT?"optional_native_filter":"no_display_changes"));
                if (HomeReloadReceiver.install(a)) note("home_restart_ready",1,"authenticated_self_exit_ready"); else note("home_restart_unavailable",1,"manual_restart_required");
            } catch (Throwable ignored) { stop("bind_unavailable"); return; }
        }
        activity = new WeakReference<>(a);
        if (budget.available("resume",6)) snapshot("resume",6,state(),null);
        if(clickTrace!=null)clickTrace.schedule(state());
    }
    private void data(XposedInterface.Chain c, Object t) throws Exception {
        if (!budget.available("data",6) || !onMain()) return;
        State s = state();
        if (s != null && s.adapter == c.getThisObject()) { snapshot("data",6,s,null); if(clickTrace!=null)clickTrace.schedule(s); }
    }
    private Object editBegin(XposedInterface.Chain c) throws Exception {
        if (!budget.available("edit_before",6)) return null;
        State s = state();
        if (s == null || s.layout != c.getArg(0)) return null;
        editStart = SystemClock.uptimeMillis();
        snapshot("edit_before",6,s,c.getArg(1));
        return s.layout;
    }
    private void editAccepted(XposedInterface.Chain c, Object t) throws Exception {
        if (t == null || !budget.available("edit_after",6)) return;
        State s = state();
        if (s != null && s.layout == t)
            note("edit_after",6,"animating=" + (model.animator.invoke(s.layout)!=null)
                    + " elapsed_ms=" + (SystemClock.uptimeMillis()-editStart));
    }
    private Object animationBefore(XposedInterface.Chain c) throws Exception {
        if (!budget.available("anim_before",6)) return null;
        State s = state();
        if (s == null || model.animLayout.get(c.getThisObject()) != s.layout) return null;
        snapshot("anim_before",6,s,model.animHolder.get(c.getThisObject()));
        return s.layout;
    }
    private void animationAfter(XposedInterface.Chain c, Object t) throws Exception {
        if (t == null || !budget.available("anim_after",6)) return;
        State s = state();
        if (s != null && s.layout == t) {
            snapshot("anim_after",6,s,model.animHolder.get(c.getThisObject()));
            note("elapsed",6,"edit_to_end_ms=" + (editStart==0 ? -1 : SystemClock.uptimeMillis()-editStart));
            armBarrier(s, (Float) model.mode.invoke(s.layout)>=0.5f ? "edit_exit" : "edit_enter", false);
        }
    }
    private void dragState(XposedInterface.Chain c, Object t) throws Exception {
        if (!budget.available("drag",6) || !onMain()) return;
        int mode = (Integer)c.getArg(1);
        if (mode != 2 && !(dragging && mode == 0)) return;
        State s = state();
        if (s == null || model.dragHelper.get(s.owner) != c.getThisObject()) return;
        if (mode==2 && !dragging) { dragging=true; snapshot("drag",6,s,c.getArg(0)); }
        else if (mode==0 && dragging) {
            dragging=false; snapshot("drag",6,s,null);
            armBarrier(s,"drag_release",true);
        }
    }

    // Observe one naturally occurring layout and pre-draw after an editing transition.
    // No layout requests, frame scheduling, delay, polling, or change of the drawing decision.
    private final class Barrier implements ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {
        final WeakReference<View> rv;
        final WeakReference<Object> layout;
        final String reason;
        final long start=SystemClock.uptimeMillis();
        final ProbeBudget.Once layoutOnce=new ProbeBudget.Once(), dispatchOnce=new ProbeBudget.Once(), drawOnce=new ProbeBudget.Once();
        boolean drawSeen, anyLayoutSeen;
        WeakReference<ViewTreeObserver> observer=new WeakReference<>(null);
        boolean listening;
        Barrier(State s,String reason){ rv=new WeakReference<>((View)s.rv); layout=new WeakReference<>(s.layout); this.reason=reason; }
        void attach(){
            View v=rv.get();
            if(listening || drawSeen || v==null || !v.isAttachedToWindow()) return;
            ViewTreeObserver o=v.getViewTreeObserver();
            if(!o.isAlive()) return;
            observer=new WeakReference<>(o);
            listening=true;
            v.addOnAttachStateChangeListener(this);
            o.addOnPreDrawListener(this);
        }
        void detach(){
            View v=rv.get(); ViewTreeObserver o=observer.get();
            if(o!=null && o.isAlive()) o.removeOnPreDrawListener(this);
            if(v!=null){
                ViewTreeObserver current=v.getViewTreeObserver();
                if(current!=o && current.isAlive()) current.removeOnPreDrawListener(this);
                v.removeOnAttachStateChangeListener(this);
            }
            observer.clear(); listening=false;
        }
        @Override public boolean onPreDraw(){
            if(!drawOnce.claim()) { try{detach();}catch(Throwable ignored){} return true; }
            boolean settled=false;
            drawSeen=true;
            try {
                State s=state();
                if(barrier==this && s!=null && s.rv==rv.get() && s.layout==layout.get()) {
                    snapshot("pre_draw",6,s,null," barrier="+reason+" since_event_ms="+(SystemClock.uptimeMillis()-start));
                    settled=!(Boolean)model.pending.invoke(s.rv) && !(Boolean)model.computing.invoke(s.rv);
                } else settled=true;
            } catch(Throwable ignored){ settled=true; note("observation_error",2,"stage=pre_draw"); }
            finally {
                if(barrier==this && (settled || anyLayoutSeen)) clearBarrier();
                else try{detach();}catch(Throwable ignored){}
            }
            return true;
        }
        @Override public void onViewAttachedToWindow(View v){}
        @Override public void onViewDetachedFromWindow(View v){
            if(barrier==this) clearBarrier(); else try{detach();}catch(Throwable ignored){}
        }
    }
    private void clearBarrier(){
        Barrier old=barrier; barrier=null;
        if(old!=null) try{old.detach();}catch(Throwable ignored){}
    }
    private void armBarrier(State s,String reason,boolean release) throws Exception {
        clearBarrier();
        if(!budget.available("pre_draw",6) || !(s.rv instanceof View v) || !v.isAttachedToWindow()) return;
        Barrier b=new Barrier(s,reason); barrier=b;
        // Register now: pending layout may complete through dispatchLayout without onLayout.
        // This does not request a frame. If the next draw is still pending, retain only a weak,
        // one-use layout observation until the next natural dispatch or the next session.
        b.attach();
    }
    private void afterLayout(XposedInterface.Chain c,Object token) throws Exception {
        Barrier b=barrier;
        if(b==null || c.getThisObject()!=b.rv.get() || !onMain()) return;
        State s=state();
        if(s==null || s.layout!=b.layout.get() || s.rv!=c.getThisObject()) { clearBarrier(); return; }
        if(b.layoutOnce.claim()) {
            b.anyLayoutSeen=true;
            snapshot("layout_done",6,s,null," barrier="+b.reason+" since_event_ms="+(SystemClock.uptimeMillis()-b.start));
            if(b.drawSeen) clearBarrier(); else b.attach();
        }
    }
    private void afterDispatch(XposedInterface.Chain c,Object token) throws Exception {
        Barrier b=barrier;
        if(b==null || c.getThisObject()!=b.rv.get() || !onMain()) return;
        State s=state();
        if(s==null || s.layout!=b.layout.get() || s.rv!=c.getThisObject()) { clearBarrier(); return; }
        if(b.dispatchOnce.claim()) {
            b.anyLayoutSeen=true;
            snapshot("dispatch_done",6,s,null," barrier="+b.reason+" since_event_ms="+(SystemClock.uptimeMillis()-b.start));
            if(b.drawSeen) clearBarrier(); else b.attach();
        }
    }

    // All per-frame rendering methods remain unhooked. Observations are bounded, synchronous and private.
    private State state() throws Exception {
        Activity a = activity.get();
        if (stopped || !onMain() || a == null || a.isFinishing() || a.isDestroyed()) return null;
        Object factory = model.factory.invoke(a);
        if (factory == null) return null;
        Object owner = model.owner.get(factory);
        if (owner == null || owner.getClass() != model.ownerClass) return null;
        Object adapter = model.adapter.get(owner), rv = model.recycler.get(owner), layout = model.layout.get(owner);
        if (adapter == null || rv == null || layout == null
                || model.rvAdapter.invoke(rv) != adapter || model.rvLayout.invoke(rv) != layout) return null;
        String type;
        Field canonical;
        if (adapter.getClass() == model.gridAdapter && layout.getClass() == model.grid) {
            type="grid"; canonical=model.gridList;
        } else if (adapter.getClass() == model.gridAdapter && layout.getClass() == model.gridLabels) {
            type="grid_labels"; canonical=model.gridList;
        } else if (adapter.getClass() == model.listAdapter && layout.getClass() == model.list) {
            type="list"; canonical=model.listList;
        } else return null;
        Object raw=canonical.get(adapter);
        if (!(raw instanceof ArrayList<?> rows) || rows.size()>256) return null;
        return new State(owner,adapter,rv,layout,rows,type);
    }
    private void snapshot(String stage,int max,State s,Object selected) throws Exception { snapshot(stage,max,s,selected,""); }
    private void snapshot(String stage,int max,State s,Object selected,String detail) throws Exception {
        if (!budget.available(stage,max)) return;
        if (s==null) { note(stage,max,"state=unavailable"); return; }
        Set<Long> ids=new HashSet<>();
        Set<ComponentName> names=new HashSet<>(); // Never output component, id, label, object, or hash.
        int duplicateId=0, duplicateComponent=0, app=0, unknown=0;
        for (Object item : s.rows) {
            if (item==null || !model.item.isInstance(item)) { unknown++; continue; }
            if (!ids.add((Long)model.stableId.invoke(item))) duplicateId++;
            if (item.getClass()==model.appItem) {
                app++;
                Object raw=model.appData.get(item);
                if (raw==null) { unknown++; continue; }
                Object name=model.component.invoke(raw);
                if (!(name instanceof ComponentName comp)) { unknown++; continue; }
                if (!names.add(comp)) duplicateComponent++;
            }
        }
        int checked=0, mismatches=0, unavailable=0;
        int childCount=(Integer)model.childCount.invoke(s.layout);
        for(int i=0;i<Math.min(childCount,12);i++) {
            Object child=model.childAt.invoke(s.layout,i);
            Object holder=model.childHolder.invoke(s.rv,child);
            if (holder==null || !model.appHolder.isInstance(holder)) continue;
            int match=holderMatches(s,holder); checked++;
            if(match<0) unavailable++; else if(match==0) mismatches++;
        }
        float p=(Float)model.mode.invoke(s.layout);
        String mode=p>=0.5f ? "normal" : "edit";
        int selectedResult=selected==null ? -2 : holderMatches(s,selected);
        note(stage,max,"layout="+s.type+" mode="+mode+" animator="+(model.animator.invoke(s.layout)!=null)
                +" computing="+model.computing.invoke(s.rv)+" pending="+model.pending.invoke(s.rv)
                +" rv_animating="+model.rvAnimating.invoke(s.rv)+" dragging="+dragging
                +" canonical_link="+(model.ownerList.get(s.owner)==s.rows)
                +" stable="+model.hasStable.invoke(s.adapter)+" total="+s.rows.size()+" apps="+app
                +" duplicate_id="+duplicateId+" duplicate_component="+duplicateComponent+" unknown="+unknown
                +" layout_children="+childCount+" checked="+checked+" mismatch="+mismatches+" unavailable="+unavailable
                +" selected_check="+selectedResult+detail);
    }
    private int holderMatches(State s,Object holder) throws Exception {
        if (!model.appHolder.isInstance(holder)) return -1;
        int pos=(Integer)model.position.invoke(holder);
        if(pos<0 || pos>=s.rows.size()) return -1;
        Object record=model.holderItem.get(holder);
        if(record==null || !model.item.isInstance(record)) return -1;
        long id=(Long)model.holderId.invoke(holder), itemId=(Long)model.stableId.invoke(record);
        return ProbeBudget.matches(s.rows,pos,record,id,itemId)?1:0;
    }
    private static boolean onMain(){return Looper.myLooper()==Looper.getMainLooper();}
    private void note(String event,int max,String message) {
        if (budget.take(event,max)) Log.i(TAG,"event="+event+" uptime_ms="+SystemClock.uptimeMillis()+" "+message);
    }
    private void stop(String reason) {
        stopped=true; clearBarrier(); if(clickTrace!=null)clickTrace.pause(); activity.clear();
        for (XposedInterface.HookHandle h: bindings) try { h.unhook(); } catch(Throwable ignored) {}
        bindings.clear();
        note("stopped",1,"reason="+reason);
    }

    private interface Before { Object get(XposedInterface.Chain c) throws Throwable; }
    private interface After { void get(XposedInterface.Chain c,Object token) throws Throwable; }
    private void bind(Method m,Before before,After after) {
        XposedInterface.HookHandle h=hook(m).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    Object token=null;
                    if (!stopped && before!=null) try { token=before.get(chain); }
                    catch(Throwable ignored){note("observation_error",2,"stage=before");}
                    Object result=chain.proceed(); // Exactly once. Original exceptions propagate, unchanged.
                    if (!stopped && after!=null) try { after.get(chain,token); }
                    catch(Throwable ignored){note("observation_error",2,"stage=after");}
                    return result;
                });
        if(h==null) throw new IllegalStateException();
        bindings.add(h);
    }
    /** Test only: one observed touch, one fixed ordinary application, never changes the chain. */
    private final class ClickTrace {
        private final ComponentName target=new ComponentName("com.game2048","com.game2048.MainActivity");
        private final Method touch,dispatchTouch,callback,launchCallback,launchA,launchB,findHolder,scrollState,overscrollIdle;
        private final Field callbackKind,callbackHolder,holderIcon,rawClickApp;
        private boolean enabled,attempted;
        private int locChecks,readyLogs;
        private Ready armed;
        private Attempt attempt;
        private View postedOn;
        private final Runnable locate=this::locateQuietly;

        ClickTrace(ClassLoader l)throws Exception{
            Class<?> rv=Model.c(l,"androidx.recyclerview.widget.RecyclerView"),fixed=Model.c(l,HOME+".launcher.FixedRecyclerView"),
                vh=Model.c(l,"androidx.recyclerview.widget.RecyclerView$ViewHolder"),raw=Model.c(l,"ua.b"),
                tap=Model.c(l,"pa.t0"),cb=Model.c(l,"pa.v0"),qa=Model.c(l,"qa.a"),sa=Model.c(l,"sa.w");
            touch=Model.m(tap,"onTouch",boolean.class,View.class,android.view.MotionEvent.class);
            dispatchTouch=Model.m(fixed,"dispatchTouchEvent",boolean.class,android.view.MotionEvent.class);
            callback=Model.m(cb,"e",Object.class,Object.class,Object.class);
            callbackKind=Model.f(cb,"n",int.class);callbackHolder=Model.f(cb,"o",Object.class);
            holderIcon=Model.f(model.appHolder,"i",Model.c(l,HOME+".launcher.LauncherImageView"));
            launchCallback=Model.m(qa,"a",void.class,View.class);rawClickApp=Model.f(qa,"o",Object.class);
            launchA=Model.m(sa,"a",void.class,raw,View.class,int.class);
            launchB=Model.m(sa,"b",void.class,raw,View.class,int.class);
            findHolder=Model.m(rv,"findContainingViewHolder",vh,View.class);
            scrollState=Model.m(rv,"getScrollState",int.class);
            overscrollIdle=Model.m(fixed,"i",boolean.class);
        }
        void install(){
            bind(dispatchTouch,c->{
                if(!enabled||attempted||!onMain())return null;
                State s=state();if(s==null||s.rv!=c.getThisObject())return null;
                android.view.MotionEvent e=(android.view.MotionEvent)c.getArg(0);
                int action=e.getActionMasked();
                if(action==android.view.MotionEvent.ACTION_DOWN)cancelScheduled();
                return action;
            },(c,t)->{
                if(t instanceof Integer n&&(n==android.view.MotionEvent.ACTION_UP||n==android.view.MotionEvent.ACTION_CANCEL))
                    schedule(state());
            });
            bind(touch,c->{observeDown(c);return null;},null);
            bind(callback,c->{observeCallback(c);return null;},null);
            bind(launchCallback,c->{
                if(validAttempt()&&c.getArg(0)==attempt.icon){
                    Object raw=rawClickApp.get(c.getThisObject());
                    logRaw("qa_capture",raw);
                }
                return null;
            },null);
            bind(launchA,c->{
                if(validAttempt()&&c.getArg(1)==attempt.icon)logRaw("sa_dispatch",c.getArg(0));
                return null;
            },null);
            bind(launchB,c->{
                if(validAttempt()&&c.getArg(1)==attempt.icon)logRaw("sa_main_launcher_component",c.getArg(0));
                return null;
            },null);
            enabled=true;Log.i(TAG,"identity_trace capability=bound target=2048");
        }
        private void log(String message){Log.i(TAG,"identity_trace "+message);}
        private void cancelScheduled(){
            if(postedOn!=null)postedOn.removeCallbacks(locate);postedOn=null;
        }
        void pause(){cancelScheduled();armed=null;attempt=null;}
        void schedule(State s){
            if(!enabled||attempted||locChecks>=16||readyLogs>=5||s==null||!(s.rv instanceof View v))return;
            cancelScheduled();
            if(!v.isAttachedToWindow())return;
            postedOn=v;v.postDelayed(locate,700); // one event-derived observation; no retry or polling
        }
        private void locateQuietly(){
            postedOn=null;if(!enabled||attempted||locChecks++>=16)return;
            try{locate(state());}catch(Throwable ignored){armed=null;}
        }
        private boolean stable(State s)throws Exception{
            if(s==null||!(s.rv instanceof View v)||!v.isShown()||!v.hasWindowFocus()||
                model.ownerList.get(s.owner)!=s.rows||dragging||!Boolean.TRUE.equals(model.hasStable.invoke(s.adapter)))return false;
            return !(Boolean)model.computing.invoke(s.rv)&&!(Boolean)model.pending.invoke(s.rv)&&
                !(Boolean)model.rvAnimating.invoke(s.rv)&&model.animator.invoke(s.layout)==null&&
                ((Float)model.mode.invoke(s.layout))>=0.99f&&((Integer)scrollState.invoke(s.rv))==0&&
                Boolean.TRUE.equals(overscrollIdle.invoke(s.rv));
        }
        private ComponentName component(Object item)throws Exception{
            if(item==null||item.getClass()!=model.appItem)return null;
            Object raw=model.appData.get(item);return raw==null?null:(ComponentName)model.component.invoke(raw);
        }
        private Obs observation(State s,Object holder)throws Exception{
            if(s==null||holder==null||!model.appHolder.isInstance(holder))return null;
            Object item=model.holderItem.get(holder);int pos=(Integer)model.position.invoke(holder);
            if(item==null||item.getClass()!=model.appItem||pos<0||pos>=s.rows.size())return null;
            Object row=s.rows.get(pos);if(row==null||row.getClass()!=model.appItem)return null;
            ComponentName bound=component(item),canonical=component(row);
            long nativeId=(Long)model.holderId.invoke(holder),itemId=(Long)model.stableId.invoke(item),
                rowId=(Long)model.stableId.invoke(row);
            return new Obs(holder,item,model.appData.get(item),(View)holderIcon.get(holder),pos,bound,canonical,
                item==row,nativeId==itemId&&itemId==rowId);
        }
        private void locate(State s)throws Exception{
            if(!stable(s)){armed=null;return;}
            View rv=(View)s.rv;int count=(Integer)model.childCount.invoke(s.layout);
            if(count<1||count>256){armed=null;return;}
            Ready found=null;
            for(int i=0;i<count;i++){
                View child=(View)model.childAt.invoke(s.layout,i);
                if(child==null)continue;
                Object holder=model.childHolder.invoke(s.rv,child);
                if(holder==null||!model.appHolder.isInstance(holder))continue;
                Obs o=observation(s,holder);
                if(o==null||!target.equals(o.bound)||!target.equals(o.canonical)||!o.idMatch||o.icon==null)continue;
                android.graphics.Rect r=new android.graphics.Rect();
                if(!o.icon.isShown()||o.icon.getAlpha()<0.8f||!o.icon.getGlobalVisibleRect(r)||r.width()<44||r.height()<44)continue;
                int[] root=new int[2];rv.getRootView().getLocationOnScreen(root);r.offset(root[0],root[1]);
                int[] location=new int[2];rv.getLocationOnScreen(location);
                int x=r.centerX(),y=r.centerY(),cx=location[0]+rv.getWidth()/2,cy=location[1]+rv.getHeight()/2;
                double limit=Math.min(rv.getWidth(),rv.getHeight())*.40;
                if(Math.hypot(x-cx,y-cy)>limit)continue;
                if(found!=null){armed=null;log("locator=ambiguous");return;}
                found=new Ready(s.rv,s.layout,o.holder,x,y,SystemClock.uptimeMillis(),o.pos,o.referenceMatch);
            }
            if(found==null){armed=null;return;}
            boolean same=armed!=null&&armed.holder==found.holder&&armed.x==found.x&&armed.y==found.y;
            armed=found;
            if(!same&&readyLogs++<5)log("ready target=2048 x="+found.x+" y="+found.y+" pos="+found.pos+
                " stationary=true row_component_match=true native_id_match=true reference_match="+found.referenceMatch);
        }
        private void observeDown(XposedInterface.Chain c)throws Exception{
            if(!enabled||attempted||armed==null||!onMain())return;
            android.view.MotionEvent e=(android.view.MotionEvent)c.getArg(1);
            if(e.getActionMasked()!=android.view.MotionEvent.ACTION_DOWN)return;
            Ready r=armed;armed=null;
            if(Math.abs(e.getRawX()-r.x)>15||Math.abs(e.getRawY()-r.y)>15)return;
            State s=state();
            if(s==null||s.rv!=r.rv||s.layout!=r.layout||!stable(s)){log("touch_ready_invalidated");return;}
            attempted=true;cancelScheduled();
            View touched=(View)c.getArg(0);
            Object holder=findHolder.invoke(s.rv,touched);
            Obs o=observation(s,holder);
            if(o==null){log("down observation=unavailable");return;}
            attempt=new Attempt(s.rv,o.holder,o.icon,o.raw,o.bound,SystemClock.uptimeMillis());
            log("down target=2048 locator_holder_match="+(o.holder==r.holder)+" bound_expected="+target.equals(o.bound)+
                " row_expected="+target.equals(o.canonical)+" bound_row_component_match="+java.util.Objects.equals(o.bound,o.canonical)+
                " reference_match="+o.referenceMatch+" native_id_match="+o.idMatch+" pos="+o.pos+
                " after_ready_ms="+(SystemClock.uptimeMillis()-r.when));
        }
        private boolean validAttempt(){return enabled&&attempt!=null&&onMain()&&SystemClock.uptimeMillis()-attempt.when<1800;}
        private void observeCallback(XposedInterface.Chain c)throws Exception{
            if(!validAttempt()||callbackKind.getInt(c.getThisObject())!=0)return;
            Object holder=callbackHolder.get(c.getThisObject());State s=state();
            if(s==null||s.rv!=attempt.rv)return;
            Obs o=observation(s,holder);
            if(o!=null)log("click_callback same_holder="+(holder==attempt.holder)+" bound_expected="+target.equals(o.bound)+
                " bound_down_match="+java.util.Objects.equals(o.bound,attempt.bound)+" row_expected="+target.equals(o.canonical)+
                " reference_match="+o.referenceMatch+" native_id_match="+o.idMatch+
                " after_down_ms="+(SystemClock.uptimeMillis()-attempt.when));
        }
        private void logRaw(String stage,Object raw)throws Exception{
            if(raw==null||!model.appData.getType().isInstance(raw)){log(stage+" raw=unavailable");return;}
            ComponentName c=(ComponentName)model.component.invoke(raw);
            log(stage+" target_expected="+target.equals(c)+" down_component_match="+java.util.Objects.equals(c,attempt.bound)+
                " raw_reference_match="+(raw==attempt.raw)+" after_down_ms="+(SystemClock.uptimeMillis()-attempt.when));
        }
        private record Obs(Object holder,Object item,Object raw,View icon,int pos,ComponentName bound,ComponentName canonical,
            boolean referenceMatch,boolean idMatch){}
        private record Ready(Object rv,Object layout,Object holder,int x,int y,long when,int pos,boolean referenceMatch){}
        private record Attempt(Object rv,Object holder,View icon,Object raw,ComponentName bound,long when){}
    }
    private record State(Object owner,Object adapter,Object rv,Object layout,ArrayList<?> rows,String type) {}
    private static final class Model {
        final Class<?> host,ownerClass,gridAdapter,listAdapter,grid,gridLabels,list,item,appItem,appHolder;
        final Method resume,pause,rvOnLayout,dispatchLayout,gridData,listData,scroll,toggle,animEnd,autoDrag,select,factory,rvAdapter,rvLayout,
                childCount,childAt,childHolder,computing,pending,rvAnimating,hasStable,mode,animator,stableId,component,position,holderId;
        final Field owner,adapter,recycler,layout,ownerList,gridList,listList,appData,holderItem,animLayout,animHolder,dragOwner,dragHelper;
        Model(ClassLoader l) throws Exception {
            host=c(l,ACT); ownerClass=c(l,"pa.e0"); gridAdapter=c(l,"pa.v"); listAdapter=c(l,"pa.u");
            grid=c(l,HOME+".launcher.chiplistview.GridLayoutManager");
            gridLabels=c(l,HOME+".launcher.chiplistview.GridWithLabelLayoutManager");
            list=c(l,HOME+".launcher.chiplistview.ListLayoutManager"); item=c(l,"pa.p1"); appItem=c(l,"pa.b"); appHolder=c(l,"pa.z0");
            Class<?> rv=c(l,"androidx.recyclerview.widget.RecyclerView"), a=c(l,"androidx.recyclerview.widget.RecyclerView$Adapter"),
                    vh=c(l,"androidx.recyclerview.widget.RecyclerView$ViewHolder"), lm=c(l,"androidx.recyclerview.widget.RecyclerView$LayoutManager");
            Class<?> gridBase=c(l,"pa.a1"), listBase=c(l,"pa.x1"), bridge=c(l,"oa.j0"), h=c(l,"pa.h1"), end=c(l,"pa.d1"),
                    helper=c(l,"oa.u"), q=c(l,"pa.q"), raw=c(l,"ua.b"), data=c(l,"c4.a");
            resume=m(host,"onResume",void.class); pause=m(host,"onPause",void.class); factory=m(host,"Z",bridge);
            gridData=m(gridBase,"D",void.class,data); listData=m(listBase,"D",void.class,data);
            scroll=m(rv,"dispatchOnScrollStateChanged",void.class,int.class);
            rvOnLayout=m(rv,"onLayout",void.class,boolean.class,int.class,int.class,int.class,int.class);
            dispatchLayout=m(rv,"dispatchLayout",void.class);
            toggle=m(c(l,"pa.f1"),"c",void.class,h,vh); animEnd=m(end,"onAnimationEnd",void.class,Animator.class);
            autoDrag=m(q,"invoke",Object.class,Object.class); select=m(helper,"select",void.class,vh,int.class);
            rvAdapter=m(rv,"getAdapter",a); rvLayout=m(rv,"getLayoutManager",lm);
            childCount=m(lm,"getChildCount",int.class); childAt=m(lm,"getChildAt",View.class,int.class);
            childHolder=m(rv,"getChildViewHolder",vh,View.class); computing=m(rv,"isComputingLayout",boolean.class);
            pending=m(rv,"hasPendingAdapterUpdates",boolean.class); rvAnimating=m(rv,"isAnimating",boolean.class);
            hasStable=m(a,"hasStableIds",boolean.class); mode=m(h,"n",float.class); animator=m(h,"B",ValueAnimator.class);
            stableId=m(item,"h",long.class); component=m(raw,"k",ComponentName.class);
            position=m(vh,"getAbsoluteAdapterPosition",int.class); holderId=m(vh,"getItemId",long.class);
            owner=f(bridge,"b",c(l,"qa.o")); adapter=f(ownerClass,"t",c(l,"pa.i1"));
            recycler=f(ownerClass,"y",c(l,HOME+".launcher.FixedRecyclerView")); layout=f(ownerClass,"u",lm);
            ownerList=f(ownerClass,"i",ArrayList.class); gridList=f(gridBase,"v",ArrayList.class); listList=f(listBase,"v",ArrayList.class);
            appData=f(appItem,"a",raw); holderItem=f(appHolder,"m",item);
            animLayout=f(end,"a",h); animHolder=f(end,"f",vh); dragOwner=f(q,"o",ownerClass); dragHelper=f(ownerClass,"k",helper);
            if(!gridBase.isAssignableFrom(gridAdapter)||!listBase.isAssignableFrom(listAdapter)||!vh.isAssignableFrom(appHolder)
                    ||!Activity.class.isAssignableFrom(host)||!Modifier.isStatic(toggle.getModifiers())) throw new IllegalStateException();
        }
        private static Class<?> c(ClassLoader l,String name) throws Exception {
            return Class.forName(name,false,l);
        }
        private static Method m(Class<?> c,String n,Class<?> r,Class<?>...p) throws Exception {
            Method m=c.getDeclaredMethod(n,p);
            if(m.getReturnType()!=r) throw new NoSuchMethodException();
            m.setAccessible(true); return m;
        }
        private static Field f(Class<?> c,String n,Class<?> t) throws Exception {
            Field f=c.getDeclaredField(n);
            if(f.getType()!=t) throw new NoSuchFieldException();
            f.setAccessible(true); return f;
        }
    }
    private static final class ViewGroupMethods {
        static Method childCount() throws Exception {return android.view.ViewGroup.class.getMethod("getChildCount");}
        static Method childAt() throws Exception {return android.view.ViewGroup.class.getMethod("getChildAt",int.class);}
    }
}