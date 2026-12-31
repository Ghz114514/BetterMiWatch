package com.ghzzz.bmw.probe;
import android.app.Application;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Process;
import android.util.Log;
import com.ghzzz.bmw.m.ScopeReloadProtocol;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicInteger;

/** Observation only, confined to Home's known order channel and its mature native input. */
final class CpcProbe {
    private static final String TAG="BMWHomeProbe", PATH="/miwear/home", TEST="com.samsung.android.wear.calculator";
    private final XposedModule module;
    private final Method factory,send,order,layoutRequest,launcherClick,layoutChange,qssRequest,qssUpdate,receive;
    private final Class<?> record;
    private final Field pkg,title,flag,hidden;
    private final ArrayList<XposedInterface.HookHandle> hooks=new ArrayList<>();
    private final AtomicInteger samples=new AtomicInteger(),sends=new AtomicInteger();
    private final ThreadLocal<Sample> current=new ThreadLocal<>();
    private final ThreadLocal<String> category=new ThreadLocal<>();
    private final java.util.HashMap<String,Integer> categoryCounts=new java.util.HashMap<>();
    private volatile boolean checked,verified,enabled;

    static void install(XposedModule module,ClassLoader loader){
        CpcProbe probe=null;
        try{
            probe=new CpcProbe(module,loader);probe.bind();probe.enabled=true;
            Log.i(TAG,"cpc_probe capability=bound; fixed_home_channel");
        }catch(Throwable no){
            if(probe!=null)for(XposedInterface.HookHandle h:probe.hooks)try{h.unhook();}catch(Throwable ignored){}
            Log.i(TAG,"cpc_probe capability=unavailable");
        }
    }
    private CpcProbe(XposedModule module,ClassLoader l)throws Exception{
        this.module=module;
        record=Class.forName("pa.n1",false,l);
        pkg=field(record,"a",String.class);title=field(record,"b",String.class);
        flag=field(record,"c",boolean.class);hidden=field(record,"d",boolean.class);
        Class<?> s1=Class.forName("pa.s1",false,l),nativeData=Class.forName("com.google.common.collect.t0",false,l);
        factory=method(s1,"b",Class.forName("c4.a",false,l),Context.class,nativeData);
        order=method(Class.forName("pa.o1",false,l),"f",void.class,ArrayList.class);
        Class<?> client=Class.forName("oe.i",false,l);
        send=method(client,"c",void.class,String.class,byte[].class,Class.forName("oe.g",false,l));
        receive=method(client,"b",void.class,String.class,byte[].class);
        Method request,click,change;
        try{
            Class<?> layout=Class.forName("g2.a",false,l);
            request=method(layout,"O",void.class);
            click=method(layout,"P",void.class,android.util.Pair.class,int.class,float.class);
            change=method(layout,"Q",void.class,int.class);
        }catch(ReflectiveOperationException missing){
            Class<?> layout=Class.forName("com.google.gson.internal.bind.d",false,l);
            request=method(layout,"s",void.class);
            click=method(layout,"t",void.class,android.util.Pair.class,int.class,float.class);
            change=method(layout,"u",void.class,int.class);
        }
        layoutRequest=request;launcherClick=click;layoutChange=change;
        Class<?> control=Class.forName("gc.b",false,l);
        qssRequest=method(control,"D",void.class);
        qssUpdate=method(control,"onControlCenterSendEvent",void.class,Class.forName("ma.q",false,l));
    }
    private static Field field(Class<?> c,String n,Class<?> t)throws Exception{
        Field f=c.getDeclaredField(n);if(f.getType()!=t)throw new NoSuchFieldException();f.setAccessible(true);return f;
    }
    private static Method method(Class<?> c,String n,Class<?> r,Class<?>...a)throws Exception{
        Method m=c.getDeclaredMethod(n,a);if(m.getReturnType()!=r)throw new NoSuchMethodException();m.setAccessible(true);return m;
    }
    private void hook(Method m,XposedInterface.Hooker cb){
        XposedInterface.HookHandle h=module.hook(m).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(cb);
        if(h==null)throw new IllegalStateException();hooks.add(h);
    }
    private void bind(){
        // PM identity verified exactly once BEFORE native full snapshot is sent to its background executor.
        hook(factory,c->{
            if(enabled&&!checked){
                synchronized(this){
                    if(!checked){
                        checked=true;
                        try{
                            Context ctx=(Context)c.getArg(0);PackageManager pm=ctx.getPackageManager();
                            int uid=pm.getApplicationInfo(ScopeReloadProtocol.HOME,0).uid;
                            verified=ScopeReloadProtocol.homeAvailable(pm)&&ScopeReloadProtocol.homeMainProcess(ctx.getPackageName(),
                                Application.getProcessName(),Process.myUid(),uid,pm.getPackagesForUid(uid));
                        }catch(Throwable denied){verified=false;}
                        Log.i(TAG,"cpc_probe identity="+verified);
                    }
                }
            }
            return c.proceed();
        });
        hook(order,c->{
            if(!enabled||!verified||samples.get()>=6||current.get()!=null)return c.proceed();
            Sample sample=null;
            try{
                int n=samples.incrementAndGet();
                if(n<=6)sample=summarize(c.getArg(0),n);
                if(sample!=null){
                    current.set(sample);
                    Log.i(TAG,"cpc_probe order_sample="+sample.seq+" count="+sample.count+" order_digest="+sample.digest+
                        " calculator_count="+sample.testCount+" calculator_hidden="+sample.testHidden);
                }
            }catch(Throwable ignored){}
            boolean complete=false;
            try{
                Object result=c.proceed();complete=true;return result;
            }finally{
                if(sample!=null){
                    current.remove();
                    Log.i(TAG,"cpc_probe order_exit="+sample.seq+" native_returned="+complete+
                        " matched_outbound="+sample.outbound);
                }
            }
        });
        categoryHook(layoutRequest,"layout_request");
        categoryHook(launcherClick,"launcher_click");
        categoryHook(layoutChange,"layout_change");
        categoryHook(qssRequest,"qss_request");
        categoryHook(qssUpdate,"qss_update");
        hook(receive,c->{
            if(!enabled||!verified||!"/mihealth/system".equals(c.getArg(0)))return c.proceed();
            String previous=category.get();category.set("layout_bridge");
            try{return c.proceed();}finally{restoreCategory(previous);}
        });
        hook(send,c->{
            Object path=c.getArg(0);
            String kind=current.get()!=null?"order":category.get();
            boolean relevant=PATH.equals(path)||("/mihealth/system".equals(path)&&"layout_bridge".equals(kind));
            if(kind==null)kind="other_home";
            if(enabled&&verified&&relevant&&sends.get()<14&&claimCategory(kind)){
                try{
                    byte[] bytes=(byte[])c.getArg(1);
                    int seq=sends.incrementAndGet();Sample s=current.get();
                    if(s!=null)s.outbound++;
                    if(seq<=14){
                        String digest=bytes!=null&&bytes.length<=64*1024?hex(MessageDigest.getInstance("SHA-256").digest(bytes)):"unavailable_or_over_cap";
                        Log.i(TAG,"cpc_probe outbound="+seq+" category="+kind+" path="+path+" associated_order="+(s==null?0:s.seq)+" bytes="+(bytes==null?-1:bytes.length)+" payload_digest="+digest);
                    }
                }catch(Throwable ignored){}
            }
            // The native return is untouched; enqueue is not delivery or VELA ACK.
            return c.proceed();
        });
    }
    private synchronized boolean claimCategory(String kind){
        int n=categoryCounts.getOrDefault(kind,0);
        if(n>=4)return false;categoryCounts.put(kind,n+1);return true;
    }
    private void restoreCategory(String previous){
        if(previous==null)category.remove();else category.set(previous);
    }
    private void categoryHook(Method m,String name){
        hook(m,c->{
            if(!enabled||!verified)return c.proceed();
            String previous=category.get();category.set(name);
            try{return c.proceed();}finally{restoreCategory(previous);}
        });
    }
    private Sample summarize(Object value,int seq)throws Exception{
        if(!(value instanceof ArrayList<?> list)||list.size()>256)return null;
        MessageDigest hash=MessageDigest.getInstance("SHA-256");int count=0,test=0;boolean hiddenObserved=false;
        for(Object row:list){
            if(row==null||row.getClass()!=record)return null;
            String p=(String)pkg.get(row),t=(String)title.get(row);
            if(p==null||t==null||p.length()>256||t.length()>512)return null;
            boolean h=hidden.getBoolean(row),f=flag.getBoolean(row);
            add(hash,p);add(hash,t);hash.update((byte)(f?1:0));hash.update((byte)(h?1:0));
            if(TEST.equals(p)){test++;hiddenObserved|=h;}count++;
        }
        return new Sample(seq,count,test,hiddenObserved,hex(hash.digest()));
    }
    private static void add(MessageDigest hash,String value){
        byte[] b=value.getBytes(StandardCharsets.UTF_8);hash.update((byte)(b.length>>8));hash.update((byte)b.length);hash.update(b);
    }
    private static String hex(byte[] bytes){
        final char[] alphabet="0123456789abcdef".toCharArray();char[] out=new char[bytes.length*2];
        for(int i=0;i<bytes.length;i++){out[2*i]=alphabet[(bytes[i]&255)>>4];out[2*i+1]=alphabet[bytes[i]&15];}
        return new String(out);
    }
    private static final class Sample{
        final int seq,count,testCount;final boolean testHidden;final String digest;int outbound;
        Sample(int seq,int count,int testCount,boolean h,String d){this.seq=seq;this.count=count;this.testCount=testCount;testHidden=h;digest=d;}
    }
}