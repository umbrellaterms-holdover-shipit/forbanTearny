package capabilities;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

public final class NativeCorpusSession implements AutoCloseable{
    public final NativeCorpus repository=new NativeCorpus();
    private final AtomicBoolean cancel=new AtomicBoolean();
    private volatile Map<String,Object> progress=Map.of("running",false);
    private volatile Thread thread;
    public Map<String,Object> progress(){return progress;}
    public synchronized Map<String,Object> start(String root){return begin(root,false);}
    public synchronized Map<String,Object> optimize(){return begin(null,true);}
    private Map<String,Object> begin(String root,boolean optimize){
        if(thread!=null&&thread.isAlive())throw new IllegalStateException("Scan already running");
        cancel.set(false);progress=Map.of("running",true,"mode",optimize?"optimize":"scan","found",0,"indexed",0,"unchanged",0,"skipped",0,"errors",0);
        thread=new Thread(()->{
            try{if(optimize)repository.optimize(m->progress=m,cancel::get);else repository.scan(Path.of(root),m->progress=m,cancel::get);}
            catch(Exception e){Map<String,Object> next=new HashMap<>(progress);next.put("running",false);next.put("outcome","failed");next.put("last_error",String.valueOf(e.getMessage()));progress=Map.copyOf(next);}
        },"native-corpus-scan");thread.setDaemon(true);thread.setPriority(Thread.MIN_PRIORITY);thread.start();return progress;
    }
    public void stop(){cancel.set(true);}
    public void close(){stop();}
}
