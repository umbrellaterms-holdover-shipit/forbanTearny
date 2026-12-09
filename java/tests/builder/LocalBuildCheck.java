package builder;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
public final class LocalBuildCheck {
    static void require(boolean b,String m){if(!b)throw new AssertionError(m);}
    public static void main(String[] args)throws Exception{
        Path root=Files.createTempDirectory("builder compile space "),dep=Files.createDirectory(root.resolve("dep"));
        Path dependency=dep.resolve("asset.txt");Files.writeString(dependency,"a");
        String suffix=System.getProperty("os.name","").toLowerCase(Locale.ROOT).startsWith("windows")?".exe":"";
        var jdk=JavaBuild.selected(Path.of(System.getProperty("java.home"),"bin","javac"+suffix));
        var spec=new JavaBuild.Spec(root.resolve("builds"),Map.of("App.java","public class App {public static void main(String[] args){System.out.println(42);}}"),List.of(dep),"App");
        var first=JavaBuild.compile(spec,jdk,new JavaBuild.Control());require(first.success(),first.diagnostics());
        var cached=JavaBuild.compile(spec,jdk,new JavaBuild.Control(),first.build());require(cached.build().equals(first.build()),"not cached");
        var output=new LinkedBlockingQueue<String>();var p=JavaBuild.launch(first.build(),"",output::add,new JavaBuild.Control());require(p.waitFor(5,TimeUnit.SECONDS)&&p.exitValue()==0,"child failed");require("42".equals(output.poll(2,TimeUnit.SECONDS)),"output");
        var bad=JavaBuild.compile(new JavaBuild.Spec(spec.workspace(),Map.of("App.java","public class App {int x=;}"),List.of(dep),"App"),jdk,new JavaBuild.Control(),first.build());require(!bad.success()&&bad.entries().size()==1,"diagnostic");
        require(Files.exists(first.build().classes().resolve("App.class")),"old build lost");
        Files.writeString(dependency,"b");try{JavaBuild.launch(first.build(),"",output::add,new JavaBuild.Control());throw new AssertionError("stale launched");}catch(java.io.IOException expected){}
        var changed=JavaBuild.compile(spec,jdk,new JavaBuild.Control(),first.build());require(changed.success()&&!changed.build().directory().equals(first.build().directory()),"dependency change not rebuilt");
        System.out.println("LocalBuildCheck passed: actual compile, cached build, launch, diagnostics, stale dependency rejection, rebuild");
    }
}
