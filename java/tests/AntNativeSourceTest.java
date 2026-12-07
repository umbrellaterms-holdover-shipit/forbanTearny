package capabilities;
import java.util.*;
public final class AntNativeSourceTest {
    static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
    static Map<String,Object> reply(String reason,String content){return Map.of("choices",List.of(Map.of("finish_reason",reason,"message",Map.of("content",content))));}
    public static void main(String[] args)throws Exception{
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
        var thought=Map.<String,Object>of("choices",List.of(Map.of("finish_reason","length","message",Map.of("content","","reasoning","Draft implementation: class A {}"))),"usage",Map.of("completion_tokens_details",Map.of("reasoning_tokens",8192)));
        check(AntNativeHistory.reasoning(thought).contains("class A")&&AntNativeHistory.reasoningTokens(thought)==8192L,"Empty output lost reasoning");
        var detail=Map.of("choices",List.of(Map.of("message",Map.of("reasoning_details",List.of(Map.of("type","reasoning.encrypted","text","secret-state"),Map.of("type","reasoning.text","text","useful note"))))));
        check(AntNativeHistory.reasoning(detail).contains("useful note")&&!AntNativeHistory.reasoning(detail).contains("secret-state"),"Reasoning details extraction");
        check(AntNativeHistory.reasoningTokens(detail)==null,"Invented missing token count");
        var folder=java.nio.file.Files.createTempDirectory("ant-history-");
        try{
            var history=new AntNativeHistory(folder,List.of(a,b));
            history.response(a,thought,"output_rejection","Output token allowance exhausted",8192);
            var good=Map.of("choices",List.of(Map.of("finish_reason","stop","message",Map.of("content",source,"reasoning_content","Preserve existing API"))));
            history.response(b,good,"source_response","Accepted by parser",8192);
            var next=java.nio.file.Files.createDirectory(folder.resolve("next"));
            AntNativeHistory.carry(folder,next);
            var restored=new AntNativeHistory(next,List.of(a,b));
            String prompt=restored.prompt(a);
            check(prompt.contains("Draft implementation: class A")&&prompt.contains("Preserve existing API")&&prompt.contains("8192")&&prompt.contains("Output token allowance exhausted"),"Lost prior response reasoning on resume");
            check(prompt.length()<=AntNativeHistory.PROMPT_CHARS,"Unbounded history");
            var priorArchive=folder.resolve("prior.jsonl");
            AntInference.append(priorArchive,Map.of("event","job_start","job",Map.of("id","fixture")));
            AntInference.append(priorArchive,Map.of("event","native_assignment","destination",a));
            AntInference.append(priorArchive,Map.of("event","request","body",Map.of("max_tokens",8192)));
            AntInference.append(priorArchive,Map.of("event","response","raw",shared.Json.write(thought)));
            AntInference.append(priorArchive,Map.of("event","invalid_native_source","reason","Recovered rejection"));
            restored.recoverArchive(priorArchive,"fixture");
            check(restored.prompt(a).contains("Recovered rejection"),"Archived rejected reasoning not recovered");
            check(AntManagementReport.category("Three unusable native source responses: Output token allowance exhausted before completion").equals("output_token_limit"),"Token limit mislabeled as spending");
        }finally{AntWorkspace.removeTree(folder);}
        check(!AntWorkspace.meaningfulChange(a,source.getBytes(java.nio.charset.StandardCharsets.UTF_8),source.stripTrailing().getBytes(java.nio.charset.StandardCharsets.UTF_8)),"Newline-only change accepted");
        check(AntWorkspace.meaningfulChange(a,source.getBytes(java.nio.charset.StandardCharsets.UTF_8),"class A { int x; }".getBytes(java.nio.charset.StandardCharsets.UTF_8)),"Real Java change ignored");
        String passage="java/src/capabilities/PassageMaterial.java";
        String protectedPath="java/src/capabilities/AntColony.java";
        String privatePath="java/src/shared/PlaygroundCredentials.java";
        var selected=AntJavaContext.select(List.of(passage,protectedPath,privatePath),"java/src/capabilities/Recipes.java",
            "cannot find symbol: method fromText; location: class PassageMaterial", "PassageMaterial AntColony PlaygroundCredentials");
        check(selected.equals(List.of(passage)),"Diagnostic lookup failed or exposed protected files");
        var checkout=java.nio.file.Files.createTempDirectory("ant-context-");
        try{
            var target="java/src/capabilities/Recipes.java";
            var f=checkout.resolve(passage);java.nio.file.Files.createDirectories(f.getParent());
            java.nio.file.Files.writeString(f,"package capabilities; public class PassageMaterial { public static PassageMaterial of(String s){return null;} }");
            AntWorkspace.git(checkout,"init","-q");
            AntWorkspace.git(checkout,"add",passage);
            AntWorkspace.git(checkout,"-c","user.name=Fixture","-c","user.email=fixture@example.invalid","commit","-qm","fixture");
            var work=AntWorkspace.live(checkout,AntWorkspace.revision(checkout),List.of(target),checkout.resolve(".worker-ants/test"));
            String context=AntJavaContext.gather(work,target,"location: class PassageMaterial","",new HashSet<>());
            check(context.contains("PassageMaterial of(String s)")&&work.evidence.contains(passage),"Real factory method not supplied");
            try{work.check(passage,true);throw new AssertionError("Lookup granted write access");}catch(IllegalArgumentException expected){}
            try{work.current(passage);throw new AssertionError("Lookup widened model read tool scope");}catch(IllegalArgumentException expected){}
        }finally{AntWorkspace.removeTree(checkout);}
        String original="class A {\n    int x=1;\n    int y=2;\n}\n";
        check(AntNativeEdit.apply(original,"@@ REPLACE 2 3 @@\n    int x=7;\n@@ END @@").equals("class A {\n    int x=7;\n    int y=2;\n}\n"),"Single native edit corrupted untouched lines");
        check(AntNativeEdit.apply(original,"@@ REPLACE 2 2 @@\n    int z=3;\n@@ END @@\n@@ REPLACE 3 4 @@\n@@ END @@").equals("class A {\n    int z=3;\n    int x=1;\n}\n"),"Insertion/deletion or snapshot line coordinates wrong");
        check(AntNativeEdit.apply(original,"NO_CHANGE").equals(original),"No-change modified source");
        check(AntNativeEdit.apply("a\r\nb\r\n","@@ REPLACE 2 3 @@\nc\n@@ END @@").equals("a\r\nc\r\n"),"CRLF preservation");
        check(AntNativeEdit.apply("a","@@ REPLACE 2 2 @@\nb\n@@ END @@").equals("a\nb\n"),"EOF insertion");
        check(AntNativeEdit.numbered(original).contains("5 | [EOF"),"Wrong EOF line");
        for(String bad:List.of(original,"@@ REPLACE 2 9 @@\nx\n@@ END @@","@@ REPLACE 2 3 @@\nx","@@ REPLACE 2 4 @@\nx\n@@ END @@\n@@ REPLACE 3 4 @@\ny\n@@ END @@")){
            try{AntNativeEdit.apply(original,bad);throw new AssertionError("Invalid edit accepted");}catch(IllegalArgumentException expected){}
        }
        System.out.println("AntNativeSourceTest passed");
    }
}
