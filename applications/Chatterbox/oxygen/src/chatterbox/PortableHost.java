package chatterbox;

import capabilities.TextIdentity;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

/** Small Java 17/Android-compatible host primitives; no platform or network initialization. */
final class PortableHost {
    private PortableHost(){}
    static String sha256(String text){return TextIdentity.sha256(text);}
    static String sha256(byte[] input){return TextIdentity.sha256(input);}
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
