package chatterbox;

import java.io.*;
import java.net.URI;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import static chatterbox.Json.*;

/** One paid-call boundary for a vault. Behavior and response schema stay with callers. */
final class InferenceGateway implements AutoCloseable {
    record Owner(String agent,String activity,String genome,String operation){}
    // One scope per executing thread, even if a callback tries another gateway.
    private static final ThreadLocal<ActivityScope> ACTIVE_SCOPE=new ThreadLocal<>();
    static boolean inApprovedScope(){return ACTIVE_SCOPE.get()!=null;}
    @FunctionalInterface interface ScopedWork {void run()throws Exception;}
    /** In-process, one-use grant minted by this gateway from trusted execution-host facts.
     * Never deserialize a client-provided grant or treat a client transfer limit as a price.
     * Site is relative to the selecting client; the bound host must actually own execution.
     * Expiry is monotonic and grants do not survive restart. Journal IDs do. */
    static final class Admission {
        private final InferenceGateway issuer;
        private final String id,model,bodyHash,schedulerId;
        private final Owner owner;
        private final ExecutionOwnership.Fence fence;
        private final KnowledgeDispatch.Binding binding;
        private final ExecutionPlacement.Profile profile;
        private final ExecutionPlacement.Capability capability;
        private final java.util.function.Supplier<ExecutionPlacement.Conditions> conditions;
        private final java.util.function.Supplier<KnowledgeDispatch.Binding> currentBinding;
        private final ExecutionPlacement.Estimate estimate;
        private final UnattendedBudget.Policy policy;
        private final double maxEstimatedUsd;
        private final long expires;
        private final AtomicBoolean used=new AtomicBoolean();
        private double reservedEstimate;
        private Admission(InferenceGateway issuer,String id,Owner owner,String model,String bodyHash,String schedulerId,
                KnowledgeDispatch.Binding binding,ExecutionPlacement.Profile profile,ExecutionPlacement.Capability capability,
                java.util.function.Supplier<ExecutionPlacement.Conditions> conditions,
                java.util.function.Supplier<KnowledgeDispatch.Binding> currentBinding,ExecutionPlacement.Estimate estimate,
                UnattendedBudget.Policy policy,double maxEstimatedUsd,long expires,ExecutionOwnership.Fence fence){
            this.issuer=issuer;this.id=id;this.owner=owner;this.fence=fence;this.model=model;this.bodyHash=bodyHash;this.schedulerId=schedulerId;
            this.binding=binding;this.profile=profile;this.capability=capability;this.conditions=conditions;
            this.currentBinding=currentBinding;this.estimate=estimate;this.policy=policy;
            this.maxEstimatedUsd=maxEstimatedUsd;this.expires=expires;
        }
    }
    /** Trusted host approval for a finite activity; never a wire DTO.
     * Each exact downstream payload still receives its own single-use admission. */
    record ActivityApproval(Owner owner,String model,KnowledgeDispatch.Binding binding,
            ExecutionPlacement.Profile profile,ExecutionPlacement.Capability capability,
            java.util.function.Supplier<ExecutionPlacement.Conditions> conditions,
            ExecutionPlacement.Estimate estimate,UnattendedBudget.Policy budgetPolicy,
            double estimatedTotalUsd,int maxCalls,int seconds,Set<String> operations){
        ActivityApproval(Owner owner,String model,KnowledgeDispatch.Binding binding,
                ExecutionPlacement.Profile profile,ExecutionPlacement.Capability capability,
                java.util.function.Supplier<ExecutionPlacement.Conditions> conditions,
                ExecutionPlacement.Estimate estimate,UnattendedBudget.Policy budgetPolicy,
                double estimatedTotalUsd,int maxCalls,int seconds){
            this(owner,model,binding,profile,capability,conditions,estimate,budgetPolicy,
                estimatedTotalUsd,maxCalls,seconds,Set.of(owner.operation()));
        }
        ActivityApproval{
            Objects.requireNonNull(owner);Objects.requireNonNull(model);Objects.requireNonNull(binding);
            Objects.requireNonNull(profile);Objects.requireNonNull(capability);Objects.requireNonNull(conditions);
            Objects.requireNonNull(estimate);Objects.requireNonNull(budgetPolicy);
            operations=Set.copyOf(operations);
            if(operations.isEmpty()||operations.size()>32||!operations.contains(owner.operation())||
                    operations.stream().anyMatch(op->op.isBlank()||op.length()>128))
                throw new IllegalArgumentException("Invalid approved operation set");
            if(owner.activity()==null||owner.activity().isBlank()||owner.agent()==null||owner.genome()==null||
                    owner.operation()==null||owner.operation().isBlank()||model.isBlank()||model.length()>256||
                    !Set.of(ExecutionPlacement.Capability.INFERENCE,ExecutionPlacement.Capability.DELIBERATION,
                        ExecutionPlacement.Capability.UNATTENDED).contains(capability)||
                    !Double.isFinite(estimatedTotalUsd)||estimatedTotalUsd<=0||estimatedTotalUsd>budgetPolicy.usd()||
                    maxCalls<1||maxCalls>Math.min(100,budgetPolicy.requests())||seconds<1||seconds>3600)
                throw new IllegalArgumentException("Invalid activity inference approval");
        }
    }
    /** Scope is process-local, confined to the admitted scheduler worker, and non-resumable.
     * C supplies the next exact request; B handles the mechanical authorization. */
    final class ActivityScope {
        private final ActivityApproval approved;
        private final String schedulerId;
        private final java.util.function.Supplier<KnowledgeDispatch.Binding> binding;
        private final java.util.function.BooleanSupplier ready;
        private final long expires;
        private final Thread ownerThread=Thread.currentThread();
        private int attempted;
        private double accounted;
        private boolean stopped;
        private Admission activeGrant;
        private ActivityScope(ActivityApproval approved,String schedulerId,
                java.util.function.Supplier<KnowledgeDispatch.Binding> binding,
                java.util.function.BooleanSupplier ready,long expires){
            this.approved=approved;this.schedulerId=schedulerId;this.binding=binding;this.ready=ready;this.expires=expires;
        }
        private boolean belongsTo(InferenceGateway gateway){return InferenceGateway.this==gateway;}
        /** Wrap the existing synchronous worker body, not another scheduler job.
         * Keep existing gateway call sites source-compatible while enforcing the scope. */
        void run(ScopedWork work)throws Exception{
            check();
            if(ACTIVE_SCOPE.get()!=null)throw new IOException("Nested inference authorization refused");
            ACTIVE_SCOPE.set(this);
            try{work.run();}
            finally{stopped=true;ACTIVE_SCOPE.remove();}
        }
        private void checkLegacy(Engine.ScheduledRequest scheduled)throws IOException{
            if(scheduled!=null&&(scheduled.budget()!=budget||!scheduled.policy().equals(approved.budgetPolicy()))){
                stopped=true;throw new IOException("Existing scheduled budget differs from activity approval");
            }
        }
        int attempted(){return attempted;}
        double accountedUsd(){return accounted;}
        private void check()throws IOException{
            if(stopped||ownerThread!=Thread.currentThread()||!schedulerId.equals(ActivityScheduler.currentId())||
                    !ready.getAsBoolean()||Thread.currentThread().isInterrupted()||System.nanoTime()-expires>=0)
                throw new IOException("Activity inference suspended; explicit fresh approval required");
        }
        private Admission next(Owner owner,String model,List<Object> messages,Map<String,Object> config,int limit,boolean streaming)throws IOException{
            check();
            var fixed=approved.owner();
            if(activeGrant!=null||owner==null||!fixed.agent().equals(owner.agent())||
                    !fixed.activity().equals(owner.activity())||!fixed.genome().equals(owner.genome())||
                    !approved.operations().contains(owner.operation())||!approved.model().equals(model)||attempted>=approved.maxCalls())
                throw new IOException("Activity inference intent or call limit changed");
            double remaining=approved.estimatedTotalUsd()-accounted;
            if(remaining<=0)throw new IOException("Activity estimated allowance exhausted");
            long remainingSeconds=TimeUnit.NANOSECONDS.toSeconds(expires-System.nanoTime());
            if(remainingSeconds<1)throw new IOException("Activity inference approval expired");
            return authorize(UUID.randomUUID().toString(),owner,model,messages,config,limit,streaming,schedulerId,
                approved.binding(),approved.profile(),approved.capability(),()->{
                    var env=approved.conditions().get();
                    if(!ready.getAsBoolean()||System.nanoTime()-expires>=0)return new ExecutionPlacement.Conditions(
                        ExecutionPlacement.Link.DISCONNECTED,env.foreground(),false,false,env.availableLocalMemory());
                    return env;
                },binding,approved.estimate(),
                approved.budgetPolicy(),remaining,(int)Math.min(60,remainingSeconds));
        }
        private void before(Admission grant,int limit,String body)throws IOException{
            check();
            double estimate=checkAdmission(grant,grant.owner,approved.model(),body,limit,true);
            if(estimate>approved.estimatedTotalUsd()-accounted)throw new IOException("Activity estimated allowance exhausted");
            grant.reservedEstimate=estimate;attempted++;accounted+=estimate;
        }
        private void after(Admission grant,Map<String,Object> response)throws IOException{
            var usage=response.get("usage") instanceof Map<?,?>?map(response.get("usage")):obj();
            Double cost=ModelCatalog.number(usage.get("cost"));
            if(cost==null){stopped=true;return;}
            // Do not release estimated headroom during this approval. Actual overruns stop later calls.
            accounted+=Math.max(0,cost-grant.reservedEstimate);
            if(accounted>=approved.estimatedTotalUsd())stopped=true;
        }
        Map<String,Object> json(Owner owner,String key,String model,List<Object> messages,Map<String,Object> config,
                int limit,Runnable dispatched)throws Exception{
            try{
                var grant=next(owner,model,messages,config,limit,false);
                before(grant,limit,stringify(payload(model,messages,limit,b(config,"disable_reasoning"),false)));
                activeGrant=grant;
                try{
                    var response=jsonAuthorized(grant,owner,key,model,messages,config,limit,dispatched);
                    after(grant,response);return response;
                }finally{activeGrant=null;}
            }catch(Exception failure){stopped=true;throw failure;}
        }
        ChatClient.Result stream(Owner owner,String key,String model,List<Object> messages,Map<String,Object> config,
                ChatClient.Cancellation cancel,Consumer<String> update)throws Exception{
            try{
                int limit=RouterReply.budget(config,1);
                var grant=next(owner,model,messages,config,limit,true);
                before(grant,limit,stringify(payload(model,messages,limit,b(config,"disable_reasoning"),true)));
                activeGrant=grant;
                try{
                    var response=streamAuthorized(grant,owner,key,model,messages,config,cancel,update);
                    after(grant,response.response());return response;
                }finally{activeGrant=null;}
            }catch(Exception failure){stopped=true;throw failure;}
        }
        void stop(){stopped=true;}
    }
    ActivityScope activityScope(ActivityApproval approval,String schedulerId,
            java.util.function.Supplier<KnowledgeDispatch.Binding> binding,
            java.util.function.BooleanSupplier ready,long expires)throws IOException{
        ReplicaTransaction.uuid(schedulerId);
        if(ACTIVE_SCOPE.get()!=null)throw new IOException("Nested inference authorization refused");
        if(!schedulerId.equals(ActivityScheduler.currentId())||!ready.getAsBoolean()||
                !approval.binding().equals(binding.get())||!http.available()||closing||System.nanoTime()-expires>=0)
            throw new IOException("Activity host unavailable or identity changed");
        return new ActivityScope(approval,schedulerId,binding,ready,expires);
    }
    private final ProviderTransport http;
    private final URI endpoint;
    private final ModelCatalog models;
    private final InferenceJournal journal;
    private final UnattendedBudget budget;
    private final DiagnosticLog diagnostics;
    private final Semaphore permits;
    private final int concurrency;
    private volatile boolean closing;
    InferenceGateway(ProviderTransport http,URI endpoint,ModelCatalog models,Path journal,
                     DiagnosticLog diagnostics,int concurrency,UnattendedBudget budget)throws IOException{
        this(http,endpoint,models,journal,diagnostics,concurrency,budget,null);
    }
    InferenceGateway(ProviderTransport http,URI endpoint,ModelCatalog models,Path journal,
                     DiagnosticLog diagnostics,int concurrency,UnattendedBudget budget,SemanticEvents events)throws IOException{
        this.http=http;this.endpoint=endpoint;this.models=models;this.budget=budget;
        this.journal=new InferenceJournal(journal,budget,events);
        this.diagnostics=diagnostics;
        this.concurrency=Math.max(1,Math.min(100,concurrency));
        permits=new Semaphore(this.concurrency,true);
    }
    private Map<String,Object> payload(String model,List<Object> messages,int limit,boolean reasoningOff,boolean streaming){
        var result=obj("model",model,"messages",messages,"max_tokens",limit,"usage",obj("include",true));
        if(streaming){result.put("stream",true);result.put("stream_options",obj("include_usage",true));}
        else if(models.jsonMode(model))result.put("response_format",obj("type","json_object"));
        if(reasoningOff&&models.reasoningOff(model))result.put("reasoning",obj("enabled",false));
        return result;
    }
    /** Explicit approval for one exact serialized inference request. No probe, reservation or I/O here.
     * Caller supplies passive host facts, never facts asserted by an untrusted network client.
     * Existing legacy callers retain their current contract pending C/native integration. */
    Admission authorize(String requestId,Owner owner,String model,List<Object> messages,Map<String,Object> config,
            int limit,boolean streaming,String schedulerId,KnowledgeDispatch.Binding binding,
            ExecutionPlacement.Profile profile,ExecutionPlacement.Capability capability,
            java.util.function.Supplier<ExecutionPlacement.Conditions> conditions,
            java.util.function.Supplier<KnowledgeDispatch.Binding> currentBinding,
            ExecutionPlacement.Estimate verifiedEstimate,UnattendedBudget.Policy policy,double maxEstimatedUsd,
            int validSeconds)throws IOException{
        ReplicaTransaction.uuid(requestId);
        if(schedulerId==null)throw new IOException("Missing scheduler identity");
        if(!schedulerId.isEmpty())ReplicaTransaction.uuid(schedulerId);
        if(owner==null||owner.activity()==null||owner.activity().isBlank()||owner.operation()==null||owner.operation().isBlank()
                ||owner.agent()==null||owner.genome()==null||model==null||model.isBlank()||model.length()>256||
                limit<1||limit>1_000_000||b(config,"mock")||validSeconds<1||validSeconds>60||
                !Double.isFinite(maxEstimatedUsd)||maxEstimatedUsd<=0||maxEstimatedUsd>policy.usd()||
                !Set.of(ExecutionPlacement.Capability.INFERENCE,ExecutionPlacement.Capability.DELIBERATION,
                        ExecutionPlacement.Capability.UNATTENDED).contains(capability))
            throw new IOException("Invalid explicit inference approval");
        var fence=ActivityScheduler.currentFence();
        if(fence!=null&&(!fence.activity().equals(owner.activity())||!fence.owner().equals(
                new ExecutionOwnership.Node(binding.vault(),binding.replica(),binding.stream()))||
                !schedulerId.equals(ActivityScheduler.currentId())))
            throw new IOException("Inference approval does not match execution owner fence");
        String body=stringify(payload(model,messages,limit,b(config,"disable_reasoning"),streaming));
        var grant=new Admission(this,requestId,owner,model,PortableHost.sha256(body),schedulerId,binding,
                profile,capability,conditions,currentBinding,verifiedEstimate,policy,maxEstimatedUsd,
                System.nanoTime()+TimeUnit.SECONDS.toNanos(validSeconds),fence);
        checkAdmission(grant,owner,model,body,limit,false);
        return grant;
    }
    private double checkAdmission(Admission grant,Owner owner,String model,String body,int limit,boolean execution)throws IOException{
        if(!Objects.equals(grant.fence,ActivityScheduler.currentFence()))throw new IOException("Execution owner fence changed");
        if(grant.issuer!=this||!grant.owner.equals(owner)||!grant.model.equals(model)||
                !grant.bodyHash.equals(PortableHost.sha256(body))||
                execution&&!grant.schedulerId.equals(ActivityScheduler.currentId()))
            throw new IOException("Inference approval does not match exact request or activity");
        if(closing||!http.available()||System.nanoTime()-grant.expires>=0||
                !grant.binding.equals(grant.currentBinding.get()))
            throw new IOException("Inference approval expired, host unavailable or binding changed");
        var estimate=grant.estimate;
        // This gateway is a paid network-provider adapter, not a verified on-device model.
        if(!estimate.candidate().available()||!estimate.candidate().usesNetwork()||
                !estimate.candidate().paid()||estimate.wakeRequired()||
                estimate.transferBytes()<body.getBytes(java.nio.charset.StandardCharsets.UTF_8).length+4096L)
            throw new IOException("Unverified provider resource estimate");
        var env=grant.conditions.get();
        var absent=new ExecutionPlacement.Estimate(ExecutionPlacement.Candidate.unavailable("No other authorized execution site"),0,0,false);
        boolean local=grant.binding.site()==ExecutionPlacement.Site.LOCAL;
        var choice=ExecutionPlacement.choose(grant.profile.rules().get(grant.capability),env,
                local?estimate:absent,local?absent:estimate);
        if(choice.site()!=grant.binding.site())throw new IOException("Inference placement refused: "+choice.reason());
        double cost=UnattendedBudget.estimate("",body,limit,models.model(model));
        if(cost>grant.maxEstimatedUsd)throw new IOException("Estimated request price exceeds explicit approval");
        return cost;
    }
    Map<String,Object> jsonAuthorized(Admission grant,Owner owner,String key,String model,List<Object> messages,
            Map<String,Object> config,int limit,Runnable dispatched)throws Exception{
        Objects.requireNonNull(grant);
        return execute(owner,key,model,messages,config,limit,false,null,null,dispatched,
            (request,observer)->{
                var response=request.text();
                if(response.statusCode()/100!=2)throw new IOException("Provider HTTP "+response.statusCode());
                try{return map(parse(response.body()));}catch(RuntimeException ex){throw new IOException("Malformed provider envelope",ex);}
            },response->response,grant);
    }
    ChatClient.Result streamAuthorized(Admission grant,Owner owner,String key,String model,List<Object> messages,
            Map<String,Object> config,ChatClient.Cancellation cancel,Consumer<String> update)throws Exception{
        Objects.requireNonNull(grant);
        return execute(owner,key,model,messages,config,RouterReply.budget(config,1),true,null,cancel,()->{},
            (request,observer)->streamResponse(request,cancel,update,observer),ChatClient.Result::response,grant);
    }
    Map<String,Object> json(Owner owner,String key,String model,List<Object> messages,
                            Map<String,Object> config,int limit,Engine.ScheduledRequest scheduled,
                            Runnable dispatched)throws Exception{
        var scope=ACTIVE_SCOPE.get();
        if(scope!=null){
            if(!scope.belongsTo(this)){scope.stop();throw new IOException("Approved activity cannot switch inference gateway");}
            scope.checkLegacy(scheduled);
            return scope.json(owner,key,model,messages,config,limit,dispatched);
        }
        return execute(owner,key,model,messages,config,limit,false,scheduled,null,dispatched,
            (request,observer)->{
                var response=request.text();
                diagnostics.write("inference_http","operation",owner.operation(),"status",response.statusCode(),"response_chars",response.body().length());
                if(response.statusCode()/100!=2)throw new IOException("OpenRouter HTTP "+response.statusCode()+" (see diagnostic log)");
                try{return map(parse(response.body()));}catch(RuntimeException ex){throw new IOException("OpenRouter returned a malformed response envelope.",ex);}
            },response->response,null);
    }
    ChatClient.Result stream(Owner owner,String key,String model,List<Object> messages,
                             Map<String,Object> config,Engine.ScheduledRequest scheduled,
                             ChatClient.Cancellation cancel,Consumer<String> update)throws Exception{
        var scope=ACTIVE_SCOPE.get();
        if(scope!=null){
            if(!scope.belongsTo(this)){scope.stop();throw new IOException("Approved activity cannot switch inference gateway");}
            scope.checkLegacy(scheduled);
            return scope.stream(owner,key,model,messages,config,cancel,update);
        }
        return execute(owner,key,model,messages,config,RouterReply.budget(config,1),true,scheduled,cancel,()->{},
            (request,observer)->streamResponse(request,cancel,update,observer),ChatClient.Result::response,null);
    }
    private ChatClient.Result streamResponse(ProviderTransport.Prepared request,ChatClient.Cancellation cancel,
                                             Consumer<String> update,ChatClient.MetadataObserver observer)throws Exception{
        var response=request.stream();
        var timeout=Executors.newSingleThreadScheduledExecutor(r->{Thread t=new Thread(r,"inference-timeout");t.setDaemon(true);return t;});
        var expired=new AtomicBoolean();
        try(InputStream in=response.body()){
            cancel.attach(in);
            timeout.schedule(()->{expired.set(true);cancel.abortRead();},120,TimeUnit.SECONDS);
            if(response.statusCode()/100!=2)throw new IOException("OpenRouter HTTP "+response.statusCode());
            return ChatClient.parseStream(in,cancel,update,observer);
        }catch(IOException ex){if(expired.get())throw new IOException("Model response timed out",ex);throw ex;}
        finally{timeout.shutdownNow();}
    }
    private interface Transport<T>{T send(ProviderTransport.Prepared request,ChatClient.MetadataObserver observer)throws Exception;}
    private interface Metadata<T>{Map<String,Object> from(T result);}
    private <T> T execute(Owner owner,String key,String model,List<Object> messages,Map<String,Object> config,
                          int limit,boolean streaming,Engine.ScheduledRequest scheduled,
                          ChatClient.Cancellation cancel,Runnable dispatched,
                          Transport<T> transport,Metadata<T> metadata,Admission grant)throws Exception{
        var scope=ACTIVE_SCOPE.get();
        if(ActivityScheduler.currentFence()!=null&&(scope==null||grant==null))throw new IOException("Owned work requires finite scoped inference approval");
        if(scope!=null&&(!scope.belongsTo(this)||grant==null||scope.activeGrant!=grant)){
            scope.stop();throw new IOException("Request outside active activity authorization");
        }
        if(b(config,"mock"))throw new IOException("Fixture mode cannot send a paid inference request");
        if(!http.available())throw new IOException("Provider unavailable in offline host mode");
        if(key.isBlank()||model.isBlank()||limit<1)throw new IOException("Configure model, API key and token limit");
        StringBuilder text=new StringBuilder();
        long chars=0;
        for(Object raw:messages){
            String content=s(map(raw),"content");chars+=content.length();
            if(chars>Math.max(1,n(config,"request_context_chars",AppDefaults.CONTEXT)))
                throw new IOException("Request context exceeds configured character budget");
            text.append(content).append('\n');
        }
        if(closing)throw new IOException("Inference gateway is closing");
        String approvedBody=grant==null?null:stringify(payload(model,messages,limit,b(config,"disable_reasoning"),streaming));
        if(grant!=null){
            checkAdmission(grant,owner,model,approvedBody,limit,true);
            if(!grant.used.compareAndSet(false,true))throw new IOException("Inference approval already consumed");
        }
        permits.acquire();
        UnattendedBudget.Ticket ticket=null;
        Map<String,Object> row=null;
        boolean recorded=false,mayHaveSent=false,finished=false;
        try{
            if(closing||Thread.currentThread().isInterrupted()||cancel!=null&&cancel.stopped())
                throw new InterruptedIOException("Inference canceled before admission");
            String id=grant==null?UUID.randomUUID().toString():grant.id;
            String body=grant==null?stringify(payload(model,messages,limit,b(config,"disable_reasoning"),streaming)):approvedBody;
            double approvedEstimate=grant==null?0:checkAdmission(grant,owner,model,body,limit,true);
            if(grant!=null&&grant.reservedEstimate>0&&approvedEstimate>grant.reservedEstimate)
                throw new IOException("Price changed after activity estimate");
            if(grant!=null&&grant.reservedEstimate==0)grant.reservedEstimate=approvedEstimate;
            var headers=new LinkedHashMap<String,String>();
            headers.put("Authorization","Bearer "+key);headers.put("Content-Type","application/json");
            if(streaming)headers.put("Accept","text/event-stream");
            // Host validation/availability is checked before any journal or budget reservation.
            // prepare() is strictly local; only text()/stream() may dispatch.
            ProviderTransport.Prepared request=http.prepare(endpoint,Duration.ofSeconds(streaming?120:60),Map.copyOf(headers),body);
            if(scheduled!=null&&scheduled.budget()!=budget)throw new IOException("Request must use the vault-owned budget");
            row=obj("version",1,"id",id,"state","prepared","started",Instant.now().toString(),
                    "agent",owner.agent(),"activity",owner.activity(),"genome",owner.genome(),
                    "operation",owner.operation(),"requested_model",model,"max_tokens",limit,
                    "input_chars",chars,"stream",streaming,"budgeted",scheduled!=null||grant!=null,"scheduler_id",ActivityScheduler.currentId());
            if(grant!=null)row.putAll(obj("authorization","explicit-v1","execution_site",grant.binding.site().name(),
                "execution_replica",grant.binding.replica(),"execution_stream",grant.binding.stream(),
                "payload_hash",grant.bodyHash,"estimated_cost_usd",approvedEstimate,"approved_estimate_usd",grant.maxEstimatedUsd));
            if(grant!=null&&grant.fence!=null)row.put("owner_epoch",grant.fence.epoch());
            journal.prepare(row);recorded=true;
            if(grant!=null){
                ticket=budget.reserve(id,owner.operation(),model,approvedEstimate,grant.policy.usd(),grant.policy.requests());
            }else if(scheduled!=null){
                var policy=scheduled.policy();
                double estimate=UnattendedBudget.estimate("",text+"\n".repeat(Math.min(messages.size()*32,32000)),limit,models.model(model));
                ticket=budget.reserve(id,owner.operation(),model,estimate,policy.usd(),policy.requests());
            }
            if(closing||Thread.currentThread().isInterrupted()||cancel!=null&&cancel.stopped())
                throw new InterruptedIOException("Inference canceled before dispatch");
            if(grant!=null&&checkAdmission(grant,owner,model,body,limit,true)>approvedEstimate)
                throw new IOException("Price estimate changed after reservation");
            // Durable boundary: after this write a crash cannot prove that the provider did not bill.
            journal.dispatch(row);mayHaveSent=true;
            long started=System.nanoTime();
            dispatched.run();
            final var observed=row;
            T result=transport.send(request,metadataUpdate->journal.observe(observed,metadataUpdate));
            Map<String,Object> response=metadata.from(result);
            journal.complete(row,response,TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-started));finished=true;
            if(ticket!=null)budget.settle(ticket,response);
            publishOutcome(s(row,"id"));
            return result;
        }catch(Exception ex){
            // Interrupted channels may refuse writes until the interrupt flag is cleared.
            boolean interrupted=Thread.interrupted();
            try{
                if(recorded&&!finished)try{journal.fail(row,mayHaveSent,ex);}catch(IOException cleanup){ex.addSuppressed(cleanup);}
                if(ticket!=null)try{
                    if(mayHaveSent)budget.unknown(ticket,s(row,"generation"));
                    else budget.settle(ticket,obj("usage",obj("cost",0.0)));
                }catch(IOException cleanup){ex.addSuppressed(cleanup);}
                if(recorded)publishOutcome(s(row,"id"));
            }finally{if(interrupted||ex instanceof InterruptedException)Thread.currentThread().interrupt();}
            throw ex;
        }finally{if(recorded)journal.release(s(row,"id"));permits.release();}
    }
    private void publishOutcome(String id){
        // A notification failure must not change verified billing or trigger another provider call.
        try{journal.publishOutcome(id);}catch(IOException|RuntimeException ex){diagnostics.exception("inference event publication",ex);}
    }
    Map<String,Object> activityAccounting(String schedulerId)throws IOException{return journal.detail(schedulerId);}
    List<Map<String,Object>> unresolved()throws IOException{return journal.unresolved();}
    void reconcile(String id,double verifiedCost)throws IOException{journal.reconcile(id,verifiedCost);}
    boolean billingClearForHandoff()throws IOException{return journal.billingClearForHandoff();}
    /** Passive counts, not a provider connection probe. Includes requests holding a permit. */
    int occupiedPermits(){return concurrency-permits.availablePermits();}
    void stopAdmissions(){closing=true;}
    /** No provider call is started after close; do not release vault ownership until drain. */
    @Override public void close(){
        stopAdmissions();
        try{
            if(!permits.tryAcquire(concurrency,130,TimeUnit.SECONDS))
                throw new IllegalStateException("Inference requests still active; vault ownership retained");
            permits.release(concurrency);
        }catch(InterruptedException ex){Thread.currentThread().interrupt();throw new IllegalStateException("Inference shutdown interrupted",ex);}
    }
}
