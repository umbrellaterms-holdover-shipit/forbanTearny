package chatterbox;

import java.io.IOException;
import java.nio.file.*;
import java.time.Clock;
import java.time.Instant;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static chatterbox.Json.*;

/** Bounded experimental lineage, not a scheduler or a source of execution authority.
    One vault writer; prepare before creating either immutable file. */
final class QueenExperiments {
    static final int MAX_EXPERIMENTS=32,MAX_PER_ACTIVITY=2,MAX_BYTES=2*1024*1024;
    static final long MIN_INTERVAL=60_000;
    static final class Refused extends IOException{Refused(String reason){super(reason);}}
    interface Offspring{void create(String id,String name,String genome,String created,String experiment)throws IOException;}
    interface Fault{void after(String boundary)throws IOException;}
    private final Vault vault;
    private final AgentGenomes genomes;
    private final Clock clock;
    private final Path file;
    QueenExperiments(Vault vault,AgentGenomes genomes,Clock clock){
        this.vault=vault;this.genomes=genomes;this.clock=clock;file=vault.meta.resolve("agent-work").resolve("queen-experiments-v1.json");
    }
    private Map<String,Object> load()throws IOException{
        for(Path p=file;!p.equals(vault.root);p=p.getParent())if(Files.isSymbolicLink(p))throw new IOException("Linked queen experiment storage excluded");
        if(!Files.exists(file,LinkOption.NOFOLLOW_LINKS))return obj("version",1,"experiments",obj());
        if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)||Files.size(file)>MAX_BYTES)throw new IOException("Experiment storage unavailable or oversized");
        try(var stream=Files.newInputStream(file,LinkOption.NOFOLLOW_LINKS)){
            byte[] bytes=stream.readNBytes(MAX_BYTES+1);if(bytes.length>MAX_BYTES)throw new IOException("Experiment storage oversized");
            var data=map(parse(StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString()));
            if(n(data,"version",0)!=1||!(data.get("experiments") instanceof Map<?,?>)||rows(data).size()>MAX_EXPERIMENTS)throw new IOException("Invalid experiment storage");
            return data;
        }catch(IllegalArgumentException ex){throw new IOException("Malformed experiment storage",ex);}
    }
    private static Map<String,Object> rows(Map<String,Object> data){return map(data.get("experiments"));}
    private void save(Map<String,Object> data)throws IOException{
        if(stringify(data).getBytes(StandardCharsets.UTF_8).length>MAX_BYTES)throw new IOException("Experiment history limit reached");
        write(file,data);
    }
    private static long time(Map<String,Object> row){return row.get("created_ms") instanceof Number n?n.longValue():0;}
    private static String childId(String activity,String action){
        return UUID.nameUUIDFromBytes(("queen-offspring-v1:"+activity+":"+action).getBytes(StandardCharsets.UTF_8)).toString();
    }
    private static Map<String,Object> receipt(Map<String,Object> row){
        return obj("status","ok","experiment",s(row,"id"),"genome",s(row,"genome"),"offspring",s(row,"offspring"),"execution","not_admitted");
    }
    Map<String,Object> breed(String agent,String activity,String action,int allowance,String pinnedGenome,
                             Map<String,Object> body,String hypothesis,List<EvidencePassage> evidence,
                             java.util.function.Predicate<String> scope,Offspring offspring,Fault fault)throws IOException{
        synchronized(vault){
            var data=load();var rows=rows(data);String key=activity+":"+action;
            String digest=Vault.hash(stringify(obj("body",body,"hypothesis",hypothesis,"evidence",evidence.stream().map(EvidencePassage::json).toList())));
            Map<String,Object> row;
            if(rows.containsKey(key)){
                row=map(rows.get(key));
                if(!s(row,"digest").equals(digest)||!s(row,"queen").equals(agent)||!s(row,"queen_genome").equals(pinnedGenome))throw new IOException("Experiment identity reused");
                if(Set.of("created","rolled_back").contains(s(row,"state")))return receipt(row);
                if(!s(row,"state").equals("prepared"))throw new IOException("Unknown experiment state");
            }else{
                if(allowance<1||allowance>MAX_PER_ACTIVITY)throw new Refused("Queen experimentation not authorized");
                if(hypothesis.isBlank()||hypothesis.length()>1200||evidence.isEmpty()||evidence.size()>4)throw new Refused("Hypothesis requires bounded evidence");
                for(var e:evidence){
                    if(e.code()||!scope.test(e.path())||e.text().isBlank()||e.text().length()>2000)throw new Refused("Use bounded in-scope vault evidence");
                    try{if(!e.matches(vault.read(e.path())))throw new Refused("Experiment evidence changed; reread");}
                    catch(NoSuchFileException missing){throw new Refused("Experiment source unavailable");}
                }
                AgentGenomes.Genome variant;
                try{variant=AgentGenomes.decode(body);}
                catch(IOException invalid){throw new Refused(invalid.getMessage());}
                if(variant.parent().isBlank())throw new Refused("Variant requires explicit existing parent genome");
                try{genomes.enabled(variant.parent());}catch(IOException unavailable){throw new Refused("Parent genome unavailable or inactive");}
                if(genomes.exists(variant.id()))throw new Refused("Identical genome already exists; no duplicate experiment");
                int used=0;long now=clock.millis();
                for(Object raw:rows.values()){
                    var prior=map(raw);
                    if(s(prior,"activity").equals(activity))used++;
                    if(s(prior,"genome").equals(variant.id()))throw new Refused("Variant already reserved by another experiment");
                    if(s(prior,"queen").equals(agent)&&(now<time(prior)||now-time(prior)<MIN_INTERVAL))throw new Refused("Queen experiment rate limit");
                }
                if(used>=allowance||rows.size()>=MAX_EXPERIMENTS)throw new Refused("Experimental population or activity limit reached");
                String experiment=childId(activity,action);
                row=obj("id",experiment,"queen",agent,"queen_genome",pinnedGenome,"activity",activity,"action",action,
                    "digest",digest,"genome",variant.id(),"parent",variant.parent(),"body",variant.body(),"offspring",experiment,
                    "hypothesis",hypothesis,"evidence",evidence.stream().map(EvidencePassage::json).toList(),
                    "created_ms",now,"created",Instant.ofEpochMilli(now).toString(),"state","prepared");
                rows.put(key,row);save(data);fault.after("queen_prepared");
            }
            var genome=genomes.register(map(row.get("body")));
            if(!genome.id().equals(s(row,"genome")))throw new IOException("Prepared genome identity mismatch");
            genomes.enabled(genome.id());fault.after("queen_genome_created");
            offspring.create(s(row,"offspring"),genome.name(),genome.id(),s(row,"created"),s(row,"id"));
            fault.after("queen_offspring_created");
            row.put("state","created");save(data);fault.after("queen_committed");
            return receipt(row);
        }
    }
    /** Only a committed experimental identity is eligible for separate host admission.
        Prepared or rolled back identities cannot be used for new activities. */
    void requireCommittedOffspring(String agent,String experiment,String genome)throws IOException{
        synchronized(vault){
            for(Object raw:rows(load()).values()){
                var row=map(raw);
                if(s(row,"id").equals(experiment)&&s(row,"offspring").equals(agent)&&s(row,"genome").equals(genome)){
                    if(!s(row,"state").equals("created"))throw new IOException("Experimental offspring is not available for new work");
                    return;
                }
            }
            throw new IOException("Experimental offspring has no creation receipt");
        }
    }
    record History(List<Map<String,Object>> records,List<EvidencePassage> evidence,int nextOffset,int total){}
    History history(java.util.function.Predicate<String> scope,int offset,int limit,boolean includeEvidence)throws IOException{
        synchronized(vault){
            var visible=new ArrayList<Map<String,Object>>();
            for(Object raw:rows(load()).values()){
                var row=map(raw);
                var evidence=list(row.get("evidence")).stream().map(EvidencePassage::fromJson).toList();
                if(evidence.isEmpty()||evidence.stream().anyMatch(e->e.code()||!scope.test(e.path())))continue;
                visible.add(row);
            }
            int start=Math.min(offset,visible.size()),end=Math.min(visible.size(),start+limit);
            var records=new ArrayList<Map<String,Object>>();var passages=new LinkedHashSet<EvidencePassage>();
            for(var row:visible.subList(start,end)){
                var record=obj("experiment",s(row,"id"),"queen",s(row,"queen"),"queen_genome",s(row,"queen_genome"),
                    "parent",s(row,"parent"),"genome",s(row,"genome"),"offspring",s(row,"offspring"),"state",s(row,"state"),
                    "created",s(row,"created"),"hypothesis",s(row,"hypothesis"),"variant",copy(map(row.get("body"))),
                    "notice","Experiment creation and hypothesis are not evidence of intellectual success or execution.");
                records.add(record);
                if(includeEvidence)for(Object e:list(row.get("evidence")))passages.add(EvidencePassage.fromJson(e));
            }
            return new History(List.copyOf(records),List.copyOf(passages),end,visible.size());
        }
    }
    /** Trusted host rollback only, preserving lineage and receipts. No existing activity is rewritten. */
    void rollback(String experiment)throws IOException{
        synchronized(vault){
            var data=load();
            for(Object raw:rows(data).values()){
                var row=map(raw);if(!s(row,"id").equals(experiment))continue;
                if(s(row,"state").equals("rolled_back"))return;
                if(!s(row,"state").equals("created"))throw new IOException("Recover prepared experiment first");
                genomes.setStatus(s(row,"genome"),"disabled");
                row.put("state","rolled_back");save(data);return;
            }
            throw new IOException("Unknown experiment");
        }
    }
    List<Object> inspect()throws IOException{
        synchronized(vault){return List.copyOf(rows(load()).values().stream().map(x->(Object)copy(map(x))).toList());}
    }
}
