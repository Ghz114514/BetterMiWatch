package com.ghzzz.bmw.m

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.EditText
import android.widget.TextView
import com.ghzzz.bmw.m.ota.OtaFormat
import java.io.File

/** Local official-package OTA UI: download or select, explicitly confirm, then read-only progress. */
class OtaActivity:Activity(){
    private lateinit var page:RoundPage
    private lateinit var link:EditText
    private lateinit var status:TextView
    private var entered=""
    private var message="等待选择本地原始 OTA 或粘贴官方链接"
    @Volatile private var active=false
    @Volatile private var busy=false
    private var dialog:RoundConfirmDialog?=null
    private var download:OtaDownload?=null
    private var document:Uri?=null
    private val chooser=7814
    override fun onCreate(state:Bundle?){
        super.onCreate(state)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        entered=state?.getString("officialLink")?.take(512)?:""
        show()
    }
    override fun onSaveInstanceState(out:Bundle){
        if(::link.isInitialized)entered=link.text.toString()
        out.putString("officialLink",entered)
        super.onSaveInstanceState(out)
    }
    override fun onResume(){
        super.onResume();active=true
        show()
        val pending=document;document=null
        if(pending!=null&&!busy)previewDocument(pending)
    }
    override fun onPause(){
        active=false
        if(::link.isInitialized)entered=link.text.toString()
        download?.stop()
        dialog?.dismiss();dialog=null
        super.onPause()
    }
    override fun onDestroy(){
        download?.stop();super.onDestroy()
    }
    private fun show(){
        if(::link.isInitialized)entered=link.text.toString()
        val device=OtaWatch.device()
        val supported=device.device()=="grasslte"
        val c=runCatching{OtaWatch.charge(this)}.getOrNull()
        val wifi=runCatching{OtaWatch.wifi(this)!=null}.getOrDefault(false)
        page=RoundPage(this).apply{
            heading("系统自主更新器")
            note("实验 · 手表端官方下载与原生更新")
            note("当前 "+device.device()+" / "+device.current(),accent=true)
            note("充电≥50%及真实Wi-Fi才允许下载。离开或锁屏暂停，支持符合条件的断点续传。")
            if(c!=null)note("电量 "+c.percent+"% · "+(if(c.plugged)"已充电连接" else "未连接电源")+" · "+(if(wifi)"Wi-Fi 可用"else "Wi-Fi 未验证"),gap=4)
            status=note(message,accent=true,gap=6)
            if(busy){
                if(download!=null)button("暂停下载",danger=true){download?.stop();message="正在暂停，请稍候";status.text=message}
            }
            note("只接受小米官方 grasslte CDN 链接；不会跟随任何重定向。更新需要已授权 Root。")
            button("刷新系统更新状态",action=if(!busy&&supported){{readApplyStatus()}}else null)
            link=urlField(entered,!busy&&supported)
            button("下载 / 续传",action=if(!busy&&supported){{ reviewDownload() }}else null)
            button("选择手表本地 ZIP",action=if(!busy&&supported){{ selectDocument() }}else null)
            if(!supported)note("当前设备不是 grasslte，下载/预检已禁用。")
            val files=OtaFiles.completed(this@OtaActivity)
            if(files.isNotEmpty()){
                note("已下载的本地固件",accent=true)
                for(file in files){
                                        row(file.name,"官方原包 · "+sizeText(file.length()),action=if(!busy&&supported){{previewFile(file)}}else null)
                    button("安装此官方固件",danger=true,action=if(!busy&&supported){{reviewApply(file)}}else null)
                    button("删除此本地副本",action=if(!busy){{reviewDelete(file)}}else null)
                }
            }
            val partial=OtaFiles.partials(this@OtaActivity)
            if(partial.isNotEmpty()){
                note("未完成的固件（需同一官方链接续传）",accent=true)
                for(name in partial){
                                        row(name,"点击继续该官方包",action=if(!busy&&supported){{resumePartial(name)}}else null)
                    button("清理此断点",action=if(!busy){{reviewDiscard(name)}}else null)
                }
            }
            note("更新沿用已经验证的手表本地原包流程，避免重复大载荷 SHA。原生引擎验证签名和适用性；提交后可离开页面，仅刷新状态，不自动重试、切槽或重启。外部选择的 ZIP 只读预览；安装请使用内置官方下载器，以保障 MCU 与 care_map 来源。")
        }
        setContentView(page);page.requestFocus()
    }
    private fun allowed()=active&&!busy&&!isFinishing&&hasWindowFocus()&&reloadUnlocked(this)
    private fun error(text:String){message=text;if(::status.isInitialized)status.text=text}
    private fun reviewDownload(){
        if(!allowed()||dialog?.isShowing==true)return
        entered=link.text.toString()
        val spec=try{OtaFormat.official(entered).also{OtaFormat.checkTarget(OtaWatch.device(),it.target());OtaWatch.safeDownload(this)}}catch(e:Exception){error(safe(e));return}
        val d=RoundConfirmDialog(this,"下载官方 OTA？",
            "目标 "+spec.target()+"。仅保存到本应用私有目录，不安装。需持续充电、Wi-Fi和前台；离开或锁屏暂停。续传只接受同一原始文件版本。",
            "确认下载"){ current->
            val proceed=active&&!busy&&!isFinishing&&reloadUnlocked(this)
            current.dismiss()
            if(proceed)beginDownload(spec)
        }
        present(d)
    }
    private fun beginDownload(spec:OtaFormat.Official){
        if(busy||!active)return
        busy=true;message="连接官方 CDN，准备下载"
        val job=OtaDownload(applicationContext,spec,{active&&!isFinishing&&!isDestroyed}){loaded,total->
            runOnUiThread{
                if(active&&!isFinishing&&busy){
                    message="下载 "+sizeText(loaded)+" / "+sizeText(total)+" · "+(loaded*100/total)+"%"
                    if(::status.isInitialized)status.text=message
                }
            }
        }
        download=job;show()
        worker {
            val p=job.run()
            resultText(p,"下载完成 · 可选择安装")+" \n手表本地："+OtaFiles.paths(this,spec).target.path
        }
    }
    private fun selectDocument(){
        if(!allowed())return
        val open=Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/zip")
            .putExtra(Intent.EXTRA_MIME_TYPES,arrayOf("application/zip","application/x-zip-compressed","application/octet-stream")).putExtra(Intent.EXTRA_LOCAL_ONLY,true)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try{startActivityForResult(open,chooser)}
        catch(_:RuntimeException){
            try{startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("application/zip")
                .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_LOCAL_ONLY,true).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),chooser)}
            catch(_:RuntimeException){error("手表没有可用的文档选择器。可使用内置下载器读取手表本地已下载固件。")}
        }
    }
    override fun onActivityResult(request:Int,result:Int,data:Intent?){
        super.onActivityResult(request,result,data)
        if(request==chooser&&result==RESULT_OK){
            val uri=data?.data
            if(uri?.scheme!="content"){error("只接受系统选取器授予的本地文档");return}
            if(active&&!busy)previewDocument(uri)else document=uri
        }
    }
    private fun previewDocument(uri:Uri){
        if(!active||busy)return
        busy=true;message="读取 ZIP 小元数据（不复制、不解压载荷）";show()
        worker {
            val name=contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use{
                if(it.moveToFirst())it.getString(0)else null
            }?:throw OtaFormat.Rejected("无法确认所选包的官方文件名")
            OtaFormat.targetForName(name)
            val pfd=contentResolver.openFileDescriptor(uri,"r")?:throw OtaFormat.Rejected("系统不能读取所选文件")
            val preview=ParcelFileDescriptor.AutoCloseInputStream(pfd).use{ OtaFormat.inspect(it.channel,name) }
            previewText(preview)
        }
    }
    private fun previewFile(f:File){
        if(!allowed())return
        busy=true;message="读取 ZIP 小元数据";show()
        worker{previewText(OtaFiles.inspect(f))}
    }
    private fun previewText(p:OtaFormat.Preview):String{
        return try{OtaFormat.checkCompatibility(OtaWatch.device(),p);resultText(p,"静态预检通过")}
        catch(e:OtaFormat.Rejected){resultText(p,"结构检查通过 · 不适用："+e.message)}
    }
    private fun resultText(p:OtaFormat.Preview,title:String)=buildString{
        append(title).append("\n目标 ").append(p.target())
        append("\nZIP ").append(sizeText(p.zipSize()))
        append("\n载荷偏移 ").append(p.payloadOffset()).append(" · ").append(sizeText(p.payloadSize()))
        append("\n签名元数据 ").append(p.signedMetadata()).append(" B · 小元数据SHA校对通过")
        append("\n实际读取 ").append(p.bytesRead()).append(" B")
        append(if(p.expectedMcuMd5()!=null)"\n已知历史 MCU 摘要；本次未核验完成"else "\n缺少独立预期 MCU 摘要")
        append("\n未运行 native 签名/适用性验证、未检查引擎/snapshot、未提交更新。")
    }
    private fun reviewApply(file:File){
        if(!allowed()||dialog?.isShowing==true)return
        val target=try{OtaFormat.targetForName(file.name).also{OtaFormat.checkTarget(OtaWatch.device(),it)}}catch(e:Exception){error(safe(e));return}
        val d=RoundConfirmDialog(this,"安装官方 OTA？",
            "当前 "+OtaWatch.device().current()+" → "+target+"。此操作会将原包放到系统 OTA 目录、通过原生引擎验证并提交一次真实系统更新。保持充电且电量≥50%，提交前不要离开或锁屏。提交后不要强制重启或切槽；仅在本次 MCU 与后安装均确认后手动重启。该实验性实现尚未实表验证。",
            "确认安装",danger=true){current->
            val proceed=active&&!busy&&!isFinishing&&reloadUnlocked(this)
            current.dismiss()
            if(proceed){
                busy=true;message="准备原生更新";show()
                worker {
                    OtaApply.apply(applicationContext,file,{active&&!isFinishing&&!isDestroyed}){text->
                        runOnUiThread{
                            message=text
                            if(active&&::status.isInitialized)status.text=text
                        }
                    }
                }
            }
        }
        present(d)
    }
    private fun readApplyStatus(){
        if(!allowed())return
        busy=true;message="读取原生引擎、快照及本次 MCU/后安装状态";show()
        worker{OtaApply.report(applicationContext)}
    }
    private fun resumePartial(name:String){
        if(!allowed())return
        try{
            val target=OtaFormat.targetForName(name)
            val spec=OtaFormat.official("https://"+OtaFormat.HOST+"/"+target+"/"+name)
            entered=spec.uri().toString();link.setText(entered)
            reviewDownload()
        }catch(e:Exception){error(safe(e))}
    }
    private fun reviewDiscard(name:String){
        if(!allowed()||dialog?.isShowing==true)return
        val target=try{OtaFormat.targetForName(name)}catch(e:Exception){error(safe(e));return}
        val spec=try{OtaFormat.official("https://"+OtaFormat.HOST+"/"+target+"/"+name)}catch(e:Exception){error(safe(e));return}
        val d=RoundConfirmDialog(this,"清理未完成下载？",
            "仅清理本应用私有目录中的这一个未完成包和断点记录。不会删除已完成包、系统OTA文件或任何其他软件。",
            "确认清理",danger=true){current->
            val proceed=active&&!busy&&!isFinishing&&reloadUnlocked(this);current.dismiss()
            if(proceed){
                val ok=OtaFiles.discard(this,spec)
                message=if(ok)"未完成文件已清理"else "无法安全清理"
                show()
            }
        }
        present(d)
    }
    private fun reviewDelete(file:File){
        if(!allowed()||dialog?.isShowing==true)return
        val d=RoundConfirmDialog(this,"删除本地固件副本？",
            "删除 "+file.name+" 以释放空间。仅删除由本管理器下载的这个私有副本，不触及系统OTA目录或其他文件。",
            "确认删除",danger=true){current->
            val proceed=active&&!busy&&!isFinishing&&reloadUnlocked(this);current.dismiss()
            if(proceed){
                message=if(OtaFiles.deleteCompleted(this,file))"本地副本已删除"else "无法安全删除本地副本"
                show()
            }
        }
        present(d)
    }
    private fun present(d:RoundConfirmDialog){
        dialog=d
        d.setOnDismissListener{if(dialog===d)dialog=null}
        try{d.show()}catch(_:RuntimeException){d.dismiss();dialog=null;error("无法显示确认")}
    }
    private fun worker(task:()->String){
        Thread({
            val out=try{task()}catch(e:Exception){safe(e)}catch(_:OutOfMemoryError){"预检内存不足；停止，不提交"}
            runOnUiThread{
                busy=false;download=null;message=out
                if(active&&!isFinishing&&!isDestroyed)show()
            }
        },"bmw-ota-foreground").apply{isDaemon=true;start()}
    }
    private fun safe(e:Exception)=if(e is OtaFormat.Rejected)e.message?:"预检拒绝"else "操作失败；若已有升级记录，仅刷新状态。保留断点与记录，不自动重试。"
    private fun sizeText(bytes:Long)=if(bytes>=1024L*1024*1024)String.format(java.util.Locale.ROOT,"%.2f GiB",bytes/1073741824.0)else
        String.format(java.util.Locale.ROOT,"%.1f MiB",bytes/1048576.0)
    override fun dispatchGenericMotionEvent(event:MotionEvent):Boolean{
        if(::page.isInitialized&&page.crownScroll(event))return true
        return super.dispatchGenericMotionEvent(event)
    }
}