package chatterbox;

import java.io.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import static chatterbox.Json.*;

/** Optional headless periodic work policy. Does not coordinate or exclude independent agents. */
final class UnattendedWork implements AutoCloseable {
    enum Task { WANDER, ANTS, CURIOSITY, CLEANUP }
    record Settings(UnattendedBudget.Policy policy,int minutes,Set<Task> tasks){
        Settings{Objects.requireNonNull(policy);tasks=Set.copyOf(tasks);if(minutes<1||minutes>1440||tasks.isEmpty())throw new IllegalArgumentException("Select at least one operation and an interval of 1–1440 minutes");}
        Map<String,Object> json(){return obj("monthly_usd",policy.usd(),"monthly_requests",policy.requests(),"minutes",minutes,"tasks",tasks.stream().map(Enum::name).sorted().toList());}
        static Settings defaults(){return new Settings(new UnattendedBudget.Policy(2,500),30,Set.of(Task.CURIOSITY,Task.CLEANUP));}
        static Settings read(Object raw){
            if(!(raw instanceof Map<?,?>))return defaults();
            var m=map(raw);var tasks=EnumSet.noneOf(Task.class);for(Object t:list(m.get("tasks")))tasks.add(Task.valueOf(t.toString()));
            Double usd=ModelCatalog.number(m.get("monthly_usd"));if(usd==null)throw new IllegalArgumentException("Invalid stored monthly allowance");
            return new Settings(new UnattendedBudget.Policy(usd,n(m,"monthly_requests",0)),n(m,"minutes",0),tasks);
        }
    }
    private final Engine engine;
    private final InvestigationRunner investigations;
    record Activity(List<String> paths,String revision){Activity{paths=List.copyOf(paths);}}
    private String activeRevision="";
    private final Path file,log;
    private final ScheduledExecutorService timer=Executors.newSingleThreadScheduledExecutor(r->{Thread t=new Thread(r,"oxygen-unattended");t.setDaemon(true);return t;});
    private ActivityScheduler.Handle scheduledJob;
    private String investigationId="";
    private CompletableFuture<SpatialAnts.DecisionResult> antDecision;
    private AtomicReference<InvestigationRunner.RunInfo> inquiryResult;
    private volatile String cleanupResult="";
    private final ArrayDeque<String> operations=new ArrayDeque<>();
    final UnattendedBudget budget;
    private final Clock clock;
    private Settings settings;
    private Map<String,Object> state;
    private boolean armed,closed;
    private Task active;
    private Instant due=Instant.EPOCH;
    private Instant antWaitStarted;
    private String status="Paused. Arm explicitly to run unattended work.";
    private int cursor;
    UnattendedWork(Engine engine,InvestigationRunner investigations)throws IOException{
        this.engine=engine;this.investigations=investigations;
        clock=Clock.systemDefaultZone();file=engine.v.meta.resolve("unattended.json");log=engine.v.meta.resolve("unattended-operations.jsonl");
        Files.createDirectories(engine.v.meta);
        budget=engine.budget;
        state=Files.isRegularFile(file)?Json.read(file):obj("version",1,"settings",Settings.defaults().json(),"cursor",0);
        if(n(state,"version",0)!=1)throw new IOException("Unsupported unattended state");
        settings=Settings.read(state.get("settings"));cursor=Math.max(0,n(state,"cursor",0));
        if(s(state,"state").equals("running")){
            state.put("state","interrupted");state.put("message","Previous operation interrupted; check its own checkpoint and any uncertain charges.");save();
        }
        // An application restart is a consent boundary. Never resume paid work automatically.
        if(s(state,"state").equals("interrupted"))status=s(state,"message");
        if(Files.isRegularFile(log))try(var reader=Files.newBufferedReader(log)){
            String line;while((line=reader.readLine())!=null){try{remember(Json.map(Json.parse(line)));}catch(RuntimeException ignored){}}
        }catch(IOException ex){engine.diagnostics.exception("unattended log",ex);}
        timer.scheduleWithFixedDelay(this::tick,0,2,TimeUnit.SECONDS);
    }
    synchronized Settings settings(){return settings;}
    synchronized boolean armed(){return armed;}
    synchronized boolean running(){return active!=null;}
    synchronized String status(){return status;}
    synchronized String activeName(){return active==null?"None":active.name();}
    synchronized List<String> recentOperations(){return List.copyOf(operations);}
    String logPath(){return log.toString();}
    private void remember(Map<String,Object> row){
        operations.addFirst(s(row,"time")+" · "+s(row,"event")+" "+s(row,"operation")+" · "+s(row,"message"));
        while(operations.size()>25)operations.removeLast();
    }
    synchronized Instant due(){return due;}
    synchronized void configure(Settings value)throws IOException{
        if(armed||running())throw new IOException("Pause and allow the current operation to finish before changing settings");
        settings=value;state.put("settings",value.json());save();
    }
    private void save()throws IOException{state.put("cursor",cursor);state.put("updated",clock.instant().toString());Json.write(file,state);}
    private void event(String kind,Task task,String message)throws IOException{
        Files.createDirectories(log.getParent());
        var row=obj("time",clock.instant().toString(),"event",kind,"operation",task==null?"":task.name(),"message",message);
        PortableFiles.writeString(log,stringify(row)+"\n",StandardOpenOption.CREATE,StandardOpenOption.APPEND);remember(row);
    }
    synchronized void arm()throws IOException{
        if(closed||armed||running())throw new IOException("Pause existing unattended work before arming");
        boolean paid=settings.tasks().stream().anyMatch(t->t!=Task.CLEANUP);
        if(paid){
            var cfg=engine.speechConfig();
            if(b(cfg,"mock")||!engine.providerAvailable()||engine.apiKey().isBlank()||s(cfg,"model").isBlank())throw new IOException("Configure a live model before arming paid operations");
            checkBudget();
            for(String key:List.of("model","navigation_model","novelty_model")){
                String model=s(cfg,key);if(model.isBlank())continue;
                var price=engine.models.model(model);if(price.input()==null||price.output()==null)throw new IOException("Refresh prices for "+model+" in Settings");
            }
        }
        state.put("state","armed");state.put("message","Explicitly armed for this application session");save();
        event("armed",null,"Explicit user authorization");
        armed=true;antWaitStarted=null;due=clock.instant();status="Armed; waiting for the next eligible operation";
    }
    private void checkBudget()throws IOException{
        var current=budget.snapshot();
        if(current.uncertain()>0)throw new IOException("An unattended charge is uncertain; reconcile it before continuing");
        if(current.requests()>=settings.policy().requests()||current.charged()+current.reserved()>=settings.policy().usd())throw new IOException("Unattended monthly allowance reached");
    }
    synchronized void pause(){
        armed=false;
        if(scheduledJob!=null)engine.scheduler.cancel(scheduledJob);
        if(!investigationId.isBlank())investigations.cancel(investigationId);
        status=active==null?"Paused":"Pausing after current bounded operation";
        try{if(active==null)state.put("state","paused");state.put("message",status);save();event("pause",active,status);}catch(IOException ex){engine.diagnostics.exception("unattended pause",ex);}
    }
    private void fail(Exception ex){
        armed=false;status="Paused: "+engine.diagnostics.redact(Objects.toString(ex.getMessage(),"Unattended operation failed"));
        try{if(active==null)state.put("state","paused");state.put("message",status);save();event("blocked",active,status);}catch(IOException error){engine.diagnostics.exception("unattended state",error);}
    }
    synchronized void tick(){
        if(closed)return;
        try{
            if(active==Task.WANDER&&scheduledJob!=null&&scheduledJob.completion.isDone()){
                var checkpoint=engine.wanderCheckpoint(scheduledJob.id);String outcome=scheduledJob.completion.getNow("failed");
                finish("Wander "+s(checkpoint,"phase"),outcome.equals("completed")&&s(checkpoint,"execution").equals("completed"));return;
            }
            if(active==Task.ANTS&&antDecision!=null&&antDecision.isDone()){
                var result=antDecision.join();finish(result.message(),result.success());return;
            }
            if(active==Task.CURIOSITY&&inquiryResult!=null&&inquiryResult.get()!=null){
                var result=inquiryResult.get();finish(result.message(),Set.of("done","exhausted","partial","no_findings").contains(result.state()));return;
            }
            if(active==Task.CLEANUP&&scheduledJob!=null&&scheduledJob.completion.isDone()){
                finish(cleanupResult,scheduledJob.completion.getNow("failed").equals("completed"));return;
            }
            if(active!=null||!armed)return;
            var admission=engine.scheduler.status();
            if(admission.paused()||admission.closing()||admission.running()+admission.queued()>=admission.capacity())return;
            if(clock.instant().isBefore(due))return;
            var tasks=Arrays.stream(Task.values()).filter(settings.tasks()::contains).toList();
            Task selected=tasks.get(Math.floorMod(cursor,tasks.size()));
            if(selected!=Task.CLEANUP)checkBudget();
            Engine.ScheduledRequest request=new Engine.ScheduledRequest(budget,settings.policy());
            if(selected==Task.ANTS){
                // Wait for the actual walkers to collect a sample; no fabricated traversal.
                if(engine.spatialAnts.busy())return;
                if(!engine.spatialAnts.prepareScheduled()){
                    if(antWaitStarted==null)antWaitStarted=clock.instant();
                    if(Duration.between(antWaitStarted,clock.instant()).toSeconds()>=120){cursor++;antWaitStarted=null;due=clock.instant().plusSeconds(settings.minutes()*60L);status="No local ant sample within two minutes; skipped";save();event("skipped",selected,status);}
                    else status="Waiting for a local ant sample";return;
                }
                antWaitStarted=null;
            }
            Activity activity=selected==Task.CURIOSITY?collectActivity(engine.v,engine.v.notes(false)):null;
            if(activity!=null&&(activity.paths().isEmpty()||activity.revision().equals(s(state,"last_curiosity_revision")))){
                cursor++;due=clock.instant().plusSeconds(settings.minutes()*60L);status="No new human activity records; curiosity round skipped";save();event("skipped",selected,status);return;
            }
            activeRevision=activity==null?"":activity.revision();
            active=selected;state.put("state","running");state.put("operation",selected.name());state.put("started",clock.instant().toString());state.put("message","Running "+selected.name());save();
            event("begin",selected,"Scheduled operation");status="Running "+selected.name();
            switch(selected){
                case WANDER -> scheduledJob=engine.startIndependentWander("",request);
                case ANTS -> {antDecision=engine.spatialAnts.requestTracked(request);if(antDecision==null)finish("Ant sample no longer available",true);}
                case CURIOSITY -> {
                    var plan=new InvestigationPlan.Plan(InvestigationPlan.Mode.OPEN_TABS,InvestigationPlan.Scope.OPEN_TABS,"",
                        "Investigate a surprising connection suggested by recent human activity. Follow evidence beyond the activity records; distinguish actual recorded behavior from inference.",activity.paths(),1,s(engine.speechConfig(),"model"));
                    var result=new AtomicReference<InvestigationRunner.RunInfo>();inquiryResult=result;
                    investigationId=investigations.start(plan,info->{if(!Set.of("queued","running").contains(info.state()))result.set(info);},request);
                }
                case CLEANUP -> {
                    cleanupResult="";
                    scheduledJob=engine.scheduler.submit(UUID.randomUUID().toString(),"unattended-cleanup",handle->{handle.check();cleanupResult=LinkRemnants.cleanOne(engine.v);},()->{});
                }
            }
        }catch(Exception ex){if(active!=null)finish(Objects.toString(ex.getMessage(),"Operation failed"),false);else fail(ex);}
    }
    private void finish(String message,boolean success){
        Task task=active;active=null;scheduledJob=null;investigationId="";inquiryResult=null;antDecision=null;cursor++;
        due=clock.instant().plusSeconds(settings.minutes()*60L);
        if(!success)armed=false;
        if(success&&task==Task.CURIOSITY)state.put("last_curiosity_revision",activeRevision);
        activeRevision="";
        status=(success?"Completed: ":"Paused after failure: ")+message;
        try{
            state.put("state",armed?"armed":"paused");state.put("message",status);state.put("finished",clock.instant().toString());state.put("next_due",due.toString());save();event(success?"end":"failed",task,message);
            if(armed&&settings.tasks().stream().anyMatch(t->t!=Task.CLEANUP))checkBudget();
        }catch(Exception ex){fail(ex);}

    }
    synchronized void reconcile(String id,double verifiedCharge)throws IOException{
        if(armed||running())throw new IOException("Pause unattended work and wait for completion before reconciliation");
        engine.inference.reconcile(id,verifiedCharge);event("reconcile",null,id+" · verified USD "+verifiedCharge);
    }
    static Activity collectActivity(Vault vault,List<String> notes){
        record Stamp(String path,long modified,long size){}
        var latest=new LinkedHashMap<String,Stamp>();
        for(String path:notes){
            String folder=path.startsWith("Journals/")?"journal":path.startsWith("Listening sessions/")?"listen":path.startsWith("Chats/")?"chat":"";
            if(folder.isBlank())continue;
            try{
                var attrs=Files.readAttributes(vault.path(path),java.nio.file.attribute.BasicFileAttributes.class);
                if(!attrs.isRegularFile()||attrs.size()==0)continue;
                var stamp=new Stamp(path,attrs.lastModifiedTime().toMillis(),attrs.size());var old=latest.get(folder);
                if(old==null||stamp.modified()>old.modified()||stamp.modified()==old.modified()&&stamp.path().compareTo(old.path())>0)latest.put(folder,stamp);
            }catch(IOException ignored){}
        }
        var values=latest.values().stream().sorted(Comparator.comparing(Stamp::path)).toList();
        return new Activity(values.stream().map(Stamp::path).toList(),Vault.hash(values.toString()));
    }
    @Override public void close(){
        synchronized(this){
            if(closed)return;
            pause();closed=true;timer.shutdown();
            // Active operations retain their running marker on process exit.
            // Engine drains its shared scheduler and spatial worker before releasing the vault.
        }
        Shutdown.drain(timer,5,"unattended clock");
    }
}
