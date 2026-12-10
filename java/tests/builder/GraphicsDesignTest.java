package builder;

import shared.SceneMesh;
import java.util.*;
import java.nio.file.*;

/** Headless contract test; optional actual compile/run with installed native dependencies. */
public final class GraphicsDesignTest {
    static void check(boolean b,String why){if(!b)throw new AssertionError(why);}
    public static void main(String[] args)throws Exception{
        var project=BuilderProject.graphicsSample();
        check(project.missingInputs().isEmpty(),"connected design");
        check(ProjectIO.decode(ProjectIO.encode(project)).equals(project),"persist native scene");
        String source=ProjectGenerator.generate(project);
        check(source.contains("NativeScene.run")&&source.contains("SwingUtilities.invokeAndWait")&&source.contains("app.swap_scene::completed")&&source.contains("app.publish_scene(frame)"),"real render and trace calls");
        check(!ProjectGenerator.generate(BuilderProject.sample()).contains("NativeScene"),"Swing-only build independent");
        check(NativeClasspath.forProject(BuilderProject.sample()).size()==1,"no graphics dependency for Swing");
        try{project.add(BuilderProject.Kind.GL_VIEWPORT,0,0);throw new AssertionError("second native scene");}catch(IllegalArgumentException expected){}
        float[] cube=SceneMesh.cube();check(cube.length==216,"36 vertices");
        for(float x:cube)check(Float.isFinite(x),"finite mesh");
        System.out.println("GraphicsDesignTest passed: geometry, design and generated native lifecycle");
        if(!Boolean.getBoolean("builder.native.test"))return;
        Path root=Files.createTempDirectory("builder-native");
        try{
            var result=JavaBuild.compile(ProjectGenerator.spec(root,project),JavaBuild.discover(),new JavaBuild.Control());
            check(result.success(),result.diagnostics());
            var control=new JavaBuild.Control();String token="0123456789abcdef0123456789abcdef";var model=new TraceModel(token);StringBuilder log=new StringBuilder();
            Process child=JavaBuild.launch(result.build(),token,line->{if(!model.accept(line))JavaBuild.append(log,line);},control);
            try{
                long end=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(15);
                while(System.nanoTime()<end&&child.isAlive()&&(!model.readings().containsKey("frames.in")||model.readings().get("frames.in").count()<5))Thread.sleep(50);
                for(String id:List.of("scene.update","scene.draw","scene.swap","scene.out","frames.in"))check(model.readings().containsKey(id)&&model.readings().get(id).count()>0,id+" "+JavaBuild.read(log));
                System.out.println("Native generated scene passed");
            }finally{control.cancel();child.waitFor(5,java.util.concurrent.TimeUnit.SECONDS);}
        }finally{try(var walk=Files.walk(root)){for(Path p:walk.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(p);}}
    }
}
