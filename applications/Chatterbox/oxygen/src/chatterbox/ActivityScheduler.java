package chatterbox;

import java.io.*;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import static chatterbox.Json.*;

/** Mechanical admission for independent durable work. Never chooses an objective or calls a model. */
final class ActivityScheduler implements AutoCloseable {
    interface Work {void run(Handle handle)throws Exception;}
    private static final ThreadLocal<Handle> CURRENT=new ThreadLocal<>();
    static String currentId(){var h=CURRENT.get();return h==null?"":h.id;}
    static ExecutionOwnership.Fence currentFence()throws IOException{
        var h=CURRENT.get();
        if(h==null||h.ownershipPin==null)return null;
        h.check();h.ownershipPin.check();return h.ownershipPin.fence();
    }
    record Status(int workers,int capacity,int running,int queued,boolean paused,boolean closing,boolean healthy){}
    static final class Handle {
        final String id,kind;
        final int attempt;
        final CompletableFuture<String> completion=new CompletableFuture<>();
        final Work work;
        final Runnable stop;
        final ExecutionOwnership.Pin ownershipPin;
        final Map<String,Object> detail=obj();
        volatile boolean canceled;
        volatile Thread thread;
        Handle(String id,String kind,int attempt,Work work,Runnable stop,ExecutionOwnership.Pin pin){
            this.id=id;this.kind=kind;this.attempt=attempt;this.work=work;this.stop=stop;this.ownershipPin=pin;
        }
        void check()throws InterruptedIOException{
            if(canceled||Thread.currentThread().isInterrupted())throw new InterruptedIOException("Activity canceled");
        }
        String await(long time,TimeUnit unit)throws Exception{return completion.get(time,unit);}
    }
    private final Path directory;
    private final SemanticEvents events;
    private final int workers,capacity;
    private final ExecutorService executor;
    private final ArrayDeque<Handle> queue=new ArrayDeque<>();
    private final Map<String,Handle> admitted=new HashMap<>();
    private int running;
    private boolean paused,closing,unhealthy;
    ActivityScheduler(Path directory,int workers,int capacity)throws IOException{this(directory,workers,capacity,null);}
    ActivityScheduler(Path directory,int workers,int capacity,SemanticEvents events)throws IOException{
        this(directory,workers,capacity,events,PortableHost.platformWorkers("oxygen-activity-"));
    }
    ActivityScheduler(Path directory,int workers,int capacity,SemanticEvents events,ThreadFactory workerFactory)throws IOException{
        this.events=events;
        Objects.requireNonNull(workerFactory,"workerFactory");
        if(workers<1||workers>100||capacity<workers||capacity>1000)throw new IOException("Invalid activity worker/queue limits");
        this.directory=directory;this.workers=workers;this.capacity=capacity;
        recover();
        executor=Executors.newFixedThreadPool(workers,workerFactory);
    }
    private Path file(String id)throws IOException{
        try{if(!UUID.fromString(id).toString().equals(id))throw new IllegalArgumentException();}
        catch(RuntimeException ex){throw new IOException("Invalid activity scheduler ID",ex);}
        if(Files.isSymbolicLink(directory))throw new IOException("Linked scheduler directory");
        Path path=directory.resolve(id+".json");
        if(Files.isSymbolicLink(path))throw new IOException("Linked scheduler record");
        return path;
    }
    private void recover()throws IOException{
        if(Files.isSymbolicLink(directory))throw new IOException("Linked scheduler directory");
        if(!Files.isDirectory(directory))return;
        try(var files=Files.list(directory)){
            for(Path p:files.filter(x->x.getFileName().toString().endsWith(".json")).toList()){
                if(Files.isSymbolicLink(p))throw new IOException("Linked scheduler record");
                var row=read(p);
                if(n(row,"version",0)!=1||!p.equals(file(s(row,"id")))||
                        !Set.of("queued","running","completed","canceled","failed","interrupted").contains(s(row,"state")))
                    throw new IOException("Invalid scheduler record "+p.getFileName());
                flushEvent(row);
                if(Set.of("queued","running").contains(s(row,"state"))){
                    row.put("state","interrupted");row.put("updated",Instant.now().toString());persist(p,row);
                }
            }
        }
    }
    private void flushEvent(Map<String,Object> row)throws IOException{
        if(events!=null&&row.get("event_outbox") instanceof Map<?,?>)events.publish(map(row.get("event_outbox")));
    }
    private void persist(Path path,Map<String,Object> row)throws IOException{
        if(events!=null){
            if(Files.isRegularFile(path))flushEvent(read(path));
            String id=s(row,"id"),state=s(row,"state");int attempt=n(row,"attempt",0);
            row.put("event_outbox",SemanticEvents.outbox("activity:"+id+":"+attempt+":"+state,"activity."+state,
                obj("id",id,"kind",s(row,"kind"),"attempt",attempt,"state",state,"cancel_requested",b(row,"cancel_requested"))));
        }
        write(path,row);flushEvent(row);
    }
    private void save(Handle h,String state)throws IOException{
        try{persist(file(h.id),obj("version",1,"id",h.id,"kind",h.kind,"attempt",h.attempt,
                "state",state,"cancel_requested",h.canceled,"updated",Instant.now().toString(),"detail",copy(h.detail)));}
        catch(IOException ex){unhealthy=true;paused=true;throw ex;}
    }
    synchronized Status status(){return new Status(workers,capacity,running,queue.size(),paused,closing,!unhealthy);}
    Handle submit(String id,String kind,Work work,Runnable stop)throws IOException{return submit(id,kind,obj(),work,stop);}
    synchronized Handle submit(String id,String kind,Map<String,Object> detail,Work work,Runnable stop)throws IOException{
        return admit(id,kind,detail,work,stop,null);
    }
    private Handle admit(String id,String kind,Map<String,Object> detail,Work work,Runnable stop,ExecutionOwnership.Pin pin)throws IOException{
        if(InferenceGateway.inApprovedScope()||currentFence()!=null)throw new IOException("Owned or approved work cannot spawn an unapproved scheduler activity");
        if(closing||unhealthy)throw new IOException("Activity admission closed");
        if(admitted.size()>=capacity)throw new IOException("Activity queue capacity reached");
        if(kind.isBlank()||kind.length()>80||admitted.containsKey(id))throw new IOException("Invalid or duplicate activity");
        Path path=file(id);int attempt=1;
        if(Files.isRegularFile(path)){
            if(pin!=null)throw new IOException("Owned attempt identity already used");
            var prior=read(path);
            if(!s(prior,"kind").equals(kind))throw new IOException("Activity kind changed");
            attempt=Math.addExact(n(prior,"attempt",0),1);
        }
        var handle=new Handle(id,kind,attempt,Objects.requireNonNull(work),Objects.requireNonNull(stop),pin);
        handle.detail.putAll(safeDetail(detail));
        save(handle,"queued");admitted.put(id,handle);queue.addLast(handle);pump();return handle;
    }
    /** Managed logical activity pinned through terminal persistence. */
    synchronized Handle submitOwned(ExecutionOwnership ownership,ExecutionOwnership.Fence fence,String attemptId,
            String kind,Map<String,Object> detail,Work work,Runnable stop)throws IOException{
        if(Files.exists(file(attemptId),LinkOption.NOFOLLOW_LINKS))throw new IOException("Owned attempt identity already used");
        var pin=ownership.pin(fence);
        try{
            return admit(attemptId,kind,detail,h->{h.check();pin.check();work.run(h);},stop,pin);
        }catch(IOException|RuntimeException failure){pin.close();throw failure;}
    }
    /** No queued work starts while paused, except canceled jobs draining their checkpoints. */
    synchronized void pause(){paused=true;}
    synchronized void resume()throws IOException{
        if(closing||unhealthy)throw new IOException("Activity admission closed");
        paused=false;pump();
    }
    private void pump(){
        while(running<workers&&!queue.isEmpty()){
            Handle h;
            if(paused||closing){
                h=queue.stream().filter(x->x.canceled).findFirst().orElse(null);
                if(h==null)return;queue.remove(h);
            }else h=queue.removeFirst();
            running++;
            executor.submit(()->execute(h));
        }
    }
    private void execute(Handle h){
        String outcome="failed";Throwable failure=null;
        try{
            synchronized(this){h.thread=Thread.currentThread();save(h,"running");}
            // Canceled jobs still enter their domain handler to finalize its own checkpoint.
            // Handlers must check cancellation before any side effects or inference.
            CURRENT.set(h);
            h.work.run(h);
            outcome=h.canceled?"canceled":"completed";
        }catch(Throwable ex){failure=ex;outcome=h.canceled?"canceled":"failed";}
        finally{
            CURRENT.remove();Thread.interrupted();
            synchronized(this){
                try{
                    save(h,outcome);
                    // Close before publishing completion, not in a racing future callback.
                    if(h.ownershipPin!=null)h.ownershipPin.close();
                }catch(IOException ex){unhealthy=true;paused=true;if(failure==null)failure=ex;else failure.addSuppressed(ex);}
                h.thread=null;running--;admitted.remove(h.id,h);pump();
            }
            if(failure==null)h.completion.complete(outcome);else h.completion.completeExceptionally(failure);
        }
    }
    private static Map<String,Object> safeDetail(Map<String,Object> values)throws IOException{
        var out=obj();
        for(var e:values.entrySet()){
            if(!Set.of("conversation","turn","agent","agent_activity","genome","outcome","phase","current","report","calls","ant","assignment","mutation_id").contains(e.getKey()))throw new IOException("Unknown activity detail");
            Object value=e.getValue();
            if(value instanceof String text&&text.length()<=1024||value instanceof Number||value instanceof Boolean)out.put(e.getKey(),value);
            else throw new IOException("Invalid activity detail");
        }
        return out;
    }
    /** Update durable resource pointers without another lifecycle transition/event. */
    synchronized void annotateCurrent(Map<String,Object> detail)throws IOException{
        Handle h=CURRENT.get();if(h==null)return;
        if(admitted.get(h.id)!=h)throw new IOException("Activity no longer admitted");
        var additions=safeDetail(detail);var row=read(file(h.id));var next=copy(h.detail);next.putAll(additions);
        row.put("detail",next);row.put("updated",Instant.now().toString());write(file(h.id),row);
        h.detail.putAll(additions);
    }
    void cancel(Handle h){
        Thread thread;
        synchronized(this){
            if(admitted.get(h.id)!=h)return;
            h.canceled=true;thread=h.thread;
        }
        // Domain cancellation may abort a provider stream; do not invoke callbacks under scheduler lock.
        try{h.stop.run();}finally{
            synchronized(this){
                if(thread!=null&&h.thread==thread)thread.interrupt();
                pump();
            }
        }
    }
    boolean cancelById(String id)throws IOException{
        file(id);Handle handle;synchronized(this){handle=admitted.get(id);}
        if(handle==null)return false;cancel(handle);return true;
    }
    Map<String,Object> record(String id)throws IOException{
        var row=read(file(id));row.remove("event_outbox");return row;
    }
    synchronized List<Map<String,Object>> records()throws IOException{
        if(Files.isSymbolicLink(directory))throw new IOException("Linked scheduler directory");
        if(!Files.isDirectory(directory))return List.of();
        try(var files=Files.list(directory)){
            var rows=new ArrayList<Map<String,Object>>();
            for(Path p:files.filter(x->x.getFileName().toString().endsWith(".json")).toList()){
                String name=p.getFileName().toString();rows.add(record(name.substring(0,name.length()-5)));
            }
            rows.sort(Comparator.comparing((Map<String,Object> row)->s(row,"updated")).reversed().thenComparing(row->s(row,"id")));
            return List.copyOf(rows);
        }
    }
    /** Irreversible admission seal; cancellation requests do not certify worker termination.
     * Snapshot under scheduler monitor, invoke existing stop callbacks outside it. */
    List<Handle> beginDrain(){
        List<Handle> handles;
        synchronized(this){closing=true;paused=true;handles=List.copyOf(admitted.values());}
        RuntimeException failure=null;
        for(var h:handles)try{cancel(h);}catch(RuntimeException ex){
            if(failure==null)failure=ex;else failure.addSuppressed(ex);
        }
        synchronized(this){pump();}
        if(failure!=null)throw failure;
        return handles;
    }
    @Override public void close(){
        List<Handle> handles=beginDrain();
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(140);
        for(var h:handles)try{
            long remaining=deadline-System.nanoTime();
            if(remaining<=0)throw new TimeoutException();
            h.completion.get(remaining,TimeUnit.NANOSECONDS);
        }catch(ExecutionException ex){/* Domain failure is already recorded; worker ended. */}
        catch(InterruptedException ex){Thread.currentThread().interrupt();throw new IllegalStateException("Activity shutdown interrupted; retain vault lease",ex);}
        catch(TimeoutException ex){throw new IllegalStateException("Activities did not drain; retain vault lease",ex);}
        Shutdown.drain(executor,5,"activity workers");
    }
}
