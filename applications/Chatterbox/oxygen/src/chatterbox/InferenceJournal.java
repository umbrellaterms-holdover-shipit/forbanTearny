package chatterbox;

import java.io.IOException;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import static chatterbox.Json.*;

/** Durable request lifecycle and recovery. No provider access; no content or secrets. */
final class InferenceJournal {
    private final Path directory;
    private final UnattendedBudget budget;
    private final SemanticEvents events;
    private final Set<String> active=new HashSet<>();
    InferenceJournal(Path directory,UnattendedBudget budget)throws IOException{this(directory,budget,null);}
    InferenceJournal(Path directory,UnattendedBudget budget,SemanticEvents events)throws IOException{
        this.directory=directory;this.budget=budget;this.events=events;recover();
    }
    private Path path(String id)throws IOException{
        try{if(!UUID.fromString(id).toString().equals(id))throw new IllegalArgumentException();}
        catch(IllegalArgumentException ex){throw new IOException("Invalid request ID",ex);}
        Path path=directory.resolve(id+".json");
        if(Files.isSymbolicLink(directory)||Files.isSymbolicLink(path))throw new IOException("Linked inference journal excluded");
        return path;
    }
    private List<Map<String,Object>> rows()throws IOException{
        if(!Files.isDirectory(directory))return List.of();
        try(var paths=Files.list(directory)){
            var result=new ArrayList<Map<String,Object>>();
            for(Path file:paths.filter(p->p.getFileName().toString().endsWith(".json")).sorted().toList()){
                if(Files.isSymbolicLink(file))throw new IOException("Linked inference journal excluded");
                var row=read(file);String id=s(row,"id");
                if(n(row,"version",0)!=1||!path(id).equals(file)||
                   !Set.of("prepared","pending","unknown","settled","not_sent").contains(s(row,"state")))
                    throw new IOException("Invalid inference journal: "+file.getFileName());
                if(Set.of("settled","not_sent").contains(s(row,"state"))&&ModelCatalog.number(row.get("reported_cost_usd"))==null)
                    throw new IOException("Missing verified cost: "+id);
                result.add(row);
            }
            return result;
        }
    }
    private Map<String,Map<String,Object>> reservations(){
        var out=new HashMap<String,Map<String,Object>>();
        for(var row:budget.records())out.put(s(row,"id"),row);
        return out;
    }
    private void save(Map<String,Object> row)throws IOException{write(path(s(row,"id")),row);}
    private static Map<String,Object> projection(Map<String,Object> row){
        var result=obj();
        for(String key:List.of("id","state","scheduler_id","agent","activity","genome","operation","requested_model","model","budgeted","started","completed","reconciled","elapsed_ms","input_chars","input_tokens","output_tokens","reasoning_tokens","reported_cost_usd","failure_type","authorization","execution_site","execution_replica","execution_stream","estimated_cost_usd","approved_estimate_usd","owner_epoch")){
            Object value=row.get(key);
            if(value instanceof String text&&text.length()<=256||value instanceof Number||value instanceof Boolean)result.put(key,value);
        }
        // Missing cost is not zero, even for a successful model response.
        result.putIfAbsent("reported_cost_usd",null);return result;
    }
    private void terminal(Map<String,Object> row)throws IOException{
        if(events!=null){
            flushEvent(row);
            row.put("event_outbox",SemanticEvents.outbox("inference:"+s(row,"id")+":"+s(row,"state"),
                "inference."+s(row,"state"),projection(row)));
        }
        save(row);
    }
    private void flushEvent(Map<String,Object> row)throws IOException{
        if(events!=null&&row.get("event_outbox") instanceof Map<?,?>)events.publish(map(row.get("event_outbox")));
    }
    synchronized void publishOutcome(String id)throws IOException{flushEvent(read(path(id)));}
    synchronized Map<String,Object> detail(String schedulerId)throws IOException{
        var matched=new ArrayList<Map<String,Object>>();
        double known=0;int unknown=0,pending=0;
        for(var row:rows()){
            if(!s(row,"scheduler_id").equals(schedulerId))continue;
            matched.add(projection(row));
            String state=s(row,"state");
            Double cost=ModelCatalog.number(row.get("reported_cost_usd"));
            if(Set.of("settled","not_sent").contains(state)&&cost!=null)known+=cost;
            else if(state.equals("unknown"))unknown++;
            else pending++;
        }
        matched.sort(Comparator.comparing((Map<String,Object> row)->s(row,"started")).thenComparing(row->s(row,"id")));
        return obj("requests",matched,"known_reported_usd",known,"unknown_requests",unknown,"pending_requests",pending,"count",matched.size());
    }
    synchronized void prepare(Map<String,Object> row)throws IOException{
        String id=s(row,"id");
        if(Files.exists(path(id)))throw new IOException("Duplicate inference request");
        row.put("state","prepared");save(row);active.add(id);
    }
    synchronized void dispatch(Map<String,Object> row)throws IOException{
        if(!active.contains(s(row,"id")))throw new IOException("Inactive inference request");
        row.put("state","pending");save(row);
    }
    private static void metadata(Map<String,Object> row,Map<String,Object> response,boolean terminal){
        String generation=s(response,"id"),model=s(response,"model");
        if(!generation.isBlank())row.put("generation",generation);
        if(!model.isBlank())row.put("model",model);
        if(response.get("usage") instanceof Map<?,?>){
            var usage=map(response.get("usage"));
            Double in=ModelCatalog.number(usage.get("prompt_tokens")),out=ModelCatalog.number(usage.get("completion_tokens"));
            if(in!=null)row.put("input_tokens",in);if(out!=null)row.put("output_tokens",out);
            row.put("reasoning_tokens",RouterReply.reasoningTokens(response));
            Double cost=ModelCatalog.number(usage.get("cost"));
            if(cost!=null)row.put("observed_cost_usd",cost);
            if(terminal)row.put("reported_cost_usd",cost);
        }
    }
    synchronized void observe(Map<String,Object> row,Map<String,Object> response)throws IOException{
        metadata(row,response,false);save(row);
    }
    synchronized void complete(Map<String,Object> row,Map<String,Object> response,long millis)throws IOException{
        metadata(row,response,true);
        Double cost=ModelCatalog.number(row.get("reported_cost_usd"));
        row.put("state",cost==null?"unknown":"settled");
        row.put("elapsed_ms",millis);row.put("completed",Instant.now().toString());
        terminal(row);
    }
    synchronized void fail(Map<String,Object> row,boolean dispatched,Exception cause)throws IOException{
        row.put("state",dispatched?"unknown":"not_sent");
        if(!dispatched)row.put("reported_cost_usd",0.0);
        row.put("failure_type",cause.getClass().getSimpleName());row.put("completed",Instant.now().toString());
        terminal(row);
    }
    synchronized void release(String id){active.remove(id);}
    /** Called before any new request can enter, with the vault OS lease held. */
    private void recover()throws IOException{
        var reservations=reservations();
        for(var row:rows()){
            String id=s(row,"id"),state=s(row,"state");var reservation=reservations.get(id);
            if(b(row,"budgeted")&&reservation==null&&!Set.of("prepared","not_sent").contains(state))
                throw new IOException("Missing reservation for inference request "+id);
            if(state.equals("prepared")){
                row.put("state","not_sent");row.put("reported_cost_usd",0.0);
                row.put("recovery","never dispatched");terminal(row);state="not_sent";
            }else if(state.equals("pending")){
                row.put("state","unknown");row.put("recovery","interrupted after dispatch boundary");terminal(row);state="unknown";
            }
            if(reservation==null){flushEvent(row);continue;}
            if(Set.of("settled","not_sent").contains(state)){
                double cost=ModelCatalog.number(row.get("reported_cost_usd"));
                if(s(reservation,"status").equals("settled")){
                    // Avoid rewriting or copying the entire historical budget for each settled row.
                    if(Double.compare(ModelCatalog.number(reservation.get("charged")),cost)!=0)
                        throw new IOException("Conflicting verified charge: "+id);
                }else budget.verified(id,cost,s(row,"generation"));
            }else if(s(reservation,"status").equals("settled")){
                // Prior explicit reconciliation or crash after budget-first settlement.
                row.put("state","settled");row.put("reported_cost_usd",reservation.get("charged"));
                row.put("reconciled",Instant.now().toString());row.put("cost_source","verified budget reconciliation");terminal(row);
            }else budget.unknown(new UnattendedBudget.Ticket(id),s(row,"generation"));
            flushEvent(row);
        }
        // A reservation from the legacy reserve-before-journal protocol with no
        // request record cannot prove non-dispatch. Keep it unresolved.
    }
    /** Conservative owner-wide gate: do not transfer while any local bill is ambiguous. */
    synchronized boolean billingClearForHandoff()throws IOException{
        return active.isEmpty()&&budget.snapshot().inFlight()==0&&unresolved().isEmpty();
    }
    synchronized List<Map<String,Object>> unresolved()throws IOException{
        var result=new ArrayList<Map<String,Object>>();var known=new HashSet<String>();
        var reserved=reservations();
        for(var row:rows()){
            String id=s(row,"id");known.add(id);if(active.contains(id)||budget.inFlight(id))continue;
            var r=reserved.get(id);
            if(Set.of("prepared","pending","unknown").contains(s(row,"state"))||
                r!=null&&!s(r,"status").equals("settled"))result.add(row);
        }
        for(var r:reserved.values()){
            String id=s(r,"id");
            if(!known.contains(id)&&!budget.inFlight(id)&&!s(r,"status").equals("settled")){
                var legacy=copy(r);legacy.put("state","unknown");legacy.put("legacy_reservation",true);result.add(legacy);
            }
        }
        return List.copyOf(result);
    }
    /** Cost must come from verified provider billing, not a token estimate. */
    synchronized void reconcile(String id,double cost)throws IOException{
        if(!Double.isFinite(cost)||cost<0)throw new IOException("Enter a nonnegative verified charge");
        if(active.contains(id)||budget.inFlight(id))throw new IOException("Cannot reconcile an in-flight request");
        var reservation=reservations().get(id);
        if(reservation!=null&&s(reservation,"status").equals("settled")&&
                Double.compare(ModelCatalog.number(reservation.get("charged")),cost)!=0)
            throw new IOException("Conflicting verified charge");
        Path file=path(id);
        if(!Files.isRegularFile(file)){
            if(reservation==null)throw new IOException("Unresolved request not found");
            budget.verified(id,cost,s(reservation,"generation"));return;
        }
        var row=read(file);
        if(!s(row,"id").equals(id))throw new IOException("Mismatched request ID");
        if(reservation==null&&b(row,"budgeted")&&!s(row,"state").equals("not_sent"))
            throw new IOException("Missing reservation for inference request "+id);
        if(Set.of("settled","not_sent").contains(s(row,"state"))){
            Double prior=ModelCatalog.number(row.get("reported_cost_usd"));
            if(prior==null||Double.compare(prior,cost)!=0)throw new IOException("Conflicting verified charge");
        }else{
            row.put("state","settled");row.put("reported_cost_usd",cost);
            row.put("reconciled",Instant.now().toString());row.put("cost_source","verified reconciliation");terminal(row);
        }
        if(reservation!=null)budget.verified(id,cost,s(row,"generation"));
        flushEvent(row);
    }
}
