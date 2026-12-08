package ganglion;

import java.awt.image.BufferedImage;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;

/** Latest-wins rendering. At most one pending job per visual, no unbounded frame backlog.
 * All images handed to Swing are immutable after publication. */
final class PreviewRenderer implements AutoCloseable {
    record Request(float[] values,int[] shape,SurfaceArt.Config config,int width,int height){
        boolean same(Request r){return r!=null&&values==r.values&&Arrays.equals(shape,r.shape)&&config.equals(r.config)&&width==r.width&&height==r.height;}
    }
    record Entry(Request request,BufferedImage image){}
    final Map<String,Entry> images=new ConcurrentHashMap<>();
    private final Map<String,Request> desired=new HashMap<>();
    private final LinkedHashMap<String,Runnable> pending=new LinkedHashMap<>();
    private final ExecutorService worker=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"Ganglion preview rendering");t.setDaemon(true);return t;});
    private boolean draining,closed;
    volatile double imageMs,auraMs;
    synchronized void submit(String key,Runnable task){
        if(closed)return;
        pending.put(key,task);
        if(!draining){draining=true;worker.execute(this::drain);}
    }
    private void drain(){
        while(true){Runnable task;synchronized(this){if(pending.isEmpty()||closed){draining=false;return;}var it=pending.entrySet().iterator();task=it.next().getValue();it.remove();}
            try{task.run();}catch(RuntimeException|OutOfMemoryError ignored){}
        }
    }
    BufferedImage preview(String id,float[] values,int[] shape,SurfaceArt.Config config,int w,int h){
        if(values==null||shape==null||shape.length!=3)return null;
        // Quantize only preview sizes to reduce churn during small zoom changes.
        int pw=Math.min(shape[1],bucket(w)),ph=Math.min(shape[0],bucket(h));
        Request request=new Request(values,shape,config,pw,ph);Entry old=images.get(id);
        if(old!=null&&request.same(old.request()))return old.image();
        // Small images are cheaper than dispatching a background task.
        if(values.length<=4096){BufferedImage image=SurfaceArt.preview(values,shape,config,pw,ph);if(image!=null)images.put(id,new Entry(request,image));return image;}
        synchronized(this){
            if(closed)return old==null?null:old.image();
            if(!request.same(desired.get(id))){desired.put(id,request);
                submit("image:"+id,()->{long start=System.nanoTime();BufferedImage image=SurfaceArt.preview(values,shape,config,pw,ph);imageMs=(System.nanoTime()-start)/1e6;
                    synchronized(this){if(!closed&&desired.containsKey(id)&&image!=null)images.put(id,new Entry(request,image));}
                });}
        }
        return old==null?null:old.image();
    }
    static int bucket(int size){if(size<=1)return 1;long rounded=((long)size+15)/16*16;return (int)Math.min(Integer.MAX_VALUE,rounded);}
    synchronized void retain(Set<String> ids){desired.keySet().removeIf(k->!ids.contains(owner(k)));images.keySet().removeIf(k->!ids.contains(owner(k)));pending.keySet().removeIf(k->k.startsWith("image:")&&!ids.contains(owner(k.substring(6))));}
    static String owner(String key){int at=key.indexOf("#scope");return at<0?key:key.substring(0,at);}
    @Override public synchronized void close(){closed=true;pending.clear();desired.clear();images.clear();worker.shutdownNow();}
}
