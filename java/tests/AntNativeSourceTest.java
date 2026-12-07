package capabilities;
import java.util.*;
public final class AntNativeSourceTest {
    static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
    static Map<String,Object> reply(String reason,String content){return Map.of("choices",List.of(Map.of("finish_reason",reason,"message",Map.of("content",content))));}
    public static void main(String[] args){
        var messages=List.of(Map.of("role","user","content","write Java"));
        var nativeRequest=AntInference.requestBody("fixture/model",messages,16384,true);
        check(!nativeRequest.containsKey("response_format")&&nativeRequest.get("max_tokens").equals(16384),"Native request still constrained to JSON or fixed tokens");
        check(AntInference.requestBody("fixture/model",messages,2048,false).containsKey("response_format"),"Legacy tools lost JSON");
        var withoutReasoning=AntInference.requestBody("fixture/model",messages,16384,true,false);
        check(withoutReasoning.get("reasoning").equals(Map.of("enabled",false))&&withoutReasoning.get("max_tokens").equals(16384),"Writer reasoning toggle changed allowance or did not disable reasoning");
        check(nativeRequest.get("reasoning").equals(Map.of("effort","low")),"Default reasoning changed");
        String a="java/src/A.java",b="java/tests/B.java",source="class A { String s = \"quoted\"; }\n";
        check(AntNativeSource.source(a,reply("stop",source)).equals(source),"Native source changed");
        try{AntNativeSource.source(a,reply("length",source));throw new AssertionError("Truncated source accepted");}catch(IllegalArgumentException expected){}
        String fence="\u0060\u0060\u0060";
        check(AntNativeSource.source(a,reply("stop",fence+"java\n"+source+fence)).equals(source),"Single fenced source discarded");
        check(AntNativeSource.source(a,reply("stop"," \r\n"+fence+"java\r\nclass A {}\r\n"+fence+"\r\n")).equals("class A {}\r\n"),"CRLF source changed");
        check(AntNativeSource.source("docs/A.md",reply("stop",fence+"java\n"+source+fence)).equals(fence+"java\n"+source+fence),"Markdown content stripped");
        for(String bad:List.of(fence+"java\n"+source, fence+"java\n"+source+fence+"\nCommentary",fence+"java\n"+source+fence+"\n"+fence+"java\n"+source+fence)){
            try{AntNativeSource.source(a,reply("stop",bad));throw new AssertionError("Ambiguous wrapper accepted");}catch(IllegalArgumentException expected){}
        }
        var retry=AntNativeSource.retryFeedback(a,reply("length",source),"Output token allowance exhausted before completion",8192);
        check(retry.get("previous_visible_output").equals(source)&&retry.get("max_output_tokens").equals(8192)&&retry.get("destination").equals(a),"Lost rejected visible source or allowance");
        var empty=AntNativeSource.retryFeedback(a,reply("length",""),"Output token allowance exhausted before completion",8192);
        check(!empty.containsKey("previous_visible_output")&&empty.get("instruction").toString().contains("no visible source"),"Empty reply not explained");
        check(AntNativeSource.destination(List.of(a,b),List.of(b),Map.of(),0).equals(b),"Missing target");
        check(AntNativeSource.destination(List.of(a,b),List.of(),Map.of("diagnostics","<source>/java/tests/B.java:5: error: missing symbol"),0).equals(b),"Diagnostic repair target");
        System.out.println("AntNativeSourceTest passed");
    }
}
