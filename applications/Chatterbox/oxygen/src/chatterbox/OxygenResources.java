package chatterbox;

import java.io.*;
import java.nio.*;
import java.nio.charset.*;
import java.nio.file.*;
import java.util.*;
import static chatterbox.Json.*;
import static chatterbox.ApiRequests.*;

/** Trusted local resource facade shared by in-process callers and authenticated HTTP.
 * One instance per runtime so receipts, events and visual frame identity are shared.
 * This is not an authentication boundary: external callers must use a protected adapter.
 */
final class OxygenResources {
    static final int MAX_BODY=2*1024*1024;
    private final OxygenRuntime runtime;
    private final String instance=UUID.randomUUID().toString();
    private final ApiRequests requests;
    private final ApiResources resources;
    OxygenResources(OxygenRuntime runtime)throws IOException{
        this.runtime=runtime;
        requests=new ApiRequests(runtime.vault(),runtime.events());
        requests.recoverEvents();
        resources=new ApiResources(runtime);
    }
    String instance(){return instance;}
    static Problem bad(String message){return new Problem(400,"invalid_request",message);}
    static Problem missing(){return new Problem(404,"not_found","Resource not found");}
    static Reply ok(Map<String,Object> data){return new Reply(200,data);}
    static String string(Map<String,Object> data,String key,int max,boolean allowEmpty)throws Problem{
        Object value=data.get(key);
        if(!(value instanceof String text)||text.length()>max||!allowEmpty&&text.isBlank())throw bad("Invalid "+key);
        // Disallow unpaired surrogate code units before UTF-8 persistence.
        for(int i=0;i<text.length();i++){
            char c=text.charAt(i);
            if(Character.isHighSurrogate(c)){if(++i>=text.length()||!Character.isLowSurrogate(text.charAt(i)))throw bad("Invalid Unicode in "+key);}
            else if(Character.isLowSurrogate(c))throw bad("Invalid Unicode in "+key);
        }
        return text;
    }
    static int integer(Map<String,Object> data,String key,int fallback,int min,int max)throws Problem{
        if(!data.containsKey(key))return fallback;
        Object value=data.get(key);
        if(!(value instanceof Number num)||!Double.isFinite(num.doubleValue())||num.doubleValue()!=num.intValue()||num.intValue()<min||num.intValue()>max)
            throw bad("Invalid "+key);
        return num.intValue();
    }
    static void keys(Map<String,Object> row,String... keys)throws Problem{
        if(!Set.of(keys).containsAll(row.keySet()))throw bad("Unknown request field");
    }
    static String uuid(String raw)throws Problem{
        try{if(!UUID.fromString(raw).toString().equals(raw))throw new IllegalArgumentException();return raw;}
        catch(RuntimeException ex){throw bad("Invalid resource ID");}
    }
    static int numberParam(Map<String,Object> row,String key,int fallback,int min,int max)throws Problem{
        if(!row.containsKey(key))return fallback;
        try{int n=Integer.parseInt(s(row,key));if(n<min||n>max)throw new NumberFormatException();return n;}
        catch(NumberFormatException ex){throw bad("Invalid "+key);}
    }
    static void validateRoute(String route)throws Problem{
        if(route==null||route.length()>256||route.contains("%")||route.contains("..")||route.contains("//"))throw bad("Invalid route");
    }
    private void validateStream(String expected)throws IOException{
        // Access even with no explicit pin to enforce the runtime lifecycle.
        String actual=s(runtime.events().cursor(),"stream");
        if(expected!=null&&!expected.equals(actual))throw new Problem(409,"vault_identity_changed","Client vault identity no longer matches");
    }
    private static Map<String,Object> queryValues(Map<String,?> query)throws Problem{
        var values=obj();long length=0;
        for(var entry:query.entrySet()){
            String key=entry.getKey();Object raw=entry.getValue();
            if(key==null||!(raw instanceof String||raw instanceof Number||raw instanceof Boolean))throw bad("Invalid query parameter");
            String value=String.valueOf(raw);length+=(long)key.length()+value.length()+2;
            if(length>8194)throw bad("Query too long");
            values.put(key,value);
        }
        return values;
    }
    static String decodeBody(byte[] raw)throws Problem{
        if(raw.length>MAX_BODY)throw new Problem(413,"request_too_large","Maximum JSON body is 2 MiB");
        try{return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(raw)).toString();}
        catch(CharacterCodingException ex){throw bad("Expected UTF-8 JSON");}
    }
    private static Map<String,Object> parseBody(String raw)throws Problem{
        if(raw==null)throw bad("Expected JSON object");
        if(raw.length()>MAX_BODY)throw new Problem(413,"request_too_large","Maximum JSON body is 2 MiB");
        try{
            var bytes=StandardCharsets.UTF_8.newEncoder().encode(CharBuffer.wrap(raw));
            if(bytes.remaining()>MAX_BODY)throw new Problem(413,"request_too_large","Maximum JSON body is 2 MiB");
        }catch(CharacterCodingException ex){throw bad("Expected UTF-8 JSON");}
        boolean quoted=false,escaped=false;int depth=0;
        for(int i=0;i<raw.length();i++){
            char c=raw.charAt(i);
            if(quoted){if(escaped)escaped=false;else if(c=='\\')escaped=true;else if(c=='"')quoted=false;}
            else if(c=='"')quoted=true;
            else if(c=='{'||c=='['){if(++depth>24)throw bad("JSON nesting limit");}
            else if(c=='}'||c==']'){if(--depth<0)throw bad("Expected JSON object");}
        }
        try{return map(parse(raw));}catch(IllegalArgumentException ex){throw bad("Expected JSON object");}
    }
    Reply dispatch(String method,String route,Map<String,?> query,String raw,String key,String expected){
        try{
            validateRoute(route);validateStream(expected);
            if((route.equals("/v1/chat/correction/preview")||route.equals("/v1/chat/correction/approve"))&&expected==null)
                throw new Problem(409,"vault_identity_required","Correction review requires the selected vault stream");
            if("GET".equals(method))return get(route,queryValues(query));
            if("POST".equals(method)||"PUT".equals(method)){
                if(!query.isEmpty())throw bad("Write requests do not accept query parameters");
                var data=parseBody(raw);
                if(key==null)throw bad("Write requires one Idempotency-Key header");
                // Preview has no mutation or durable write receipt: each call checks current evidence again.
                if(method.equals("POST")&&route.equals("/v1/sync/conflict/preview")){
                    uuid(key);keys(data,"peer","id","choices");
                    if(!(data.get("choices") instanceof List<?> entries)||entries.size()>ReplicaConflictStore.MAX_PATHS)throw bad("Invalid resolution choices");
                    return ok(runtime.replicationResolutionPreview(uuid(string(data,"peer",36,false)),syncHash(data,"id"),list(data.get("choices"))));
                }
                return requests.execute(key,Vault.hash(method+"\n"+route+"\n"+raw),route,()->writeRoute(method,route,data,key));
            }
            throw new Problem(405,"method_not_allowed","Use a documented GET, POST or PUT route");
        }catch(IOException|RuntimeException ex){return failure(ex);}
    }
    static Reply failure(Exception ex){
        if(ex instanceof Problem problem)return problem.reply();
        if(ex instanceof NoSuchFileException)return missing().reply();
        if(ex instanceof IllegalArgumentException)return bad("Invalid request").reply();
        if(ex instanceof IllegalStateException)return error(409,"unavailable","Runtime is not available for this operation");
        if(ex instanceof IOException)return error(503,"operation_failed","Operation could not be completed; inspect local Oxygen diagnostics and resource state");
        return error(500,"internal_error","Internal Oxygen error");
    }
    byte[] audio(Map<String,?> query,String expected)throws IOException{
        validateStream(expected);return resources.audio(queryValues(query));
    }
    private String notePath(Map<String,Object> data)throws IOException{
        String path=string(data,"path",1024,false);
        if(!runtime.navigation().eligible(path))throw bad("Invalid or protected vault path");
        return path;
    }
    static Map<String,Object> page(List<?> items,int offset,int limit){
        int start=Math.min(offset,items.size()),end=(int)Math.min(items.size(),(long)start+limit);
        return obj("items",items.subList(start,end),"next_offset",end<items.size()?end:null,"total",items.size());
    }
    private static String syncHash(Map<String,Object> q,String key)throws Problem{
        String hash=string(q,key,64,false);if(!ReplicaTransaction.hash(hash))throw bad("Invalid "+key);return hash;
    }
    private static String proposalId(Map<String,Object> data)throws Problem{
        String proposal=string(data,"proposal",128,false);
        if(!ReplicaTransaction.journalId(proposal))throw bad("Invalid proposal journal ID");
        return proposal;
    }
    private ChallengeCorrection.Preview correctionPreview(String conversation,String proposal)throws IOException{
        try{return runtime.chat().correctionPreview(conversation,proposal);}
        catch(IOException refusal){throw new Problem(409,"review_unavailable","Review unavailable or stale; open the exact idle review conversation and inspect its evidence");}
    }
    private Reply get(String route,Map<String,Object> q)throws IOException{
        var nav=runtime.navigation();
        switch(route){
            case "/v1/chat/correction/preview" -> {
                keys(q,"conversation","proposal");
                String conversation=uuid(string(q,"conversation",36,false)),proposal=proposalId(q);
                var review=correctionPreview(conversation,proposal);
                return ok(obj("conversation",conversation,"proposal",review.proposal(),"report",review.report(),"digest",review.digest(),
                    "mutation_id",review.mutation(),"status",review.status(),"claim",review.claim().json(),"replacement",review.replacement(),
                    "evidence",review.evidence().stream().map(EvidencePassage::json).toList(),"rationale",review.rationale(),"uncertainty",review.uncertainty(),
                    "approval_required",true));
            }
            case "/v1/events/cursor" -> {keys(q);return ok(runtime.events().cursor());}
            case "/v1/events" -> {
                keys(q,"stream","after","limit");String stream=uuid(string(q,"stream",36,false));long after;
                try{after=Long.parseLong(s(q,"after","0"));if(after<0)throw new NumberFormatException();}
                catch(NumberFormatException ex){throw bad("Invalid event cursor");}
                return ok(runtime.events().page(stream,after,numberParam(q,"limit",100,1,200)));
            }
            case "/v1/activities" -> {
                keys(q,"offset","limit");return ok(page(runtime.scheduler().records(),numberParam(q,"offset",0,0,Integer.MAX_VALUE),numberParam(q,"limit",100,1,200)));
            }
            case "/v1/status" -> {
                keys(q);var data=runtime.status();data.remove("vault");data.put("api_version",1);data.put("server_instance",instance);data.put("scheduler_healthy",runtime.scheduler().status().healthy());
                return ok(data);
            }
            case "/v1/identity" -> {
                keys(q);var result=runtime.identity().json();
                result.put("event_stream",s(runtime.events().cursor(),"stream"));
                result.put("runtime_instance",instance);
                result.put("sync_available",false);
                return ok(result);
            }
            case "/v1/sync/status" -> {
                keys(q,"offset","limit");return ok(runtime.replicationOverview(numberParam(q,"offset",0,0,Integer.MAX_VALUE),numberParam(q,"limit",16,1,64)));
            }
            case "/v1/sync/conflicts" -> {
                keys(q,"peer","offset","limit");return ok(runtime.replicationConflictIndex(uuid(string(q,"peer",36,false)),
                    numberParam(q,"offset",0,0,Integer.MAX_VALUE),numberParam(q,"limit",32,1,100)));
            }
            case "/v1/sync/conflict" -> {
                keys(q,"peer","id","offset","limit");
                return ok(runtime.replicationConflictReview(uuid(string(q,"peer",36,false)),syncHash(q,"id"),
                    numberParam(q,"offset",0,0,Integer.MAX_VALUE),numberParam(q,"limit",16,1,16)));
            }
            case "/v1/sync/conflict/resolution-status" -> {
                keys(q,"peer","id","preview_digest");
                return ok(runtime.replicationResolutionStatus(uuid(string(q,"peer",36,false)),syncHash(q,"id"),syncHash(q,"preview_digest")));
            }
            case "/v1/sync/conflict/passage" -> {
                keys(q,"peer","id","path_id","side","offset","limit");
                return ok(runtime.replicationConflictPassage(uuid(string(q,"peer",36,false)),syncHash(q,"id"),syncHash(q,"path_id"),
                    string(q,"side",8,false),numberParam(q,"offset",0,0,Integer.MAX_VALUE),numberParam(q,"limit",16000,2,16000)));
            }
            case "/v1/vault" -> {
                keys(q);var vault=runtime.vault();vault.refreshIndexIfNeeded();var graph=vault.graphInput();
                return ok(obj("revision",graph.revision(),"notes",graph.texts().size(),"name",vault.root.getFileName()==null?"Vault":vault.root.getFileName().toString()));
            }
            case "/v1/notes" -> {
                keys(q,"offset","limit");int offset=numberParam(q,"offset",0,0,Integer.MAX_VALUE),limit=numberParam(q,"limit",100,1,200);
                return ok(page(nav.paths(),offset,limit));
            }
            case "/v1/note" -> {
                keys(q,"path","heading","offset","limit");String path=notePath(q);
                if(!nav.available(path))throw missing();
                String heading=q.containsKey("heading")?string(q,"heading",300,true):"";
                var read=nav.read(path,heading,numberParam(q,"offset",0,0,Integer.MAX_VALUE),numberParam(q,"limit",18000,1,131072));
                return ok(obj("evidence",read.evidence().json(),"heading_found",read.headingFound()));
            }
            case "/v1/navigation/start" -> {
                keys(q,"seed");int seed=numberParam(q,"seed",0,0,Integer.MAX_VALUE);
                var paths=nav.paths();if(paths.isEmpty())throw missing();
                return ok(obj("path",paths.get(new Random(seed).nextInt(paths.size())),"seed",seed,"eligible",paths.size()));
            }
            case "/v1/links" -> {
                keys(q,"path","limit");String path=notePath(q);if(!nav.available(path))throw missing();
                var links=nav.follow(path,numberParam(q,"limit",50,1,100));
                return ok(obj("path",links.path(),"revision",links.revision(),"outgoing",links.outgoing(),"incoming",links.incoming()));
            }
            case "/v1/search" -> {
                keys(q,"q","limit");String query=string(q,"q",300,false);
                var results=nav.search(query,numberParam(q,"limit",20,1,50),false,1000);
                return ok(obj("items",results.stream().map(m->obj("score",m.hit().score(),"evidence",m.evidence().json())).toList()));
            }
            case "/v1/activity" -> {
                keys(q,"id");String id=uuid(string(q,"id",36,false));
                return ok(runtime.scheduler().record(id));
            }
            case "/v1/activity/detail" -> {return resources.activityDetail(q);}
            default -> {return resources.get(route,q);}
        }
    }
    private Reply writeRoute(String method,String route,Map<String,Object> data,String key)throws IOException{
        if(method.equals("PUT")&&route.equals("/v1/note"))return saveNote(data,key);
        if(!method.equals("POST"))throw missing();
        switch(route){
            case "/v1/chat/correction/approve" -> {
                keys(data,"conversation","proposal","digest","confirmed");
                String conversation=uuid(string(data,"conversation",36,false)),proposal=proposalId(data),digest=syncHash(data,"digest");
                if(!Boolean.TRUE.equals(data.get("confirmed")))throw bad("Explicit confirmation required");
                runtime.requireReady();
                var review=correctionPreview(conversation,proposal);
                if(!digest.equals(review.digest()))throw new Problem(409,"review_changed","Review digest changed");
                if(!Set.of("missing","applied").contains(review.status()))throw new Problem(409,"review_resolved","Correction requires a fresh review");
                // The service independently rechecks focus, revisions, exact digest and durable journal.
                // Unexpected failure after dispatch is ambiguous; preserve the prepared API receipt.
                String mutation=runtime.chat().approveCorrection(conversation,proposal,digest,true);
                if(!mutation.equals(review.mutation()))throw new IOException("Unexpected correction receipt");
                return ok(obj("conversation",conversation,"proposal",proposal,"digest",digest,"mutation_id",mutation,
                    "applied",true,"historical_receipt",true,"path",review.claim().path()));
            }
            case "/v1/sync/reanchor" -> {
                keys(data,"peer","expected_frontier","settlement_digest");
                String peer=uuid(string(data,"peer",36,false)),frontier=syncHash(data,"expected_frontier");
                String settlement=data.containsKey("settlement_digest")?syncHash(data,"settlement_digest"):null;
                return ok(runtime.reanchorReplicationForPeer(peer,frontier,settlement));
            }
            case "/v1/sync/prepare" -> {
                keys(data,"peer");return ok(runtime.prepareReplicationForPeer(uuid(string(data,"peer",36,false))));
            }
            case "/v1/sync/conflict/apply" -> {
                keys(data,"peer","id","choices","preview_digest");
                if(!(data.get("choices") instanceof List<?> entries)||entries.size()>ReplicaConflictStore.MAX_PATHS)throw bad("Invalid resolution choices");
                return ok(runtime.replicationResolutionApply(uuid(string(data,"peer",36,false)),syncHash(data,"id"),
                    list(data.get("choices")),syncHash(data,"preview_digest")));
            }
            case "/v1/runtime/pause" -> {keys(data);runtime.pause();return ok(obj("state","paused"));}
            case "/v1/runtime/resume" -> {keys(data);runtime.resume();return ok(obj("state","ready"));}
            case "/v1/wander/start" -> {
                keys(data,"origin");String origin=data.containsKey("origin")?string(data,"origin",1024,true):"";
                if(!origin.isBlank()&&(!runtime.navigation().eligible(origin)||!runtime.navigation().available(origin)))throw bad("Invalid starting note");
                if(s(runtime.status(),"state").equals("paused"))throw new Problem(409,"paused","Resume Oxygen first");
                var handle=runtime.startIndependentWander(origin,null);
                return new Reply(202,obj("activity_id",handle.id,"kind","wander","status_url","/v1/activity?id="+handle.id));
            }
            case "/v1/activity/cancel" -> {
                keys(data,"id");String id=uuid(string(data,"id",36,false));
                var before=runtime.scheduler().record(id);
                boolean requested=runtime.scheduler().cancelById(id);
                return ok(obj("activity_id",id,"cancel_requested",requested,"previous_state",s(before,"state")));
            }
            default -> {return resources.post(route,data);}
        }
    }
    private Reply saveNote(Map<String,Object> data,String key)throws IOException{
        keys(data,"path","revision","text");
        String path=notePath(data),revision=string(data,"revision",64,false),text=string(data,"text",MAX_BODY,true);
        if(!revision.equals("missing")&&!revision.matches("[0-9a-f]{64}"))throw bad("Expected content revision or missing");
        if(path.toLowerCase(Locale.ROOT).startsWith("chats/"))throw new Problem(409,"managed_note","Chat transcripts are managed through chat resources");
        Vault vault=runtime.vault();
        synchronized(vault){
            Path destination=vault.path(path);
            String previous=Files.exists(destination)?vault.read(path):null;
            String actual=previous==null?"missing":Vault.hash(previous);
            if(!actual.equals(revision))throw new Problem(409,"revision_conflict","Note changed; fetch the current revision before editing");
            if(Objects.equals(previous,text))return ok(obj("path",path,"revision",actual,"changed",false));
            Map<String,String> before=new LinkedHashMap<>(),after=new LinkedHashMap<>();
            before.put(path,previous);after.put(path,text);
            // Allow incomplete ordinary Markdown links, but retain catalog and path protections.
            try{runtime.mutations().commitCompatible(key,before,before,after,obj("action","api-note-save"));}
            catch(IOException ex){
                // Distinguish a domain conflict only if no transaction was prepared.
                // A failed/ambiguous commit keeps the API receipt prepared.
                if(runtime.mutations().state(key).equals("missing"))throw new Problem(409,"mutation_conflict","Note mutation rejected; inspect current vault state");
                throw ex;
            }
            return new Reply(previous==null?201:200,obj("path",path,"revision",Vault.hash(text),"changed",true,"mutation_id",key));
        }
    }
}
