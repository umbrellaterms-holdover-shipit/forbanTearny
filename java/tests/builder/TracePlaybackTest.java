package builder;
import java.io.*;
import java.util.*;
public class TracePlaybackTest{
    static void check(boolean b,String s){if(!b)throw new AssertionError(s);}
    public static void main(String[] args)throws Exception{
        String token="0123456789abcdef0123456789abcdef";
        TraceModel m=new TraceModel(token);
        String prefix="BUILDER_TRACE "+token+" ";
        m.accept(prefix+"1 a PRODUCED 0 0 -1 -1");
        m.accept(prefix+"2 a PRODUCED 1 123 -1 -1");
        m.accept(prefix+"3 b.completed COMPLETED 1 234 88 88");
        m.accept(prefix+"4 b.completed COMPLETED 2 345 42 88");
        var capture=m.capture();check(capture.events().size()==4,"four observations");
        check(capture.frame(1).readings().get("a").count()==0,"idle first");
        check(capture.frame(2).readings().get("a").count()==1,"produced");
        check(!capture.frame(2).readings().containsKey("b.completed"),"unknown before observed");
        check(capture.frame(4).timing().get("b.completed").lastNanos()==42,"duration");
        check(capture.indexAt(capture.duration())==4,"index");
        m.accept(prefix+"5 a PRODUCED 2 456 -1 -1");check(capture.events().size()==4,"immutable capture");
        for(int i=6;i<4200;i++)m.accept(prefix+i+" a PRODUCED "+i+" "+i+" -1 -1");
        check(m.capture().events().size()==4096&&m.capture().evicted()>0,"bounded capture");
        ByteArrayOutputStream buf=new ByteArrayOutputStream();
        try(var t=new PortTrace(token,new PrintStream(buf,true,"UTF-8"))){
            var done=t.port("done",PortTrace.Kind.COMPLETED);t.start();done.completed(42);done.completed(18);t.close();t.await(2000);
        }
        TraceModel actual=new TraceModel(token);for(String s:buf.toString("UTF-8").split("\n"))actual.accept(s);
        check(actual.timing().get("done").lastNanos()==18&&actual.timing().get("done").maxNanos()==42,"actual duration trace");
        var p=BuilderProject.sample();
        check(WiringLayers.edges(p,WiringLayers.Layer.AUDIO).equals(Set.of("wire_b")),"audio layer");
        check(WiringLayers.edges(p,WiringLayers.Layer.DATA).equals(Set.of("wire_a","wire_c")),"numeric layer");
        check(WiringLayers.edges(p,WiringLayers.Layer.EVENT).size()==3,"event descendants");
        check(WiringLayers.edges(p,WiringLayers.Layer.TIME).isEmpty(),"no clock");
        System.out.println("TracePlaybackTest passed");
    }
}
