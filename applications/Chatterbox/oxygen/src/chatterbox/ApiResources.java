package chatterbox;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import static chatterbox.Json.*;
import static chatterbox.ApiRequests.*;
import static chatterbox.OxygenResources.*;

/** Explicit resource projections; never expose internal configuration or provider replies. */
final class ApiResources {
    private final OxygenRuntime runtime;
    private final String graphEpoch=UUID.randomUUID().toString();
    private final SpatialFrames frames=new SpatialFrames(graphEpoch);
    ApiResources(OxygenRuntime runtime){this.runtime=runtime;}
    private static final Set<String> SETTINGS=Set.of("mock","model","navigation_model","novelty_model","activity_workers","activity_capacity",
        "inference_concurrency","turn_limit","fast_wander","fast_turn_limit","note_context_chars","request_context_chars",
        "max_calls_per_job","max_output_tokens","retry_invalid_reply","retry_output_tokens","disable_reasoning",
        "short_question_percent","shorten_overlong_questions");
    private static Problem conflict(String message){return new Problem(409,"conflict",message);}
    private static String id(Map<String,Object> data)throws Problem{return uuid(string(data,"id",36,false));}
    private static String optional(Map<String,Object> data,String key,int max,String fallback)throws Problem{
        return data.containsKey(key)?string(data,key,max,true):fallback;
    }
    private static double decimal(Object value,String key,double min,double max)throws Problem{
        if(!(value instanceof Number n)||!Double.isFinite(n.doubleValue())||n.doubleValue()<min||n.doubleValue()>max)throw bad("Invalid "+key);
        return n.doubleValue();
    }
    private static boolean bool(Map<String,Object> data,String key)throws Problem{
        if(!(data.get(key) instanceof Boolean b))throw bad("Expected boolean "+key);return b;
    }
    private static Map<String,Object> paged(Map<String,Object> q,List<?> rows)throws Problem{
        return page(rows,numberParam(q,"offset",0,0,Integer.MAX_VALUE),numberParam(q,"limit",50,1,100));
    }
    private static String clipped(String s,int max){return Deliberation.clip(s,max);}
    private String path(String path)throws IOException{
        if(path.isBlank()||path.length()>1024||!runtime.navigation().eligible(path)||!runtime.navigation().available(path))throw bad("Unavailable vault path");
        return path;
    }
    private static Reply accepted(String id,String kind){return new Reply(202,obj("activity_id",id,"kind",kind,"status_url","/v1/activity?id="+id));}
    private Map<String,Object> catalogRow(Map<String,Object> raw){
        var row=obj("id",s(raw,"id"),"question",s(raw,"question"),"note",s(raw,"note"),"enabled",Engine.questionEnabled(raw));
        row.put("revision",Vault.hash(stringify(row)));return row;
    }
    private Map<String,Object> question(String id)throws IOException{
        for(var row:runtime.engine().catalog())if(s(row,"id").equals(id))return catalogRow(row);
        throw missing();
    }
    private static Map<String,Object> agent(AgentActivities.Agent a){
        return obj("id",a.id(),"name",a.name(),"genome",a.genome(),"created",a.created());
    }
    private static Map<String,Object> activity(AgentActivities.Activity a,boolean full){
        var row=obj("id",a.id(),"agent",a.agent(),"genome",a.genome(),"state",a.state(),"context_limit",a.contextLimit(),
            "may_publish",a.mayPublish(),"evidence_count",a.evidenceCount(),"completed_actions",a.completedActions(),"pending_action",a.pendingAction());
        if(full){row.put("objective",a.objective());row.put("folder",a.folder());row.put("notebook",a.notebook());row.put("selected",a.selected());}
        return row;
    }
    private static Map<String,Object> inquiry(InvestigationRunner.RunInfo r){
        return obj("id",r.id(),"mode",r.mode(),"state",r.state(),"completed",r.completed(),"total",r.total(),
            "report",r.report(),"question",r.question(),"resumable",r.resumable());
    }
    private Map<String,Object> ants(SpatialAnts.Snapshot s){
        return obj("epoch",graphEpoch,"generation",s.generation(),"ticks",s.ticks(),"walking",s.walking(),"busy",s.busy(),"count",s.count(),
            "visits",s.visits(),"encounters",s.encounters(),"decisions",s.decisions(),"sample_ready",s.sampleReady(),
            "failed",s.failed(),"forces",s.forces(),"automatic",s.automatic(),"speed",s.speed(),"interval_seconds",s.intervalSeconds());
    }
    private void generation(Map<String,Object> q,long expected)throws Problem{
        int offset=numberParam(q,"offset",0,0,Integer.MAX_VALUE);
        if(offset>0&&!q.containsKey("generation"))throw bad("Subsequent graph pages require generation");
        if(q.containsKey("generation"))requireEpoch(q);
        if(q.containsKey("generation")){
            try{if(Long.parseLong(s(q,"generation"))!=expected)throw conflict("Graph generation changed; restart snapshot");}
            catch(NumberFormatException ex){throw bad("Invalid generation");}
        }
    }
    private void requireEpoch(Map<String,Object> row)throws Problem{
        if(!graphEpoch.equals(string(row,"epoch",36,false)))throw conflict("Graph session changed; reload snapshot");
    }
    private Map<String,Object> graphVersion(SpatialAnts.Snapshot snap){return obj("epoch",graphEpoch,"generation",snap.generation());}
    static final int MAX_AUDIO_BYTES=16*1024*1024;
    private record AudioResource(Map<String,Object> question,Map<String,Object> profile,Path file,Path target,String key){}
    private AudioResource audioResource(String id)throws IOException{
        var engine=runtime.engine();synchronized(engine){
            var row=question(id);var profile=engine.speechConfig();String text=s(row,"question");
            return audioResource(row,profile);
        }
    }
    private AudioResource audioResource(Map<String,Object> row,Map<String,Object> profile){
        var engine=runtime.engine();String text=s(row,"question");
        Path file=engine.playableWav(text,profile),target=engine.wav(text,profile);
        String key=Vault.hash("speech-v1\n"+engine.speechHost.fingerprint(profile)+"\n"+Vault.hash(text)+"\n"+(file.equals(target)?"rendered":"bundled"));
        return new AudioResource(row,profile,file,target,key);
    }
    private Map<String,Object> speech(String id)throws IOException{return speech(audioResource(id));}
    private Map<String,Object> speech(AudioResource resource)throws IOException{
        var engine=runtime.engine();String id=s(resource.question(),"id");
        long size=safeAudio(resource.file())?Files.size(resource.file()):0;
        boolean ready=size>=12&&size<=MAX_AUDIO_BYTES;
        boolean pending=engine.speechPending.contains(resource.target().toString());
        String revision=s(resource.question(),"revision");
        return obj("id",id,"revision",revision,"engine",engine.speechHost.engine(resource.profile()),"cache_key",resource.key(),
            "ready",ready,"pending",pending,"failure",ready||pending?"":size>MAX_AUDIO_BYTES?"audio_too_large":engine.speechFailure(resource.target()),
            "bytes",ready?size:0,"max_bytes",MAX_AUDIO_BYTES,
            "audio_url","/v1/speech/audio?id="+id+"&revision="+revision+"&cache_key="+resource.key());
    }
    private boolean safeAudio(Path file)throws IOException{
        Path root=runtime.vault().root;
        if(!file.normalize().startsWith(runtime.vault().meta)||!file.getFileName().toString().endsWith(".wav"))return false;
        for(Path p=file;!p.equals(root);p=p.getParent())if(Files.isSymbolicLink(p))return false;
        return Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS);
    }
    private AudioResource pinnedAudio(Map<String,Object> q)throws IOException{
        keys(q,"id","revision","cache_key");var resource=audioResource(id(q));
        if(!s(resource.question(),"revision").equals(string(q,"revision",64,false))||
           !resource.key().equals(string(q,"cache_key",64,false)))throw conflict("Speech revision or voice changed; refresh speech metadata");
        return resource;
    }
    byte[] audio(Map<String,Object> q)throws IOException{return audio(pinnedAudio(q));}
    private byte[] audio(AudioResource resource)throws IOException{
        Path file=resource.file();if(!safeAudio(file))throw missing();
        if(Files.size(file)>MAX_AUDIO_BYTES)throw new Problem(413,"audio_too_large","Audio exceeds local transfer limit");
        try(var in=Files.newInputStream(file,LinkOption.NOFOLLOW_LINKS)){
            byte[] bytes=in.readNBytes(MAX_AUDIO_BYTES+1);
            if(bytes.length>MAX_AUDIO_BYTES)throw new Problem(413,"audio_too_large","Audio exceeds local transfer limit");
            if(bytes.length<12||bytes[0]!='R'||bytes[1]!='I'||bytes[2]!='F'||bytes[3]!='F'||bytes[8]!='W'||bytes[9]!='A'||bytes[10]!='V'||bytes[11]!='E')
                throw conflict("Cached speech is not a WAV resource");
            return bytes;
        }
    }
    private static long frameNumber(Map<String,Object> q,String key,long fallback)throws Problem{
        if(!q.containsKey(key))return fallback;
        try{long value=Long.parseLong(s(q,key));if(value<0)throw new NumberFormatException();return value;}
        catch(NumberFormatException ex){throw bad("Invalid "+key);}
    }
    Reply activityDetail(Map<String,Object> q)throws IOException{
        keys(q,"id","offset","limit");String id=id(q);var record=runtime.scheduler().record(id);
        var detail=record.get("detail") instanceof Map<?,?>?map(record.get("detail")):obj();
        var result=obj("admission",record);
        if(s(record,"kind").equals("investigation")){
            // Code-scope inquiries are machine-local, including objective and evidence.
            if(!runtime.investigations().vaultScoped(id))throw missing();
            String activity=s(detail,"agent_activity");
            if(!activity.isBlank()&&runtime.agentActivities().vaultScoped(activity))
                result.put("agent_activity",activity(runtime.agentActivities().activity(activity),true));
        }
        if(s(record,"kind").equals("chat")&&!s(detail,"conversation").isBlank())
            result.put("conversation_url","/v1/chat?id="+s(detail,"conversation"));
        if(s(record,"kind").equals("wander")){
            var checkpoint=runtime.wanderCheckpoint(id);
            result.put("wander",obj("phase",s(checkpoint,"phase"),"execution",s(checkpoint,"execution"),"current",s(checkpoint,"current"),"calls",n(checkpoint,"calls",0),"report",s(checkpoint,"discovery_path")));
        }
        var accounting=runtime.engine().inference.activityAccounting(id);
        accounting.put("requests",page(list(accounting.get("requests")),numberParam(q,"offset",0,0,Integer.MAX_VALUE),numberParam(q,"limit",50,1,100)));
        result.put("accounting",accounting);return ok(result);
    }
    Reply get(String route,Map<String,Object> q)throws IOException{
        switch(route){
            case "/v1/unattended" -> {
                keys(q);var work=runtime.unattended();synchronized(work){
                    var budget=work.budget.snapshot();
                    return ok(obj("armed",work.armed(),"active",work.activeName(),"due",work.due().toString(),
                        "settings",work.settings().json(),"budget",obj("month",budget.month(),"charged",budget.charged(),
                        "reserved",budget.reserved(),"requests",budget.requests(),"uncertain",budget.uncertain(),"in_flight",budget.inFlight())));
                }
            }
            case "/v1/settings" -> {
                keys(q);var cfg=runtime.engine().speechConfig();var safe=obj();
                for(String key:new TreeSet<>(SETTINGS))if(cfg.containsKey(key))safe.put(key,cfg.get(key));
                return ok(obj("settings",safe,"speech_engine",runtime.engine().speechHost.engine(cfg),"model_configured",runtime.engine().aiConfigured(),
                    "configuration_owner","machine","restart_required_for_concurrency",true));
            }
            case "/v1/catalog" -> {keys(q,"offset","limit");return ok(paged(q,runtime.engine().catalog().stream().map(this::catalogRow).toList()));}
            case "/v1/listen/catalog" -> {
                keys(q,"offset","limit","revision");var engine=runtime.engine();
                synchronized(engine){
                    var rows=engine.listeningCatalog().stream().map(this::catalogRow).sorted(Comparator.comparing(row->s(row,"id"))).toList();
                    String revision=Vault.hash(stringify(rows));
                    if(numberParam(q,"offset",0,0,Integer.MAX_VALUE)>0&&!revision.equals(optional(q,"revision",64,"")))throw conflict("Listening catalog changed; refresh");
                    var page=paged(q,rows);var values=arr();var profile=engine.speechConfig();
                    for(Object raw:list(page.get("items"))){
                        var row=copy(map(raw));var resource=audioResource(row,profile);
                        row.put("speech",speech(resource));values.add(row);
                    }
                    page.put("items",values);page.put("revision",revision);return ok(page);
                }
            }
            case "/v1/question" -> {keys(q,"id");return ok(question(id(q)));}
            case "/v1/speech" -> {keys(q,"id");return ok(speech(id(q)));}
            case "/v1/speech/artifact" -> {
                var resource=pinnedAudio(q);
                // Legacy profile fingerprints are producer-specific locators, not proof
                // of identical synthesis across installations. Bind the actual WAV bytes.
                var host=runtime.engine().speechHost;
                var artifact=VoiceArtifact.describe(s(resource.question(),"question"),host.fingerprint(resource.profile()),
                    host.engine(resource.profile()),resource.file().equals(resource.target())?"legacy-rendered-v1":"legacy-bundled-v1",audio(resource));
                var row=artifact.json();row.put("cache_key",resource.key());row.put("revision",s(resource.question(),"revision"));row.put("question_id",s(resource.question(),"id"));
                return ok(row);
            }
            case "/v1/telemetry" -> {
                keys(q,"epoch","after");String epoch=optional(q,"epoch",36,"");long after=frameNumber(q,"after",0);
                if(after>0&&epoch.isBlank())throw bad("Visual cursor requires epoch");
                return ok(frames.telemetry(runtime.spatialAnts(),epoch,after));
            }
            case "/v1/graph/frame" -> {
                keys(q,"epoch","frame","part","offset","limit");
                return ok(frames.graph(string(q,"epoch",36,false),frameNumber(q,"frame",0),optional(q,"part",16,"nodes"),
                    numberParam(q,"offset",0,0,Integer.MAX_VALUE),numberParam(q,"limit",100,1,SpatialFrames.MAX_PAGE)));
            }
            case "/v1/graph/delta" -> {
                keys(q,"epoch","from","to","part","offset","limit");
                return ok(frames.delta(string(q,"epoch",36,false),frameNumber(q,"from",0),frameNumber(q,"to",0),optional(q,"part",16,"nodes"),
                    numberParam(q,"offset",0,0,Integer.MAX_VALUE),numberParam(q,"limit",100,1,SpatialFrames.MAX_PAGE)));
            }
            case "/v1/graph" -> {
                keys(q,"part","offset","limit","generation","epoch");var service=runtime.spatialAnts();service.refreshGraph();
                var snap=service.snapshot();generation(q,snap.generation());String part=optional(q,"part",16,"nodes");
                // Slice before serializing: no full geometry JSON materialized per page.
                Map<String,Object> result;
                if(part.equals("nodes")){
                    result=paged(q,snap.layout().boxes());
                    var nodes=list(result.get("items")).stream().map(o->{var b=(DocumentGraph.Box)o;return obj("path",b.doc().path(),
                        "title",clipped(b.doc().title(),300),"characters",b.doc().length(),"x",b.x(),"y",b.y(),"width",b.width(),"height",b.height(),
                        "words",b.doc().words().stream().map(w->obj("text",w.text(),"count",w.count())).toList());}).toList();
                    result.put("items",nodes);
                }else if(part.equals("edges")){
                    result=paged(q,snap.layout().wires());
                    result.put("items",list(result.get("items")).stream().map(o->{var w=(DocumentGraph.Wire)o;
                        return obj("from",w.edge().from(),"to",w.edge().to(),"offset",w.edge().offset(),"sx",w.sx(),"sy",w.sy(),"tx",w.tx(),"ty",w.ty(),"right",w.right(),"top",w.top());}).toList());
                }else throw bad("Graph part must be nodes or edges");
                result.put("generation",snap.generation());result.put("epoch",graphEpoch);result.put("part",part);result.put("width",snap.layout().width());result.put("height",snap.layout().height());return ok(result);
            }
            case "/v1/ants" -> {
                keys(q,"offset","limit");var snap=runtime.spatialAnts().snapshot();var result=ants(snap);
                result.put("markers",paged(q,snap.markers().stream().map(m->obj("ant",m.ant(),"note",m.note(),"target",m.target(),
                    "x",m.point().x(),"y",m.point().y(),"angle",m.angle(),"action",m.action())).toList()));return ok(result);
            }
            case "/v1/agents" -> {keys(q,"offset","limit");return ok(paged(q,runtime.agentActivities().agents().stream().map(ApiResources::agent).toList()));}
            case "/v1/agent" -> {keys(q,"id");return ok(agent(runtime.agentActivities().agent(id(q))));}
            case "/v1/genomes" -> {
                keys(q,"offset","limit");var ids=runtime.agentActivities().agents().stream().map(AgentActivities.Agent::genome).filter(s->!s.isBlank()).distinct().sorted().toList();
                var result=paged(q,ids);result.put("definitions_available",false);return ok(result);
            }
            case "/v1/agent-activities" -> {
                keys(q,"offset","limit");var rows=new ArrayList<Object>();
                for(var a:runtime.agentActivities().activities())if(runtime.agentActivities().vaultScoped(a.id()))rows.add(activity(a,false));
                return ok(paged(q,rows));
            }
            case "/v1/agent-activity" -> {
                keys(q,"id");String id=id(q);var service=runtime.agentActivities();if(!service.vaultScoped(id))throw missing();return ok(activity(service.activity(id),true));
            }
            case "/v1/evidence/list" -> {
                keys(q,"id","offset","limit");String id=id(q);var service=runtime.agentActivities();if(!service.vaultScoped(id))throw missing();
                return ok(service.evidencePage(id,numberParam(q,"offset",0,0,Integer.MAX_VALUE),numberParam(q,"limit",50,1,100)));
            }
            case "/v1/evidence" -> {
                keys(q,"id","evidence");String id=id(q);var service=runtime.agentActivities();if(!service.vaultScoped(id))throw missing();
                String evidence=string(q,"evidence",64,false);if(!evidence.matches("[0-9a-f]{64}"))throw bad("Invalid evidence ID");
                var passage=service.evidence(id,evidence);if(passage.code())throw missing();return ok(passage.json());
            }
            case "/v1/investigations" -> {
                keys(q,"offset","limit");var rows=new ArrayList<Object>();var runner=runtime.investigations();
                for(var r:runner.history())if(runner.vaultScoped(r.id()))rows.add(inquiry(r));
                return ok(paged(q,rows));
            }
            case "/v1/investigation" -> {
                keys(q,"id");String id=id(q);var runner=runtime.investigations();if(!runner.vaultScoped(id))throw missing();
                for(var r:runner.history())if(r.id().equals(id)){var row=inquiry(r);row.put("reports",runner.reports(id));return ok(row);}
                throw missing();
            }
            case "/v1/chats" -> {
                keys(q,"offset","limit");return ok(paged(q,runtime.chats().listChats().stream().map(c->obj("id",c.id(),"title",clipped(c.title(),300),"updated",c.updated())).toList()));
            }
            case "/v1/chat" -> {
                keys(q,"id","offset","limit","tail");String id=id(q);if(!runtime.chats().exists(id))throw missing();
                var handle=runtime.chat().open(id);var history=runtime.chats().history(id);
                int cap=numberParam(q,"limit",30,1,100),offset=numberParam(q,"offset",0,0,Integer.MAX_VALUE);
                if(q.containsKey("tail")){
                    if(!Set.of("true","false").contains(s(q,"tail")))throw bad("Invalid tail flag");
                    if(s(q,"tail").equals("true")){if(q.containsKey("offset"))throw bad("Tail and offset are mutually exclusive");offset=Math.max(0,history.size()-cap);}
                }
                var result=page(history,offset,cap);result.put("offset",Math.min(offset,history.size()));
                result.put("items",list(result.get("items")).stream().map(o->{var m=(ChatStore.Message)o;return obj("id",m.id(),"role",m.role(),"state",m.state(),"model",m.model(),
                    "text",clipped(m.text(),16000),"characters",m.text().length(),"attachments",m.context().stream().limit(32).map(c->obj("path",c.path(),"characters",c.text().length(),"revision",c.evidence()==null?null:c.evidence().revision())).toList());}).toList());
                result.put("title",clipped(runtime.chats().title(id),300));result.put("archive_enabled",runtime.chats().archiveEnabled(id));
                var discussion=runtime.chats().discussion(id);if(discussion!=null)result.put("discussion",obj("path",discussion.path(),"selection",discussion.selection(),"linked",discussion.linked()));
                if(handle!=null){var event=handle.event();result.put("active",obj("activity_id",handle.activityId(),"partial",clipped(event.partial(),16000),"committed",event.committed(),"done",event.done(),"outcome",event.outcome()));}
                return ok(result);
            }
            case "/v1/chat/attachment" -> {
                keys(q,"id","message","index","offset","limit");String id=id(q),message=uuid(string(q,"message",36,false));
                if(!runtime.chats().exists(id))throw missing();
                for(var m:runtime.chats().history(id))if(m.id().equals(message)){
                    int index=numberParam(q,"index",0,0,10000);if(index>=m.context().size())throw missing();
                    var c=m.context().get(index);
                    // Only stored vault evidence, not arbitrary local machine attachments.
                    if(!runtime.navigation().eligible(c.path())||c.evidence()!=null&&c.evidence().code())throw missing();
                    var r=EvidencePassage.range(c.text(),"",numberParam(q,"offset",0,0,Integer.MAX_VALUE),numberParam(q,"limit",18000,1,64000));
                    var out=obj("path",c.path(),"text",c.text().substring(r.start(),r.end()),"start",r.start(),"end",r.end(),"total",c.text().length());
                    if(c.evidence()!=null){var provenance=c.evidence().json();provenance.remove("text");out.put("evidence",provenance);}
                    return ok(out);
                }
                throw missing();
            }
            case "/v1/chat/message" -> {
                keys(q,"id","message","offset","limit");String id=id(q),message=uuid(string(q,"message",36,false));
                if(!runtime.chats().exists(id))throw missing();runtime.chat().open(id);
                for(var m:runtime.chats().history(id))if(m.id().equals(message)){
                    int offset=numberParam(q,"offset",0,0,Integer.MAX_VALUE),limit=numberParam(q,"limit",18000,1,131072);
                    var r=EvidencePassage.range(m.text(),"",offset,limit);
                    return ok(obj("id",message,"text",m.text().substring(r.start(),r.end()),"start",r.start(),"end",r.end(),"total",m.text().length(),"state",m.state(),"revision",Vault.hash(m.text())));
                }
                throw missing();
            }
            default -> throw missing();
        }
    }
    private ChatStore.Discussion discussion(Object raw)throws IOException{
        if(raw==null)return null;
        var d=map(raw);keys(d,"path","revision","selection","linked");
        String note=path(string(d,"path",1024,false)),revision=string(d,"revision",64,false),selection=optional(d,"selection",8000,"");
        var input=runtime.vault().graphInput();
        if(!revision.equals(input.fingerprints().get(note)))throw conflict("Discussion source changed");
        if(!selection.isBlank()&&!input.texts().get(note).contains(selection))throw bad("Selection is not present in the source revision");
        return new ChatStore.Discussion(note,selection,bool(d,"linked"));
    }
    Reply post(String route,Map<String,Object> data)throws IOException{
        switch(route){
            case "/v1/wikipedia/open" -> {
                keys(data,"url","random");
                boolean random=data.containsKey("random")&&bool(data,"random");
                if(random==data.containsKey("url"))throw bad("Choose either an article URL or random=true");
                var article=random?null:WikipediaLinks.article(string(data,"url",2048,false));
                if(!random&&article==null)throw bad("Only HTTPS English Wikipedia main-namespace article URLs are supported");
                synchronized(runtime){
                    runtime.requireReady();var scheduler=runtime.scheduler();var service=runtime.wikipedia();
                    var handle=scheduler.submit(UUID.randomUUID().toString(),"wikipedia",h->{
                        h.check();var result=service.importText(article,random);
                        scheduler.annotateCurrent(obj("report",result.path(),"outcome","completed"));
                    },()->{});
                    return accepted(handle.id,"wikipedia");
                }
            }
            case "/v1/chat/create" -> {
                keys(data,"archive_enabled","discussion");Boolean archive=data.containsKey("archive_enabled")?bool(data,"archive_enabled"):null;
                return new Reply(201,obj("id",runtime.chats().create(archive,discussion(data.get("discussion")))));
            }
            case "/v1/chat/context" -> {
                keys(data,"id","archive_enabled","discussion");String id=id(data);if(!runtime.chats().exists(id))throw missing();
                if(!data.containsKey("archive_enabled")&&!data.containsKey("discussion"))throw bad("No context change specified");
                Boolean archive=data.containsKey("archive_enabled")?bool(data,"archive_enabled"):null;
                ChatStore.Discussion focus=discussion(data.get("discussion"));
                synchronized(runtime.chat()){
                    if(runtime.chat().active(id)!=null)throw conflict("Conversation already generating");
                    runtime.chats().configureContext(id,archive,data.containsKey("discussion"),focus);
                }
                return ok(obj("id",id,"archive_enabled",runtime.chats().archiveEnabled(id)));
            }
            case "/v1/unattended/arm" -> {
                keys(data,"monthly_usd","monthly_requests","minutes","tasks");
                if(!data.containsKey("monthly_requests")||!data.containsKey("minutes"))throw bad("Explicit allowance and interval required");
                if(!(data.get("tasks") instanceof List<?> entries)||entries.isEmpty()||entries.size()>4)throw bad("Choose authorized tasks");
                var tasks=EnumSet.noneOf(UnattendedWork.Task.class);
                for(Object item:entries){if(!(item instanceof String name))throw bad("Invalid task");tasks.add(UnattendedWork.Task.valueOf(name));}
                var settings=new UnattendedWork.Settings(new UnattendedBudget.Policy(decimal(data.get("monthly_usd"),"monthly_usd",Double.MIN_VALUE,1000),
                    integer(data,"monthly_requests",1,1,100000)),integer(data,"minutes",30,1,1440),tasks);
                synchronized(runtime){runtime.requireReady();var work=runtime.unattended();synchronized(work){
                    if(work.armed()||work.running())throw conflict("Pause current rotation first");
                    if(tasks.stream().anyMatch(t->t!=UnattendedWork.Task.CLEANUP)&&(b(runtime.engine().config,"mock")||runtime.engine().apiKey().isBlank()))throw conflict("Live model configuration required");
                    work.configure(settings);work.arm();
                }}
                return ok(obj("armed",true));
            }
            case "/v1/unattended/pause" -> {keys(data);runtime.unattended().pause();return ok(obj("armed",false));}
            case "/v1/investigation/promote" -> {
                keys(data,"id","report");String id=id(data);var runner=runtime.investigations();if(!runner.vaultScoped(id))throw missing();
                String report=path(string(data,"report",1024,false));if(!runner.reports(id).contains(report))throw bad("Not a report of this inquiry");
                runner.publishQuestion(id,report);return ok(obj("id",id,"report",report));
            }
            case "/v1/chat/send" -> {
                keys(data,"id","prompt","model","attachments");String id=id(data);if(!runtime.chats().exists(id))throw missing();
                String prompt=string(data,"prompt",16000,false),model=string(data,"model",200,false);
                var attachments=new ArrayList<ChatStore.Context>();int total=0;
                if(data.containsKey("attachments")){
                    if(!(data.get("attachments") instanceof List<?> entries)||entries.size()>8)throw bad("Maximum eight attachments");
                    for(Object entry:entries){
                        var item=map(entry);keys(item,"path","revision","offset","limit");String path=path(string(item,"path",1024,false));
                        var e=runtime.navigation().read(path,"",integer(item,"offset",0,0,Integer.MAX_VALUE),integer(item,"limit",4000,1,18000)).evidence();
                        if(!e.revision().equals(string(item,"revision",64,false)))throw conflict("Attachment revision changed");
                        total+=e.text().length();if(total>32000)throw bad("Attachment context exceeds 32000 characters");
                        attachments.add(new ChatStore.Context(path,e.text(),e));
                    }
                }
                synchronized(runtime){
                    runtime.requireReady();if(runtime.chat().active(id)!=null)throw conflict("Conversation already generating");
                    if(b(runtime.engine().config,"mock")||runtime.engine().apiKey().isBlank())throw conflict("Live model configuration required");
                    return accepted(runtime.chat().start(new ChatService.Request(id,prompt,model,attachments,"")).activityId(),"chat");
                }
            }
            case "/v1/investigation/start" -> {
                keys(data,"mode","scope","folder","objective","anchors","rounds","model");
                var mode=InvestigationPlan.Mode.valueOf(string(data,"mode",40,false));var scope=InvestigationPlan.Scope.valueOf(string(data,"scope",40,false));
                if(scope==InvestigationPlan.Scope.CODE_FOLDER)throw bad("Local code-folder authorization is not available over HTTP");
                String folder=optional(data,"folder",1024,"");
                if(scope==InvestigationPlan.Scope.VAULT_FOLDER){
                    if(folder.isBlank()||folder.contains("\\")||folder.contains(":")||folder.startsWith("/")||Arrays.stream(folder.split("/",-1)).anyMatch(p->p.isBlank()||p.startsWith("."))||folder.toLowerCase(Locale.ROOT).startsWith("prompts"))throw bad("Invalid vault folder");
                }else if(!folder.isBlank())throw bad("Folder only applies to vault-folder scope");
                var anchors=new ArrayList<String>();
                if(data.containsKey("anchors")){
                    if(!(data.get("anchors") instanceof List<?> entries)||entries.size()>32)throw bad("Maximum 32 anchors");
                    for(Object entry:entries){if(!(entry instanceof String p))throw bad("Expected anchor path");anchors.add(path(p));}
                }
                var plan=new InvestigationPlan.Plan(mode,scope,folder,optional(data,"objective",2000,""),anchors,integer(data,"rounds",1,1,8),string(data,"model",200,false));
                synchronized(runtime){
                    runtime.requireReady();if(b(runtime.engine().config,"mock")||runtime.engine().apiKey().isBlank())throw conflict("Live model configuration required");
                    return accepted(runtime.investigations().start(plan,ignored->{},null),"investigation");
                }
            }
            case "/v1/investigation/resume" -> {
                keys(data,"id");String id=id(data);var runner=runtime.investigations();if(!runner.vaultScoped(id))throw missing();
                synchronized(runtime){runtime.requireReady();runner.resume(id,ignored->{});return accepted(id,"investigation");}
            }
            case "/v1/wander/resume" -> {keys(data,"id");return accepted(runtime.resumeIndependentWander(id(data),null).id,"wander");}
            case "/v1/question/edit" -> {
                keys(data,"id","revision","question");String id=id(data),next=string(data,"question",1000,false).strip();
                if(next.contains("\n")||next.contains("\r")||Engine.norm(next).isBlank())throw bad("Expected one nonempty question line");
                var engine=runtime.engine();synchronized(runtime.vault()){synchronized(engine){
                    var old=question(id);if(!s(old,"revision").equals(string(data,"revision",64,false)))throw conflict("Question changed");
                    if(engine.catalog().stream().anyMatch(q->!s(q,"id").equals(id)&&Engine.norm(s(q,"question")).equals(Engine.norm(next))))throw conflict("Question already exists");
                    engine.editQuestion(id,s(old,"question"),next);return ok(question(id));
                }}
            }
            case "/v1/question/enable" -> {
                keys(data,"id","revision","enabled");String id=id(data);var engine=runtime.engine();
                synchronized(engine){
                    var old=question(id);if(!s(old,"revision").equals(string(data,"revision",64,false)))throw conflict("Question changed");
                    engine.setQuestionEnabled(id,bool(data,"enabled"));return ok(question(id));
                }
            }
            case "/v1/speech/render" -> {
                keys(data,"id","revision");String id=id(data);
                synchronized(runtime){runtime.requireReady();var engine=runtime.engine();synchronized(engine){
                    var row=question(id);
                    if(!s(row,"revision").equals(string(data,"revision",64,false)))throw conflict("Question changed");
                    if(!engine.queueSpeech(s(row,"question"))){
                        if(!engine.speechHost.available())throw new Problem(503,"synthesis_unavailable","Local speech synthesis unavailable; cached audio remains accessible");
                        throw new Problem(429,"speech_queue_full","Speech queue is full; retry after existing renders finish");
                    }
                    return new Reply(202,speech(id));
                }}
            }
            case "/v1/ants/start" -> {
                keys(data,"speed");double speed=data.containsKey("speed")?decimal(data.get("speed"),"speed",100,4000):900;
                synchronized(runtime){runtime.requireReady();runtime.spatialAnts().start(speed);return ok(ants(runtime.spatialAnts().snapshot()));}
            }
            case "/v1/ants/pause" -> {keys(data);runtime.spatialAnts().pause();return ok(ants(runtime.spatialAnts().snapshot()));}
            case "/v1/ants/resize" -> {
                keys(data,"count");if(!data.containsKey("count"))throw bad("Expected count");
                runtime.spatialAnts().resize(integer(data,"count",11,1,AntColony.MAX_COUNT));return ok(ants(runtime.spatialAnts().snapshot()));
            }
            case "/v1/ants/remodel" -> {
                keys(data);synchronized(runtime){runtime.requireReady();String id=runtime.spatialAnts().requestActivity();
                    if(id.isBlank())throw conflict("No available ant sample or worker capacity");return accepted(id,"ant-remodel");}
            }
            case "/v1/ants/speed" -> {
                keys(data,"speed");runtime.spatialAnts().speed(decimal(data.get("speed"),"speed",100,4000));return ok(ants(runtime.spatialAnts().snapshot()));
            }
            case "/v1/graph/forces" -> {
                keys(data,"enabled","repel","hubs","springs","spacing","damping","padding","wrap");
                var spatial=runtime.spatialAnts();if(!bool(data,"enabled"))spatial.pauseForces();
                else synchronized(runtime){
                    runtime.requireReady();
                    spatial.startForces(new GraphForces.Settings(decimal(data.getOrDefault("repel",1),"repel",0,4),decimal(data.getOrDefault("hubs",1),"hubs",0,12),
                        decimal(data.getOrDefault("springs",1),"springs",0,4),decimal(data.getOrDefault("spacing",500),"spacing",250,1400),
                        decimal(data.getOrDefault("damping",.85),"damping",.2,.98),decimal(data.getOrDefault("padding",2),"padding",.25,8),
                        !data.containsKey("wrap")||bool(data,"wrap")),Set.of());
                }
                return ok(ants(spatial.snapshot()));
            }
            case "/v1/graph/reset" -> {
                keys(data,"epoch","generation");requireEpoch(data);
                if(!(data.get("generation") instanceof Number n)||n.doubleValue()!=n.longValue()||n.longValue()<0)throw bad("Invalid generation");
                var spatial=runtime.spatialAnts();synchronized(spatial){
                    spatial.refreshGraph();if(spatial.snapshot().generation()!=n.longValue()||spatial.busy())throw conflict("Graph changed or remodeling active");
                    spatial.resetLayout(n.longValue());return ok(graphVersion(spatial.snapshot()));
                }
            }
            case "/v1/graph/arrange" -> {
                keys(data,"epoch","generation","positions");requireEpoch(data);
                if(!(data.get("generation") instanceof Number n)||n.doubleValue()!=n.longValue()||n.longValue()<0)throw bad("Invalid generation");
                long generation=n.longValue();var positions=map(data.get("positions"));if(positions.isEmpty()||positions.size()>100)throw bad("Expected 1–100 positions");
                var points=new LinkedHashMap<String,DocumentGraph.Point>();
                for(var entry:positions.entrySet()){
                    String path=path(entry.getKey());var point=map(entry.getValue());keys(point,"x","y");
                    points.put(path,new DocumentGraph.Point(decimal(point.get("x"),"x",-1e8,1e8),decimal(point.get("y"),"y",-1e8,1e8)));
                }
                var service=runtime.spatialAnts();synchronized(service){
                    service.refreshGraph();if(service.snapshot().generation()!=generation)throw conflict("Graph generation changed");
                    service.arrange(generation,points);return ok(graphVersion(service.snapshot()));
                }
            }
            default -> throw missing();
        }
    }
}
