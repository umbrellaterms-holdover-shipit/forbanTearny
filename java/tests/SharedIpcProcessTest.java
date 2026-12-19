package capabilities;

import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Parent and child use independently compiled output trees; no shared classloader. */
public final class SharedIpcProcessTest {
    static final float[] SENSORS={.125f,.875f}, MOTORS={.3f,.7f};
    public static void main(String[] args)throws Exception{
        if(args.length==2&&args[0].equals("server")){
            var server=new BodyIpc.Server(Path.of(args[1]));
            long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(12);
            while(System.nanoTime()<deadline){
                var request=server.poll();
                if(request!=null){
                    if(!Arrays.equals(request.sensors(),SENSORS)||request.muscles()!=2)
                        throw new AssertionError("Cross-process sensor payload");
                    server.respond(request,MOTORS);
                }
                if(Files.exists(Path.of(args[1],"complete")))return;
                Thread.sleep(5);
            }
            throw new AssertionError("Child timed out");
        }
        if(args.length!=1)throw new IllegalArgumentException("Expected independently built capabilities classpath");
        Path root=Files.createTempDirectory("shared-body-ipc-");
        String executable=System.getProperty("os.name").startsWith("Windows")?"java.exe":"java";
        Process child=null;
        try{
            child=new ProcessBuilder(Path.of(System.getProperty("java.home"),"bin",executable).toString(),
                "-cp",args[0],SharedIpcProcessTest.class.getName(),"server",root.toString()).inheritIO().start();
            float[] motors=new float[2];boolean received=false;
            try(var client=new BodyIpc.Client(root)){
                long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(8);
                while(System.nanoTime()<deadline&&child.isAlive()){
                    client.exchange(SENSORS,motors);
                    if(Arrays.equals(motors,MOTORS)){received=true;break;}
                    Thread.sleep(10);
                }
                if(!received)throw new AssertionError("No cross-process motor response");
                Files.writeString(root.resolve("complete"),"ok");
                if(!child.waitFor(5,TimeUnit.SECONDS)||child.exitValue()!=0)
                    throw new AssertionError("Server failed");
            }
            System.out.println("SharedIpcProcessTest passed");
        }finally{
            if(child!=null&&child.isAlive()){child.destroyForcibly();child.waitFor(5,TimeUnit.SECONDS);}
            try(var files=Files.walk(root)){for(Path p:files.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(p);}
        }
    }
}
