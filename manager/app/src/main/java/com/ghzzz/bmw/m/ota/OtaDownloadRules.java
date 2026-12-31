package com.ghzzz.bmw.m.ota;

import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.regex.Pattern;
import java.util.regex.Matcher;

/** Resume only if server confirms the exact same representation and complete requested byte range. */
public final class OtaDownloadRules {
    private OtaDownloadRules(){}
    private static final Pattern RANGE=Pattern.compile("bytes ([0-9]{1,11})-([0-9]{1,11})/([0-9]{1,11})");
    public record Resume(long total,String header,String validator){}
    public record Transfer(long total,long bytes,Resume resume){}
    public static boolean usable(Resume r){
        if(r==null||r.total()<=0||r.total()>OtaFormat.MAX_FILE_BYTES||r.validator()==null||r.validator().length()>256)return false;
        return ("ETag".equals(r.header())&&strongEtag(r.validator()))||
            ("Last-Modified".equals(r.header())&&modified(r.validator()));
    }
    private static boolean strongEtag(String s){
        return s!=null&&s.length()>=2&&s.length()<=256&&s.startsWith("\"")&&s.endsWith("\"")&&
            s.substring(1,s.length()-1).chars().allMatch(c->c>=33&&c<=126&&c!=34);
    }
    private static boolean modified(String s){
        if(s==null||s.length()>100)return false;
        try{ZonedDateTime.parse(s,DateTimeFormatter.RFC_1123_DATE_TIME);return true;}catch(Exception denied){return false;}
    }
    private static void require(boolean condition,String why)throws OtaFormat.Rejected{if(!condition)throw new OtaFormat.Rejected(why);}
    public static Transfer response(long offset,Resume saved,int code,long declaredLength,String range,String encoding,String etag,String modified)
        throws OtaFormat.Rejected {
        require(encoding==null||encoding.isEmpty()||encoding.equalsIgnoreCase("identity"),"服务器未提供原始 ZIP 字节流");
        require(declaredLength>0&&declaredLength<=OtaFormat.MAX_FILE_BYTES,"缺少可信数据长度或超出经典 ZIP 范围");
        if(offset==0){
            require(code==200&&(range==null||range.isEmpty()),"服务器未返回完整官方文件");
            Resume validator=strongEtag(etag)?new Resume(declaredLength,"ETag",etag):
                modified(modified)?new Resume(declaredLength,"Last-Modified",modified):new Resume(declaredLength,"","");
            return new Transfer(declaredLength,declaredLength,validator);
        }
        require(offset>0&&usable(saved)&&offset<saved.total(),"断点缺少可靠原服务器验证信息");
        require(code==206,"服务器没有接受安全续传，未追加字节");
        Matcher m=RANGE.matcher(range==null?"":range);
        require(m.matches(),"Content-Range 无效，未追加字节");
        long start=Long.parseLong(m.group(1)),end=Long.parseLong(m.group(2)),total=Long.parseLong(m.group(3));
        require(start==offset&&total==saved.total()&&end==total-1&&declaredLength==total-offset,"续传范围与已保存文件冲突");
        String actual="ETag".equals(saved.header())?etag:modified;
        require(saved.validator().equals(actual),"服务器版本已变或验证器缺失，未追加字节");
        return new Transfer(total,declaredLength,saved);
    }
}