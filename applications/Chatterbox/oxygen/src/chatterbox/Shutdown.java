package chatterbox;

import java.util.concurrent.*;

/** Bounded graceful drain with escalation. Failure is explicit, never a false clean shutdown. */
final class Shutdown {
    private Shutdown(){}
    static void drain(ExecutorService executor,int seconds,String name){
        executor.shutdown();
        try{
            if(executor.awaitTermination(seconds,TimeUnit.SECONDS))return;
            executor.shutdownNow();
            if(!executor.awaitTermination(10,TimeUnit.SECONDS))
                throw new IllegalStateException(name+" did not stop; vault ownership retained");
        }catch(InterruptedException ex){
            executor.shutdownNow();Thread.currentThread().interrupt();
            throw new IllegalStateException(name+" shutdown interrupted; retry shutdown",ex);
        }
    }
}
