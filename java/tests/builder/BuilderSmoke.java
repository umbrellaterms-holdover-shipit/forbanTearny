package builder;

import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.io.*;

public final class BuilderSmoke {
    static void check(boolean b,String message){if(!b)throw new AssertionError(message);}
    public static void main(String[] args)throws Exception{
        String token="0123456789abcdef0123456789abcdef";
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        var model=new TraceModel(token);
        try(var trace=new PortTrace(token,new PrintStream(bytes,true,"UTF-8"))){
            var a=trace.port("a",PortTrace.Kind.PRODUCED);
            trace.port("idle",PortTrace.Kind.ACCEPTED);
            trace.start();for(int i=0;i<100000;i++)a.activity();
            trace.close();trace.await(2000);
        }
        for(String line:bytes.toString("UTF-8").split("\n"))model.accept(line);
        check(model.readings().get("a").count()==100000,"aggregate count");
        check(model.readings().get("idle").count()==0,"idle registered");
        model.accept("BUILDER_TRACE ffffffffffffffffffffffffffffffff 999 a PRODUCED 5 1");
        check(model.discarded()==1,"wrong token rejected");
        Path root=Files.createTempDirectory("builder space \u03bb ");
        var jdk=JavaBuild.discover();
        var build=JavaBuild.compile(BuilderExample.spec(root,BuilderExample.SOURCE),jdk,new JavaBuild.Control());
        check(build.success(),build.diagnostics());
        var cached=JavaBuild.compile(BuilderExample.spec(root,BuilderExample.SOURCE),jdk,new JavaBuild.Control(),build.build());
        check(cached.success()&&cached.build().directory().equals(build.build().directory()),"same inputs reuse output");
        var bad=JavaBuild.compile(BuilderExample.spec(root,"public class PulseGarden { nope }"),jdk,new JavaBuild.Control());
        check(!bad.success()&&Files.exists(build.build().classes().resolve("PulseGarden.class")),"failed build preserves good");
        check(!bad.entries().isEmpty()&&bad.entries().get(0).line()==1,"structured diagnostics");
        var live=new TraceModel(token);var control=new JavaBuild.Control();
        Process p=JavaBuild.launch(build.build(),token,live::accept,control);
        try{
            long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(8);
            while(System.nanoTime()<deadline){
                var v=live.readings().get("sink.in");
                if(v!=null&&v.count()>=4)break;
                Thread.sleep(25);
            }
            var v=live.readings();
            check(v.get("sink.in")!=null&&v.get("sink.in").count()>=4,"actual compiled receiver");
            check(v.get("source.idle").count()==0,"actual idle");
            check(v.get("reject.in").count()>0&&v.get("edge.b").count()>0,"failed branch");
            check(v.get("source.value").count()>=4&&v.get("transform.out").count()>=4,"independent outputs");
        }finally{control.cancel();check(p.waitFor(5,TimeUnit.SECONDS),"cancel child");}
        try(var walk=Files.walk(root)){for(Path path:walk.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(path);}
        System.out.println("BuilderSmoke passed");
    }
}
