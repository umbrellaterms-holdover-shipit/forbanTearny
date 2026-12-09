package builder;
import java.util.*;
import java.nio.file.*;
public final class ModuleTest{
    static void check(boolean b,String s){if(!b)throw new AssertionError(s);}
    public static void main(String[] args)throws Exception{
        var base=BuilderProject.sample();
        var inner=base.group(Set.of("oscillator","waveform"),"Oscillator module");
        check(inner.groups().size()==1&&inner.boundaries().size()==1,"one crossing");
        var nested=inner.group(Set.of("frequency","oscillator","waveform"),"Instrument");
        check(nested.groups().size()==2&&nested.boundaries().size()==2,"nested boundaries");
        check(ProjectIO.decode(ProjectIO.encode(nested)).equals(nested),"persist modules");
        var copy=BuilderProject.empty().insert(nested,0,0).project();
        check(copy.groups().size()==2&&copy.boundaries().size()==2,"copy modules");
        check(nested.remove("oscillator").groups().size()==2,"delete retains remaining members");
        check(inner.ungroup(inner.groups().get(0).id()).equals(base),"ungroup");
        Path root=Files.createTempDirectory("builder-module");
        try{
            var result=JavaBuild.compile(ProjectGenerator.spec(root,nested),JavaBuild.discover(),new JavaBuild.Control());
            check(result.success(),result.diagnostics());
            if(!java.awt.GraphicsEnvironment.isHeadless()){
                var control=new JavaBuild.Control();String token="0123456789abcdef0123456789abcdef";var trace=new TraceModel(token);
                var child=JavaBuild.launch(result.build(),token,trace::accept,control);
                try{
                    long deadline=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(8);
                    while(System.nanoTime()<deadline&&!nested.boundaries().stream().allMatch(b->trace.readings().containsKey(b.port())&&trace.readings().get(b.port()).count()>0))Thread.sleep(25);
                    check(nested.boundaries().stream().allMatch(b->trace.readings().containsKey(b.port())&&trace.readings().get(b.port()).count()>0),"actual module boundary trace");
                }finally{control.cancel();child.waitFor(5,java.util.concurrent.TimeUnit.SECONDS);}
            }
        }finally{try(var walk=Files.walk(root)){for(Path p:walk.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(p);}}
        System.out.println("ModuleTest passed");
    }
}
