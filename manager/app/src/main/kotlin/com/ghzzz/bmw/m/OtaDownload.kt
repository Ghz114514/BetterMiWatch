package com.ghzzz.bmw.m

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.StatFs
import android.os.SystemClock
import android.util.AtomicFile
import com.ghzzz.bmw.m.ota.OtaFormat
import com.ghzzz.bmw.m.ota.OtaDownloadRules
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.Properties
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.HttpsURLConnection

internal object OtaWatch {
    fun device()=OtaFormat.Device(Build.DEVICE,Build.VERSION.INCREMENTAL,Build.FINGERPRINT,
        Build.VERSION.SDK_INT,Build.TIME/1000L,Build.VERSION.SECURITY_PATCH)
    data class Charge(val percent:Int,val plugged:Boolean)
    @Suppress("DEPRECATION")
    fun charge(c:Context):Charge{
        val b=c.registerReceiver(null,IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level=b?.getIntExtra(BatteryManager.EXTRA_LEVEL,-1)?:-1
        val scale=b?.getIntExtra(BatteryManager.EXTRA_SCALE,-1)?:-1
        val p=if(level>=0&&scale>0)level*100/scale else -1
        return Charge(p,(b?.getIntExtra(BatteryManager.EXTRA_PLUGGED,0)?:0)!=0)
    }
    fun wifi(c:Context):Network? {
        val cm=c.getSystemService(ConnectivityManager::class.java)?:return null
        val n=cm.activeNetwork?:return null
        val cap=cm.getNetworkCapabilities(n)?:return null
        return n.takeIf {cap.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)&&
            !cap.hasTransport(NetworkCapabilities.TRANSPORT_VPN)&&
            cap.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)&&
            cap.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)}
    }
    fun safeDownload(c:Context):Network {
        if(Build.DEVICE!="grasslte")throw OtaFormat.Rejected("仅支持小米 Watch 5 eSIM grasslte")
        val p=charge(c)
        if(!p.plugged||p.percent<50)throw OtaFormat.Rejected("请充电并保持电量至少50%")
        if(c.getSystemService(PowerManager::class.java)?.isInteractive!=true||
            c.getSystemService(KeyguardManager::class.java)?.isDeviceLocked!=false)
            throw OtaFormat.Rejected("屏幕锁定/关闭，已暂停")
        return wifi(c)?:throw OtaFormat.Rejected("无已验证的真实 Wi-Fi 网络，已暂停")
    }
}

/** Only the app's own exact official OTA filenames inside one private directory. */
internal object OtaFiles {
    fun folder(c:Context)=File(c.filesDir,"official_ota")
    data class Paths(val target:File,val partial:File,val record:File)
    fun paths(c:Context,spec:OtaFormat.Official):Paths {
        val dir=folder(c).canonicalFile
        check(dir.parentFile==c.filesDir.canonicalFile)
        val name=spec.file()
        OtaFormat.targetForName(name)
        fun exact(suffix:String):File {
            val f=File(dir,name+suffix)
            check(f.canonicalFile==f.absoluteFile&&f.parentFile==dir)
            return f
        }
        return Paths(exact(""),exact(".partial"),exact(".resume"))
    }
    data class ResumeRecord(val url:String,val resume:OtaDownloadRules.Resume)
    fun readRecord(path:File):ResumeRecord? {
        return try{
            if(!path.isFile||path.length()>4096)return null
            val p=Properties()
            AtomicFile(path).openRead().use{p.load(it)}
            if(p.stringPropertyNames()!=setOf("url","total","header","validator"))return null
            ResumeRecord(p.getProperty("url"),OtaDownloadRules.Resume(p.getProperty("total").toLong(),p.getProperty("header"),p.getProperty("validator")))
        }catch(_:Exception){null}
    }
    fun writeRecord(path:File,spec:OtaFormat.Official,resume:OtaDownloadRules.Resume){
        val p=Properties().apply {
            setProperty("url",spec.uri().toString());setProperty("total",resume.total().toString())
            setProperty("header",resume.header());setProperty("validator",resume.validator())
        }
        val atomic=AtomicFile(path);val stream=atomic.startWrite()
        try{p.store(stream,null);atomic.finishWrite(stream)}catch(err:Throwable){atomic.failWrite(stream);throw err}
    }
    fun completed(c:Context):List<File> = folder(c).listFiles()?.filter { f ->
        f.isFile&&try{OtaFormat.targetForName(f.name);f.canonicalFile==f.absoluteFile}catch(_:Exception){false}
    }?.sortedByDescending{it.lastModified()}?:emptyList()
    fun inspect(file:File):OtaFormat.Preview=FileInputStream(file).use{OtaFormat.inspect(it.channel,file.name)}
    fun deleteCompleted(c:Context,file:File):Boolean{
        if(OtaDownload.running.get()||OtaApply.busy)return false
        return try{
            val target=OtaFormat.targetForName(file.name)
            val spec=OtaFormat.official("https://"+OtaFormat.HOST+"/"+target+"/"+file.name)
            val p=paths(c,spec)
            if(file.canonicalFile!=p.target||!p.target.isFile||p.partial.exists())return false
            if(!p.target.delete())return false
            AtomicFile(p.record).delete()
            true
        }catch(_:Exception){false}
    }
    fun partials(c:Context):List<String> = folder(c).listFiles()?.filter{it.isFile&&it.name.endsWith(".zip.partial")}
        ?.mapNotNull{f->try{val name=f.name.removeSuffix(".partial");OtaFormat.targetForName(name);name}catch(_:Exception){null}}?:emptyList()
    /** Explicit user-confirmed discard of unfinished file only. Never remove completed firmware or system files. */
    fun discard(c:Context,spec:OtaFormat.Official):Boolean{
        if(OtaDownload.running.get()||OtaApply.busy)return false
        return try{
            val p=paths(c,spec)
            if(p.target.exists())return false
            if(p.partial.exists()&&!p.partial.delete())return false
            AtomicFile(p.record).delete();!p.record.exists()
        }catch(_:Exception){false}
    }
}

/** A single explicit foreground download. Never wakes the device, never submits OTA, never retries. */
internal class OtaDownload(private val c:Context,private val spec:OtaFormat.Official,
                           private val stillVisible:()->Boolean,private val progress:(Long,Long)->Unit) {
    @Volatile private var stopped=false
    fun stop(){stopped=true}
    private fun guard(network:Network?=null):Network{
        if(stopped||!stillVisible())throw OtaFormat.Rejected("已暂停；不会在后台继续")
        val current=OtaWatch.safeDownload(c)
        if(network!=null&&network!=current)throw OtaFormat.Rejected("网络已变化，已暂停")
        return current
    }
    private fun complete(p:OtaFiles.Paths,length:Long):OtaFormat.Preview {
        guard()
        if(p.target.exists()||p.partial.length()!=length)throw OtaFormat.Rejected("文件长度或目标状态已变化")
        val preview=FileInputStream(p.partial).use{OtaFormat.inspect(it.channel,spec.file())}
        OtaFormat.checkCompatibility(OtaWatch.device(),preview)
        guard()
        if(!p.partial.renameTo(p.target))throw IOException("已下载但无法归档；保留未完成文件")
        return preview
    }
    fun run():OtaFormat.Preview{
        if(OtaApply.busy||!running.compareAndSet(false,true))throw OtaFormat.Rejected("已有下载或更新操作正在执行")
        var connection:HttpsURLConnection?=null
        try{
            OtaFormat.checkTarget(OtaWatch.device(),spec.target())
            val network=guard()
            val dir=OtaFiles.folder(c)
            if(!dir.isDirectory&&!dir.mkdirs())throw IOException("无法创建应用私有固件目录")
            val p=OtaFiles.paths(c,spec)
            if(p.target.isFile){
                return OtaFiles.inspect(p.target).also{OtaFormat.checkCompatibility(OtaWatch.device(),it)}
            }
            val offset=if(p.partial.isFile)p.partial.length()else 0
            val saved=OtaFiles.readRecord(p.record)
            if(offset>0){
                if(saved==null||saved.url!=spec.uri().toString()||saved.resume.total()<offset||
                    saved.resume.total()>OtaFormat.MAX_FILE_BYTES)throw OtaFormat.Rejected("断点元数据冲突；请确认后清理该未完成文件")
                if(offset==saved.resume.total())return complete(p,offset)
                if(!OtaDownloadRules.usable(saved.resume))throw OtaFormat.Rejected("服务器未提供可靠续传验证器；请确认后从头下载")
            }
            connection=network.openConnection(spec.uri().toURL()) as? HttpsURLConnection?:throw OtaFormat.Rejected("非 HTTPS 连接")
            connection.instanceFollowRedirects=false;connection.useCaches=false
            connection.connectTimeout=12000;connection.readTimeout=12000;connection.requestMethod="GET"
            connection.setRequestProperty("Accept-Encoding","identity")
            if(offset>0&&saved!=null){
                connection.setRequestProperty("Range","bytes=$offset-")
                connection.setRequestProperty("If-Range",saved.resume.validator())
            }
            guard(network)
            val code=connection.responseCode
            // No redirects, including on-host redirects: known CDN route only.
            if(code in 300..399)throw OtaFormat.Rejected("服务器要求重定向；拒绝跟随")
            if(code !in listOf(200,206))throw OtaFormat.Rejected("官方服务器 HTTP $code；下载未继续")
            val transfer=OtaDownloadRules.response(offset,saved?.resume,code,connection.contentLengthLong,
                connection.getHeaderField("Content-Range"),connection.getHeaderField("Content-Encoding"),
                connection.getHeaderField("ETag"),connection.getHeaderField("Last-Modified"))
            val free=StatFs(dir.path).availableBytes
            if(free<transfer.bytes()+1073741824L)throw OtaFormat.Rejected("空间不足：需剩余文件大小加1 GiB缓冲；不会覆盖原文件")
            guard(network)
            if((if(p.partial.isFile)p.partial.length()else 0)!=offset)throw OtaFormat.Rejected("本地断点已变化")
            if(offset==0L)OtaFiles.writeRecord(p.record,spec,transfer.resume())
            var count=offset;var checkpoint=offset;var last=0L
            progress(count,transfer.total())
            connection.inputStream.use{input->
                FileOutputStream(p.partial,offset>0).use{output->
                    val buf=ByteArray(128*1024)
                    try{
                        while(count<transfer.total()){
                            // Time-bounded network read; never write another chunk after pause/lock or network loss.
                            val read=input.read(buf,0,minOf(buf.size.toLong(),transfer.total()-count).toInt())
                            if(read<0)throw IOException("文件未下载完整；可安全续传")
                            if(read==0)throw IOException("读取停滞；已暂停")
                            if(stopped||!stillVisible())throw OtaFormat.Rejected("已暂停；保留断点")
                            val now=SystemClock.elapsedRealtime()
                            if(now-last>=1000L){guard(network);progress(count,transfer.total());last=now}
                            output.write(buf,0,read);count+=read
                                                        if(count-checkpoint>=32L*1024*1024){
                                output.fd.sync();checkpoint=count
                                guard(network)
                                if(StatFs(dir.path).availableBytes<transfer.total()-count+1073741824L)
                                    throw OtaFormat.Rejected("可用空间减少，已暂停并保留断点")
                            }
                        }
                    }finally{output.fd.sync()}
                }
            }
            guard(network)
            progress(count,transfer.total())
            return complete(p,transfer.total())
        }finally{
            connection?.disconnect()
            running.set(false)
        }
    }
    companion object{internal val running=AtomicBoolean(false)}
}