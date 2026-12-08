package maritime;

import java.util.*;
import java.util.concurrent.*;

/** One outstanding listener-analysis job. All inputs are detached from live game state. */
final class WindAnalysis06 implements AutoCloseable {
    record Group(List<WindScene05.Sample> samples,MaritimeAge.V position,Physics04.Q rotation,MaritimeAge.V velocity,MaritimeAge.V angular){
        Group{samples=List.copyOf(samples);}
        static Group stationary(List<WindScene05.Sample> samples,MaritimeAge.V offset){
            return new Group(samples,offset,null,Physics04.ZERO,Physics04.ZERO);
        }
        static Group moving(List<WindScene05.Sample> samples,Physics04.Body body){
            return new Group(samples,body.pos,body.rotation,body.velocity,body.angular);
        }
    }
    record Snapshot(MaritimeAge.V eye,MaritimeAge.V right,Atmosphere05 atmosphere,double time,double water,List<Group> groups){
        Snapshot{groups=List.copyOf(groups);}
    }
    static List<WindScene05.Mix> analyze(Snapshot s){
        var scene=new WindScene05(s.eye,s.right,s.atmosphere,s.time,s.water);
        for(var group:s.groups){
            if(Thread.currentThread().isInterrupted())throw new CancellationException();
            if(group.rotation==null)scene.stationary(group.samples,group.position);
            else scene.moving(group.samples,group.position,group.rotation,group.velocity,group.angular);
        }
        return scene.mix(1);
    }
    final ExecutorService worker=Executors.newSingleThreadExecutor(r->{
        var t=new Thread(r,"wind-scene");t.setDaemon(true);t.setPriority(Thread.NORM_PRIORITY-1);return t;
    });
    Future<List<WindScene05.Mix>> pending;
    boolean stale;
    boolean busy(){return pending!=null;}
    boolean submit(Snapshot s){
        if(busy())return false;
        stale=false;pending=worker.submit(()->analyze(s));return true;
    }
    // Keep the outstanding slot until it completes; rapid pause/resume cannot
    // queue up abandoned analyses or republish a pre-pause mix.
    void invalidate(){stale=true;}
    List<WindScene05.Mix> poll()throws InterruptedException,ExecutionException{
        if(pending==null||!pending.isDone())return null;
        var job=pending;pending=null;
        var result=job.get();return stale?null:result;
    }
    public void close(){if(pending!=null)pending.cancel(true);worker.shutdownNow();}
}
