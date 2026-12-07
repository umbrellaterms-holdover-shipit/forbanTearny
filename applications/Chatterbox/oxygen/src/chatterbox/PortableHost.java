package chatterbox;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

/** Small Java 17/Android-compatible host primitives; no platform or network initialization. */
final class PortableHost {
    private static final char[] HEX="0123456789abcdef".toCharArray();
    private PortableHost(){}
    static String sha256(String text){
        return sha256(text.getBytes(StandardCharsets.UTF_8));
    }
    static String sha256(byte[] input){
        try{
            byte[] bytes=MessageDigest.getInstance("SHA-256").digest(input);
            char[] out=new char[bytes.length*2];
            for(int i=0;i<bytes.length;i++){
                int value=bytes[i]&255;
                out[i*2]=HEX[value>>>4];out[i*2+1]=HEX[value&15];
            }
            return new String(out);
        }catch(NoSuchAlgorithmException ex){throw new IllegalStateException("SHA-256 unavailable",ex);}
    }
    /** Cancellation must close a blocked read without holding the caller's scheduler lock. */
    static void abortAsync(Runnable action){
        Thread worker=new Thread(action,"oxygen-cancel-read");
        worker.setDaemon(true);
        worker.start();
    }
    /** The scheduler owns admission and pool size; this factory only creates named workers. */
    static ThreadFactory platformWorkers(String prefix){
        var sequence=new AtomicInteger();
        return task->{
            Thread worker=new Thread(task,prefix+sequence.getAndIncrement());
            worker.setDaemon(false);
            return worker;
        };
    }
}
