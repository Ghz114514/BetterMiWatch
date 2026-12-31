package com.ghzzz.bmw.m.ota;

import org.junit.Test;
import org.junit.Rule;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;
import java.io.*;
import java.nio.*;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.zip.*;

public class OtaFormatTest {
    @Rule public TemporaryFolder folder=new TemporaryFolder();
    private static final String TARGET="OS4.0.202.0.VOFAECNXM";
    private static final String FILE="grasslte-ota_full-"+TARGET+"-user-15.0-d77f46bab5.zip";
    private static final String SOURCE="OS4.0.196.0.VOFAECNXM";
    private static final String FP="xiaomi/grasslte/grasslte:15/AP3A.240905.015.A2/";
    private static final OtaFormat.Device DEVICE=new OtaFormat.Device("grasslte",SOURCE,FP+SOURCE+":user/release-keys",35,1796319744L,"2024-09-05");
    private String url(){return "https://"+OtaFormat.HOST+"/"+TARGET+"/"+FILE;}
    private void denied(Throwing action)throws Exception{try{action.call();fail("unsafe input accepted");}catch(OtaFormat.Rejected expected){}}
    interface Throwing{void call()throws Exception;}
    @Test public void exactOfficialUrlAndVersionGuard()throws Exception{
        assertEquals(TARGET,OtaFormat.official(url()).target());
        for(String bad:new String[]{
            url().replace("https://","http://"),url().replace(OtaFormat.HOST,OtaFormat.HOST+".evil.test"),
            url().replace("https://","https://user@"),url()+"?token=x",url()+"#fragment",
            url().replace(OtaFormat.HOST,OtaFormat.HOST+":443"),url().replace("/"+TARGET+"/","/OS4.0.999.0.VOFAECNXM/"),
            url().replace("grasslte","grass"),url().replace("grasslte","%67rasslte")
        })denied(()->OtaFormat.official(bad));
        OtaFormat.checkTarget(DEVICE,TARGET);
        denied(()->OtaFormat.checkTarget(DEVICE,SOURCE));
        denied(()->OtaFormat.checkTarget(DEVICE,"OS3.0.202.0.VOFAECNXM"));
        denied(()->OtaFormat.checkTarget(DEVICE,"OS4.0.203.0.VOFACNXM"));
    }
    private static String hash(byte[] b)throws Exception{return Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(b));}
    private static void put(ZipOutputStream z,String name,byte[] value,boolean stored)throws IOException{
        ZipEntry e=new ZipEntry(name);e.setTime(1700000000000L);
        if(stored){CRC32 c=new CRC32();c.update(value);e.setMethod(ZipEntry.STORED);e.setSize(value.length);e.setCompressedSize(value.length);e.setCrc(c.getValue());}
        z.putNextEntry(e);z.write(value);z.closeEntry();
    }
    private Path fixture(boolean compressed,boolean wrongHash,boolean extraControl,boolean wrongOffset,boolean noCare,String spl,int sdk)throws Exception{
        byte[] m="mock manifest".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        byte[] unsigned=ByteBuffer.allocate(24+m.length).order(ByteOrder.BIG_ENDIAN).put(new byte[]{'C','r','A','U'}).putLong(2).putLong(m.length).putInt(3).put(m).array();
        byte[] full=ByteBuffer.allocate(unsigned.length+10).put(unsigned).put(new byte[]{1,2,3,4,5,6,7,8,9,10}).array();
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        try(ZipOutputStream z=new ZipOutputStream(bytes)){
            put(z,"payload.bin",full,!compressed);
            byte[] h=bytes.toByteArray();
            int offset=30+(h[26]&255)+((h[27]&255)<<8)+(h[28]&255)+((h[29]&255)<<8);
            if(wrongOffset)offset++;
            String metadata="ota-property-files=payload.bin:"+offset+":"+full.length+",payload_metadata.bin:"+offset+":"+(unsigned.length+3)+"\n"+
                "ota-type=AB\npre-device=grasslte\npost-build="+FP+TARGET+":user/release-keys\npost-build-incremental="+TARGET+
                "\npost-timestamp=1797949187\npost-sdk-level="+sdk+"\npost-security-patch-level="+spl+"\n";
            String props="FILE_HASH="+hash(full)+"\nFILE_SIZE="+full.length+"\nMETADATA_HASH="+hash(wrongHash?full:unsigned)+
                "\nMETADATA_SIZE="+unsigned.length+"\n"+(extraControl?"POWERWASH=1\n":"");
            put(z,"META-INF/com/android/metadata",metadata.getBytes(java.nio.charset.StandardCharsets.UTF_8),false);
            put(z,"payload_properties.txt",props.getBytes(java.nio.charset.StandardCharsets.US_ASCII),false);
            if(!noCare)put(z,"care_map.pb",new byte[]{2,3,4},false);
            put(z,"mcu_res_ota.zip",new byte[]{5,6,7},true);
        }
        Path path=folder.newFile().toPath();Files.write(path,bytes.toByteArray());return path;
    }
    private OtaFormat.Preview preview(Path p,String filename)throws Exception{
        try(FileChannel c=FileChannel.open(p,StandardOpenOption.READ)){return OtaFormat.inspect(c,filename);}
    }
    @Test public void correctStructureAndNoMcuClaimForUnknownHash()throws Exception{
        var p=preview(fixture(false,false,false,false,false,"2024-09-05",35),FILE);
        assertEquals(TARGET,p.target());assertEquals(41L,p.payloadOffset());assertNull(p.expectedMcuMd5());
        OtaFormat.checkCompatibility(DEVICE,p);
        denied(()->OtaFormat.checkCompatibility(new OtaFormat.Device("grasslte",TARGET,p.fingerprint(),35,1797949187L,"2024-09-05"),p));
        denied(()->OtaFormat.checkCompatibility(new OtaFormat.Device("grass",SOURCE,DEVICE.fingerprint(),35,1796319744L,"2024-09-05"),p));
    }
    @Test public void unsafeZipAndMetadataRejected()throws Exception{
        denied(()->preview(fixture(true,false,false,false,false,"2024-09-05",35),FILE));
        denied(()->preview(fixture(false,true,false,false,false,"2024-09-05",35),FILE));
        denied(()->preview(fixture(false,false,true,false,false,"2024-09-05",35),FILE));
        denied(()->preview(fixture(false,false,false,true,false,"2024-09-05",35),FILE));
        denied(()->preview(fixture(false,false,false,false,true,"2024-09-05",35),FILE));
        denied(()->preview(fixture(false,false,false,false,false,"2024-09-05",35),FILE.replace("202.0","203.0")));
    }
    @Test public void sdkSplAndBuildTimeMustNotDowngrade()throws Exception{
        var p=preview(fixture(false,false,false,false,false,"2024-08-01",34),FILE);
        denied(()->OtaFormat.checkCompatibility(DEVICE,p));
        var q=preview(fixture(false,false,false,false,false,"2024-08-01",35),FILE);
        denied(()->OtaFormat.checkCompatibility(DEVICE,q));
        var r=preview(fixture(false,false,false,false,false,"2024-09-05",35),FILE);
        denied(()->OtaFormat.checkCompatibility(new OtaFormat.Device("grasslte",SOURCE,DEVICE.fingerprint(),35,1799999999L,"2024-09-05"),r));
    }
}