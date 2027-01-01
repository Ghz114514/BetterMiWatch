package com.ghzzz.bmw.m

import android.content.Context
import android.os.Build
import android.os.Process
import android.os.PowerManager
import android.os.StatFs
import android.system.Os
import android.system.OsConstants
import android.util.AtomicFile
import com.ghzzz.bmw.m.ota.OtaFormat
import java.io.File
import java.io.IOException
import java.util.Properties
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** The same local file-based update_engine route as the successful Termux workflow.
 * No automatic retry, cancellation, reboot, slot override, or full payload prehash. */
internal object OtaApply {
    private const val STAGE="/data/ota_package"
    private const val LOGS="/data/misc/update_engine_log"
    private val running=AtomicBoolean(false)
    val busy get()=running.get()
    private val digest=Regex("[0-9a-fA-F]{32}")
    private val boot=Regex("[0-9a-fA-F-]{36}")
    private val statusPattern=Regex("UPDATE_STATUS_([A-Z_]+)\\s*\\((\\d+)\\),\\s*([0-9.eE+-]+)")
    private val safeFile=Regex("[A-Za-z0-9._-]+")
    private data class Result(val code:Int,val text:String)
    private data class Status(val code:Int,val progress:Double,val text:String,val snapshot:String,val mcuDone:String,val mcuMd5:String)
    private data class Cursor(val inode:String,val size:Long,val mtime:Long,val path:String)
    private fun q(s:String):String { check(!s.contains('\'')&&!s.contains('\u0000'),"非法命令参数");return "'"+s+"'" }
    private fun reject(s:String):Nothing=throw OtaFormat.Rejected(s)
    private fun check(ok:Boolean,s:String){if(!ok)reject(s)}
    private fun record(c:Context)=AtomicFile(File(c.filesDir,"ota-current-attempt.properties"))
    fun hasRecord(c:Context)=record(c).baseFile.exists()||File(c.filesDir,"ota-current-attempt.properties.bak").exists()
    private fun saved(c:Context):Properties? {
        if(!hasRecord(c))return null
        return try{record(c).openRead().use{Properties().apply{load(it)}}}
        catch(_:Exception){reject("升级记录无法读取，禁止重新提交；请人工检查。")}
    }
    private fun save(c:Context,p:Properties) {
        val a=record(c);val f=a.startWrite()
        try{p.store(f,null);a.finishWrite(f)}catch(e:Throwable){a.failWrite(f);throw e}
    }
    /** Only the signed manager's normal process may run the explicit, narrow OTA route. */
    private fun trusted(c:Context) {
        check(Build.DEVICE=="grasslte"&&c.packageName=="com.ghzzz.bmw.m"&&
            ScopeReloadProtocol.rootOwnerTrusted(c.packageManager,Process.myUid()),"管理器或设备身份无法确认")
    }
    private fun su():String {
        for(path in listOf("/system/bin/su","/system/xbin/su")){
            try{
                val f=File(path);val st=Os.stat(path)
                if(f.canExecute()&&OsConstants.S_ISREG(st.st_mode)&&(st.st_uid==0||st.st_uid==1000)&&(st.st_mode and 0x12)==0)return path
            }catch(_:Exception){}
        }
        reject("未找到可用的已授权 Root；请在 Root 管理器授权")
    }
    /** Output is bounded even if an unexpected OEM command is noisy. No app input to a shell apart from
     * single-quoted, validated official path and the exact four validated headers. */
    private fun root(command:String,seconds:Long=30,ensure:Boolean=true):Result {
        val p=ProcessBuilder(su(),"-c","test \"\$(/system/bin/id -u)\" = 0 || exit 126; "+command).redirectErrorStream(true).start()
        try{
            p.outputStream.close()
            val out=java.io.ByteArrayOutputStream()
            val reader=Thread({
                try{
                    p.inputStream.use{input->
                        val b=ByteArray(8192)
                        while(true){val n=input.read(b);if(n<0)break
                            synchronized(out){if(out.size()<1024*1024)out.write(b,0,minOf(n,1024*1024-out.size()))}
                        }
                    }
                }catch(_:IOException){}
            },"bmw-ota-output").apply{isDaemon=true;start()}
            if(!p.waitFor(seconds,TimeUnit.SECONDS)){p.destroy();reject("Root操作超时；若已经提交，只刷新状态，不要重复提交")}
            reader.join(3000)
            check(!reader.isAlive,"Root响应不完整")
            val result=Result(p.exitValue(),synchronized(out){out.toString("UTF-8").trim()})
            if(ensure&&result.code!=0)reject("系统命令未成功（"+result.code+"） / "+result.text.takeLast(200))
            return result
        }finally{runCatching{p.destroy()}}
    }
    private fun prop(k:String)=root("/system/bin/getprop "+q(k)).text
    private fun bootId()=root("/system/bin/cat /proc/sys/kernel/random/boot_id").text.also{check(boot.matches(it),"当前启动标识无法确认")}
    private fun status():Status {
        val r=root("/system/bin/timeout 5 /system/bin/update_engine_client --follow",12,false)
        val m=statusPattern.findAll(r.text).lastOrNull()?:reject("无法读取系统更新引擎状态")
        val code=m.groupValues[2].toInt()
        val pct=m.groupValues[3].toDoubleOrNull()?:0.0
        val snap=root("/system/bin/snapshotctl dump",20).text
        return Status(code,pct,r.text,snap,prop("miwear.ota.mcu_res_completed"),prop("miwear.ota.mcu_res_md5"))
    }
    private fun clearSnapshot(s:Status)=Regex("(?m)^Update state:\\s*none\\s*$").containsMatchIn(s.snapshot)
    private fun guard(c:Context,visible:()->Boolean,p:OtaFormat.Preview){
        trusted(c)
        check(visible()&&reloadUnlocked(c)&&c.getSystemService(PowerManager::class.java)?.isInteractive==true,"已离开或锁屏，未提交")
        OtaFormat.checkCompatibility(OtaWatch.device(),p)
        val charge=OtaWatch.charge(c);check(charge.plugged&&charge.percent>=50,"请持续充电且电量至少50%")
    }
    private fun idle():Status=status().also{check(it.code==0&&clearSnapshot(it),"更新引擎或快照尚未空闲，禁止提交")}
    private fun inventory():List<Cursor> {
        val out=root("for f in $LOGS/update_engine.*; do if [ -f \"\$f\" ] && [ ! -L \"\$f\" ]; then /system/bin/stat -c '%i|%s|%Y|%n' \"\$f\"; fi; done",20).text
        return out.lineSequence().mapNotNull{l->
            val v=l.split('|',limit=4);if(v.size!=4||!v[0].all{it.isDigit()}||!v[3].startsWith("$LOGS/update_engine.")||
                !safeFile.matches(v[3].substringAfterLast('/')))null
            else Cursor(v[0],v[1].toLongOrNull()?:return@mapNotNull null,v[2].toLongOrNull()?:return@mapNotNull null,v[3])
        }.toList()
    }
    private fun exactFile(c:Context,source:File):File{
        val target=OtaFormat.targetForName(source.name)
        val spec=OtaFormat.official("https://"+OtaFormat.HOST+"/"+target+"/"+source.name)
        val expected=OtaFiles.paths(c,spec).target
        check(source.canonicalFile==expected&&expected.isFile&&expected.absolutePath==expected.canonicalPath,"只允许本应用从官方 HTTPS 下载保存的原包")
        val rec=OtaFiles.readRecord(OtaFiles.paths(c,spec).record)
        check(rec!=null&&rec.url==spec.uri().toString()&&rec.resume.total()==expected.length(),"无法确认官方下载记录/文件长度")
        return expected
    }
    /** Copy once without duplicate full SHA. Native engine validates signed manifest and actual payload. */
    fun apply(c:Context,source:File,visible:()->Boolean,progress:(String)->Unit):String {
        check(running.compareAndSet(false,true),"已有更新操作执行中")
        try{
            trusted(c)
            val f=exactFile(c,source)
            val p=OtaFiles.inspect(f)
            OtaFormat.checkCompatibility(OtaWatch.device(),p)
            val old=saved(c)
            if(old!=null)check(old.getProperty("target")==OtaWatch.device().current()&&idle().let{it.code==0&&clearSnapshot(it)},"存在未解决的升级记录，请先刷新状态；不允许重复提交")
            guard(c,visible,p);idle()
            val staged="$STAGE/"+p.file()
            val tmp=staged+".bmw-partial"
            val nonce=java.util.UUID.randomUUID().toString()
            val meta="$STAGE/ota-metadata-bmw-$nonce.bin"
            val care="$STAGE/care_map.pb"
            val newCare="$STAGE/care_map.pb.bmw-$nonce.new"
            val oldCare="$STAGE/care_map.pb.bmw-$nonce.bak"
            val qf=q(staged);val qt=q(tmp);val qm=q(meta);val qc=q(care);val qn=q(newCare);val qb=q(oldCare)
            check(StatFs("/data").availableBytes>p.zipSize()+1073741824L,"剩余空间不足（原包大小及1 GiB缓冲）")
            progress("正在手表端复制原包，不进行全载荷 SHA")
            root("set -e; [ -d "+q(STAGE)+" ]; [ ! -L "+q(STAGE)+" ]; [ ! -e $qf ]; [ ! -L $qf ]; [ ! -e $qt ]; [ ! -L $qt ]; "+
                 "/system/bin/cp "+q(f.absolutePath)+" $qt; [ \"\$(/system/bin/stat -c %s $qt)\" = "+p.zipSize()+" ]; "+
                 "/system/bin/chown system:cache $qt; /system/bin/chmod 0660 $qt; /system/bin/mv $qt $qf",900)
            guard(c,visible,p)
            val headers=p.payloadHeaders()
            progress("正在由系统引擎校验签名元数据及适用性")
            root("set -e; [ ! -e $qm ]; [ ! -L $qm ]; /system/bin/dd if=$qf of=$qm bs=1 skip="+p.payloadOffset()+" count="+p.signedMetadata()+" 2>/dev/null; "+
                "[ \"\$(/system/bin/stat -c %s $qm)\" = "+p.signedMetadata()+" ]; /system/bin/chown system:cache $qm; /system/bin/chmod 0660 $qm",300)
            val verify=root("/system/bin/update_engine_client --verify --metadata="+qm,240)
            check(verify.text.contains("Payload is applicable."),"原生签名/适用性未确认，停止")
            guard(c,visible,p);idle()
            guard(c,visible,p)
            val s=idle()
            val state=Properties().apply{
                setProperty("source",OtaWatch.device().current());setProperty("target",p.target());setProperty("zip",staged)
                setProperty("boot",bootId());setProperty("baselineMcu",s.mcuMd5)
                setProperty("epoch",root("/system/bin/date +%s").text)
                setProperty("logTime",root("/system/bin/date '+%m-%d %H:%M:%S.000'").text)
                setProperty("expectedMcu",p.expectedMcuMd5()?:"");setProperty("baselineDone",s.mcuDone);setProperty("phase","prepared")
                inventory().forEach{setProperty("cursor."+it.inode,it.size.toString())}
            }
            // Durable record BEFORE the one and only submit, even if process or connection dies.
            guard(c,visible,p)
            save(c,state)
            progress("正在准备原包 care_map，并保留旧副本")
            root("set -e; [ ! -e $qn ]; [ ! -L $qn ]; [ ! -L $qc ]; [ ! -e $qb ]; [ ! -L $qb ]; "+
                 "/system/bin/unzip -p $qf care_map.pb > $qn; [ -s $qn ]; /system/bin/chown system:cache $qn; /system/bin/chmod 0660 $qn; "+
                 "if [ -e $qc ]; then [ -f $qc ]; /system/bin/cp -p $qc $qb; fi; /system/bin/mv $qn $qc; "+
                 "set -o pipefail; /system/bin/unzip -p $qf care_map.pb | /system/bin/cmp - $qc")
            guard(c,visible,p);idle()
            state.setProperty("phase","submitting");save(c,state)
            guard(c,visible,p)
            progress("已写入提交记录，调用原生引擎一次；此后不要再次提交")
            val result=root("/system/bin/update_engine_client --update --payload="+q("file://"+staged)+
                " --offset="+p.payloadOffset()+" --size="+p.payloadSize()+" --headers="+q(headers),120,false)
            return if(result.code==0)"请求已返回，系统更新由原生引擎继续。不是更新完成；点刷新状态。"
                else "提交返回 "+result.code+"；状态未知，保留记录，仅刷新状态。"
        }finally{running.set(false)}
    }
    fun report(c:Context):String{
        check(running.compareAndSet(false,true),"已有更新操作执行中")
        try{
            trusted(c);val s=status();val rec=saved(c)
            val base="引擎 "+s.code+" · "+String.format(java.util.Locale.ROOT,"%.1f%%",s.progress*100)+"\n"+s.snapshot.lineSequence().firstOrNull{it.startsWith("Update state:")}.orEmpty()
            if(rec==null)return base+"\n没有本管理器的当前提交记录，不据此判断完成。"
            if(rec.getProperty("phase")=="prepared")return base+"\n前次准备被中断，未标记提交。请核查记录和系统状态；不自动重试。"
            val target=rec.getProperty("target","");val source=rec.getProperty("source","");val current=OtaWatch.device().current()
            if(current==target&&s.code==0&&clearSnapshot(s))return base+"\n已进入目标系统 "+target+"，快照已清理。请检查 MCU/VELA 功能是否正常。"
            if(bootId()!=rec.getProperty("boot"))return base+"\n启动已变化；未确认成功，不自动重试。当前 "+current+"，原版本 "+source
            val epoch=rec.getProperty("epoch","").toLongOrNull()?:reject("记录时间无效")
            val lines=inventory().sortedWith(compareBy<Cursor>{it.mtime}.thenBy{it.path}).mapNotNull{cur->
                val prior=rec.getProperty("cursor."+cur.inode)?.toLongOrNull()
                if(prior!=null&&cur.size<=prior||prior==null&&cur.mtime<epoch)null else {
                    val first=maxOf((prior?:0)+1,cur.size-512*1024+1)
                    root("/system/bin/tail -c +$first "+q(cur.path)+" | /system/bin/grep -Ei 'PostinstallRunnerAction|Processing Done|kUpdatedButNotActive|kPostinstallRunnerError|send mcu res timeout|onPayloadApplicationComplete' | /system/bin/tail -30",20,false).text
                }
            }.joinToString("\n")
            val tm=rec.getProperty("logTime","");check(Regex("[0-9]{2}-[0-9]{2} [0-9]{2}:[0-9]{2}:[0-9]{2}\\.[0-9]{3}").matches(tm),"本次记录时间无效")
            val recent=root("/system/bin/logcat -b all -d -v time -T "+q(tm)+" | /system/bin/grep -Ei 'startMcuUpgrade|stopMcuUpgrade|mcu_res|send mcu res|PostinstallRunnerAction|Processing Done|UPDATED_NEED_REBOOT|kUpdatedButNotActive|kPostinstallRunnerError' | /system/bin/tail -35",30,false).text
            val post=lines.lineSequence().filter{it.contains("finished last action PostinstallRunnerAction")}.lastOrNull()?.contains("ErrorCode::kSuccess")==true
            val failure=Regex("send mcu res timeout|kPostinstallRunnerError|kUpdatedButNotActive",RegexOption.IGNORE_CASE).containsMatchIn(lines+"\n"+recent)
            val expected=rec.getProperty("expectedMcu","")
            val matched=digest.matches(s.mcuMd5)&&expected.isNotEmpty()&&s.mcuMd5.equals(expected,true)
            val exactStart=recent.lineSequence().any{it.contains("startMcuUpgrade")&&it.contains("file://"+rec.getProperty("zip",""))}
            if(exactStart&&rec.getProperty("sawMcuStart")!="1"){rec.setProperty("sawMcuStart","1");save(c,rec)}
            val currentEvidence=digest.matches(s.mcuMd5)&&(!s.mcuMd5.equals(rec.getProperty("baselineMcu",""),true)||
                s.mcuDone!=rec.getProperty("baselineDone","")||((exactStart||rec.getProperty("sawMcuStart")=="1")&&
                Regex("ota_res-md5_ok|mcu_res_completed",RegexOption.IGNORE_CASE).containsMatchIn(recent)))
            val newMcu=expected.isEmpty()&&digest.matches(s.mcuMd5)&&currentEvidence
            val ready=rec.getProperty("phase")=="submitting"&&s.code==6&&s.text.contains("ErrorCode::kSuccess (0)")&&s.mcuDone=="1"&&((matched&&currentEvidence)||newMcu)&&post&&!failure
            return base+"\n目标 "+target+"\nMCU 完成 "+s.mcuDone+" · "+if(ready)
                (if(matched)"已匹配独立摘要"else "已核实本次 MCU；没有独立摘要")+"\n本次后安装成功。请确认系统无错误、保持充电，手动从系统界面重启。"
                else if(failure)"本次日志有失败证据；禁止重试、重启或强制切槽。"
                else if(s.code==6)"等待重启，但本次 MCU／后安装证据不全，勿强制重启或切槽。"
                else if(s.code==0)"空闲不代表成功，保留提交记录，禁止盲目重试。"
                else "等待原生引擎；请勿切槽或重启。"
        }finally{running.set(false)}
    }
}
