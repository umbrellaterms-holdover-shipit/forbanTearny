package chatterbox;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import static chatterbox.Json.*;

/** Oxygen-owned clock, spatial state and bounded asynchronous remodeling. No UI dependency. */
final class SpatialAnts implements AutoCloseable {
    static final double STEP=.05;
    record Snapshot(long generation,long ticks,boolean walking,boolean busy,int count,long visits,long encounters,
                    long decisions,boolean sampleReady,String message,boolean failed,
                    DocumentGraph.Data data,DocumentGraph.Layout layout,List<AntColony.Marker> markers,
                    boolean forces,boolean automatic,double speed,int intervalSeconds){}
    interface Remodel {AntRemodel.Result apply(DocumentGraph.Data graph,AntColony.Sample sample,Engine.ScheduledRequest request)throws Exception;}
    private final Vault vault;
    private final Engine engine;
    private final Remodel remodel;
    private final Path stateFile,positionFile;
    private final ScheduledExecutorService clock=Executors.newSingleThreadScheduledExecutor(r->{Thread t=new Thread(r,"oxygen-ant-clock");t.setDaemon(true);return t;});
    private ActivityScheduler.Handle decisionAdmission;
    private boolean draining;
    private final ExecutorService forceWorker=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"oxygen-graph-forces");t.setDaemon(true);return t;});
    private boolean forces,forcePending;
    private long forceEpoch;
    private GraphForces.Settings forceSettings=new GraphForces.Settings(1,1,1,500,.85,2,true);
    private Map<String,DocumentGraph.Point> velocity=Map.of();
    private GraphForces.Bounds boundary;
    private Set<String> forceSelection=Set.of();
    private AntColony colony;
    private DocumentGraph.Data data;
    private DocumentGraph.Layout layout;
    private Map<String,String> fingerprints=Map.of();
    private long generation,ticks,lastRefresh,lastSave,lastDispatch;
    private double speed=900;
    record DecisionResult(String message,boolean success){}
    private CompletableFuture<DecisionResult> decisionCompletion;
    private boolean walking,busy,closed,automatic,failed;
    private long intervalNanos=TimeUnit.SECONDS.toNanos(45);
    private Engine.ScheduledRequest autoBudget;
    private String message="Ants paused";
    private ScheduledFuture<?> pulse;
    SpatialAnts(Engine engine){this(engine,System.nanoTime(),engine::remodelAnt);}
    SpatialAnts(Engine engine,long seed,Remodel remodel){
        this.engine=engine;vault=engine.v;this.remodel=remodel;
        colony=new AntColony(seed);colony.attention=engine.attention;
        stateFile=vault.meta.resolve("spatial-ants.json");positionFile=vault.meta.resolve("graph-layout.json");
    }
    private void open()throws IOException{if(closed||draining)throw new IOException("Ant service closed or draining");}
    private Map<String,DocumentGraph.Point> positions(){
        var out=new LinkedHashMap<String,DocumentGraph.Point>();
        if(layout!=null)for(var box:layout.boxes())out.put(box.doc().path(),new DocumentGraph.Point(box.x(),box.y()));
        return out;
    }
    /** Capture graph and content revisions from the same published vault generation. */
    private void refresh(boolean initial)throws IOException{
        for(int attempt=0;attempt<3;attempt++){
            var input=vault.graphInput();var result=vault.graphCache.refresh(vault);
            if(vault.revision()!=input.revision())continue;
            if(data==result.data()&&fingerprints.equals(input.fingerprints()))return;
            var state=initial&&Files.isRegularFile(stateFile)?read(stateFile):null;
            var saved=initial?GraphPositions.load(positionFile):positions();
            if(state!=null&&state.get("positions") instanceof Map<?,?>){
                saved=new LinkedHashMap<>();
                for(var e:map(state.get("positions")).entrySet()){
                    var point=map(e.getValue());double x=((Number)point.get("x")).doubleValue(),y=((Number)point.get("y")).doubleValue();
                    if(!Double.isFinite(x)||!Double.isFinite(y))throw new IOException("Invalid checkpoint geometry");
                    saved.put(e.getKey(),new DocumentGraph.Point(x,y));
                }
            }
            data=result.data();layout=DocumentGraph.reposition(vault.graphCache.layout(vault,result),saved);
            var next=input.fingerprints();
            if(initial){
                var enabled=engine.agentActivities.genomes.activeBootstrap();
                if(state!=null){
                    colony=AntCheckpoint.decode(map(state.get("colony")),layout,next);colony.attention=engine.attention;colony.assignMissingGenomes(enabled);
                    ticks=((Number)state.get("ticks")).longValue();
                    speed=((Number)state.get("speed")).doubleValue();validateSpeed(speed);
                    if(b(state,"inflight"))message="Interrupted remodeling; not replayed. Check usage and mutation history.";
                }else{
                    Path old=vault.meta.resolve("ant-colony.json");
                    if(Files.isRegularFile(old))colony.resize(AntColony.parseCount(Integer.toString(n(read(old),"count",AntColony.COUNT))));
                    colony.assignMissingGenomes(enabled);colony.reset(layout);
                }
            }else{
                // Equal-length content changes invalidate visited ranges too.
                for(var a:colony.ants){
                    a.history.removeIf(v->!Objects.equals(fingerprints.get(v.note()),next.get(v.note()))||!next.containsKey(v.note()));
                    a.observed.removeIf(p->!next.containsKey(p));
                    if(!Objects.equals(fingerprints.get(a.note),next.get(a.note))||
                       a.route!=null&&!Objects.equals(fingerprints.get(a.route.target()),next.get(a.route.target()))){
                        a.route=null;a.traveling=false;a.progress=0;
                    }
                }
                colony.updateGeometry(layout);
            }
            fingerprints=Map.copyOf(next);generation++;velocity=Map.of();boundary=null;return;
        }
        throw new IOException("Graph changed during ant refresh; retry");
    }
    private void initialize()throws IOException{
        open();if(layout!=null)return;
        try{refresh(true);}catch(IOException|RuntimeException ex){data=null;layout=null;fingerprints=Map.of();throw ex;}
    }
    private static void validateSpeed(double speed)throws IOException{
        if(!Double.isFinite(speed)||speed<100||speed>4000)throw new IOException("Ant speed must be 100–4000");
    }
    synchronized void start(double speed)throws IOException{
        initialize();validateSpeed(speed);this.speed=speed;walking=true;lastDispatch=System.nanoTime();
        ensureClock();
    }
    private void ensureClock(){if(pulse==null)pulse=clock.scheduleWithFixedDelay(this::pulse,0,50,TimeUnit.MILLISECONDS);}
    synchronized boolean busy(){return busy;}
    synchronized boolean automatic(){return automatic;}
    synchronized boolean failed(){return failed;}
    synchronized String message(){return message;}
    synchronized boolean prepareScheduled()throws IOException{
        initialize();if(busy||layout.boxes().isEmpty())return false;
        if(!walking)start(speed);
        return colony.ready()!=null;
    }
    synchronized void disableAutomatic(){automatic=false;autoBudget=null;}
    synchronized void startForces(GraphForces.Settings settings,Set<String> selected)throws IOException{
        initialize();configureForces(settings,selected);forces=true;ensureClock();
    }
    synchronized void configureForces(GraphForces.Settings settings,Set<String> selected)throws IOException{
        open();
        if(!inRange(settings.repel(),0,4)||!inRange(settings.hubs(),0,12)||!inRange(settings.springs(),0,4)||
           !inRange(settings.spacing(),250,1400)||!inRange(settings.damping(),.2,.98)||!inRange(settings.padding(),.25,8))
            throw new IOException("Invalid force settings");
        var selection=Set.copyOf(selected);
        if(!forceSettings.equals(settings)||!forceSelection.equals(selection)){forceSettings=settings;forceSelection=selection;forceEpoch++;}
    }
    private static boolean inRange(double v,double lo,double hi){return Double.isFinite(v)&&v>=lo&&v<=hi;}
    synchronized void pauseForces()throws IOException{open();forces=false;forceEpoch++;if(layout!=null)checkpoint();}
    synchronized void resetLayout(long expected)throws IOException{
        initialize();refresh(false);if(busy||expected!=generation)throw new IOException("Graph generation changed or remodeling active");
        forces=false;forceEpoch++;velocity=Map.of();boundary=null;
        layout=DocumentGraph.layout(data,data.docs().keySet());colony.updateGeometry(layout);generation++;checkpoint();
    }
    private void queueForce(){
        if(!forces||forcePending||layout.boxes().isEmpty())return;
        forcePending=true;var old=layout;var motion=velocity;var settings=forceSettings;var bounds=boundary;var selection=forceSelection;long epoch=forceEpoch,revision=generation;
        forceWorker.submit(()->{
            GraphForces.State next=null;Exception failure=null;
            try{next=GraphForces.step(old,motion,settings,bounds,selection);}catch(Exception ex){failure=ex;}
            synchronized(this){
                forcePending=false;if(closed||!forces||epoch!=forceEpoch||revision!=generation)return;
                if(failure!=null){forces=false;failed=true;message="Graph forces: "+engine.diagnostics.redact(Objects.toString(failure.getMessage(),"failed"));return;}
                layout=next.layout();velocity=next.velocity();boundary=next.bounds();colony.updateGeometry(layout);generation++;
            }
        });
    }
    synchronized void pause()throws IOException{
        open();walking=false;automatic=false;autoBudget=null;if(layout!=null)checkpoint();
    }
    synchronized void speed(double value)throws IOException{open();validateSpeed(value);speed=value;}
    synchronized void resize(int count)throws IOException{
        initialize();if(busy)throw new IOException("Wait for ant decision");colony.resize(count);checkpoint();
    }
    synchronized void configureAutomatic(boolean enabled,int seconds,Engine.ScheduledRequest budget)throws IOException{
        open();if(seconds<5||seconds>120)throw new IOException("Invalid decision interval");
        if(enabled&&(budget==null||budget.budget()!=engine.budget))throw new IOException("Automatic remodeling requires the vault-owned budget");
        automatic=enabled;autoBudget=enabled?budget:null;intervalNanos=TimeUnit.SECONDS.toNanos(seconds);lastDispatch=System.nanoTime();
    }
    private void pulse(){
        synchronized(this){
            if(closed||draining||!walking&&!forces)return;
            try{
                long now=System.nanoTime();
                if(now-lastRefresh>=TimeUnit.SECONDS.toNanos(1)){vault.refreshIndexIfNeeded();refresh(false);lastRefresh=now;}
                if(walking)step();
                if(walking&&automatic&&!busy&&now-lastDispatch>=intervalNanos){
                    var admission=engine.scheduler.status();
                    if(!admission.paused()&&!admission.closing()&&admission.running()+admission.queued()<admission.capacity())request(autoBudget);
                }
                queueForce();
                if(now-lastSave>=TimeUnit.SECONDS.toNanos(5)){checkpoint();lastSave=now;}
            }catch(Exception ex){walking=false;forces=false;disableAutomatic();failed=true;message="Ant simulation: "+engine.diagnostics.redact(Objects.toString(ex.getMessage(),"failed"));engine.diagnostics.exception("spatial ants",ex);}
        }
    }
    private void step(){colony.tick(layout,STEP,speed,false);ticks++;}
    /** Manual deterministic clock for fixtures, never concurrently with the real clock. */
    synchronized void advance(int count)throws IOException{
        initialize();if(walking||count<0||count>10000)throw new IOException("Invalid manual ant advance");
        refresh(false);for(int i=0;i<count;i++)step();
    }
    /** Passive lifecycle flags even before graph initialization or after admission seal.
     * No refresh, checkpoint, geometry allocation, or disk reads. */
    record Lifecycle(boolean initialized,boolean walking,boolean busy,boolean forces,boolean automatic,boolean forcePending){}
    synchronized Lifecycle lifecycle(){
        return new Lifecycle(layout!=null,walking,busy,forces,automatic,forcePending);
    }
    synchronized Snapshot snapshot()throws IOException{
        initialize();
        long visits=0,encounters=0;for(var a:colony.ants){visits+=a.visits;encounters+=a.encounters;}
        return new Snapshot(generation,ticks,walking,busy,colony.count,visits,encounters,colony.decisions,
                !busy&&colony.ready()!=null,message,failed,data,layout,List.copyOf(colony.markers(false)),forces,automatic,speed,(int)TimeUnit.NANOSECONDS.toSeconds(intervalNanos));
    }
    synchronized void refreshGraph()throws IOException{initialize();refresh(false);}
    synchronized void arrange(long expectedGeneration,Map<String,DocumentGraph.Point> requested)throws IOException{
        initialize();refresh(false);if(expectedGeneration!=generation)throw new IOException("Graph generation changed");
        var next=positions();
        for(var entry:requested.entrySet()){
            var point=entry.getValue();if(!next.containsKey(entry.getKey())||!Double.isFinite(point.x())||!Double.isFinite(point.y())||Math.abs(point.x())>1e8||Math.abs(point.y())>1e8)
                throw new IOException("Invalid graph position");
            next.put(entry.getKey(),point);
        }
        layout=DocumentGraph.reposition(layout,next);colony.updateGeometry(layout);generation++;forceEpoch++;velocity=Map.of();boundary=null;checkpoint();
    }
    synchronized String requestActivity()throws IOException{
        return request(null)?decisionAdmission.id:"";
    }
    synchronized CompletableFuture<DecisionResult> requestTracked(Engine.ScheduledRequest scheduled)throws IOException{
        return request(scheduled)?decisionCompletion:null;
    }
    synchronized boolean request(Engine.ScheduledRequest scheduled)throws IOException{
        initialize();refresh(false);if(busy)return false;
        if(!engine.aiConfigured())throw new IOException("Configure a model before remodeling");
        var sample=colony.ready();if(sample==null)return false;
        var admission=engine.scheduler.status();
        if(admission.paused()||admission.closing()||admission.running()+admission.queued()>=admission.capacity())return false;
        var graph=data;colony.submitted(sample);colony.mark(sample.ant(),"evaluating");busy=true;failed=false;decisionCompletion=new CompletableFuture<>();
        var completion=decisionCompletion;
        lastDispatch=System.nanoTime();message="Ant "+sample.ant()+" · "+sample.assignment()+" · queued";
        // Persist consumed sample before admission. Never automatically replay an interrupted request.
        try{
            checkpoint();
            decisionAdmission=engine.scheduler.submit(UUID.randomUUID().toString(),"ant-remodel",obj("ant",sample.ant(),"assignment",sample.assignment()),handle->{
                handle.check();evaluate(graph,sample,scheduled);
            },()->{});
            decisionAdmission.completion.whenComplete((outcome,failure)->{
                synchronized(this){
                    // A canceled queued job or failed admission journal may never enter evaluate().
                    if(decisionCompletion==completion&&!completion.isDone()){
                        busy=false;failed=true;disableAutomatic();colony.mark(sample.ant(),"error");
                        message="Ant decision "+(failure==null?outcome:"interrupted");
                        try{checkpoint();}catch(IOException ex){engine.diagnostics.exception("ant checkpoint",ex);}
                        completion.complete(new DecisionResult(message,false));
                    }
                }
            });
        }catch(IOException|RuntimeException ex){
            busy=false;failed=true;colony.mark(sample.ant(),"error");completion.completeExceptionally(ex);
            try{checkpoint();}catch(IOException cleanup){ex.addSuppressed(cleanup);}
            throw ex;
        }
        return true;
    }
    private void evaluate(DocumentGraph.Data graph,AntColony.Sample sample,Engine.ScheduledRequest scheduled){
        synchronized(this){message="Ant "+sample.ant()+" · "+sample.assignment()+" · evaluating";}
        AntRemodel.Result result=null;Exception failure=null;
        try{if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Ant decision canceled");
            result=remodel.apply(graph,sample,scheduled);
        }catch(Exception ex){failure=ex;}
        Thread.interrupted();
        synchronized(this){
            try{
                if(failure!=null)throw failure;
                var plan=result.plan();refresh(false);
                if(!plan.nest().isBlank()){
                    var hub=positions().get(plan.from());
                    if(hub!=null&&data.docs().containsKey(plan.nest()))move(plan.nest(),new DocumentGraph.Point(hub.x()+300,hub.y()+80));
                }
                if(plan.action().equals("carry"))carry(plan.from(),plan.to());
                colony.mark(sample.ant(),plan.action());
                message="Ant "+sample.ant()+" · "+plan.action()+" · "+plan.reason()+(result.journal().isBlank()?"":" · journal "+result.journal());
            }catch(Exception ex){failed=true;disableAutomatic();colony.mark(sample.ant(),"error");message="Ant "+sample.ant()+" · "+engine.diagnostics.redact(Objects.toString(ex.getMessage(),"failed"));engine.diagnostics.exception("spatial ant decision",ex);}
            finally{
                busy=false;
                try{checkpoint();}catch(IOException ex){failed=true;walking=false;automatic=false;message="Ant checkpoint failed";engine.diagnostics.exception("ant checkpoint",ex);}
                try{engine.scheduler.annotateCurrent(obj("outcome",failed?"failed":"completed","mutation_id",result==null?"":result.journal()));}
                catch(IOException ex){engine.diagnostics.exception("ant activity detail",ex);}
                decisionCompletion.complete(new DecisionResult(message,!failed));
            }
        }
    }
    private void move(String id,DocumentGraph.Point point){
        var next=positions();next.put(id,point);layout=DocumentGraph.reposition(layout,next);colony.updateGeometry(layout);generation++;
    }
    private void carry(String from,String to){
        var a=colony.geometry.boxes.get(from);var b=colony.geometry.boxes.get(to);if(a==null||b==null)return;
        double dx=b.cx()-a.cx(),dy=b.cy()-a.cy(),distance=Math.hypot(dx,dy);
        double clearance=(Math.hypot(a.width(),a.height())+Math.hypot(b.width(),b.height()))/2+40;
        if(distance<=clearance)return;double fraction=Math.min(.65,1-clearance/distance);
        move(from,new DocumentGraph.Point(a.x()+dx*fraction,a.y()+dy*fraction));
    }
    synchronized String undo()throws IOException{
        initialize();if(busy)throw new IOException("Wait for active work");
        walking=false;automatic=false;String result=AntRemodel.undo(vault);refresh(false);message=result;checkpoint();return result;
    }
    synchronized void checkpoint()throws IOException{
        if(layout==null)return;
        // Keep the authoritative geometry and colony in one atomic checkpoint.
        var points=obj();positions().forEach((id,p)->points.put(id,obj("x",p.x(),"y",p.y())));
        write(stateFile,obj("version",1,"ticks",ticks,"speed",speed,"inflight",busy,"positions",points,"colony",AntCheckpoint.encode(colony,fingerprints)));
        GraphPositions.save(positionFile,positions());engine.attention.checkpoint();
    }
    synchronized void stopAdmissions(){draining=true;walking=false;forces=false;disableAutomatic();if(pulse!=null)pulse.cancel(false);}
    void cancelDecision(){ActivityScheduler.Handle handle;synchronized(this){handle=decisionAdmission;}if(handle!=null)engine.scheduler.cancel(handle);}
    @Override public void close(){
        ActivityScheduler.Handle handle;CompletableFuture<DecisionResult> completion;
        synchronized(this){stopAdmissions();closed=true;handle=decisionAdmission;completion=decisionCompletion;clock.shutdown();forceWorker.shutdown();}
        if(handle!=null)engine.scheduler.cancel(handle);
        if(completion!=null)try{completion.get(135,TimeUnit.SECONDS);}
        catch(ExecutionException ex){/* Admission failure is terminal. */}
        catch(InterruptedException ex){Thread.currentThread().interrupt();throw new IllegalStateException("Ant shutdown interrupted",ex);}
        catch(TimeoutException ex){throw new IllegalStateException("Ant decision did not drain",ex);}
        Shutdown.drain(clock,5,"ant clock");Shutdown.drain(forceWorker,30,"graph forces");
        synchronized(this){try{checkpoint();}catch(IOException ex){throw new IllegalStateException("Ant checkpoint failed",ex);}}
    }
}
