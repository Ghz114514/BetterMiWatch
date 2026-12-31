package com.ghzzz.bmw.m

import android.app.Activity
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.system.Os
import android.system.OsConstants
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

internal object RootSpec {
    private val helperPath = Regex("""^/data/app/(?:[A-Za-z0-9._~+=-]+/)*com\.ghzzz\.bmw\.m-[A-Za-z0-9._~+=-]+/lib/arm/libbmw_scope_root\.so$""")
    fun fixedCommand(path:String,target:ReloadTarget):String? =
        if(helperPath.matches(path)) "'" + path + "' " +
            if(target==ReloadTarget.SETTINGS) "settings" else "home"
        else null
    fun readyUid(line:String?,target:ReloadTarget):Int? {
        if(line==null||!line.startsWith("BMW_READY:"))return null
        val raw=line.substringAfter(':')
        if(raw.isEmpty() || !raw.all { it in '0'..'9' })return null
        val uid=raw.toIntOrNull() ?: return null
        return uid.takeIf { if(target==ReloadTarget.SETTINGS) it==1000 else it in 10000..99999 }
    }
    fun result(line:String?,committed:Boolean):String {
        if(line==null||!line.startsWith("BMW_RESULT:"))return if(committed) "响应缺失 · 结果未知" else "Root未受理"
        val value=line.substringAfter(':')
        if(value.startsWith("SENT_")&&!committed)return "协议异常 · 未授权发送"
        return when(value){
            "DENIED_ROOT" -> "Root未获得或执行器位置不可信"
            "DENIED_TARGET","DENIED_PM" -> "目标身份或系统包校验失败"
            "DENIED_AMS" -> "AMS非唯一普通主进程 · 已拒绝"
            "DENIED_PROC","DENIED_CHANGED" -> "进程身份改变 · 已拒绝"
            "DENIED_PIDFD" -> "系统暂不支持安全pidfd · 已拒绝"
            "DENIED_FOREGROUND" -> "前台/解锁状态无法证明 · 已拒绝"
            "DENIED_COMMIT" -> "未获最终确认 · 已取消"
            "DENIED_CLOCK","DENIED_MEMORY" -> "执行环境不可用"
            "SIGNAL_DENIED" -> "系统/SELinux未允许pidfd信号"
            "SENT_NOT_YET_EXITED" -> "已发送 · 尚未证实旧进程退出"
            "SENT_EXITED" -> "旧进程确认退出 · 新进程待确认"
            "SENT_EXITED_NEW" -> "旧进程退出 · 新主进程已出现"
            else -> if(committed) "未知结果 · 不自动重试" else "Root未受理"
        }
    }
}

/** No background service, no exported route. Two-phase, one user's visible confirmation;
 * root side must announce checked UID, then only exact GO can authorize the final check. */
internal object RootReloadClient {
    private val handler = Handler(Looper.getMainLooper())
    private class Attempt(val target:ReloadTarget,val app:Context,val active:()->Boolean,
                          val foreground:()->Boolean,val changed:()->Unit) {
        val cancelled=AtomicBoolean(false)
        val committed=AtomicBoolean(false)
        @Volatile var child:java.lang.Process?=null
        var projectionAttempt:ProjectionConfig.RootAttempt?=null
        lateinit var timeout:Runnable
    }
    private var current:Attempt?=null
    private var lastTarget=ReloadTarget.SETTINGS
    private var status="仅当前普通主进程"
    var revision=0
        private set
    val busy get()=current!=null
    fun enabled(t:ReloadTarget)=BuildConfig.ROOT_RELOAD&&ScopeReloadClient.enabled(t)
    fun label(t:ReloadTarget)=if(lastTarget==t)status else "仅当前普通主进程"
    private fun setStatus(s:String){status=s;revision++}
    private fun parentTrust(app:Context)=Build.VERSION.SDK_INT>=35&&Build.DEVICE=="grasslte"&&
        Build.SUPPORTED_32_BIT_ABIS.contains("armeabi-v7a")&&ScopeReloadProtocol.OWNER==app.packageName&&
        ScopeReloadProtocol.rootOwnerTrusted(app.packageManager,Process.myUid())

    private fun verifiedFile(app:Context):File? { return try {
        val dir=File(app.applicationInfo.nativeLibraryDir)
        val file=File(dir,"libbmw_scope_root.so")
        val actual=file.canonicalFile
        if(dir.canonicalPath!=dir.absolutePath||actual.absolutePath!=file.absolutePath||
            RootSpec.fixedCommand(actual.absolutePath,ReloadTarget.SETTINGS)==null||
            !actual.isFile||!actual.canExecute()||actual.length()!=26448L||BuildConfig.ROOT_HELPER_SHA256.length!=64)return null
        val st=Os.lstat(actual.absolutePath); val parent=Os.lstat(dir.absolutePath)
        if(!OsConstants.S_ISREG(st.st_mode)||!OsConstants.S_ISDIR(parent.st_mode)||
            (st.st_uid!=0&&st.st_uid!=1000)||(parent.st_uid!=0&&parent.st_uid!=1000)||
            (st.st_mode and 0x12)!=0||(parent.st_mode and 0x12)!=0)return null
        val md=MessageDigest.getInstance("SHA-256")
        actual.inputStream().use { input->val b=ByteArray(8192);while(true){val n=input.read(b);if(n<0)break;md.update(b,0,n)}}
        val digest=md.digest().joinToString("") { String.format(java.util.Locale.ROOT,"%02X",it.toInt() and 255) }
        actual.takeIf{digest==BuildConfig.ROOT_HELPER_SHA256}
    }catch(_:Exception){null} }

    private fun trustedSu():File? {
        for(path in listOf("/system/bin/su","/system/xbin/su")){
            try {
                val f=File(path);if(!f.canExecute())continue
                val s=Os.stat(path)
                if(OsConstants.S_ISREG(s.st_mode)&&(s.st_uid==0||s.st_uid==1000)&&(s.st_mode and 0x12)==0)return f
            }catch(_:Exception){}
        }
        return null
    }

    fun start(activity:Activity,target:ReloadTarget,confirmed:Boolean,active:()->Boolean,
              foreground:()->Boolean,changed:()->Unit){
        if(Looper.myLooper()!=Looper.getMainLooper()||!confirmed||busy||ScopeReloadClient.busy||!enabled(target)||
            !active()||!reloadUnlocked(activity))return
        val app=activity.applicationContext
        val a=Attempt(target,app,active,foreground,changed);current=a;lastTarget=target
        if(target==ReloadTarget.HOME&&BuildConfig.HOME_RELOAD_UI)a.projectionAttempt=ProjectionConfig.beginRoot(app)
        setStatus("等待 Root 授权及安全核验");changed()
        a.timeout=Runnable { if(current===a)cancelWith(a,if(a.committed.get())"超时 · 信号状态未知" else "授权或校验超时 · 已取消") }
        handler.postDelayed(a.timeout,55000)
        Thread({execute(a)},"bmw-root-scope").start()
    }
    fun cancel(){
        val a=current?:return
        cancelWith(a,if(a.committed.get())"离开前台 · 结果待确认" else "离开前台 · 已取消，请返回重新确认")
    }
    private fun stopChild(a:Attempt){
        a.cancelled.set(true)
        val p=a.child
        try{p?.outputStream?.close()}catch(_:Exception){}
        // This is only the app-owned su subprocess (never the target PID). Closing stdin also
        // makes the fixed helper reject any pending commit even if su detached the root child.
        try{p?.destroy()}catch(_:Exception){}
    }
    private fun cancelWith(a:Attempt,s:String){
        if(current!==a)return
        current=null;handler.removeCallbacks(a.timeout);stopChild(a);setStatus(s);a.changed()
    }
    private fun finish(a:Attempt,s:String,exitedAt:Long=0){
        handler.post{
            if(current===a){
                handler.removeCallbacks(a.timeout);current=null;setStatus(s)
                if(exitedAt>0&&a.projectionAttempt!=null)ProjectionConfig.rootExited(a.app,a.projectionAttempt,exitedAt)
                a.changed()
            }
        }
    }
    private fun line(input:InputStream):String? {
        val b=StringBuilder()
        while(b.length<=160){
            val c=input.read()
            if(c<0)return null
            if(c==10)return b.toString()
            if(c !in 32..126)return null
            b.append(c.toChar())
        }
        return null
    }

    private fun execute(a:Attempt){
        var p:java.lang.Process?=null
        var finalStatus="Root授权或执行器不可用"
        var exitedAt=0L
        try {
            val app=a.app
            if(a.cancelled.get()||!parentTrust(app)){finalStatus="管理器身份无法认证 · 已拒绝";return}
            val home=a.target==ReloadTarget.HOME
            val expected=ScopeReloadProtocol.rootTargetUid(app.packageManager,home)
            if(expected<0){finalStatus="目标PM身份不符 · 已拒绝";return}
            val helper=verifiedFile(app)
            val su=trustedSu()
            val command=helper?.let{RootSpec.fixedCommand(it.absolutePath,a.target)}
            if(su==null||command==null){finalStatus="Root或已验证执行器不可用";return}
            if(a.cancelled.get())return
            p=ProcessBuilder(su.absolutePath,"-c",command).redirectErrorStream(true).start()
            a.child=p
            if(a.cancelled.get()){stopChild(a);return}
            val first=line(p.inputStream)
            val uid=RootSpec.readyUid(first,a.target)
            if(uid==null){finalStatus=RootSpec.result(first,false);return}
            if(uid!=expected){finalStatus="Root UID与PM不符 · 已拒绝";return}
            val latch=CountDownLatch(1);val approved=AtomicBoolean(false)
            handler.post{
                try{
                    if(current===a&&!a.cancelled.get()&&a.active()&&a.foreground()&&reloadUnlocked(app)&&
                       !ScopeReloadClient.busy&&parentTrust(app)&&ScopeReloadProtocol.rootTargetUid(app.packageManager,home)==uid)
                        approved.set(true)
                }finally{latch.countDown()}
            }
            if(!latch.await(5,TimeUnit.SECONDS)||!approved.get()||a.cancelled.get()){
                finalStatus="未获前台/解锁后的最终验证 · 已取消";return
            }
            if(verifiedFile(app)==null||a.cancelled.get()){
                finalStatus="执行器已变化 · 已拒绝";return
            }
            // Constant, no PID/package/command input. Leave pipe open until result; closing it
            // on pause is an additional independent abort condition in native helper.
            a.committed.set(true)
            p.outputStream.write(byteArrayOf(71,79,10));p.outputStream.flush()
            val response=line(p.inputStream)
            if(response=="BMW_RESULT:SENT_EXITED"||response=="BMW_RESULT:SENT_EXITED_NEW")
                exitedAt=SystemClock.elapsedRealtimeNanos()
            finalStatus=RootSpec.result(response,true)
        }catch(_:Exception){
            finalStatus=if(a.committed.get())"结果未知 · 请勿重复强制重启" else "Root未获得或授权被取消"
        }finally{
            try{p?.outputStream?.close()}catch(_:Exception){}
            try{p?.inputStream?.close()}catch(_:Exception){}
            try{p?.destroy()}catch(_:Exception){}
            a.child=null
            finish(a,finalStatus,exitedAt)
        }
    }
}