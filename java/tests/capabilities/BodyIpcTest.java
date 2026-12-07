package capabilities;
import java.nio.file.*;
import java.util.*;
public final class BodyIpcTest{
    public static void main(String[] args)throws Exception{
        Path root=Files.createTempDirectory("body-ipc-");
        try{
            var server=new BodyIpc.Server(root);float[] motors=new float[2];
            try(var client=new BodyIpc.Client(root)){
                long deadline=System.nanoTime()+5_000_000_000L;boolean matched=false;
                while(System.nanoTime()<deadline){
                    client.exchange(new float[]{.25f,.75f},motors);var r=server.poll();
                    if(r!=null){if(r.muscles()!=2||!Arrays.equals(r.sensors(),new float[]{.25f,.75f}))throw new AssertionError("request");server.respond(r,new float[]{.4f,.8f});}
                    if(Arrays.equals(motors,new float[]{.4f,.8f})){matched=true;break;}Thread.sleep(10);
                }
                if(!matched)throw new AssertionError("No response");Thread.sleep(750);client.exchange(new float[]{.25f,.75f},motors);if(!Arrays.equals(motors,new float[2]))throw new AssertionError("stale motor response");
            }
        }finally{try(var files=Files.walk(root)){for(Path p:files.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(p);}}
        System.out.println("BodyIpcTest passed");
    }
}
