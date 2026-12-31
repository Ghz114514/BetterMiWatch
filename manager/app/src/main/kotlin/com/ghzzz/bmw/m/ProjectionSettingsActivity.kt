package com.ghzzz.bmw.m

import android.app.Activity
import android.content.ComponentName
import android.content.SharedPreferences
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.InputDevice
import android.view.MotionEvent
import android.widget.Toast
import kotlin.math.roundToInt

/** Explicit multi-selection; a save never changes the running Home. */
class ProjectionSettingsActivity : Activity() {
    private lateinit var page: RoundPage
    private var active=false
    private var dialog:RoundConfirmDialog?=null
    private val consent=ReloadConsent()
    private var choices=emptyList<ProjectionConfig.Candidate>()
    private val main=Handler(Looper.getMainLooper())
    private var refreshAtTop=false
    private val refresh=Runnable {
        if(active&&!isFinishing&&::page.isInitialized){
            val offset=if(refreshAtTop)0 else page.scrollY
            refreshAtTop=false
            show(offset)
        }
    }
    private fun requestRefresh(top:Boolean=false){
        refreshAtTop=refreshAtTop||top
        main.removeCallbacks(refresh)
        main.post(refresh)
    }
    private val changes=SharedPreferences.OnSharedPreferenceChangeListener { _,_->if(active)requestRefresh() }
    override fun onCreate(state:Bundle?) {
        super.onCreate(state)
        if(!BuildConfig.HOME_EXPERIMENT){finish();return}
        show()
    }
    override fun onResume(){
        super.onResume()
        if(!BuildConfig.HOME_EXPERIMENT)return
        active=true
        ProjectionConfig.listen(this,changes)
        choices=ProjectionConfig.choices(this)
        show()
    }
    override fun onPause(){
        active=false
        main.removeCallbacks(refresh);refreshAtTop=false
        ProjectionConfig.unlisten(this,changes)
        consent.cancel()
        dialog?.dismiss();dialog=null

        super.onPause()
    }
    private fun busy()=ScopeReloadClient.busy||RootReloadClient.busy
    private fun show(offset:Int=0) {
        val state=ProjectionConfig.snapshot(this)
        val selected=state.entries().associateBy { it.component() }

        page=RoundPage(this).apply {
            heading("隐藏桌面应用")
            if(BuildConfig.HOME_RELOAD_UI&&state.pending()) {
                button("重载桌面",danger=true,
                    action=if(!busy()&&ScopeReloadClient.enabled(ReloadTarget.HOME)) {{ reviewReload() }} else null)
                note(when {
                    busy()->"正在等待重载结果，请勿重复操作"
                    state.rootConfirmedCurrent()->"旧进程已确认退出，当前修订尚未确认。请先返回桌面，稍后再查看。"
                    ScopeReloadClient.acceptedRevision(state.revision())->"已受理；尚未确认旧进程退出或新进程读取。请返回桌面后查看。"
                    else->"已保存新配置 · 待重载桌面"
                },gap=5)
                if(!ScopeReloadClient.enabled(ReloadTarget.HOME))
                    note("当前未提供已注入桌面重载入口，不能在此直接重载。")
            } else if(BuildConfig.HOME_RELOAD_UI&&state.revision()>0) {
                note("已确认旧进程退出，并向新的桌面进程提供当前配置；隐藏效果请在桌面检查。",accent=true,gap=6)
            }
            note("已选 "+selected.size+" 项 · 重载后生效。启用时桌面仅可浏览，编辑顺序请先恢复全部。")
            if(!state.valid())note("存在无法验证的应用身份。重新重载桌面后将全显；先取消失效项或恢复全部。",accent=true)
            row("恢复全部图标","保存后需重载桌面",checked=selected.isEmpty()&&state.valid(),
                action=if(busy()||selected.isEmpty()&&state.valid())null else {{ confirmRestore() }})
            val candidates=choices.associateBy { it.component() }
            val chosen=state.entries().sortedBy { candidates[it.component()]?.label()?.lowercase()?:it.component().packageName }
            if(chosen.isNotEmpty()){
                note("已选择 · 左滑或长按可打开",accent=true)
                for(entry in chosen){
                    val item=candidates[entry.component()]
                    val subtitle=if(item==null||entry.signer()==null)"身份或应用不可用 · 点击取消"
                        else if(OwnProjectionRoutes.QUICK.equals(entry.component().packageName))"左滑打开快启设置" else if(state.pending())"待重载 · 左滑打开" else "配置已选 · 左滑打开"
                    row(item?.label()?:entry.component().packageName,subtitle,checked=true,
                        secondary=if(item!=null&&entry.signer()!=null&&!busy()){{open(entry)}}else null,
                        action=if(busy())null else {{toggle(entry.component())}})
                }
            }
            note("其他应用",accent=true)
            val remaining=choices.filter { !selected.containsKey(it.component()) }
            if(remaining.isEmpty())note("没有其他可安全选择的普通应用")
            for(item in remaining){
                row(item.label(),item.component().packageName,checked=false,
                    action=if(busy()||!state.valid())null else {{toggle(item.component())}})
            }
            note("名单不等于实际桌面状态。未注入或配置不可用时默认显示全部。需要编辑桌面请恢复全部图标并重载。")
        }
        setContentView(page)
        page.requestFocus()
        if(offset>0)page.post{page.scrollTo(0,offset)}
    }
    private fun foreground()=active&&!isFinishing&&hasWindowFocus()&&reloadUnlocked(this)
    private fun toggle(component:ComponentName){
        if(!foreground()||busy()||dialog?.isShowing==true)return
        if(OwnProjectionRoutes.MANAGER.equals(component.packageName)&&!ProjectionConfig.snapshot(this).contains(component)){
            val d=RoundConfirmDialog(this,"隐藏管理器图标？",
                "只过滤桌面显示。请先确认系统设置首页或 LSPosed 能打开 BetterMiWatch；保留设置入口和所有真实组件。停用模块并重载桌面可恢复图标。",
                "确认选择"){ current->
                val allowed=active&&!isFinishing&&!busy()&&reloadUnlocked(this)
                current.dismiss()
                if(allowed)saveToggle(component)
            }
            present(d);return
        }
        saveToggle(component)
    }
    private fun saveToggle(component:ComponentName){
        val ok=ProjectionConfig.toggle(this,component)
        if(!ok)Toast.makeText(this,"未保存 · 应用身份、唯一入口或配置容量无法确认",Toast.LENGTH_SHORT).show()
        requestRefresh()
    }
    private fun open(entry:ProjectionSelections.Entry){
        if(!foreground()||busy()||dialog?.isShowing==true)return
        // Re-read current selection and actual package signature/launcher on every explicit action.
        val current=ProjectionConfig.snapshot(this).entries().firstOrNull{it==entry}
        val intent=current?.let{ProjectionConfig.launch(packageManager,it)}
        if(intent==null){Toast.makeText(this,"应用身份或入口已变化，未打开",Toast.LENGTH_SHORT).show();return}
        try{startActivity(intent)}catch(_:RuntimeException){Toast.makeText(this,"系统未允许打开此应用",Toast.LENGTH_SHORT).show()}
    }
    private fun confirmRestore(){
        if(!foreground()||busy()||dialog?.isShowing==true)return
        val d=RoundConfirmDialog(this,"恢复全部图标",
            "清空隐藏名单，仅保存配置，不会立即改变桌面。请重载后检查全部图标。",
            "保存") { current ->
            val allowed=active&&!isFinishing&&!busy()&&reloadUnlocked(this)
            current.dismiss()
            if(allowed){
                val ok=ProjectionConfig.set(this,null)
                Toast.makeText(this,if(ok)"配置已保存" else "配置未保存",Toast.LENGTH_SHORT).show()
                requestRefresh(top=true)
            }
        }
        present(d)
    }
    private fun reviewReload(){
        val enabled=ScopeReloadClient.enabled(ReloadTarget.HOME)
        if(!ProjectionConfig.snapshot(this).pending()||!consent.review(enabled,foreground(),busy()))return
        val d=RoundConfirmDialog(this,"重载桌面？",
            "仅请求已注入的小米桌面主进程自行退出。无需Root。受理不代表退出；只有旧进程实际退出后新桌面读取当前配置，才能消除待重载提示。",
            "确认重载") { current ->
            val visible=active&&!isFinishing&&current.isShowing&&current.window?.decorView?.hasWindowFocus()==true&&
                reloadUnlocked(this)&&ProjectionConfig.snapshot(this).pending()
            val ok=consent.confirm(enabled,visible,busy())
            current.dismiss()
            if(ok){
                val changed={
                    if(active&&!isFinishing){
                        show()
                        if(!busy()){
                            val message=ScopeReloadClient.label(ReloadTarget.HOME)
                            Toast.makeText(this,message,Toast.LENGTH_SHORT).show()
                        }
                    }
                }
                ScopeReloadClient.start(applicationContext,true,ReloadTarget.HOME,changed)
            }
        }
        present(d)
    }
    private fun present(d:RoundConfirmDialog){
        dialog=d
        d.setOnDismissListener { consent.cancel();if(dialog===d)dialog=null }
        try{d.show()}catch(_:RuntimeException){consent.cancel();d.dismiss();dialog=null}
    }
    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if(::page.isInitialized && page.crownScroll(event))return true
        return super.dispatchGenericMotionEvent(event)
    }
}