package builder;

import java.util.*;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;

/** Bounded FIFO mailbox, one scheduled/active drain per node. No blocking on capacity.
 * Executor must dispatch asynchronously. State is owned by the serial consumer.
 * Drop newest at capacity; closing drops waiting work, not an already-running call.
 */
public final class DispatchQueue<T> implements AutoCloseable {
    private record Item<T>(T value,long entered){}
    private final ArrayDeque<Item<T>> waiting=new ArrayDeque<>();
    private final int capacity;
    private final Executor executor;
    private final Consumer<T> consumer;
    private final PortTrace.Port queued,dropped,waited;
    private boolean active,closed;
    public DispatchQueue(int capacity,Executor executor,Consumer<T> consumer,
                         PortTrace.Port queued,PortTrace.Port dropped,PortTrace.Port waited){
        if(capacity<1||capacity>256)throw new IllegalArgumentException("Mailbox capacity");
        this.capacity=capacity;this.executor=Objects.requireNonNull(executor);this.consumer=Objects.requireNonNull(consumer);
        this.queued=Objects.requireNonNull(queued);this.dropped=Objects.requireNonNull(dropped);this.waited=Objects.requireNonNull(waited);
    }
    public synchronized boolean offer(T value){
        if(closed||waiting.size()>=capacity){dropped.activity();return false;}
        waiting.addLast(new Item<>(value,System.nanoTime()));queued.activity();
        if(!active){active=true;return schedule();}
        return true;
    }
    private boolean schedule(){
        try{executor.execute(this::drain);return true;}
        catch(RejectedExecutionException ex){active=false;discardWaiting();return false;}
    }
    private void drain(){
        Item<T> item;
        synchronized(this){
            if(closed||waiting.isEmpty()){active=false;return;}
            item=waiting.removeFirst();
        }
        try{waited.completed(System.nanoTime()-item.entered());consumer.accept(item.value());}
        finally{
            synchronized(this){
                if(closed||waiting.isEmpty())active=false;
                else schedule();
            }
        }
    }
    private void discardWaiting(){while(!waiting.isEmpty()){waiting.removeFirst();dropped.activity();}}
    public synchronized int waitingCount(){return waiting.size();}
    @Override public synchronized void close(){closed=true;discardWaiting();}
}
