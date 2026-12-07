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
        String a="java/src/A.java",b="java/tests/B.java",source="class A { String s = \"quoted\"; }\n";
        check(AntNativeSource.source(a,reply("stop",source)).equals(source),"Native source changed");
        try{AntNativeSource.source(a,reply("length",source));throw new AssertionError("Truncated source accepted");}catch(IllegalArgumentException expected){}
        try{AntNativeSource.source(a,reply("stop","\u0060\u0060\u0060java\n"+source+"\u0060\u0060\u0060"));throw new AssertionError("Fence accepted");}catch(IllegalArgumentException expected){}
        check(AntNativeSource.destination(List.of(a,b),List.of(b),Map.of(),0).equals(b),"Missing target");
        check(AntNativeSource.destination(List.of(a,b),List.of(),Map.of("diagnostics","<source>/java/tests/B.java:5: error: missing symbol"),0).equals(b),"Diagnostic repair target");
        System.out.println("AntNativeSourceTest passed");
    }
}
