package chatterbox;

import java.io.IOException;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Predicate;
import static chatterbox.Json.*;

/** Read-only evidence of consequences, not a reward ledger or optimization target.
    Derived from existing authoritative local mutation journals. Missing observations
    are unknown, not negative evidence of intelligence. No model-authored score. */
final class EvolutionFeedback {
    static final int MAX_FILES=4096,MAX_FILE=2*1024*1024,MAX_BYTES=32*1024*1024,MAX_FINDINGS=128;
    private final Vault vault;
    EvolutionFeedback(Vault vault){this.vault=vault;}
    record Journal(String id,long order,String action,String state,String agent,String activity,String genome,
                   Map<String,Object> meta,Map<String,String> before,Map<String,String> after){}
    record Scan(List<Journal> journals,boolean incomplete){}
    record Finding(Journal origin,String path,String text,String revision){}
    record Consequence(Journal journal,String dimension,EvidencePassage passage){}
    private Scan scan()throws IOException{
        vault.mutations.requireHealthy();Path dir=vault.meta.resolve("ant-remodel");
        if(Files.isSymbolicLink(dir))throw new IOException("Linked journal inventory excluded");
        if(!Files.isDirectory(dir,LinkOption.NOFOLLOW_LINKS))return new Scan(List.of(),false);
        var found=new ArrayList<Journal>();int files=0,remaining=MAX_BYTES;boolean incomplete=false;
        try(var stream=Files.newDirectoryStream(dir,"*.json")){
            for(Path p:stream){
                if(++files>MAX_FILES||remaining<=0){incomplete=true;break;}
                if(!Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS)){incomplete=true;continue;}
                long size=Files.size(p);if(size>MAX_FILE||size>remaining){incomplete=true;continue;}
                byte[] bytes;try(var in=Files.newInputStream(p,LinkOption.NOFOLLOW_LINKS)){bytes=in.readNBytes((int)size+1);}
                remaining-=bytes.length;if(bytes.length!=size){incomplete=true;continue;}
                try{
                    var row=map(parse(StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString()));
                    String id=s(row,"id");
                    if(!p.getFileName().toString().equals(id+".json")||n(row,"version",0)!=2||!(row.get("replica_order") instanceof Number order)){incomplete=true;continue;}
                    var meta=map(row.get("metadata"));
                    if(meta.containsKey("replica_operation"))continue; // No remote origin inference.
                    found.add(new Journal(id,order.longValue(),s(meta,"action"),s(row,"state"),s(meta,"agent"),s(meta,"activity"),s(meta,"genome"),
                        meta,MutationService.texts(row.get("before")),MutationService.texts(row.get("after"))));
                }catch(IllegalArgumentException|java.nio.charset.CharacterCodingException invalid){incomplete=true;}
            }
        }
        found.sort(Comparator.comparingLong(Journal::order).thenComparing(Journal::id));
        return new Scan(List.copyOf(found),incomplete);
    }
    private static boolean finding(Journal j){return Set.of("activity-publication","challenge-review","precipitation").contains(j.action());}
    private static boolean matches(Finding f,EvidencePassage e){return !e.code()&&e.path().equals(f.path())&&e.matches(f.text());}
    private static List<EvidencePassage> citations(Journal j){
        var result=new ArrayList<EvidencePassage>();
        switch(j.action()){
            case "challenge-review" -> {
                var review=map(j.meta().get("challenge_v1"));result.add(EvidencePassage.fromJson(review.get("claim")));
                for(Object raw:list(review.get("evidence")))result.add(EvidencePassage.fromJson(map(raw).get("passage")));
            }
            case "precipitation" -> {
                for(Object raw:list(map(j.meta().get("precipitation_v1")).get("claims")))
                    for(Object c:list(map(raw).get("citations")))result.add(EvidencePassage.fromJson(map(c).get("passage")));
            }
            case "precipitation-absorption" -> {
                var a=map(j.meta().get("absorption_v1"));result.add(EvidencePassage.fromJson(a.get("fragment")));result.add(EvidencePassage.fromJson(a.get("synthesis")));
            }
            case "activity-publication" -> {
                if(j.meta().get("citations_v1") instanceof List<?> rows)
                    for(Object raw:rows)result.add(EvidencePassage.fromJson(raw));
            }
            default -> {}
        }
        return result;
    }
    private static boolean visible(Journal j,Predicate<String> scope){
        if(!j.before().keySet().stream().allMatch(scope)||!j.after().keySet().stream().allMatch(scope))return false;
        return citations(j).stream().allMatch(e->!e.code()&&scope.test(e.path()));
    }
    private static String dimension(Journal j,Finding f,EvidencePassage e){
        return switch(j.action()){
            case "challenge-review" -> {
                var review=map(j.meta().get("challenge_v1"));
                if(!e.equals(EvidencePassage.fromJson(review.get("claim"))))yield "review_citation";
                yield switch(s(review,"verdict")){
                    case "supported" -> "corroboration_assessment";
                    case "contradicted" -> "contradiction_assessment";
                    default -> "uncertain_review";
                };
            }
            case "precipitation","precipitation-absorption" -> "consolidation";
            case "activity-publication" -> "follow_up";
            default -> "citation";
        };
    }
    private static boolean independent(Journal later,Finding f,Map<String,Object> experiment){
        // Same identity, same genome, originating queen, or same activity is not independent evidence.
        return !later.agent().isBlank()&&!later.activity().isBlank()&&!later.agent().equals(f.origin().agent())&&
            !later.agent().equals(s(experiment,"queen"))&&!later.activity().equals(f.origin().activity())&&
            !later.genome().isBlank()&&!later.genome().equals(f.origin().genome())&&!later.genome().equals(s(experiment,"queen_genome"));
    }
    /** Atomic activity/request snapshots only: never lock another activity while holding a queen's lock. */
    private static Map<String,Object> boundedRow(Path path,int max)throws IOException{
        if(!Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS)||Files.size(path)>max)throw new IOException("Observation record unavailable or oversized");
        try(var in=Files.newInputStream(path,LinkOption.NOFOLLOW_LINKS)){
            byte[] bytes=in.readNBytes(max+1);if(bytes.length>max)throw new IOException("Observation record oversized");
            return map(parse(StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString()));
        }catch(IllegalArgumentException invalid){throw new IOException("Malformed observation record",invalid);}
    }
    private Path activityDirectory()throws IOException{
        Path root=vault.meta.resolve("agent-work"),dir=root.resolve("activities");
        if(Files.isSymbolicLink(root)||Files.isSymbolicLink(dir))throw new IOException("Linked activity inventory excluded");
        return dir;
    }
    private Map<String,Object> activityRecord(String id)throws IOException{
        if(!UUID.fromString(id).toString().equals(id))throw new IOException("Invalid observed activity identity");
        Path dir=activityDirectory().resolve(id);
        if(Files.isSymbolicLink(dir))throw new IOException("Linked activity excluded");
        var row=boundedRow(dir.resolve("state.json"),MAX_FILE);
        if(n(row,"version",0)!=1||!s(row,"id").equals(id))throw new IOException("Activity observation identity mismatch");
        return row;
    }
    private static boolean exactOwner(Map<String,Object> row,Map<String,Object> experiment){
        return s(row,"agent").equals(s(experiment,"offspring"))&&s(row,"genome").equals(s(experiment,"genome"));
    }
    private static boolean independentActivity(Map<String,Object> row,Map<String,Object> experiment){
        return !s(row,"agent").isBlank()&&!s(row,"genome").isBlank()&&!s(row,"agent").equals(s(experiment,"offspring"))&&
            !s(row,"agent").equals(s(experiment,"queen"))&&!s(row,"genome").equals(s(experiment,"genome"))&&!s(row,"genome").equals(s(experiment,"queen_genome"));
    }
    Map<String,Object> activityObservations(Map<String,Object> experiment,Predicate<String> scope,boolean wholeVault)throws IOException{
        // Scope-limited viewers must not receive whole-activity accounting or metadata.
        if(!wholeVault)return obj("status","restricted","notice","Whole-activity accounting requires unrestricted vault scope.");
        var ids=new HashSet<String>();var revisions=new HashMap<String,List<int[]>>();var basis=new HashSet<String>();
        for(Object raw:list(experiment.get("evidence"))){var e=EvidencePassage.fromJson(raw);basis.add(e.path()+"\n"+e.revision());}
        boolean incomplete=false;int scanned=0,records=0,passages=0;long budget=MAX_BYTES;
        Path dir=activityDirectory();
        if(Files.isDirectory(dir,LinkOption.NOFOLLOW_LINKS))try(var stream=Files.newDirectoryStream(dir)){
            for(Path entry:stream){
                if(++scanned>1024||budget<=0){incomplete=true;break;}
                if(!Files.isDirectory(entry,LinkOption.NOFOLLOW_LINKS))continue;
                Path file=entry.resolve("state.json");
                if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)){incomplete=true;continue;}
                long size=Files.size(file);if(size>MAX_FILE||size>budget){incomplete=true;continue;}budget-=size;
                try{
                    var state=activityRecord(entry.getFileName().toString());
                    if(!exactOwner(state,experiment)||!s(state,"code_root").isBlank())continue;
                    // All committed read/search observations must be within viewer scope.
                    var acquired=new LinkedHashMap<String,EvidencePassage>();boolean visible=true;
                    for(Object raw:map(state.get("receipts")).values()){
                        var receipt=map(raw);var result=map(receipt.get("result"));String op=s(map(receipt.get("command")),"op");
                        if(!s(result,"status").equals("ok")||!Set.of("read","reread","search").contains(op))continue;
                        if(!(result.get("acquired") instanceof List<?> rows))continue;
                        for(Object item:rows){
                            var locator=map(item);String evidenceId=s(locator,"id");
                            if(!evidenceId.matches("[0-9a-f]{64}")||!list(state.get("evidence")).contains(evidenceId)){visible=false;break;}
                            Path evidenceDir=entry.resolve("evidence");if(Files.isSymbolicLink(evidenceDir)){visible=false;break;}
                            Path evidenceFile=evidenceDir.resolve(evidenceId+".json");
                            long evidenceBytes=Files.size(evidenceFile);
                            if(evidenceBytes>MAX_FILE||evidenceBytes>budget||passages>=5000){incomplete=true;visible=false;break;}
                            budget-=evidenceBytes;passages++;
                            var e=EvidencePassage.fromJson(boundedRow(evidenceFile,MAX_FILE));
                            if(!Vault.hash(stringify(e.json())).equals(evidenceId)||e.code()||!scope.test(e.path())){visible=false;break;}
                            acquired.put(evidenceId,e);
                        }
                        if(!visible)break;
                    }
                    if(!visible){incomplete=true;continue;}
                    ids.add(s(state,"id"));records++;
                    for(var e:acquired.values())revisions.computeIfAbsent(e.path()+"\n"+e.revision(),k->new ArrayList<>()).add(new int[]{e.start(),e.end()});
                }catch(IOException|IllegalArgumentException invalid){incomplete=true;}
            }
        }
        long covered=0;int outside=0;var distinctPaths=new HashSet<String>();
        for(var entry:revisions.entrySet()){
            if(!basis.contains(entry.getKey()))outside++;
            distinctPaths.add(entry.getKey().substring(0,entry.getKey().lastIndexOf('\n')));
            int end=0;for(int[] range:entry.getValue().stream().sorted(Comparator.comparingInt(x->x[0])).toList()){
                covered+=Math.max(0,range[1]-Math.max(end,range[0]));end=Math.max(end,range[1]);
            }
        }
        Path requests=vault.meta.resolve("inference-requests");if(Files.isSymbolicLink(requests))throw new IOException("Linked inference history excluded");
        int settled=0,unknown=0,pending=0,notSent=0,requestFiles=0;double known=0;long remaining=MAX_BYTES;boolean costIncomplete=incomplete;
        if(Files.isDirectory(requests,LinkOption.NOFOLLOW_LINKS))try(var stream=Files.newDirectoryStream(requests,"*.json")){
            for(Path path:stream){
                if(++requestFiles>MAX_FILES||remaining<=0){costIncomplete=true;break;}
                if(!Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS)){costIncomplete=true;continue;}
                long size=Files.size(path);if(size>MAX_FILE||size>remaining){costIncomplete=true;continue;}remaining-=size;
                try{
                    var row=boundedRow(path,MAX_FILE);String id=s(row,"id");
                    if(n(row,"version",0)!=1||!path.getFileName().toString().equals(UUID.fromString(id).toString()+".json")){costIncomplete=true;continue;}
                    if(!exactOwner(row,experiment))continue;
                    if(!ids.contains(s(row,"activity"))){costIncomplete=true;continue;}
                    String state=s(row,"state");Object value=row.get("reported_cost_usd");
                    if(Set.of("settled","not_sent").contains(state)){
                        if(!(value instanceof Number n)||!Double.isFinite(n.doubleValue())||n.doubleValue()<0||state.equals("not_sent")&&n.doubleValue()!=0){costIncomplete=true;continue;}
                        if(state.equals("settled")){settled++;known+=n.doubleValue();}else notSent++;
                    }else if(state.equals("unknown"))unknown++;
                    else if(Set.of("prepared","pending").contains(state))pending++;
                    else costIncomplete=true;
                }catch(IOException|IllegalArgumentException invalid){costIncomplete=true;}
            }
        }
        return obj("status","observed","activity_count",records,"distinct_paths",distinctPaths.size(),"distinct_source_revisions",revisions.size(),
            "union_utf16_coverage",covered,"revisions_outside_experiment_basis",outside,"coverage_incomplete",incomplete,
            "accounting",obj("settled",settled,"not_sent",notSent,"unknown",unknown,"pending",pending,
                "observed_reported_usd",settled==0?null:known,"scan_incomplete",costIncomplete),
            "notice","Exact observed ranges, not comprehension. Revisions outside initial basis are not verified novelty; missing cost is not zero.");
    }
    List<Object> inquiryObservations(Map<String,Object> experiment,Predicate<String> scope,InquiryLeads leads)throws IOException{
        var result=arr();
        for(var row:leads.followups(s(experiment,"offspring"),scope)){
            if(result.size()>=12)break;
            try{
                var origin=activityRecord(s(row,"origin_activity"));var later=activityRecord(s(row,"activity"));
                if(!exactOwner(origin,experiment)||!independentActivity(later,experiment))continue;
                var safe=copy(row);safe.put("agent",s(later,"agent"));safe.put("genome",s(later,"genome"));
                result.add(safe);
            }catch(IOException|IllegalArgumentException unavailable){/* unresolved identity is not independent evidence */}
        }
        return result;
    }
    record Page(List<Object> findings,List<EvidencePassage> evidence,int nextOffset,int total,boolean incomplete){}
    Page inspect(Map<String,Object> experiment,Predicate<String> scope,int offset,int limit)throws IOException{
        synchronized(vault){
            var scan=scan();var origins=new ArrayList<Finding>();boolean incomplete=scan.incomplete();
            for(Journal j:scan.journals()){
                if(!finding(j)||!j.agent().equals(s(experiment,"offspring"))||!j.genome().equals(s(experiment,"genome")))continue;
                try{if(!visible(j,scope))continue;}catch(IllegalArgumentException malformed){incomplete=true;continue;}
                for(var e:j.after().entrySet())if(e.getValue()!=null&&j.before().containsKey(e.getKey())&&j.before().get(e.getKey())==null){
                    if(origins.size()>=MAX_FINDINGS){incomplete=true;break;}
                    origins.add(new Finding(j,e.getKey(),e.getValue(),Vault.hash(e.getValue())));
                }
            }
            int start=Math.min(offset,origins.size()),end=Math.min(origins.size(),start+limit);
            var output=arr();var evidence=new LinkedHashSet<EvidencePassage>();
            for(Finding f:origins.subList(start,end)){
                var observed=arr();var excluded=new HashSet<String>();var dedup=new HashSet<String>();
                boolean truncated=false;
                for(Journal j:scan.journals()){
                    if(j.order()<=f.origin().order()||!j.state().equals("applied"))continue;
                    try{
                        if(j.action().equals("challenge-correction")){
                            // The correction links to an exact review journal, not an agent assertion.
                            var review=scan.journals().stream().filter(x->x.id().equals(s(j.meta(),"proposal"))&&x.action().equals("challenge-review")).findFirst().orElse(null);
                            if(review==null||!review.state().equals("applied")||review.order()<=f.origin().order()||
                               !visible(review,scope)||!visible(j,scope))continue;
                            var claim=EvidencePassage.fromJson(map(review.meta().get("challenge_v1")).get("claim"));
                            if(!matches(f,claim))continue;
                            if(observed.size()>=12){truncated=true;continue;}
                            if(dedup.add(j.id()+":correction")){
                                observed.add(obj("dimension","human_approved_correction","journal",j.id(),"review",review.id(),"independence","human approval; reviewer identity separately recorded"));
                                evidence.add(claim);
                            }
                            continue;
                        }
                        if(!visible(j,scope))continue;
                        for(var e:citations(j)){
                            if(!matches(f,e))continue;
                            if(!independent(j,f,experiment)){excluded.add(j.id());continue;}
                            String dimension=dimension(j,f,e);
                            if(!dedup.add(j.id()+":"+dimension))continue;
                            if(observed.size()>=12){truncated=true;continue;}
                            observed.add(obj("dimension",dimension,"journal",j.id(),"agent",j.agent(),"genome",j.genome(),"activity",j.activity(),
                                "source_revision",e.revision(),"start",e.start(),"end",e.end(),"notice","Recorded relation, not verified truth or causal attribution."));
                            evidence.add(e);
                        }
                    }catch(IllegalArgumentException malformed){incomplete=true;}
                }
                String current="missing_or_unavailable";
                try{current=Vault.hash(vault.read(f.path())).equals(f.revision())?"exact_revision_present":"changed";}catch(NoSuchFileException ignored){}
                output.add(obj("origin_journal",f.origin().id(),"path",f.path(),"revision",f.revision(),"journal_state",f.origin().state(),
                    "current_document",current,"origin_activity",f.origin().activity(),"observed_consequences",observed,
                    "nonindependent_events_excluded",excluded.size(),"consequences_truncated",truncated,
                    "uncertainty","No observed consequence is not evidence of failure; other lineages and unrecorded human use are unknown."));
            }
            return new Page(output,List.copyOf(evidence),end,origins.size(),incomplete);
        }
    }
}
