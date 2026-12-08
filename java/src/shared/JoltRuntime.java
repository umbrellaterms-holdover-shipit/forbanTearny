package shared;

import com.github.stephengold.joltjni.Jolt;
import com.github.stephengold.joltjni.JoltPhysicsObject;
import java.io.IOException;
import java.nio.file.*;
import java.util.Locale;

/** One Jolt JNI 8.0.0 library and factory per JVM; individual simulations own their systems. */
public final class JoltRuntime {
    private static boolean loaded;
    private static Throwable failure;
    private JoltRuntime(){}
    public static synchronized void load()throws IOException{
        if(loaded)return;
        if(failure!=null)throw new IOException("Jolt initialization failed earlier; restart Playground",failure);
        String os=System.getProperty("os.name").toLowerCase(Locale.ROOT);
        String arch=System.getProperty("os.arch").toLowerCase(Locale.ROOT);
        if(!arch.equals("amd64")&&!arch.equals("x86_64"))throw new IOException("Jolt requires x64 natives");
        String platform=os.contains("win")?"windows":os.contains("linux")?"linux":null;
        if(platform==null)throw new IOException("Jolt currently supports Windows/Linux x64");
        String file=System.mapLibraryName("joltjni");
        String resource="/"+platform+"/x86-64/com/github/stephengold/"+file;
        Path dir=Files.createDirectories(Path.of(System.getProperty("user.home"),".forbantearny","native","jolt-8.0.0-"+platform));
        try(var in=JoltRuntime.class.getResourceAsStream(resource)){
            if(in==null)throw new IOException("Missing local Jolt JNI 8.0.0 ReleaseSp native JAR: "+resource);
            Path dst=dir.resolve(file);
            if(!Files.isRegularFile(dst)){
                Path tmp=Files.createTempFile(dir,"jolt-",".tmp");
                try{
                    Files.copy(in,tmp,StandardCopyOption.REPLACE_EXISTING);
                    try{Files.move(tmp,dst,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
                    catch(AtomicMoveNotSupportedException e){Files.move(tmp,dst,StandardCopyOption.REPLACE_EXISTING);}
                }finally{Files.deleteIfExists(tmp);}
            }
            try{
                System.load(dst.toAbsolutePath().toString());
                JoltPhysicsObject.startCleaner();Jolt.registerDefaultAllocator();
                Jolt.installDefaultTraceCallback();Jolt.installDefaultAssertCallback();
                if(!Jolt.newFactory())throw new IllegalStateException("Jolt factory already exists");
                Jolt.registerTypes();loaded=true;
            }catch(RuntimeException|LinkageError e){failure=e;throw new IOException("Jolt native initialization failed",e);}
        }
    }
}
