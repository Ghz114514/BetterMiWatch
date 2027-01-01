package com.ghzzz.bmw.m.ota;

import java.io.IOException;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.util.*;
import java.util.regex.*;
import java.util.zip.CRC32;
import java.util.zip.Inflater;

/** Bounded structural preview only. No payload application, no ZIP signing-cert claim, no full payload hash. */
public final class OtaFormat {
    private OtaFormat(){}
    public static final String HOST="miwear.cdn.orig.bigota.d.miui.com";
    private static final String META="META-INF/com/android/metadata", PROPS="payload_properties.txt",
        PAYLOAD="payload.bin", MCU="mcu_res_ota.zip", CARE="care_map.pb";
    private static final Set<String> REQUIRED=Set.of(META,PROPS,PAYLOAD,MCU,CARE);
    private static final Pattern VERSION=Pattern.compile("OS([0-9]{1,6})\\.([0-9]{1,6})\\.([0-9]{1,6})\\.([0-9]{1,6})\\.([A-Z0-9]{4,12})");
    private static final Pattern NAME=Pattern.compile("grasslte-ota_full-(OS[0-9.]+\\.[A-Z0-9]+)-user-[0-9]{1,3}\\.[0-9]{1,3}-[0-9a-f]{10}\\.zip");
    private static final Map<String,String> MCU_EXPECTED=Map.of(
        "mjanW1MgK5wfwRTw+IYSO8LzCPvlFFuX8HX5AqARsuc=","097b8c3fb273a878a21d6ba4d9ecb52a",
        "cK6FMQBeTC6xACozH1OWNI733rWogeJmIlxXpN7I/pw=","65dacb8a3ac82a5f6accb6dd585c8015");
    public static final long MAX_FILE_BYTES=0xffff_ffffL; // classic ZIP only; reject unverified ZIP64
    private static final int SMALL=4*1024*1024, MAX_CD=8*1024*1024, MAX_HASH=8*1024*1024;
    public record Official(URI uri,String file,String target){}
    public record Device(String device,String current,String fingerprint,int sdk,long utc,String spl){}
    public record Preview(String file,String target,String fingerprint,String sdk,String spl,long timestamp,
                         long zipSize,long payloadOffset,long payloadSize,long unsignedMetadata,long signedMetadata,
                         String expectedMcuMd5,Map<String,String> metadata,long bytesRead,String payloadHeaders){}
    private record Entry(String name,int flags,int method,long crc,long compressed,long size,long local){}
    public static final class Rejected extends IOException{
        public Rejected(String message){super(message);}
    }
    private static void require(boolean condition,String message)throws Rejected{if(!condition)throw new Rejected(message);}
    public static String targetForName(String name)throws Rejected{
        require(name!=null&&name.length()<=140,"请选择官方 grasslte 完整 OTA 文件名");
        Matcher m=NAME.matcher(name);
        require(m.matches(),"文件名不是 grasslte 官方完整 OTA");
        String v=m.group(1);version(v);return v;
    }
    public static Official official(String text)throws Rejected{
        try{
            require(text!=null&&text.length()<=512,"无效官方链接");
            URI u=new URI(text.trim());
            require("https".equals(u.getScheme())&&HOST.equals(u.getHost())&&u.getPort()==-1&&u.getUserInfo()==null&&u.getRawQuery()==null&&u.getRawFragment()==null,
                "仅允许小米官方 HTTPS OTA CDN，不允许重定向地址、参数或用户名");
            String raw=u.getRawPath();require(raw!=null&&raw.startsWith("/")&&!raw.contains("%"),"非法 OTA 路径");
            String[] parts=raw.substring(1).split("/",-1);
            require(parts.length==2,"官方链接必须是 版本/完整OTA文件名");
            String target=targetForName(parts[1]);
            require(parts[0].equals(target),"目录版本与文件名不一致");
            return new Official(u,parts[1],target);
        }catch(Rejected e){throw e;}catch(Exception e){throw new Rejected("无效官方 HTTPS 链接");}
    }
    private static Matcher version(String v)throws Rejected{
        Matcher m=VERSION.matcher(v==null?"":v);
        require(m.matches(),"未知系统版本格式");return m;
    }
    public static void checkTarget(Device d,String target)throws Rejected{
        require(d!=null&&"grasslte".equals(d.device()),"仅适用于 Xiaomi Watch 5 eSIM grasslte");
        Matcher old=version(d.current()), n=version(target);
        require(old.group(5).equals(n.group(5)),"地区/固件分支不一致");
        int cmp=0;for(int i=1;i<=4;i++){cmp=Integer.compare(Integer.parseInt(n.group(i)),Integer.parseInt(old.group(i)));if(cmp!=0)break;}
        require(cmp>0,"目标版本不是较新的同分支固件，不下载/提交降级或同版");
    }
    public static void checkCompatibility(Device d,Preview p)throws Rejected{
        checkTarget(d,p.target());
        Map<String,String> m=p.metadata();
        require(d.utc()>0&&p.timestamp()>=d.utc(),"目标构建时间早于当前系统或无法确认");
        require(number(p.sdk(),"SDK")>=d.sdk()&&d.sdk()>0,"Android SDK 降级或未知");
        try{
            require(!LocalDate.parse(p.spl()).isBefore(LocalDate.parse(d.spl())),"安全补丁等级降级");
        }catch(Rejected e){throw e;}catch(Exception e){throw new Rejected("安全补丁等级无法确认");}
        if(m.containsKey("pre-build-incremental"))require(List.of(m.get("pre-build-incremental").split("\\|",-1)).contains(d.current()),"不满足源版本约束");
        if(m.containsKey("pre-build"))require(List.of(m.get("pre-build").split("\\|",-1)).contains(d.fingerprint()),"不满足源指纹约束");
    }
    private static long number(String v,String label)throws Rejected{
        try{require(v!=null&&v.matches("[0-9]{1,18}"),"无效 "+label);return Long.parseLong(v);}
        catch(NumberFormatException e){throw new Rejected("无效 "+label);}
    }
    private static final class Reader{
        final FileChannel channel;final long size;long total;
        Reader(FileChannel c)throws IOException{channel=c;size=c.size();require(size>22&&size<=MAX_FILE_BYTES,"ZIP 长度不支持（仅支持经典 ZIP/可随机访问文件）");}
        byte[] read(long offset,int count)throws IOException{
            require(offset>=0&&count>=0&&count<=MAX_CD&&offset<=size-count,"ZIP 读取范围无效");
            require(total+count<=32L*1024*1024,"预检元数据读取超过安全上限");
            ByteBuffer b=ByteBuffer.allocate(count);
            while(b.hasRemaining()){
                int n=channel.read(b,offset+b.position());
                if(n<=0)throw new Rejected("ZIP 无法随机访问或读取不完整");
            }
            total+=count;return b.array();
        }
    }
    private static int u16(byte[] b,int i){return (b[i]&255)|((b[i+1]&255)<<8);}
    private static long u32(byte[] b,int i){return (b[i]&255L)|((b[i+1]&255L)<<8)|((b[i+2]&255L)<<16)|((b[i+3]&255L)<<24);}
    private static String utf8(byte[] b)throws IOException{
        try{return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(b)).toString();}
        catch(Exception e){throw new Rejected("无效 UTF-8 元数据");}
    }
    private static Map<String,String> kv(String text)throws Rejected{
        require(!text.contains("\u0000"),"元数据含空字节");
        LinkedHashMap<String,String> map=new LinkedHashMap<>();
        for(String line:text.split("\n",-1)){
            line=line.stripTrailing();
            if(line.isEmpty())continue;
            int i=line.indexOf('=');
            require(i>0&&line.substring(0,i).matches("[A-Za-z0-9_.-]+")&&!line.contains("\r"),"元数据字段格式错误");
            require(map.putIfAbsent(line.substring(0,i),line.substring(i+1))==null,"重复元数据字段");
        }
        return map;
    }
    private static Map<String,Entry> directory(Reader r)throws IOException{
        int tail=(int)Math.min(r.size,65557);
        long start=r.size-tail;byte[] b=r.read(start,tail);int found=-1;
        for(int i=tail-22;i>=0;i--)if(u32(b,i)==0x06054b50L&&i+22+u16(b,i+20)==tail){
            require(found<0,"ZIP 结束记录不唯一");found=i;
        }
        require(found>=0,"ZIP 结束记录缺失");
        int count=u16(b,found+10);long bytes=u32(b,found+12),offset=u32(b,found+16);
        require(u16(b,found+4)==0&&u16(b,found+6)==0&&u16(b,found+8)==count&&count>0&&count!=65535,
            "不支持分卷/ZIP64");
        require(bytes>0&&bytes<=MAX_CD&&offset+bytes==start+found,"中央目录范围无效");
        byte[] cd=r.read(offset,(int)bytes);int cur=0;HashSet<String> names=new HashSet<>();Map<String,Entry> entries=new HashMap<>();
        for(int i=0;i<count;i++){
            require(cur<=cd.length-46&&u32(cd,cur)==0x02014b50L,"中央目录记录错误");
            int flags=u16(cd,cur+8),method=u16(cd,cur+10),n=u16(cd,cur+28),extra=u16(cd,cur+30),comment=u16(cd,cur+32);
            long crc=u32(cd,cur+16),compressed=u32(cd,cur+20),size=u32(cd,cur+24),local=u32(cd,cur+42);
            require(n>0&&cur+46L+n+extra+comment<=cd.length&&u16(cd,cur+34)==0,"非法中央目录条目");
            String name=utf8(Arrays.copyOfRange(cd,cur+46,cur+46+n));
            require(names.add(name),"ZIP 中有重复条目");
            if(REQUIRED.contains(name)){
                require((flags&1)==0&&(method==0||method==8)&&compressed>0&&size>0&&local<offset&&compressed<offset-local&&
                    compressed!=0xffff_ffffL&&size!=0xffff_ffffL&&local!=0xffff_ffffL,"必要条目无效");
                entries.put(name,new Entry(name,flags,method,crc,compressed,size,local));
            }
            cur+=46+n+extra+comment;
        }
        require(cur==cd.length&&entries.keySet().equals(REQUIRED),"缺少必要OTA条目或目录不一致");
        // Reject overlap between required entries, including local headers.
        ArrayList<long[]> intervals=new ArrayList<>();
        for(Entry e:entries.values()){
            long d=dataOffset(r,e);
            require(d+e.compressed()<=offset,"必要条目越过中央目录");
            intervals.add(new long[]{e.local(),d+e.compressed()});
        }
        intervals.sort(Comparator.comparingLong(x->x[0]));
        for(int i=1;i<intervals.size();i++)require(intervals.get(i-1)[1]<=intervals.get(i)[0],"必要条目重叠");
        return entries;
    }
    private static long dataOffset(Reader r,Entry e)throws IOException{
        byte[] h=r.read(e.local(),30);
        int n=u16(h,26),x=u16(h,28);
        require(u32(h,0)==0x04034b50L&&u16(h,6)==e.flags()&&u16(h,8)==e.method()&&n>0&&n<=1024,"本地ZIP头冲突");
        require(utf8(r.read(e.local()+30,n)).equals(e.name()),"本地ZIP条目名称不一致");
        if((e.flags()&8)==0)require(u32(h,14)==e.crc()&&u32(h,18)==e.compressed()&&u32(h,22)==e.size(),"本地ZIP尺寸/CRC不一致");
        long d=e.local()+30L+n+x;require(d<=r.size-e.compressed(),"ZIP 条目越界");
        return d;
    }
    private static byte[] small(Reader r,Entry e)throws IOException{
        require(e.size()<=SMALL&&e.compressed()<=SMALL,"必要小元数据超过限制");
        byte[] in=r.read(dataOffset(r,e),(int)e.compressed()),out;
        if(e.method()==0){require(e.size()==e.compressed(),"存储条目尺寸冲突");out=in;}
        else{
            Inflater inflater=new Inflater(true);out=new byte[(int)e.size()];
            try{
                inflater.setInput(in);int at=0;
                while(!inflater.finished()&&at<out.length){int n=inflater.inflate(out,at,out.length-at);if(n==0)break;at+=n;}
                require(inflater.finished()&&at==out.length&&inflater.getRemaining()==0,"小元数据解压长度不一致");
            }catch(java.util.zip.DataFormatException err){throw new Rejected("元数据压缩损坏");}
            finally{inflater.end();}
        }
        CRC32 crc=new CRC32();crc.update(out);
        require(crc.getValue()==e.crc(),"小元数据 CRC 不一致");return out;
    }
    private static byte[] hash(String s)throws Rejected{
        try{byte[] v=Base64.getDecoder().decode(s);require(v.length==32,"无效 SHA-256 声明");return v;}
        catch(IllegalArgumentException e){throw new Rejected("无效 SHA-256 声明");}
    }
    public static Preview inspect(FileChannel source,String filename)throws IOException{
        String target=targetForName(filename);Reader r=new Reader(source);
        Map<String,Entry> z=directory(r);Entry p=z.get(PAYLOAD);
        require(p.method()==0&&p.size()==p.compressed(),"payload.bin 必须为未加密、未压缩存储条目");
        Map<String,String> meta=kv(utf8(small(r,z.get(META))));
        String props=utf8(small(r,z.get(PROPS)));
        require(!props.stripTrailing().contains("\r")&&props.chars().allMatch(c->c==10||c==13||c>=32&&c<=126),"payload headers 含非法字符");
        Map<String,String> ph=kv(props);
        small(r,z.get(CARE)); // CRC only for small care_map; never hash/unzip large MCU/payload
        require("AB".equals(meta.get("ota-type"))&&List.of(meta.getOrDefault("pre-device","").split("\\|",-1)).contains("grasslte"),"不是 grasslte A/B OTA");
        for(String k:List.of("ota-downgrade","ota-wipe","ota-spl-downgrade"))
            require(!Set.of("yes","true","1").contains(meta.getOrDefault(k,"").toLowerCase(Locale.ROOT)),"不接受降级/清空数据 OTA");
        require(target.equals(meta.get("post-build-incremental")),"文件名与内部目标版本不一致");
        String build=meta.getOrDefault("post-build","");
        require(build.startsWith("xiaomi/grasslte/grasslte:")&&build.endsWith("/"+target+":user/release-keys"),"内部设备/构建指纹不匹配");
        require(ph.keySet().equals(Set.of("FILE_HASH","FILE_SIZE","METADATA_HASH","METADATA_SIZE")),"非原始四项 payload properties，拒绝额外引擎控制");
        hash(ph.get("FILE_HASH"));byte[] expected=hash(ph.get("METADATA_HASH"));
        require(number(ph.get("FILE_SIZE"),"载荷尺寸")==p.size(),"载荷尺寸不一致");
        long off=dataOffset(r,p);byte[] h=r.read(off,24);
        require(h[0]=='C'&&h[1]=='r'&&h[2]=='A'&&h[3]=='U',"CrAU 载荷头无效");
        ByteBuffer be=ByteBuffer.wrap(h).order(ByteOrder.BIG_ENDIAN);long version=be.getLong(4),manifest=be.getLong(12),signature=Integer.toUnsignedLong(be.getInt(20));
        require(version==2&&manifest>0&&manifest<MAX_HASH-24&&signature>0&&signature<=1024*1024,"载荷元数据头不支持");
        long unsigned=24+manifest,signed=unsigned+signature;
        require(number(ph.get("METADATA_SIZE"),"元数据尺寸")==unsigned&&signed<p.size(),"签名元数据尺寸冲突");
        boolean payloadSeen=false,metaSeen=false;
        for(String key:List.of("ota-property-files","ota-streaming-property-files")){
            for(String item:meta.getOrDefault(key,"").strip().split(",")){
                if(item.startsWith("payload.bin:")||item.startsWith("payload_metadata.bin:")){
                    String[] f=item.split(":",-1);
                    require(f.length==3&&number(f[1],"流式偏移")==off,"OTA 流式偏移冲突");
                    if(f[0].equals("payload.bin")){require(number(f[2],"流式载荷尺寸")==p.size(),"OTA 流式载荷尺寸冲突");payloadSeen=true;}
                    else{require(number(f[2],"流式元数据尺寸")==signed,"OTA 流式签名元数据尺寸冲突");metaSeen=true;}
                }
            }
        }
        require(payloadSeen&&metaSeen,"缺少可核对的流式偏移记录");
        try{
            MessageDigest sha=MessageDigest.getInstance("SHA-256");
            for(long pos=0;pos<unsigned;){int n=(int)Math.min(65536,unsigned-pos);sha.update(r.read(off+pos,n));pos+=n;}
            require(MessageDigest.isEqual(sha.digest(),expected),"小元数据 SHA-256 不一致");
        }catch(java.security.NoSuchAlgorithmException e){throw new IOException("SHA-256 unavailable",e);}
        require(source.size()==r.size,"预检时文件长度变化");
        long stamp=number(meta.get("post-timestamp"),"构建时间");String sdk=meta.get("post-sdk-level"),spl=meta.get("post-security-patch-level");
        number(sdk,"目标SDK");
        try{LocalDate.parse(spl);}catch(Exception e){throw new Rejected("目标安全补丁等级无效");}
        return new Preview(filename,target,build,sdk,spl,stamp,r.size,off,p.size(),unsigned,signed,MCU_EXPECTED.get(ph.get("FILE_HASH")),Map.copyOf(meta),r.total,props.stripTrailing());
    }
}