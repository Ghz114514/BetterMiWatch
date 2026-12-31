package com.ghzzz.bmw.m

import android.app.BroadcastOptions
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.DeadObjectException
import android.os.Process
import android.os.SystemClock
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.content.pm.PackageManager

internal enum class ReloadTarget(val title: String, val pkg: String) {
    SETTINGS("小米设置", ScopeReloadProtocol.TARGET),
    HOME("小米桌面", ScopeReloadProtocol.HOME)
}

internal enum class ReloadStatus(val label: String) {
    IDLE("仅小米设置主进程"),
    PENDING("等待当前 Hook 受理"),
    ACCEPTED("已受理 · 请重新打开设置"),
    NOT_ACCEPTED("未受理 · 请手动重载"),
    UNAVAILABLE("入口或权限不可用"),
    TIMEOUT("等待超时 · 状态未知"),
    ERROR("请求失败 · 未确认重载")
}

internal class ReloadConsent {
    private var reviewing = false
    fun review(enabled: Boolean, foreground: Boolean, busy: Boolean): Boolean {
        if (!enabled || !foreground || busy || reviewing) return false
        reviewing = true
        return true
    }
    fun confirm(enabled: Boolean, foreground: Boolean, busy: Boolean): Boolean {
        val accepted = reviewing && enabled && foreground && !busy
        reviewing = false // Every decision needs a fresh review.
        return accepted
    }
    fun cancel() { reviewing = false }
}

internal class ReloadTracker {
    private var generation = 0L
    var status = ReloadStatus.IDLE
        private set
    fun begin(confirmed: Boolean, eligible: Boolean): Long? {
        if (!confirmed || status == ReloadStatus.PENDING) return null
        if (!eligible) { status = ReloadStatus.UNAVAILABLE; return null }
        status = ReloadStatus.PENDING
        return ++generation
    }
    fun finish(id: Long, result: ReloadStatus): Boolean {
        if (status != ReloadStatus.PENDING || generation != id ||
            result == ReloadStatus.PENDING || result == ReloadStatus.IDLE) return false
        status = result
        return true
    }
}

internal fun reloadUnlocked(context: Context): Boolean = try {
    context.getSystemService(KeyguardManager::class.java)?.isDeviceLocked == false &&
        context.getSystemService(PowerManager::class.java)?.isInteractive == true
} catch (_: Exception) { false }

/** The management app only sends a fixed ordered request. It never kills a process itself. */
internal object ScopeReloadClient {
    private val tracker = ReloadTracker()
    val status get() = tracker.status
    private var witness:ExitWatch?=null
    val busy get() = status == ReloadStatus.PENDING||witness!=null

    /** One bounded remote-object death observation, no polling or background service. */
    private class ExitWatch(val app:Context,val attempt:ProjectionConfig.RootAttempt,
                            val evidence:HomeExitEvidence.Witness,val handler:Handler,val changed:()->Unit){
        private val once=ExitOnce()
        private var linked=false
        private val timeout=Runnable{finish(0)}
        private val death=IBinder.DeathRecipient{
            val at=SystemClock.elapsedRealtimeNanos()
            handler.post{finish(at)}
        }
        fun start(){
            if(!handler.postDelayed(timeout,8000L)){finish(0);return}
            try{evidence.token.linkToDeath(death,0);linked=true}
            catch(_:DeadObjectException){finish(SystemClock.elapsedRealtimeNanos())}
            catch(_:Exception){finish(0)}
        }
        private fun finish(exitedAt:Long){
            if(!once.finish())return
            handler.removeCallbacks(timeout)
            if(linked)try{evidence.token.unlinkToDeath(death,0)}catch(_:Exception){}
            if(witness!==this)return
            witness=null
            if(exitedAt>0)ProjectionConfig.selfExited(app,attempt,evidence.pid,exitedAt)
            changed()
        }
    }
    private var lastTarget = ReloadTarget.SETTINGS
    private var homeRevision:Long?=null
    fun acceptedRevision(revision:Long)=lastTarget==ReloadTarget.HOME&&status==ReloadStatus.ACCEPTED&&homeRevision==revision
    fun enabled(target: ReloadTarget) = BuildConfig.SETTINGS_ENTRY &&
        (target == ReloadTarget.SETTINGS || BuildConfig.HOME_PROBE)
    fun label(target: ReloadTarget) = when {
        lastTarget != target -> "仅已注入主进程"
        target == ReloadTarget.HOME && status == ReloadStatus.ACCEPTED -> "已受理 · 请返回桌面"
        target == ReloadTarget.HOME && status == ReloadStatus.IDLE -> "仅已注入主进程"
        else -> status.label
    }

    @Suppress("DEPRECATION")
    fun start(context: Context, confirmed: Boolean, target: ReloadTarget = ReloadTarget.SETTINGS, changed: () -> Unit) {
        if (Looper.myLooper() != Looper.getMainLooper() || !confirmed || busy) return
        lastTarget = target
        if (Build.VERSION.SDK_INT < 35) {
            tracker.begin(confirmed, false)
            changed()
            return
        }
        val app = context.applicationContext
        val permitted = enabled(target) &&
            ScopeReloadProtocol.OWNER == app.packageName && reloadUnlocked(app) &&
            ScopeReloadProtocol.ownsPermission(app.packageManager) &&
            app.checkSelfPermission(ScopeReloadProtocol.PERMISSION) == PackageManager.PERMISSION_GRANTED &&
            (target != ReloadTarget.HOME || ScopeReloadProtocol.homeAvailable(app.packageManager))
        val id = tracker.begin(confirmed, permitted)
        if (id == null) { changed(); return }
        val handler = Handler(Looper.getMainLooper())
        val projectionAttempt=if(target==ReloadTarget.HOME&&BuildConfig.HOME_RELOAD_UI)ProjectionConfig.beginRoot(app)else null
        homeRevision=projectionAttempt?.revision()
        val timeout = Runnable { if (tracker.finish(id, ReloadStatus.TIMEOUT)) changed() }
        val result = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                handler.removeCallbacks(timeout)
                val value = if (resultCode == ScopeReloadProtocol.ACCEPTED) ReloadStatus.ACCEPTED
                    else ReloadStatus.NOT_ACCEPTED
                if(tracker.finish(id,value)){
                    if(value==ReloadStatus.ACCEPTED&&projectionAttempt!=null&&target==ReloadTarget.HOME&&
                        ScopeReloadProtocol.homeAvailable(app.packageManager)&&
                        ScopeReloadProtocol.rootOwnerTrusted(app.packageManager,Process.myUid())){
                        val evidence=try{HomeExitEvidence.parse(getResultExtras(false),projectionAttempt.previousPid(),Process.myPid())}
                            catch(_:Exception){null}
                        if(evidence!=null){
                            val watch=ExitWatch(app,projectionAttempt,evidence,handler,changed)
                            witness=watch;watch.start()
                        }
                    }
                    changed()
                }
            }
        }
        try {
            if (!handler.postDelayed(timeout, 6000L)) throw IllegalStateException()
            // Registered-only delivery never starts a stopped app or an absent module.
            val options = BroadcastOptions.makeBasic().setShareIdentityEnabled(true).toBundle()
            val request = if (target == ReloadTarget.HOME) ScopeReloadProtocol.homeRequest()
                else ScopeReloadProtocol.request()
            val receiverPermission = if (target == ReloadTarget.HOME) ScopeReloadProtocol.HOME_RECEIVER_PERMISSION
                else ScopeReloadProtocol.RECEIVER_PERMISSION
            app.sendOrderedBroadcast(request, receiverPermission, options, result, handler, 0, null, null)
        } catch (_: Exception) {
            handler.removeCallbacks(timeout)
            tracker.finish(id, ReloadStatus.ERROR)
        }
        changed()
    }
}