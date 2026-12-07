package chatterbox;

import java.io.IOException;
import java.net.URI;
import java.nio.file.*;
import java.time.Clock;
import java.util.Map;
import java.util.List;
import static chatterbox.Json.*;

/** Authoritative headless service owner. No model calls or activities are started implicitly. */
final class OxygenRuntime implements AutoCloseable {
    enum State { READY, PAUSED, DRAINING, CLOSED }
    private final Engine engine;
    private final ExecutionOwnership ownership;
    private final AgentActivities agentActivities;
    private final ChatStore chats;
    private final InvestigationRunner investigations;
    private final UnattendedWork unattended;
    private final ExplorationRecords records;
    private final DiscoveryService discovery;
    private final WikipediaService wikipedia;
    private volatile State state=State.READY;
    private final String runtimeInstance=java.util.UUID.randomUUID().toString();
    private Map<String,Object> closedReceipt;
    private OxygenResources resources;
    private ActivityScheduler.Handle localAntBatch;
    private final java.util.Map<String,ActivityScheduler.Handle> approvedInference=new java.util.HashMap<>();
    @FunctionalInterface interface ApprovedInferenceWork {
        void run(ActivityScheduler.Handle handle,InferenceGateway.ActivityScope inference)throws Exception;
    }
    /** Host-local activity composition. No wire approval, no network while runtime monitor is held.
     * A/C must supply an explicitly approved fixed intent and actual host facts; not model output. */
    synchronized ActivityScheduler.Handle submitApprovedInference(String id,InferenceGateway.ActivityApproval approval,
            ApprovedInferenceWork work,Runnable cancel)throws IOException{
        return submitApprovedInference(null,id,approval,work,cancel);
    }
    synchronized ActivityScheduler.Handle submitApprovedInference(ExecutionOwnership.Fence fence,String id,
            InferenceGateway.ActivityApproval approval,ApprovedInferenceWork work,Runnable cancel)throws IOException{
        requireReady();ReplicaTransaction.uuid(id);
        java.util.Objects.requireNonNull(work);java.util.Objects.requireNonNull(cancel);
        var binding=approval.binding();
        var actual=inferenceBinding(binding.site());
        if(fence!=null&&(!fence.activity().equals(approval.owner().activity())||!fence.owner().equals(ownershipNode())))
            throw new IOException("Approved activity does not match local execution fence");
        if(!binding.equals(actual)||!engine.providerAvailable()||engine.apiKey().isBlank()||b(engine.config,"mock"))
            throw new IOException("Approved inference host unavailable or binding mismatch");
        var scheduler=engine.scheduler;
        var status=scheduler.status();
        if(status.paused()||status.closing()||!status.healthy())throw new IOException("Activity scheduler unavailable");
        approvedInference.values().removeIf(h->h.completion.isDone());
        if(approvedInference.containsKey(id))throw new IOException("Approved activity already admitted");
        try{scheduler.record(id);throw new IOException("Approved activity identity already used");}
        catch(NoSuchFileException unused){}
        var absent=new ExecutionPlacement.Estimate(ExecutionPlacement.Candidate.unavailable("No other approved host"),0,0,false);
        var estimate=approval.estimate();boolean local=binding.site()==ExecutionPlacement.Site.LOCAL;
        if(!estimate.candidate().available()||!estimate.candidate().usesNetwork()||!estimate.candidate().paid()||estimate.wakeRequired())
            throw new IOException("Unverified inference host facts");
        var decision=ExecutionPlacement.choose(approval.profile().rules().get(approval.capability()),approval.conditions().get(),
            local?estimate:absent,local?absent:estimate);
        if(decision.site()!=binding.site())throw new IOException("Inference activity suspended: "+decision.reason());
        long expires=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(approval.seconds());
        ActivityScheduler.Work body=h->{
            h.check();
            var scope=engine.inference.activityScope(approval,id,()->inferenceBinding(binding.site()),
                ()->state==State.READY&&!h.canceled,expires);
            try{scope.run(()->work.run(h,scope));}
            finally{
                scope.stop();
                // Clear interruption for durable annotation; restore it afterwards.
                boolean interrupted=Thread.interrupted();
                try{scheduler.annotateCurrent(obj("calls",scope.attempted(),"phase","approval_ended"));}
                finally{if(interrupted)Thread.currentThread().interrupt();}
            }
        };
        var detail=obj("phase","authorized","calls",0);
        var handle=fence==null?scheduler.submit(id,"approved-inference",detail,body,cancel):
            scheduler.submitOwned(ownership,fence,id,"approved-inference",detail,body,cancel);
        approvedInference.put(id,handle);return handle;
    }
    private ExecutionOwnership.Node ownershipNode(){
        return new ExecutionOwnership.Node(engine.identity.vaultId(),engine.identity.replicaId(),s(engine.events.cursor(),"stream"));
    }
    synchronized ExecutionOwnership.Fence createOwnedActivity(String verifiedCheckpoint)throws IOException{
        requireReady();return ownership.create(verifiedCheckpoint);
    }
    synchronized ExecutionOwnership.Status ownedActivityStatus(String id)throws IOException{
        requireOpen();return ownership.status(id);
    }
    synchronized void checkpointOwnedActivity(ExecutionOwnership.Fence fence,String verifiedCheckpoint)throws IOException{
        requireOpen();ownership.checkpoint(fence,verifiedCheckpoint);
    }
    synchronized ExecutionOwnership.Offer releaseOwnedActivity(ExecutionOwnership.Fence fence,
            ExecutionOwnership.Node target,String verifiedCheckpoint)throws IOException{
        requireOpen();
        // No transfer while a local charge remains ambiguous. Destination does not import ledger state.
        return ownership.release(fence,target,verifiedCheckpoint,engine.inference.billingClearForHandoff());
    }
    synchronized ExecutionOwnership.Receipt acceptOwnedActivity(ExecutionOwnership.Offer offer,
            ExecutionOwnership.Node authenticatedSource,String independentlyVerifiedCheckpoint)throws IOException{
        requireReady();return ownership.accept(offer,authenticatedSource,independentlyVerifiedCheckpoint);
    }
    synchronized void acknowledgeOwnedActivity(ExecutionOwnership.Offer offer,ExecutionOwnership.Receipt receipt,
            ExecutionOwnership.Node authenticatedTarget)throws IOException{
        requireOpen();ownership.acknowledge(offer,receipt,authenticatedTarget);
    }
    private KnowledgeDispatch.Binding inferenceBinding(ExecutionPlacement.Site site){
        // Immutable runtime identity; do not take the runtime monitor from scheduler workers.
        return new KnowledgeDispatch.Binding(engine.identity.vaultId(),engine.identity.replicaId(),
            s(engine.events.cursor(),"stream"),site);
    }
    private void cancelApprovedInference(){
        for(var handle:List.copyOf(approvedInference.values()))
            if(!handle.completion.isDone())engine.scheduler.cancel(handle);
        approvedInference.clear();
    }
    // Conservative initial small-vault envelope, not a measured peak-heap guarantee.
    static final int LOCAL_ANT_MAX_NOTES=2000,LOCAL_ANT_MAX_COUNT=128,LOCAL_ANT_MAX_STEPS=64;
    static final long LOCAL_ANT_MEMORY=64L*1024*1024;
    static final long LOCAL_ANT_SLICE_NANOS=250_000_000L;

    private OxygenRuntime(Engine engine,ChatStore chats,InvestigationRunner investigations,
                          ExplorationRecords records,DiscoveryService discovery,WikipediaService wikipedia,UnattendedWork unattended,ExecutionOwnership ownership){
        this.engine=engine;this.ownership=ownership;this.agentActivities=engine.agentActivities;this.chats=chats;this.investigations=investigations;
        this.records=records;this.discovery=discovery;this.wikipedia=wikipedia;this.unattended=unattended;
    }
    static OxygenRuntime open(OxygenConfig config,OxygenHost host)throws IOException{
        java.util.Objects.requireNonNull(host);
        Files.createDirectories(config.profile());
        Credentials credentials=config.credentials();
        Engine engine=new Engine(new Vault(config.vault()),config.settings(),
                URI.create("https://openrouter.ai/api/v1/chat/completions"),credentials,
                config.profile().resolve("model-catalog.json"),host);
        ExplorationRecords records=null;InvestigationRunner investigations=null;
        DiscoveryService discovery=null;WikipediaService wikipedia=null;
        try{
            var chats=engine.chat.store;
            investigations=new InvestigationRunner(engine);
            records=new ExplorationRecords(engine.v,Clock.systemDefaultZone(),
                    ex->engine.diagnostics.exception("exploration records",ex));
            discovery=new DiscoveryService(engine.v);
            wikipedia=new WikipediaService(engine.v,host.wikipedia());
            var ownership=new ExecutionOwnership(engine.v.meta.resolve("execution-ownership-v1"),
                new ExecutionOwnership.Node(engine.identity.vaultId(),engine.identity.replicaId(),s(engine.events.cursor(),"stream")));
            return new OxygenRuntime(engine,chats,investigations,records,discovery,wikipedia,engine.unattended(investigations),ownership);
        }catch(IOException|RuntimeException|Error failure){
            boolean stopped=true;
            for(AutoCloseable service:new AutoCloseable[]{wikipedia,discovery,investigations,records})
                if(service!=null)try{service.close();}catch(Exception cleanup){failure.addSuppressed(cleanup);stopped=false;}
            if(stopped)try{engine.close();}catch(RuntimeException cleanup){failure.addSuppressed(cleanup);}
            throw failure;
        }
    }
    /** Explicit foreground, finite, local-only deterministic traversal.
     * Uses the existing durable scheduler and spatial clock; never starts automatic remodeling.
     * One batch per runtime; no automatic replay or alternate site on interruption.
     * The elapsed limit is cooperative at step boundaries, not a hard CPU deadline. */
    synchronized ActivityScheduler.Handle submitLocalAntSteps(String id,int steps,
            ExecutionPlacement.Profile profile,ExecutionPlacement.Conditions conditions)throws IOException{
        if(steps<1||steps>LOCAL_ANT_MAX_STEPS)throw new IOException("Invalid local ant step count");
        admitLocalDeterministic(id,profile,conditions,LOCAL_ANT_MEMORY);
        var spatial=engine.spatialAnts;
        synchronized(spatial){
            checkLocalAntGraph();
            var snap=spatial.snapshot();
            if(snap.walking()||snap.busy()||snap.forces()||snap.automatic()||snap.count()>LOCAL_ANT_MAX_COUNT)
                throw new IOException("Ant clock busy or local ant resource limit exceeded");
        }
        localAntBatch=engine.scheduler.submit(id,"local-ant-steps",obj("phase","deterministic","calls",0),handle->{
            int completed=0;long started=System.nanoTime();
            while(completed<steps){
                if(handle.canceled||Thread.currentThread().isInterrupted()||state!=State.READY)break;
                if(completed>0&&System.nanoTime()-started>=LOCAL_ANT_SLICE_NANOS)break;
                synchronized(spatial){
                    if(handle.canceled||state!=State.READY||Thread.currentThread().isInterrupted())break;
                    checkLocalAntGraph();
                    var snap=spatial.snapshot();
                    if(snap.walking()||snap.busy()||snap.forces()||snap.automatic()||snap.count()>LOCAL_ANT_MAX_COUNT)
                        throw new IOException("Ant clock or resource envelope changed");
                    spatial.advance(1);
                    spatial.checkpoint();
                    completed++;
                }
                engine.scheduler.annotateCurrent(obj("current",Integer.toString(completed),"calls",0));
            }
            engine.scheduler.annotateCurrent(obj("phase","checkpointed","current",Integer.toString(completed),
                "outcome",completed==steps?"requested_steps_completed":handle.canceled||state!=State.READY?"stopped":"slice_limit","calls",0));
        },()->{});
        return localAntBatch;
    }
    private void admitLocalDeterministic(String id,ExecutionPlacement.Profile profile,
            ExecutionPlacement.Conditions conditions,long memory)throws IOException{
        requireReady();ReplicaTransaction.uuid(id);
        if(!conditions.foreground())throw new IOException("Local ant batch requires foreground");
        if(localAntBatch!=null&&!localAntBatch.completion.isDone())throw new IOException("Local ant batch already admitted");
        var local=new ExecutionPlacement.Estimate(new ExecutionPlacement.Candidate(true,false,false,""),0,memory,false);
        var absent=new ExecutionPlacement.Estimate(ExecutionPlacement.Candidate.unavailable("No remote deterministic adapter selected"),0,0,false);
        var choice=ExecutionPlacement.choose(profile.rules().get(ExecutionPlacement.Capability.DETERMINISTIC_AGENT),conditions,local,absent);
        if(choice.site()!=ExecutionPlacement.Site.LOCAL)throw new IOException("Local ant admission refused: "+choice.reason());
        if(engine.scheduler.status().paused()||engine.scheduler.status().closing())throw new IOException("Activity scheduler unavailable");
        // New identity only: interrupted work is not implicitly replayed.
        try{engine.scheduler.record(id);throw new IOException("Local deterministic activity identity already used");}
        catch(NoSuchFileException unused){}
    }
    static final int LOCAL_EXTRACT_MAX_BYTES=128*1024,LOCAL_EXTRACT_MAX_VISITS=32;
    static final long LOCAL_EXTRACT_MEMORY=16L*1024*1024;
    record LocalExtraction(ActivityScheduler.Handle handle,
            java.util.concurrent.CompletableFuture<List<EvidencePassage>> candidates){}
    /** Trusted C-owned behavior supplies its observed visit ranges, not a public client.
     * Preparation is read-only and uses the existing extraction policy. No proposal is committed.
     * Results are ephemeral; the scheduler retains only the activity outcome, not source text. */
    synchronized LocalExtraction submitLocalExtraction(String id,String path,String revision,List<AntColony.Visit> visits,
            ExecutionPlacement.Profile profile,ExecutionPlacement.Conditions conditions)throws IOException{
        admitLocalDeterministic(id,profile,conditions,LOCAL_EXTRACT_MEMORY);
        if(path==null||path.length()>1024||!ReplicaTransaction.hash(revision)||visits==null||
                visits.isEmpty()||visits.size()>LOCAL_EXTRACT_MAX_VISITS)throw new IOException("Invalid extraction preparation bounds");
        var input=List.copyOf(visits);
        for(var visit:input)if(!path.equals(visit.note())||!Double.isFinite(visit.start())||!Double.isFinite(visit.end())||
                visit.start()<0||visit.start()>1||visit.end()<0||visit.end()>1)throw new IOException("Invalid observed visit");
        if(!engine.v.navigation.eligible(path))throw new IOException("Protected or invalid extraction path");
        var result=new java.util.concurrent.CompletableFuture<List<EvidencePassage>>();
        var prepared=new java.util.concurrent.atomic.AtomicReference<List<EvidencePassage>>();
        localAntBatch=engine.scheduler.submit(id,"local-extraction-prepare",obj("phase","deterministic","calls",0),handle->{
            handle.check();if(state!=State.READY)throw new IOException("Runtime not ready");
            String source=readExtractionSource(path,revision);
            handle.check();
            var candidates=AntExtract.candidates(path,source,input);
            if(candidates.size()>AntExtract.MAX_CANDIDATES)throw new IOException("Extraction candidate limit exceeded");
            var evidence=new java.util.ArrayList<EvidencePassage>();
            for(Object value:candidates){
                var row=map(value);int start=n(row,"start",-1),end=n(row,"end",-1);
                if(!path.equals(s(row,"path"))||start<0||end<=start||end>source.length()||
                        end-start>AntExtract.MAX_SECTION||!source.substring(start,end).equals(s(row,"text"))||
                        (start>0&&Character.isLowSurrogate(source.charAt(start)))||
                        (end<source.length()&&Character.isLowSurrogate(source.charAt(end))))
                    throw new IOException("Invalid extraction candidate evidence");
                evidence.add(EvidencePassage.of(path,source,revision,start,end,false));
            }
            // Recheck against the live source; callers must still revalidate before any later mutation.
            readExtractionSource(path,revision);handle.check();
            if(state!=State.READY)throw new IOException("Runtime not ready");
            engine.scheduler.annotateCurrent(obj("phase","prepared","outcome","read_only_candidates","current",Integer.toString(evidence.size()),"calls",0));
            prepared.set(List.copyOf(evidence));
        },()->{});
        var handle=localAntBatch;
        handle.completion.whenComplete((outcome,failure)->{
            if(failure!=null)result.completeExceptionally(failure);
            else if(!"completed".equals(outcome)||prepared.get()==null)result.completeExceptionally(new IOException("Extraction preparation stopped"));
            else result.complete(prepared.get());
        });
        return new LocalExtraction(handle,result);
    }
    private String readExtractionSource(String path,String revision)throws IOException{
        synchronized(engine.v){
            Path file=engine.v.path(path);
            if(!engine.v.rel(file).equals(path)||!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS))
                throw new IOException("Extraction source unavailable");
            byte[] bytes;
            try(var in=Files.newInputStream(file,LinkOption.NOFOLLOW_LINKS)){
                bytes=in.readNBytes(LOCAL_EXTRACT_MAX_BYTES+1);
            }
            if(bytes.length>LOCAL_EXTRACT_MAX_BYTES)throw new IOException("Extraction source exceeds local byte limit");
            String source=java.nio.charset.StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString();
            if(!Vault.hash(source).equals(revision))throw new IOException("Extraction source revision changed");
            return source;
        }
    }
    private void checkLocalAntGraph()throws IOException{
        synchronized(engine.v){
            if(engine.v.docs.size()>LOCAL_ANT_MAX_NOTES)throw new IOException("Local ant graph exceeds initial note limit");
        }
    }
    private void cancelLocalAntBatch(){
        if(localAntBatch!=null&&!localAntBatch.completion.isDone())engine.scheduler.cancel(localAntBatch);
    }
    synchronized void startWander(boolean resume,int count){
        requireOpen();if(state==State.PAUSED)throw new IllegalStateException("Oxygen is paused");
        engine.startBatch(resume,count);
    }
    synchronized ActivityScheduler.Handle startIndependentWander(String origin,Engine.ScheduledRequest scheduled)throws IOException{
        requireOpen();if(state==State.PAUSED)throw new IOException("Oxygen is paused");return engine.startIndependentWander(origin,scheduled);
    }
    synchronized ActivityScheduler.Handle resumeIndependentWander(String id,Engine.ScheduledRequest scheduled)throws IOException{
        requireOpen();if(state==State.PAUSED)throw new IOException("Oxygen is paused");return engine.resumeIndependentWander(id,scheduled,null);
    }
    Map<String,Object> wanderCheckpoint(String id)throws IOException{requireOpen();return engine.wanderCheckpoint(id);}
    synchronized void pause(){
        requireOpen();state=State.PAUSED;cancelApprovedInference();cancelLocalAntBatch();unattended.pause();engine.scheduler.pause();engine.pauseAllWanders();investigations.cancel();engine.chat.cancelAll();engine.spatialAnts.cancelDecision();try{engine.spatialAnts.pause();engine.spatialAnts.pauseForces();}catch(IOException ex){throw new IllegalStateException("Ant pause failed",ex);}
    }
    synchronized void resume(){requireOpen();try{engine.scheduler.resume();}catch(IOException ex){throw new IllegalStateException("Activity resume failed",ex);}state=State.READY;}
    /** Version 1 host-local management contract. Not a network route or backup authority.
     * Seal admission even if domain pause fails. Existing stop callbacks may take time;
     * the host must not interpret return or zero counters as a completed checkpoint. */
    synchronized Map<String,Object> beginDrain()throws IOException{
        if(state==State.CLOSED)return drainStatus();
        RuntimeException failure=null;
        if(state!=State.DRAINING){
            try{pause();}catch(RuntimeException ex){failure=ex;}
            finally{state=State.DRAINING;}
        }
        engine.inference.stopAdmissions();
        engine.spatialAnts.stopAdmissions();
        try{engine.scheduler.beginDrain();}catch(RuntimeException ex){
            if(failure==null)failure=ex;else failure.addSuppressed(ex);
        }
        if(failure!=null)throw new IOException("Drain requested but cancellation failed; retain host and writer lease",failure);
        return drainStatus();
    }
    /** Passive, non-secret progress. Counts are advisory; no directory scan or network. */
    synchronized Map<String,Object> drainStatus(){
        var node=ownershipNode();
        var row=obj("version",1,"runtime_instance",runtimeInstance,"vault_id",node.vault(),
            "replica_id",node.replica(),"stream",node.stream(),"state",state.name().toLowerCase(java.util.Locale.ROOT),
            "close_completed",state==State.CLOSED,"backup_authorized",false,"destroy_authorized",false);
        if(state==State.CLOSED)return row;
        var a=engine.scheduler.status();var spatial=engine.spatialAnts.lifecycle();
        row.putAll(obj("scheduler_sealed",a.closing(),"scheduler_healthy",a.healthy(),
            "activities_running",a.running(),"activities_queued",a.queued(),
            "inference_permits_occupied",engine.inference.occupiedPermits(),"speech_pending",engine.speechPending.size(),
            "wander_busy",engine.busy||engine.independentWanderCount()>0,"investigation_busy",investigations.running(),
            "unattended_armed",unattended.armed(),"unattended_running",unattended.running(),
            "ants_walking",spatial.walking(),"ants_busy",spatial.busy(),"ants_forces",spatial.forces(),
            "ants_automatic",spatial.automatic(),"ants_initialized",spatial.initialized(),"ants_force_pending",spatial.forcePending()));
        return row;
    }
    /** Close the existing runtime and release its physical writer lease.
     * Receipt proves this instance completed close only; backup/inventory verification,
     * exclusive source access, billing and safe restoration are separate A-owned steps. */
    synchronized Map<String,Object> closeForCheckpoint()throws IOException{
        if(closedReceipt!=null)return copy(closedReceipt);
        if(state==State.CLOSED)throw new IOException("Runtime already closed without checkpoint-close receipt");
        beginDrain();
        var node=ownershipNode();
        try{close();}catch(RuntimeException ex){throw new IOException("Checkpoint close failed; retain host",ex);}
        closedReceipt=obj("version",1,"runtime_instance",runtimeInstance,"vault_id",node.vault(),
            "replica_id",node.replica(),"stream",node.stream(),"state","closed","writer_lease_released",true,
            "checkpoint_copied",false,"backup_verified",false,"destroy_authorized",false);
        return copy(closedReceipt);
    }
    private void requireOpen(){
        if(state==State.DRAINING||state==State.CLOSED)throw new IllegalStateException("Oxygen is closing or closed");
    }
    synchronized Map<String,Object> status(){
        var admission=engine.scheduler.status();
        return obj("activity_workers",admission.workers(),"activity_capacity",admission.capacity(),"activities_running",admission.running(),"activities_queued",admission.queued(),"inference_concurrency",engine.concurrency.inference(),
                "state",state.name().toLowerCase(java.util.Locale.ROOT),
                "vault",engine.v.root.toString(),"indexed_notes",engine.v.docs.size(),
                "vault_id",engine.identity.vaultId(),"replica_id",engine.identity.replicaId(),
                "wander_busy",engine.busy||engine.independentWanderCount()>0,"independent_wanders",engine.independentWanderCount(),"investigation_busy",investigations.running(),
                "model_requests",engine.modelRequests,"mock",b(engine.config,"mock"),
                "provider_available",engine.providerAvailable(),"synthesis_available",engine.speechHost.available());
    }
    // Package-local core consumers only. External clients will use the Build 11 API.
    synchronized OxygenResources resources()throws IOException{
        requireOpen();if(resources==null)resources=new OxygenResources(this);return resources;
    }
    /** Explicit local-only replication preparation; no background scans, network or inference.
     * Runtime monitor serializes these calls with pause/close and retains the vault lease. */
    synchronized void initializeReplicationCapture(ReplicaIdentity.PairingCandidate pair,
            RevisionManifest.Manifest verifiedCommonBase)throws IOException{
        requireReady();requireReplicationIdentity(pair);
        synchronized(engine.v){
            var lane=ReplicaCoordinator.initialize(engine.v,engine.identity,pair,verifiedCommonBase);
            ReplicaChangeCapture.initialize(engine.v,engine.identity,lane,pair.peerReplica());
        }
    }
    private void requireReplicationIdentity(ReplicaIdentity.PairingCandidate pair)throws IOException{
        if(!pair.vaultId().equals(engine.identity.vaultId())||!pair.localReplica().equals(engine.identity.replicaId())||
           !pair.localStream().equals(s(engine.events.cursor(),"stream")))
            throw new IOException("Replication candidate does not match this runtime");
    }
    synchronized Map<String,Object> replicationCaptureStatus(ReplicaIdentity.PairingCandidate pair)throws IOException{
        requireOpen();requireReplicationIdentity(pair);
        var lane=ReplicaCoordinator.open(engine.v,engine.identity,pair);
        var tx=lane.pending();
        return obj("frontier",lane.frontier(),"direction",lane.direction(),"pending_operation",tx==null?null:tx.operationId(),
            "network_enabled",false);
    }
    synchronized ReplicaTransaction.Transaction prepareReplication(ReplicaIdentity.PairingCandidate pair,
            boolean allowIndependentExternalEdits)throws IOException{
        requireReady();requireReplicationIdentity(pair);
        var lane=ReplicaCoordinator.open(engine.v,engine.identity,pair);
        return ReplicaChangeCapture.open(engine.v,engine.identity,lane,pair.peerReplica()).poll(allowIndependentExternalEdits);
    }
    synchronized void reanchorReplicationCapture(ReplicaIdentity.PairingCandidate pair)throws IOException{
        requireReady();requireReplicationIdentity(pair);
        var lane=ReplicaCoordinator.open(engine.v,engine.identity,pair);
        ReplicaChangeCapture.open(engine.v,engine.identity,lane,pair.peerReplica()).reanchor();
    }
    /** Explicitly adopt the reviewed clean capture cursor, never a newer frontier.
     * Both the check and existing capture operation run under the same vault monitor.
     * Compatible with the split baseline and A's subsequently added pinned overload. */
    synchronized Map<String,Object> reanchorReplicationForPeer(String peer,String expectedFrontier,String settlementDigest)throws IOException{
        requireReady();ReplicaTransaction.uuid(peer);
        if(!ReplicaTransaction.hash(expectedFrontier)||settlementDigest!=null&&!ReplicaTransaction.hash(settlementDigest))
            throw new IOException("Invalid reviewed reanchor digest");
        synchronized(engine.v){
            for(var pair:ReplicaCoordinator.configured(engine.v,engine.identity,s(engine.events.cursor(),"stream"))){
                if(!peer.equals(pair.peerReplica()))continue;
                requireReplicationIdentity(pair);
                var lane=ReplicaCoordinator.open(engine.v,engine.identity,pair);
                if(!expectedFrontier.equals(lane.frontier()))throw new IOException("Reviewed reanchor frontier changed");
                var capture=ReplicaChangeCapture.open(engine.v,engine.identity,lane,peer);
                if(settlementDigest==null)capture.reanchor();
                else capture.reanchorSettlement(settlementDigest);
                return obj("peer_replica",peer,"frontier",expectedFrontier,"reanchored",true,
                    "transferred",false,"peer_acknowledged",false);
            }
            throw new NoSuchFileException("Unconfigured replica");
        }
    }
    /** Metadata-only inventory for the currently bound vault. Pairing records are not peer authentication. */
    synchronized Map<String,Object> replicationOverview(int offset,int limit)throws IOException{
        requireOpen();
        var pairs=ReplicaCoordinator.configured(engine.v,engine.identity,s(engine.events.cursor(),"stream"));
        var rows=new java.util.ArrayList<Object>();
        for(var pair:pairs.subList(Math.min(offset,pairs.size()),Math.min(pairs.size(),(int)Math.min(Integer.MAX_VALUE,(long)offset+limit)))){
            try{rows.add(ReplicaCoordinator.open(engine.v,engine.identity,pair).summary());}
            catch(IOException failure){rows.add(obj("peer_replica",pair.peerReplica(),"direction","unavailable","reason","Local checkpoint requires inspection","network_enabled",false));}
        }
        int end=Math.min(pairs.size(),(int)Math.min(Integer.MAX_VALUE,(long)offset+limit));
        return obj("vault_id",engine.identity.vaultId(),"replica_id",engine.identity.replicaId(),"event_stream",s(engine.events.cursor(),"stream"),
            "network_enabled",false,"items",rows,"total",pairs.size(),"next_offset",end<pairs.size()?end:null);
    }
    synchronized Map<String,Object> replicationConflictIndex(String peer,int offset,int limit)throws IOException{
        requireOpen();ReplicaTransaction.uuid(peer);
        for(var pair:ReplicaCoordinator.configured(engine.v,engine.identity,s(engine.events.cursor(),"stream"))){
            if(!peer.equals(pair.peerReplica()))continue;
            var lane=ReplicaCoordinator.open(engine.v,engine.identity,pair);
            var ids=new java.util.ArrayList<>(lane.conflicts());java.util.Collections.sort(ids);
            return OxygenResources.page(ids,offset,limit);
        }
        throw new java.nio.file.NoSuchFileException("Unconfigured replica");
    }
    private ReplicaCoordinator reviewLane(String peer)throws IOException{
        requireOpen();ReplicaTransaction.uuid(peer);
        for(var pair:ReplicaCoordinator.configured(engine.v,engine.identity,s(engine.events.cursor(),"stream")))
            if(peer.equals(pair.peerReplica()))return ReplicaCoordinator.open(engine.v,engine.identity,pair);
        throw new java.nio.file.NoSuchFileException("Unconfigured replica");
    }
    /** Explicit staging only; never opens a peer connection or advances an agreed frontier. */
    synchronized Map<String,Object> prepareReplicationForPeer(String peer)throws IOException{
        requireReady();ReplicaTransaction.uuid(peer);
        for(var pair:ReplicaCoordinator.configured(engine.v,engine.identity,s(engine.events.cursor(),"stream"))){
            if(!peer.equals(pair.peerReplica()))continue;
            var tx=prepareReplication(pair,false);
            var lane=ReplicaCoordinator.open(engine.v,engine.identity,pair);
            var result=lane.summary();
            long bytes=0;int additions=0,edits=0,deletions=0;
            if(tx!=null){
                var unique=new java.util.HashSet<String>();
                for(var change:tx.delta().changes()){
                    if(change.after()==null)deletions++;
                    else{
                        if(change.before()==null)additions++;else edits++;
                        if(unique.add(change.after().sha256()))bytes=Math.addExact(bytes,change.after().bytes());
                    }
                }
            }
            result.putAll(obj("staged",tx!=null,"digest",tx==null?null:tx.digest(),
                "target",tx==null?null:tx.delta().target(),"added",additions,"edited",edits,"deleted",deletions,
                "unique_content_bytes",bytes,"transferred",false));
            return result;
        }
        throw new java.nio.file.NoSuchFileException("Unconfigured replica");
    }
    synchronized Map<String,Object> replicationResolutionPreview(String peer,String id,List<Object> choices)throws IOException{
        return reviewLane(peer).reviewResolution(id,choices);
    }
    synchronized Map<String,Object> replicationResolutionApply(String peer,String id,List<Object> choices,String digest)throws IOException{
        requireReady();return reviewLane(peer).applyReviewedResolution(id,choices,digest);
    }
    synchronized Map<String,Object> replicationResolutionStatus(String peer,String id,String digest)throws IOException{
        return reviewLane(peer).resolutionStatus(id,digest);
    }
    synchronized Map<String,Object> replicationConflictReview(String peer,String id,int offset,int limit)throws IOException{
        return reviewLane(peer).conflictReview(id,offset,limit);
    }
    synchronized Map<String,Object> replicationConflictPassage(String peer,String id,String pathId,String side,int offset,int limit)throws IOException{
        return reviewLane(peer).conflictPassage(id,pathId,side,offset,limit);
    }
    /** Trusted in-process knowledge adapter. No HTTP, DNS, model calls or runtime wake. */
    synchronized KnowledgeDispatch.Endpoint knowledgeEndpoint(long estimatedMemoryBytes)throws IOException{
        requireOpen();
        var binding=new KnowledgeDispatch.Binding(identity().vaultId(),identity().replicaId(),s(events().cursor(),"stream"),ExecutionPlacement.Site.LOCAL);
        var facade=resources();
        return new KnowledgeDispatch.Endpoint(){
            public KnowledgeDispatch.Binding binding(){return binding;}
            public ExecutionPlacement.Estimate estimate(){
                boolean ready=state==State.READY;
                return new ExecutionPlacement.Estimate(new ExecutionPlacement.Candidate(ready,false,false,ready?"":"runtime not ready"),0,estimatedMemoryBytes,false);
            }
            public ApiRequests.Reply invoke(KnowledgeDispatch.Request request)throws IOException{
                requireReady();
                return facade.dispatch(request.method(),request.route(),request.query(),request.body(),request.key(),binding.stream());
            }
        };
    }
    Engine engine(){requireOpen();return engine;}
    InvestigationRunner investigations(){requireOpen();return investigations;}
    synchronized void requireReady(){requireOpen();if(state!=State.READY)throw new IllegalStateException("Oxygen is paused");}
    Vault vault(){requireOpen();return engine.v;}
    ReplicaIdentity identity(){requireOpen();return engine.identity;}
    ChatStore chats(){requireOpen();return chats;}
    ChatService chat(){requireOpen();return engine.chat;}
    MutationService mutations(){requireOpen();return engine.v.mutations;}
    ArchiveNavigation navigation(){requireOpen();return engine.v.navigation;}
    AgentActivities agentActivities(){requireOpen();return agentActivities;}
    SpatialAnts spatialAnts(){requireOpen();return engine.spatialAnts;}
    ActivityScheduler scheduler(){requireOpen();return engine.scheduler;}
    SemanticEvents events(){requireOpen();return engine.events;}
    UnattendedWork unattended(){requireOpen();return unattended;}
    WikipediaService wikipedia(){requireOpen();return wikipedia;}
    java.util.List<Map<String,Object>> unresolvedCharges()throws IOException{requireOpen();return engine.inference.unresolved();}
    void reconcileCharge(String id,double verifiedCost)throws IOException{requireOpen();engine.inference.reconcile(id,verifiedCost);}
    @Override public synchronized void close(){
        if(state==State.CLOSED)return;
        state=State.DRAINING;cancelApprovedInference();cancelLocalAntBatch();engine.pause();
        // Each service must finish before the Engine releases its vault lock.
        // If one fails, stay DRAINING and retain ownership; caller can retry.
        unattended.close();investigations.close();wikipedia.close();discovery.close();records.close();
        engine.close();state=State.CLOSED;
    }
}
