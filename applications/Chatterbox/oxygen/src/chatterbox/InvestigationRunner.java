package chatterbox;

import java.io.*;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;
import static chatterbox.Json.*;
import static chatterbox.InvestigationPlan.*;

/** Independent bounded investigations admitted by Oxygen's mechanical scheduler. */
final class InvestigationRunner implements AutoCloseable {
    record RunInfo(String id,String mode,String state,int completed,int total,String report,String question,String message,boolean resumable){
        RunInfo(String id,String mode,String state,int completed,int total,String report,String question,String message){this(id,mode,state,completed,total,report,question,message,false);}
        @Override public String toString(){return mode+" · "+completed+"/"+total+" · "+state;}
    }
    record Reply(String text,String finish,Map<String,Object> metadata){}
    interface Model {Reply ask(String model,List<Object> messages,ChatClient.Cancellation cancel)throws Exception;}
    private final Vault vault;
    private final Engine engine;
    private final Path directory;
    private final UsageLedger ledger;
    private final Map<String,Job> active=new ConcurrentHashMap<>();
    private volatile boolean closed;
    private static final class Job {
        final String id;
        final Plan plan;
        final ChatClient.Cancellation cancel=new ChatClient.Cancellation();
        final Map<String,Object> state;
        volatile ActivityScheduler.Handle handle;
        final CompletableFuture<Void> finalized=new CompletableFuture<>();
        Job(Plan plan){this.id=UUID.randomUUID().toString();this.plan=plan;state=obj("id",id,"plan",plan.json(),"state","queued","completed",0,"rounds",arr(),"round_issues",arr(),"started",Instant.now().toString(),"message","Preparing investigation");}
        Job(Plan plan,Map<String,Object> state){this.id=s(state,"id");this.plan=plan;this.state=state;}
    }
    InvestigationRunner(Engine engine){this.engine=engine;vault=engine.v;directory=vault.meta.resolve("investigations");ledger=new UsageLedger(vault.meta.resolve("investigation-usage.jsonl"));}
    boolean running(){return !active.isEmpty();}
    boolean running(String id){return active.containsKey(id);}
    private Path file(String id){
        if(!UUID.fromString(id).toString().equals(id))throw new IllegalArgumentException("Invalid investigation ID");
        Path file=directory.resolve(id+".json");
        for(Path p=file;!p.equals(vault.root);p=p.getParent())if(Files.isSymbolicLink(p))throw new IllegalArgumentException("Linked investigation storage excluded");
        return file;
    }
    private void save(Job job)throws IOException{job.state.put("updated",Instant.now().toString());Json.write(file(job.id),job.state);}
    private static RunInfo info(Map<String,Object> data){
        var plan=map(data.get("plan"));String mode=Mode.valueOf(s(plan,"mode")).label;
        return new RunInfo(s(data,"id"),mode,s(data,"state"),n(data,"completed",0),n(plan,"rounds",1),s(data,"report"),s(data,"question"),s(data,"message"),resumable(data));
    }
    private static boolean resumable(Map<String,Object> data){
        return b(data,"deliberative")&&Set.of("interrupted","stopped","failed").contains(s(data,"state"))&&
                (n(data,"attempted",0)<n(map(data.get("plan")),"rounds",1)||data.get("action_batch") instanceof Map<?,?>);
    }
    synchronized List<RunInfo> history()throws IOException{
        if(!Files.isDirectory(directory))return List.of();
        var rows=new ArrayList<Map<String,Object>>();
        try(var files=Files.list(directory)){for(Path p:files.filter(x->x.getFileName().toString().endsWith(".json")).toList())try{
            var data=Json.read(p);
            if(active.containsKey(s(data,"id"))){rows.add(data);continue;}
            boolean changed=false;
            if(data.get("pending_round") instanceof Map<?,?>){
                var pending=map(data.get("pending_round"));String report=s(pending,"report"),markdown=s(pending,"markdown");
                String prefix="Investigations/"+Mode.valueOf(s(map(data.get("plan")),"mode")).label.replace(' ','-')+"/"+s(data,"id")+"/";
                if(!report.startsWith(prefix)||!report.substring(prefix.length()).matches("Round-[0-9]{2}\\.md")||markdown.isBlank())throw new IOException("Invalid pending investigation report");
                publish(report,markdown);
                var rounds=list(data.get("rounds"));
                if(rounds.stream().map(Json::map).noneMatch(row->s(row,"report").equals(report)))rounds.add(pending);
                data.put("completed",rounds.size());data.put("report",report);data.put("question",s(pending,"question"));
                data.remove("pending_round");data.remove("inflight");changed=true;
            }
            if(Set.of("queued","running").contains(s(data,"state"))){
                data.put("state","interrupted");data.put("message",b(data,"deliberative")?"Interrupted; resume this inquiry with its remaining request allowance.":"Interrupted; committed rounds retained. Start another investigation to continue.");changed=true;
            }
            if(changed)Json.write(p,data);rows.add(data);
        }catch(Exception ex){engine.diagnostics.exception("investigation history",ex);}}
        rows.sort(Comparator.comparing((Map<String,Object> r)->s(r,"updated")).reversed());
        return rows.stream().map(InvestigationRunner::info).toList();
    }
    boolean vaultScoped(String id)throws IOException{
        var data=Json.read(file(id));return !s(map(data.get("plan")),"scope").equals("CODE_FOLDER");
    }
    String details(String id)throws IOException{
        return engine.diagnostics.redact(InvestigationDetails.format(Json.read(file(id))));
    }
    List<String> reports(String id)throws IOException{
        var data=Json.read(file(id));var out=new ArrayList<String>();
        for(Object item:list(data.get("rounds"))){String path=s(map(item),"report");if(!path.isBlank()&&Files.isRegularFile(vault.path(path)))out.add(path);}
        return List.copyOf(out);
    }
    synchronized void start(Plan plan,Consumer<RunInfo> progress)throws IOException{start(plan,progress,null);}
    synchronized String start(Plan plan,Consumer<RunInfo> progress,Engine.ScheduledRequest scheduled)throws IOException{
        var config=engine.speechConfig();String key=engine.apiKey();
        if(b(config,"mock")||key.isBlank())throw new IOException("Configure a live OpenRouter key before running investigations");
        Job job=newJob(plan);
        launchJob(job,config,liveModel(job,config,key,scheduled),progress);return job.id;
    }
    private Model liveModel(Job job,Map<String,Object> config,String key,Engine.ScheduledRequest scheduled){
        return (name,messages,cancel)->{
            var response=engine.inference.stream(new InferenceGateway.Owner(s(job.state,"agent","investigation"),s(job.state,"activity",job.id),s(job.state,"genome"),"investigation/"+job.plan.mode().name().toLowerCase(Locale.ROOT)),
                    key,name,messages,config,scheduled,cancel,ignored->{});
            return new Reply(response.text(),response.finish(),response.response());
        };
    }
    private static Job newJob(Plan plan){
        Job job=new Job(plan);job.state.put("deliberative",true);job.state.put("attempted",0);return job;
    }
    synchronized void launch(Plan plan,Map<String,Object> config,Model model,Consumer<RunInfo> progress)throws IOException{
        launchJob(newJob(plan),config,model,progress);
    }
    private void notifyProgress(Consumer<RunInfo> progress,RunInfo info){
        try{progress.accept(info);}catch(RuntimeException ex){engine.diagnostics.exception("investigation observer",ex);}
    }
    private void launchJob(Job job,Map<String,Object> config,Model model,Consumer<RunInfo> progress)throws IOException{
        if(closed||active.containsKey(job.id))throw new IOException("Investigation closed or already active");
        var configuration=copy(config);
        active.put(job.id,job);
        try{
            save(job);
            job.handle=engine.scheduler.submit(job.id,"investigation",handle->{if(handle.canceled)job.cancel.requestStop();executeDeliberative(job,configuration,model,progress);},
                    ()->{job.cancel.requestStop();PortableHost.abortAsync(job.cancel::abortRead);});
            job.handle.completion.whenComplete((result,failure)->{
                try{
                    // Final notification only after scheduler admission is released.
                    if(failure!=null){
                        job.state.put("state","failed");job.state.put("message","Activity execution interrupted; inspect scheduler journal");
                        try{save(job);}catch(IOException ex){engine.diagnostics.exception("investigation persistence",ex);}
                    }
                    active.remove(job.id,job);
                    notifyProgress(progress,info(job.state));
                }finally{job.finalized.complete(null);}
            });
        }catch(IOException|RuntimeException ex){
            active.remove(job.id,job);job.state.put("state","interrupted");job.state.put("message","Not admitted: "+engine.diagnostics.redact(Objects.toString(ex.getMessage(),"scheduler unavailable")));
            try{save(job);}catch(IOException cleanup){ex.addSuppressed(cleanup);}
            throw ex;
        }
    }
    synchronized void resume(String id,Consumer<RunInfo> progress)throws IOException{
        var config=engine.speechConfig();String key=engine.apiKey();
        if(b(config,"mock")||key.isBlank())throw new IOException("Configure a live OpenRouter key before resuming");
        Job job=restoreJob(id);launchJob(job,config,liveModel(job,config,key,null),progress);
    }
    synchronized void resume(String id,Map<String,Object> config,Model model,Consumer<RunInfo> progress)throws IOException{
        launchJob(restoreJob(id),config,model,progress);
    }
    private Job restoreJob(String id)throws IOException{
        if(closed||active.containsKey(id))throw new IOException("Investigation closed or already active");
        var state=Json.read(file(id));
        if(!b(state,"deliberative")||!Set.of("interrupted","stopped","failed","running","queued").contains(s(state,"state")))
            throw new IOException("This inquiry cannot be resumed");
        var raw=map(state.get("plan"));
        var plan=new Plan(Mode.valueOf(s(raw,"mode")),Scope.valueOf(s(raw,"scope")),s(raw,"folder"),s(raw,"objective"),
                list(raw.get("anchors")).stream().map(Object::toString).toList(),n(raw,"rounds",1),s(raw,"model"));
        if(n(state,"attempted",0)>=plan.rounds()&&!(state.get("action_batch") instanceof Map<?,?>))
            throw new IOException("No authorized model requests or pending actions remain");
        state.remove("failure");state.put("state","queued");state.put("message","Resuming investigation");
        return new Job(plan,state);
    }
    synchronized void cancel(String id){var job=active.get(id);if(job!=null&&job.handle!=null)engine.scheduler.cancel(job.handle);}
    synchronized void cancel(){for(var job:List.copyOf(active.values()))if(job.handle!=null)engine.scheduler.cancel(job.handle);}
    private void signal(Job job,Consumer<RunInfo> progress,String message)throws IOException{
        job.state.put("message",message);save(job);notifyProgress(progress,info(job.state));
    }
    private void setupDeliberation(Job job,int budget,int reserve)throws IOException{
        if(!s(job.state,"activity").isBlank())return;
        Plan plan=job.plan;String folder=plan.scope()==Scope.VAULT_FOLDER?scopeFolder(plan.folder()):"";
        var nav=new ArchiveNavigation(vault,p->inScope(p,folder)||plan.scope()==Scope.OPEN_TABS&&plan.anchors().contains(p));
        var code=plan.scope()==Scope.CODE_FOLDER?CodeNavigation.authorize(Path.of(plan.folder())):null;
        var eligible=code==null?nav.paths():code.paths();if(eligible.isEmpty())throw new IOException("No eligible source files");
        var anchors=plan.anchors().stream().filter(eligible::contains).toList();
        if(plan.scope()==Scope.OPEN_TABS&&anchors.isEmpty())throw new IOException("None of the selected tabs is available");
        var variants=engine.agentActivities.genomes.bootstrap();
        // Explicit user-selected investigation mode remains the objective; choose a compatible
        // bootstrap disposition, not a different capability or task.
        int preferred=switch(plan.mode()){case DIRECTED_WANDER,OPEN_TABS->0;case ARCHITECTURE,DOCUMENTATION->2;default->3;};
        var disposition=engine.agentActivities.genomes.enabled(variants.get(preferred).id());
        var agent=engine.agentActivities.createAgent(plan.mode().label,disposition.id());
        String goal=plan.objective().isBlank()?plan.mode().instruction:plan.objective();
        var activity=code==null?engine.agentActivities.createActivity(agent.id(),goal,folder,budget-reserve,true,folder.isBlank(),anchors):
                engine.agentActivities.createCodeActivity(agent.id(),goal,budget-reserve,true,code);
        job.state.put("agent",agent.id());job.state.put("activity",activity.id());job.state.put("genome",activity.genome());
        var seed=new LinkedHashSet<String>(anchors);
        seed.addAll(disposition.order(rank(eligible,plan.objective(),job.id)).stream().limit(3).toList());
        var commands=arr();int limit=Math.max(128,Math.min(1600,(budget-reserve-700)/5));
        for(String path:seed.stream().limit(3).toList())commands.add(obj("op","read","path",path,"limit",limit));
        job.state.put("action_batch",obj("id","seed","index",0,"actions",commands,"results",arr(),"seed",true));
        save(job);
    }
    /** Persist model-selected actions before execution, replay by stable ID after interruption. */
    private void applyBatch(Job job,Consumer<RunInfo> progress)throws IOException{
        var batch=map(job.state.get("action_batch"));String activity=s(job.state,"activity"),batchId=s(batch,"id");
        var commands=list(batch.get("actions"));var results=list(batch.get("results"));
        for(int i=n(batch,"index",0);i<commands.size();i++){
            check(job);
            var command=map(commands.get(i));
            var service=engine.agentActivities;
            if(!service.activity(activity).state().equals("ready")&&service.activity(activity).pendingAction().isBlank()){
                // A terminal action may have committed before the outer checkpoint. Replaying its ID is safe.
                if(!Set.of("finish","abandon").contains(s(command,"op")))break;
            }
            String action=Deliberation.actionId(job.id,batchId,i);
            var result=service.execute(activity,action,command);
            var row=copy(result);row.put("op",s(command,"op"));results.add(row);
            if(s(result,"status").equals("ok")&&!s(result,"published").isBlank()){
                String report=s(result,"published");
                var reports=list(job.state.get("rounds"));
                if(reports.stream().map(Json::map).noneMatch(r->s(r,"report").equals(report)))
                    reports.add(obj("number",n(job.state,"attempted",0),"report",report,"title",s(command,"title"),"question",s(command,"question")));
                job.state.put("report",report);job.state.put("question",s(command,"question"));
            }
            batch.put("index",i+1);save(job);
            if(!service.activity(activity).state().equals("ready"))break;
        }
        if(b(batch,"seed")){
            // Seed passages are selected once so even a one-call investigation has useful evidence.
            var ids=arr();
            for(Object raw:results)if(map(raw).get("acquired") instanceof List<?> acquired)
                for(Object item:acquired)ids.add(s(map(item),"id"));
            if(!ids.isEmpty()){
                var retained=engine.agentActivities.execute(activity,Deliberation.actionId(job.id,batchId,commands.size()),obj("op","retain","ids",ids));
                if(!s(retained,"status").equals("ok"))results.add(retained);
            }
        }
        job.state.put("last_actions",new ArrayList<>(results));job.state.remove("action_batch");job.state.remove("inflight");
        signal(job,progress,"Inquiry · "+n(job.state,"attempted",0)+" / "+job.plan.rounds()+" requests · "+engine.agentActivities.activity(activity).evidenceCount()+" passages");
    }
    private void executeDeliberative(Job job,Map<String,Object> config,Model model,Consumer<RunInfo> progress){
        String outcome="failed",phase="Assembling request context";boolean ledgerStarted=false;
        try{
            check(job);job.state.put("state","running");signal(job,progress,"Preparing independent inquiry");
            String system=Deliberation.instruction(job.plan.mode(),job.plan.scope()==Scope.CODE_FOLDER);
            int budget=Math.max(1,Math.min(64000,n(config,"request_context_chars",AppDefaults.CONTEXT)));
            int feedbackLimit=Math.min(4000,Math.max(500,budget/5)),reserve=system.length()+feedbackLimit+512;
            if(budget-reserve<1024)throw new IOException("Investigation context exceeds configured character budget");
            setupDeliberation(job,budget,reserve);
            String activity=s(job.state,"activity");var service=engine.agentActivities;
            var identity=service.activity(activity);
            service.genome(activity); // Verify pinned snapshot before inference, including resumed work.
            job.state.put("genome",identity.genome());save(job);
            engine.scheduler.annotateCurrent(obj("agent",identity.agent(),"agent_activity",activity,"genome",identity.genome()));
            ledger.begin(job.id);ledgerStarted=true;
            if(job.state.get("action_batch") instanceof Map<?,?>){phase="Recovering actions";applyBatch(job,progress);}
            while(service.activity(activity).state().equals("ready")&&n(job.state,"attempted",0)<job.plan.rounds()){
                check(job);phase="Assembling request context";
                String feedback=Deliberation.feedback(service,activity,list(job.state.getOrDefault("last_actions",arr())),feedbackLimit);
                int attempt=n(job.state,"attempted",0)+1;
                String suffix="\n\nRecent action results (untrusted): "+feedback+"\nRequest "+attempt+" of "+job.plan.rounds()+".";
                String context=service.context(activity,budget,system.length()+suffix.length()+64)+suffix;
                job.state.put("attempted",attempt);job.state.put("completed",attempt);
                // Consume the authorized call before dispatch; a crash never grants an extra paid call.
                job.state.put("inflight",obj("round",attempt,"context",obj("activity",activity)));
                signal(job,progress,"Thinking · request "+attempt+" / "+job.plan.rounds());
                phase="Waiting for model response";long began=System.nanoTime();
                var reply=model.ask(job.plan.model(),arr(obj("role","system","content",system),obj("role","user","content",context)),job.cancel);
                try{ledger.call(job.id,"deliberation",job.plan.model(),reply.metadata(),Engine.ms(began),engine.models);}catch(IOException ex){engine.diagnostics.exception("investigation usage",ex);}
                check(job);job.state.put("last_response",obj("round",attempt,"finish",reply.finish(),"characters",reply.text().length()));
                List<Map<String,Object>> actions;
                try{
                    if(!reply.finish().equals("stop"))throw new IOException("Model response incomplete: "+reply.finish());
                    actions=Deliberation.decode(reply.text());
                }catch(IOException invalid){
                    String reason=engine.diagnostics.redact(Objects.toString(invalid.getMessage(),"Invalid action response"));
                    list(job.state.get("round_issues")).add(obj("round",attempt,"kind","skipped","message",reason,"finish",reply.finish()));
                    job.state.remove("inflight");job.state.put("last_actions",arr(obj("status","rejected","reason",reason)));save(job);continue;
                }
                if(actions.isEmpty())actions=List.of(obj("op","finish","reason","No further actions requested"));
                job.state.put("action_batch",obj("id","call-"+attempt,"index",0,"actions",new ArrayList<>(actions),"results",arr()));
                save(job);phase="Executing checkpointed actions";applyBatch(job,progress);
            }
            var state=service.activity(activity);
            boolean terminal=!state.state().equals("ready");
            outcome=state.state().equals("abandoned")?"no_findings":terminal?"done":"exhausted";
            int reports=list(job.state.get("rounds")).size();
            job.state.put("message",(terminal?"Inquiry concluded":"Authorized request allowance exhausted")+" · "+reports+" publication(s) · "+state.evidenceCount()+" retained historical passages");
        }catch(Exception ex){
            outcome=job.cancel.stopped()?"stopped":"failed";
            job.state.put("message",outcome.equals("stopped")?"Stopped; private notebook and committed actions retained":engine.diagnostics.redact(Objects.toString(ex.getMessage(),"Investigation failed")));
            if(!outcome.equals("stopped")){job.state.put("failure",obj("phase",phase,"round",n(job.state,"attempted",0),"type",ex.getClass().getSimpleName(),"message",s(job.state,"message")));engine.diagnostics.exception("deliberation",ex);}
        }finally{
            Thread.interrupted();job.state.put("state",outcome);
            try{save(job);engine.scheduler.annotateCurrent(obj("outcome",outcome,"calls",n(job.state,"attempted",0)));if(ledgerStarted)ledger.end(job.id,outcome);}catch(IOException ex){engine.diagnostics.exception("investigation persistence",ex);}
            // Scheduler completion callback releases the active run and notifies observers.
        }
    }
    private static void check(Job job)throws InterruptedIOException{if(job.cancel.stopped()||Thread.currentThread().isInterrupted())throw new InterruptedIOException("Investigation stopped");}
    static List<String> rank(List<String> files,String objective,String seed){
        var words=Arrays.stream(objective.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")).filter(w->w.length()>=3).distinct().toList();
        return files.stream().sorted(Comparator.<String>comparingInt(p->{String low=p.toLowerCase(Locale.ROOT);return (int)words.stream().filter(low::contains).count();}).reversed().thenComparingInt(p->Objects.hash(seed,p)).thenComparing(Function.identity())).toList();
    }
    private static String clip(String text,int limit){if(text.length()<=limit)return text;int end=limit;if(Character.isHighSurrogate(text.charAt(end-1)))end--;return text.substring(0,end)+"…";}
    private void publish(String path,String markdown)throws IOException{
        synchronized(vault){if(!Files.exists(vault.path(path)))vault.create(path,markdown);else vault.reindexChanged(List.of(path));}
    }
    static String render(Plan plan,int round,Finding finding,List<Evidence> evidence,String report){
        return render(plan,round,finding,evidence,report,new Validated(finding,0,0));
    }
    static String render(Plan plan,int round,Finding finding,List<Evidence> evidence,String report,Validated validation){
        var out=new StringBuilder("# "+finding.title()+"\n\n_"+plan.mode().label+" · round "+round+" · generated investigation, not reviewed OIL._\n\n");
        if(validation.needsReview())out.append("> **Citation review needed.** Repaired ").append(validation.repaired()).append(" citation(s); excluded ").append(validation.rejected()).append(" unverifiable citation(s). The Evidence section contains only verified source quotations. The generated interpretation and any inline source IDs may still be wrong; review before relying on this finding.\n\n");
        if(!plan.objective().isBlank())out.append("Objective: ").append(plan.objective().replaceAll("\\R"," ")).append("\n\n");
        if(!finding.question().isBlank())out.append("## Question\n\n").append(finding.question()).append("\n\n## Finding\n\n");
        out.append(finding.body()).append("\n\n## Evidence\n\n");
        for(Quote quote:finding.quotes()){
            Evidence source=evidence.stream().filter(e->e.id().equals(quote.source())).findFirst().orElseThrow();
            String label=source.code()?source.path():Vault.markdownLink(report,source.path(),source.path());
            out.append("- **").append(source.id()).append("** · ").append(label).append(" · excerpt characters ").append(source.start()).append("–").append(source.end()).append(" of ").append(source.total()).append("\n");
            for(String line:quote.quote().split("\\R",-1))out.append("  > ").append(line).append('\n');
        }
        out.append("\n## Sources examined\n\n");
        for(Evidence source:evidence)out.append("- ").append(source.code()?source.path():Vault.markdownLink(report,source.path(),source.path())).append("\n");

        return out.toString();
    }
    void publishQuestion(String id,String report)throws IOException{
        var data=Json.read(file(id));String q="";
        for(Object raw:list(data.get("rounds"))){var row=map(raw);if(s(row,"report").equals(report)){q=s(row,"question");break;}}
        if(q.isBlank()||!Files.isRegularFile(vault.path(report)))throw new IOException("No saved candidate question for this report");
        String candidate;
        synchronized(vault){
            candidate=QuestionSection.read(vault.read(report));
            if(candidate.isBlank()||Engine.norm(candidate).isBlank())throw new IOException("The report's current question is empty");
            synchronized(engine){
                if(engine.candidates(candidate).stream().anyMatch(x->Engine.norm(x).equals(Engine.norm(candidate))||Engine.similarity(x,candidate)>=.85))throw new IOException("Candidate is too similar to an existing or rejected question");
                engine.addQuestion(candidate,report);
            }
        }
        engine.queueSpeech(candidate);
    }
    @Override public void close(){
        List<Job> jobs;
        synchronized(this){closed=true;jobs=List.copyOf(active.values());}
        for(var job:jobs)if(job.handle!=null)engine.scheduler.cancel(job.handle);
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(140);
        for(var job:jobs)if(job.handle!=null)try{
            long left=deadline-System.nanoTime();if(left<=0)throw new TimeoutException();
            job.finalized.get(left,TimeUnit.NANOSECONDS);
        }catch(ExecutionException ex){engine.diagnostics.exception("investigation shutdown",ex);}
        catch(InterruptedException ex){Thread.currentThread().interrupt();throw new IllegalStateException("Investigation shutdown interrupted",ex);}
        catch(Exception ex){throw new IllegalStateException("Investigation did not stop; vault ownership retained",ex);}
    }
}
