package builder;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

public final class SchedulingTest {
    static void check(boolean value,String why){if(!value)throw new AssertionError(why);}
    public static void main(String[] args)throws Exception{
        String token="0123456789abcdef0123456789abcdef";
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        try(var trace=new PortTrace(token,new PrintStream(bytes,true,"UTF-8"))){
            var queued=trace.port("q",PortTrace.Kind.QUEUED);var dropped=trace.port("d",PortTrace.Kind.DROPPED);var wait=trace.port("w",PortTrace.Kind.COMPLETED);
            trace.start();
            ArrayDeque<Runnable> tasks=new ArrayDeque<>();ArrayList<Integer> results=new ArrayList<>();
            try(var queue=new DispatchQueue<Integer>(2,tasks::add,results::add,queued,dropped,wait)){
                check(queue.offer(0)&&queue.offer(1)&&!queue.offer(2),"bounded drop newest");
                check(tasks.size()==1&&queue.waitingCount()==2,"one scheduled drain");
                tasks.remove().run();check(results.equals(List.of(0))&&tasks.size()==1,"FIFO first");
                check(queue.offer(3),"new slot");
                tasks.remove().run();tasks.remove().run();check(results.equals(List.of(0,1,3)),"FIFO order");
                queue.offer(4);queue.close();tasks.remove().run();check(results.size()==3,"no pending calls after close");
                check(queued.snapshot().count()==4&&dropped.snapshot().count()==2&&wait.snapshot().count()==3,"queue counters");
            }
            trace.close();trace.await(2000);
        }
        TraceModel m=new TraceModel(token);for(String s:bytes.toString("UTF-8").split("\n"))m.accept(s);
        check(m.readings().get("d").count()==2&&m.timing().get("w").lastNanos()>=0,"receiver queue metrics");
        var p=new BuilderProject("Dispatch sample",List.of(
            new BuilderProject.Node("clock",BuilderProject.Kind.CLOCK,"Clock",0,0,100,50,20),
            new BuilderProject.Node("delay",BuilderProject.Kind.DELAY,"Delay",0,0,100,50,100),
            new BuilderProject.Node("worker",BuilderProject.Kind.WORKER,"Worker",0,0,100,50,0),
            new BuilderProject.Node("label",BuilderProject.Kind.NUMBER,"Output",20,20,200,60,0)),
            List.of(new BuilderProject.Wire("a","clock","delay"),new BuilderProject.Wire("b","delay","worker"),new BuilderProject.Wire("c","worker","label")));
        Path root=Files.createTempDirectory("builder-scheduling");
        try{
            var build=JavaBuild.compile(ProjectGenerator.spec(root,p),JavaBuild.discover(),new JavaBuild.Control());check(build.success(),build.diagnostics());
            if(!java.awt.GraphicsEnvironment.isHeadless()){
                var control=new JavaBuild.Control();TraceModel live=new TraceModel(token);
                Process child=JavaBuild.launch(build.build(),token,live::accept,control);
                try{
                    long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(8);
                    while(System.nanoTime()<end&&(!live.readings().containsKey("label.in")||live.readings().get("label.in").count()<3||!live.readings().containsKey("delay.dropped")||live.readings().get("delay.dropped").count()==0))Thread.sleep(25);
                    check(live.readings().get("label.in").count()>=3,"actual delayed UI reception");
                    check(live.readings().get("delay.dropped").count()>0,"actual overflow");
                    check(live.timing().get("delay.queueWait").lastNanos()>=TimeUnit.MILLISECONDS.toNanos(90),"measured wait");
                    check(live.readings().get("worker.queued").count()>0,"worker boundary");
                }finally{control.cancel();child.waitFor(5,TimeUnit.SECONDS);}
            }
        }finally{try(var walk=Files.walk(root)){for(Path path:walk.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(path);}}
        System.out.println("SchedulingTest passed");
    }
}
