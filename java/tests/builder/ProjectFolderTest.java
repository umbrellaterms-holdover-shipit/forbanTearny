package builder;
import java.nio.file.*;
import java.util.*;
public final class ProjectFolderTest {
    static void check(boolean condition,String message){if(!condition)throw new AssertionError(message);}
    public static void main(String[] args)throws Exception{
        var base=BuilderProject.sample();
        var part=base.fragment(Set.of("frequency","oscillator","waveform"),"Wave fragment");
        check(part.nodes().size()==3&&part.wires().size()==2,"internal wiring only");
        var insert=base.insert(part,20,20);
        check(insert.ids().size()==3&&insert.project().nodes().size()==7&&insert.project().wires().size()==5,"copy and internal links");
        check(Collections.disjoint(insert.ids(),base.nodes().stream().map(BuilderProject.Node::id).toList()),"fresh IDs");
        check(insert.project().removeAll(insert.ids()).equals(base),"bulk remove");
        Path root=ProjectFolder.initialize(Files.createTempDirectory("builder-folder"));
        try{
            ProjectFolder.save(root,base);check(ProjectFolder.load(root).equals(base),"save load");
            Path custom=root.resolve("src/UserFunctions.java");Files.writeString(custom,"public class UserFunctions { public static double transform(double x){return x+1;} }");
            ProjectFolder.generate(root,base);ProjectFolder.generate(root,base.rename("Other"));
            check(Files.readString(custom).contains("x+1"),"handwritten retained");
            var p=BuilderProject.empty().add(BuilderProject.Kind.CONSTANT,0,0).add(BuilderProject.Kind.CUSTOM,0,0).add(BuilderProject.Kind.NUMBER,100,100);
            p=p.connect(p.nodes().get(0).id(),p.nodes().get(1).id()).connect(p.nodes().get(1).id(),p.nodes().get(2).id());
            var result=JavaBuild.compile(ProjectFolder.spec(root,p),JavaBuild.discover(),new JavaBuild.Control());
            check(result.success(),result.diagnostics());
            Path generated=root.resolve("generated/DesignedApp.java");Files.writeString(generated,"manual edit");
            try{ProjectFolder.generate(root,p);throw new AssertionError("overwrote generated edit");}catch(java.io.IOException expected){}
            check(Files.readString(generated).equals("manual edit"),"manual edit preserved");
        }finally{try(var walk=Files.walk(root)){for(Path f:walk.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(f);}}
        System.out.println("ProjectFolderTest passed");
    }
}
