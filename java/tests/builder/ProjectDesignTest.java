package builder;

import java.nio.file.*;
import java.util.*;

public final class ProjectDesignTest {
    static void check(boolean b,String why){if(!b)throw new AssertionError(why);}
    static void rejects(Runnable r){try{r.run();throw new AssertionError("Expected rejection");}catch(IllegalArgumentException expected){}}
    public static void main(String[] args)throws Exception{
        BuilderProject p=BuilderProject.sample();
        check(p.equals(ProjectIO.decode(ProjectIO.encode(p))),"design round trip");
        Path f=Files.createTempFile("builder-project",".json");
        try{ProjectIO.save(f,p);check(ProjectIO.load(f).equals(p),"atomic file round trip");}finally{Files.deleteIfExists(f);}
        String code=ProjectGenerator.generate(p);
        check(code.equals(ProjectGenerator.generate(p))&&code.contains("NativeTones.mix(1024")&&code.contains("wire_wire_a.activity()")&&code.contains("in_oscillator.activity()"),"deterministic real source/trace");
        check(p.missingInputs().isEmpty(),"sample complete");
        check(p.rename("New name").nodes().equals(p.nodes()),"rename preserves identities");
        var renamed=p.replace(p.node("frequency").properties("A \"quote\" \\u000a\n next",440));
        check(renamed.node("frequency").id().equals("frequency"),"stable id");
        check(ProjectIO.decode(ProjectIO.encode(renamed)).equals(renamed),"literal round trip");
        var history=new ProjectHistory(p);history.change(renamed);history.undo();check(history.current().equals(p),"undo");history.redo();check(history.current().equals(renamed),"redo");
        rejects(()->p.connect("oscillator","number"));
        rejects(()->p.connect("frequency","number"));
        var missing=p.remove("wire_a");check(missing.missingInputs().contains("oscillator"),"required input");
        var q=BuilderProject.empty().add(BuilderProject.Kind.GAIN,0,0).add(BuilderProject.Kind.GAIN,0,0);
        String a=q.nodes().get(0).id(),b=q.nodes().get(1).id();var q2=q.connect(a,b);rejects(()->q2.connect(b,a));
        rejects(()->ProjectIO.decode(ProjectIO.encode(p).replace("\"version\":1","\"version\":2")));
        Path root=Files.createTempDirectory("builder-generated");
        try{
            var result=JavaBuild.compile(ProjectGenerator.spec(root,renamed),JavaBuild.discover(),new JavaBuild.Control());
            check(result.success(),result.diagnostics());
            check(Files.isRegularFile(result.build().classes().resolve("DesignedApp.class")),"real generated app compiled");
            if(!java.awt.GraphicsEnvironment.isHeadless()){
                var control=new JavaBuild.Control();String token="0123456789abcdef0123456789abcdef";var trace=new TraceModel(token);
                Process child=JavaBuild.launch(result.build(),token,trace::accept,control);
                try{
                    long deadline=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(8);
                    while(!trace.readings().containsKey("waveform.in")&&System.nanoTime()<deadline)Thread.sleep(25);
                    while(trace.readings().getOrDefault("waveform.in",new TraceModel.Reading("",PortTrace.Kind.ACCEPTED,0,0,0)).count()==0&&System.nanoTime()<deadline)Thread.sleep(25);
                    check(trace.readings().get("waveform.in").count()>0,"actual initial waveform input");
                }finally{control.cancel();child.waitFor(5,java.util.concurrent.TimeUnit.SECONDS);}
            }
        }finally{try(var walk=Files.walk(root)){for(Path path:walk.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(path);}}
        System.out.println("ProjectDesignTest passed");
    }
}
