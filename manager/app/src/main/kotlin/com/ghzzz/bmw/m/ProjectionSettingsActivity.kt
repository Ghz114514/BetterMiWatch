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
            row("启用隐藏桌面应用",when {
                !state.coherent()->"配置不确定 · 安全全显"
                state.enabled()->"已开启 · 重载后生效"
                else->"已关闭 · 保留已选名单"
            },checked=state.enabled()&&state.coherent(),
                action=if(busy()||!state.coherent()||!state.enabled()&&!state.valid())null else {{ confirmMaster(!state.enabled()) }})
            note("已选 "+selected.size+" 项 · "+if(state.enabled()&&state.coherent())
                "存在实际隐藏项时，桌面仅可浏览；编辑顺序请关闭隐藏并重载。"
                else "关闭隐藏不影响已保存的名单，重载后图标可恢复显示。")
            if(!state.valid())note(if(state.legacyConflict())"旧版本曾修改有效名单，当前停止过滤。请明确选择保留哪份名单。"
                else "存在无法验证的配置或应用身份。重载后默认全显；开启前请移除失效项或清空。",accent=true)
            if(state.legacyConflict()){
                button("保留本版名单",action=if(busy())null else {{ confirmLegacy(false) }})
                if(ProjectionConfig.legacyChoiceAvailable(this@ProjectionSettingsActivity))
                    button("采用旧版名单",action=if(busy())null else {{ confirmLegacy(true) }})
            }
            row("清空隐藏名单","删除所有已选应用；不同于关闭隐藏总开关",
                action=if(busy()||selected.isEmpty()&&state.valid())null else {{ confirmClear() }})
            val candidates=choices.associateBy { it.component() }
            val chosen=state.entries().sortedBy { candidates[it.component()]?.label()?.lowercase()?:it.component().packageName }
            if(chosen.isNotEmpty()){
                note("已选择 · 左滑或长按可打开",accent=true)
                for(entry in chosen){
                    val item=candidates[entry.component()]
                    val subtitle=if(item==null||entry.signer()==null)"身份或应用不可用 · 点击取消"
                        else if(OwnProjectionRoutes.QUICK.equals(entry.component().packageName))"左滑打开快启设置" else if(!state.enabled())"已保存 · 左滑打开" else if(state.pending())"待重载 · 左滑打开" else "配置已选 · 左滑打开"
                    row(item?.label()?:entry.component().packageName,subtitle,checked=true,
                        secondary=if(item!=null&&entry.signer()!=null&&!busy()){{open(entry)}}else null,
                        action=if(busy()||!state.coherent())null else {{toggle(entry.component())}})
                }
            }
            note("其他应用",accent=true)
            val remaining=choices.filter { !selected.containsKey(it.component()) }
            if(remaining.isEmpty())note("没有其他可安全选择的普通应用")
            for(item in remaining){
                row(item.label(),item.component().packageName,checked=false,
                    action=if(busy()||!state.valid())null else {{toggle(item.component())}})
            }
            note("名单不等于实际桌面状态。未注入或配置不可用时默认显示全部。关闭隐藏并重载即可恢复原生编辑，不必清空名单。")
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
    private fun confirmMaster(enable:Boolean){
        if(!foreground()||busy()||dialog?.isShowing==true)return
        val previous=ProjectionConfig.snapshot(this)
        if(!previous.coherent()||previous.enabled()==enable||enable&&!previous.valid())return
        val d=RoundConfirmDialog(this,if(enable)"开启隐藏？" else "关闭隐藏？",
            if(enable)"重新启用已保存的名单。只在重载后生效；如名单包含管理器，系统设置等已验证的恢复入口必须可用。"
            else "仅关闭桌面隐藏功能，保留所有已选择的应用。重载后恢复图标和原生编辑；下次开启可恢复已保存名单。",
            if(enable)"保存开启" else "保存关闭"){ current->
            val now=ProjectionConfig.snapshot(this)
            val allowed=active&&!isFinishing&&!busy()&&reloadUnlocked(this)&&now.coherent()&&
                now.enabled()==previous.enabled()&&now.revision()==previous.revision()&&now.entries()==previous.entries()
            current.dismiss()
            if(allowed){
                val ok=ProjectionConfig.setEnabled(this,enable)
                if(!ok)Toast.makeText(this,"未保存 · 请检查应用身份及管理器恢复入口",Toast.LENGTH_SHORT).show()
                requestRefresh(top=true)
            }
        }
        present(d)
    }
    private fun confirmLegacy(adopt:Boolean){
        if(!foreground()||busy()||dialog?.isShowing==true)return
        val d=RoundConfirmDialog(this,if(adopt)"采用旧版名单？" else "保留本版名单？",
            if(adopt)"将经验证的旧版修改作为新的保存名单，替换本版原名单，并关闭隐藏。重载后恢复图标。"
            else "保留本版原保存名单，不采用旧版的修改，并关闭隐藏。重载后恢复图标。",
            "确认并关闭"){ current->
            val allowed=active&&!isFinishing&&!busy()&&reloadUnlocked(this)
            current.dismiss()
            if(allowed){
                val ok=ProjectionConfig.resolveLegacy(this,adopt)
                if(!ok)Toast.makeText(this,"未保存 · 无法确认旧版名单",Toast.LENGTH_SHORT).show()
                requestRefresh(top=true)
            }
        }
        present(d)
    }
    private fun confirmClear(){
        if(!foreground()||busy()||dialog?.isShowing==true)return
        val d=RoundConfirmDialog(this,"清空隐藏名单？",
            "将删除所有已选应用。仅想暂时恢复桌面图标，请取消并关闭隐藏总开关。若当前开启隐藏，清空后需重载；关闭状态下不会产生新的显示更改。",
            "确认清空") { current ->
            val allowed=active&&!isFinishing&&!busy()&&reloadUnlocked(this)
            current.dismiss()
            if(allowed){
                val ok=ProjectionConfig.set(this,null)
                Toast.makeText(this,if(ok)"名单已清空" else "名单未清空",Toast.LENGTH_SHORT).show()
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