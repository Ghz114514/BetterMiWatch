package com.ghzzz.bmw.m.ota;
import org.junit.Test;
import static org.junit.Assert.*;
public class OtaDownloadRulesTest {
    private void denied(Throwing a)throws Exception{try{a.call();fail("unsafe download accepted");}catch(OtaFormat.Rejected expected){}}
    interface Throwing{void call()throws Exception;}
    @Test public void freshDownloadRequiresExactRawLength()throws Exception{
        var t=OtaDownloadRules.response(0,null,200,1000,null,"identity","\"etag-a\"",null);
        assertEquals(1000,t.total());assertTrue(OtaDownloadRules.usable(t.resume()));
        denied(()->OtaDownloadRules.response(0,null,302,1000,null,null,null,null));
        denied(()->OtaDownloadRules.response(0,null,200,-1,null,null,null,null));
        denied(()->OtaDownloadRules.response(0,null,200,1000,null,"gzip",null,null));
    }
    @Test public void strictResumeCannotAppendChangedRepresentationOrWrongRange()throws Exception{
        var s=new OtaDownloadRules.Resume(1000,"ETag","\"etag-a\"");
        assertEquals(600,OtaDownloadRules.response(400,s,206,600,"bytes 400-999/1000",null,"\"etag-a\"",null).bytes());
        denied(()->OtaDownloadRules.response(400,s,200,1000,null,null,"\"etag-a\"",null));
        denied(()->OtaDownloadRules.response(400,s,206,600,"bytes 401-999/1000",null,"\"etag-a\"",null));
        denied(()->OtaDownloadRules.response(400,s,206,600,"bytes 400-999/1001",null,"\"etag-a\"",null));
        denied(()->OtaDownloadRules.response(400,s,206,600,"bytes 400-999/1000",null,"\"etag-b\"",null));
        denied(()->OtaDownloadRules.response(400,s,206,600,"bytes 400-999/1000",null,null,null));
    }
    @Test public void missingValidatorDisablesResumeAndLastModifiedFallbackIsExact()throws Exception{
        var a=OtaDownloadRules.response(0,null,200,1000,null,null,"W/\"weak\"",null);
        assertFalse(OtaDownloadRules.usable(a.resume()));
        denied(()->OtaDownloadRules.response(1,a.resume(),206,999,"bytes 1-999/1000",null,null,null));
        String date="Tue, 22 Dec 2026 12:00:00 GMT";
        var b=OtaDownloadRules.response(0,null,200,1000,null,null,null,date);
        assertTrue(OtaDownloadRules.usable(b.resume()));
        assertEquals(999,OtaDownloadRules.response(1,b.resume(),206,999,"bytes 1-999/1000",null,null,date).bytes());
    }
}