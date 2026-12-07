package chatterbox;

import java.io.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import static chatterbox.Json.*;

/**
 * Durable admission control for unattended requests only. Reservations survive
 * process interruption; a missing provider cost never silently becomes free.
 */
final class UnattendedBudget {
    private final Path file;
    private final Clock clock;
    private Map<String,Object> state;
    private final Set<String> live=new HashSet<>();
    record Snapshot(String month,double charged,double reserved,int requests,int uncertain,int inFlight){}
    record Ticket(String id){}
    UnattendedBudget(Path file,Clock clock)throws IOException{
        this.file=file;this.clock=clock;
        state=Files.exists(file)?Json.read(file):obj("version",1,"entries",arr());
        if(n(state,"version",0)!=1||!(state.get("entries") instanceof List<?>))throw new IOException("Unrecognized unattended budget state");
        // Validate all records before admitting another request.
        for(Object raw:list(state.get("entries"))){
            var row=map(raw);if(s(row,"id").isBlank()||s(row,"month").isBlank()||amount(row.get("reserved"))==null||
                    !Set.of("pending","settled","unknown").contains(s(row,"status"))||
                    s(row,"status").equals("settled")&&amount(row.get("charged"))==null)throw new IOException("Invalid unattended budget entry");
        }
    }
    private static Double amount(Object raw){
        if(!(raw instanceof Number num))return null;double value=num.doubleValue();return Double.isFinite(value)&&value>=0?value:null;
    }
    private String month(){return YearMonth.now(clock).toString();}
    synchronized Snapshot snapshot(){
        double charged=0,reserved=0;int requests=0,uncertain=0,inFlight=0;String month=month();
        for(Object raw:list(state.get("entries"))){
            var row=map(raw);String status=s(row,"status");
            if(status.equals("pending")&&live.contains(s(row,"id")))inFlight++;
            else if(!status.equals("settled"))uncertain++;
            if(!month.equals(s(row,"month")))continue;
            requests++;if(status.equals("settled"))charged+=amount(row.get("charged"));else reserved+=amount(row.get("reserved"));
        }
        return new Snapshot(month,charged,reserved,requests,uncertain,inFlight);
    }
    private void commit(Map<String,Object> replacement)throws IOException{Json.write(file,replacement);state=replacement;}
    static double estimate(String system,String input,int output,ModelCatalog.Model model)throws IOException{
        if(model.input()==null||model.output()==null||output<1)throw new IOException("Refresh model prices before unattended use");
        // UTF-8 byte count plus framing margin is a deliberately conservative text-token estimate.
        long bytes=(long)system.getBytes(java.nio.charset.StandardCharsets.UTF_8).length+input.getBytes(java.nio.charset.StandardCharsets.UTF_8).length+1024;
        double cost=(bytes*model.input()+output*model.output())/1_000_000.0*1.25;
        if(!Double.isFinite(cost)||cost<0)throw new IOException("Invalid model prices");
        return Math.max(.000001,cost);
    }
    synchronized Ticket reserve(String operation,String model,double estimate,double monthlyLimit,int requestLimit)throws IOException{
        return reserve(UUID.randomUUID().toString(),operation,model,estimate,monthlyLimit,requestLimit);
    }
    synchronized Ticket reserve(String id,String operation,String model,double estimate,double monthlyLimit,int requestLimit)throws IOException{
        if(!Double.isFinite(estimate)||estimate<0||!Double.isFinite(monthlyLimit)||monthlyLimit<=0||requestLimit<1)throw new IOException("Invalid unattended budget");
        Snapshot before=snapshot();
        if(before.uncertain()>0)throw new IOException("Resolve the uncertain unattended request charge before continuing");
        if(before.requests()>=requestLimit||before.charged()+before.reserved()+estimate>monthlyLimit+1e-12)throw new IOException("Unattended monthly budget or request limit reached");
        if(id.isBlank()||list(state.get("entries")).stream().map(Json::map).anyMatch(row->s(row,"id").equals(id)))throw new IOException("Duplicate reservation ID");
        var next=Json.copy(state);
        list(next.get("entries")).add(obj("id",id,"month",before.month(),"time",clock.instant().toString(),"operation",operation,"model",model,"reserved",estimate,"status","pending"));
        commit(next);live.add(id);return new Ticket(id);
    }
    synchronized void settle(Ticket ticket,Map<String,Object> response)throws IOException{
        var usage=response.get("usage") instanceof Map<?,?>?map(response.get("usage")):obj();
        Double cost=ModelCatalog.number(usage.get("cost"));
        if(cost==null)update(ticket,"unknown",null,s(response,"id"));else update(ticket,"settled",cost,s(response,"id"));
    }
    synchronized void unknown(Ticket ticket)throws IOException{unknown(ticket,"");}
    synchronized void unknown(Ticket ticket,String generation)throws IOException{update(ticket,"unknown",null,generation);}
    synchronized List<Map<String,Object>> records(){
        return list(state.get("entries")).stream().map(Json::map).map(Json::copy).toList();
    }
    synchronized boolean inFlight(String id){return live.contains(id);}
    /** Idempotent cross-journal settlement of a request whose actual cost is verified. */
    synchronized void verified(String id,double cost,String generation)throws IOException{
        if(!Double.isFinite(cost)||cost<0)throw new IOException("Invalid verified charge");
        if(live.contains(id))throw new IOException("Cannot reconcile an in-flight request");
        var next=Json.copy(state);
        for(Object raw:list(next.get("entries"))){
            var row=map(raw);if(!s(row,"id").equals(id))continue;
            if(s(row,"status").equals("settled")){
                if(Double.compare(amount(row.get("charged")),cost)!=0)throw new IOException("Conflicting verified charge: "+id);
                return;
            }
            row.put("status","settled");row.put("charged",cost);
            if(!generation.isBlank())row.put("generation",generation);
            row.put("reconciled",clock.instant().toString());commit(next);return;
        }
        throw new IOException("Reservation not found: "+id);
    }
    private void update(Ticket ticket,String status,Double cost,String generation)throws IOException{
        var next=Json.copy(state);
        for(Object raw:list(next.get("entries"))){var row=map(raw);if(!s(row,"id").equals(ticket.id()))continue;
            if(!s(row,"status").equals("pending")){
                if(s(row,"status").equals("unknown")&&!generation.isBlank()&&s(row,"generation").isBlank()){row.put("generation",generation);commit(next);}
                return;
            }
            row.put("status",status);if(cost!=null)row.put("charged",cost);if(!generation.isBlank())row.put("generation",generation);try{commit(next);}finally{live.remove(ticket.id());}return;
        }
        throw new IOException("Unknown unattended reservation");
    }
    synchronized List<String> unresolved(){
        return list(state.get("entries")).stream().map(Json::map).filter(r->!s(r,"status").equals("settled")&&!live.contains(s(r,"id")))
                .map(r->s(r,"id")+" · "+s(r,"time")+" · "+s(r,"operation")+" · "+s(r,"model")).toList();
    }
    /** Explicit reconciliation against the provider's actual usage, not automatic forgiveness. */
    synchronized void reconcile(String id,double cost)throws IOException{
        if(!Double.isFinite(cost)||cost<0)throw new IOException("Enter a nonnegative verified charge");
        var next=Json.copy(state);
        for(Object raw:list(next.get("entries"))){var row=map(raw);if(!s(row,"id").equals(id)||s(row,"status").equals("settled"))continue;
            if(live.contains(id))throw new IOException("Cannot reconcile an in-flight request");
            row.put("charged",cost);row.put("status","settled");row.put("reconciled",clock.instant().toString());commit(next);return;
        }
        throw new IOException("Unresolved reservation not found");
    }
    record Policy(double usd,int requests){
        Policy{if(!Double.isFinite(usd)||usd<=0||usd>1000||requests<1||requests>100000)throw new IllegalArgumentException("Invalid monthly allowance");}
    }
    interface Request {Map<String,Object> send()throws Exception;}
    Map<String,Object> guarded(Policy policy,String operation,String model,String system,String input,int output,ModelCatalog catalog,Request send)throws Exception{
        Ticket ticket=reserve(operation,model,estimate(system,input,output,catalog.model(model)),policy.usd(),policy.requests());
        Map<String,Object> response;
        try{response=send.send();}catch(Exception ex){try{unknown(ticket);}catch(IOException failure){ex.addSuppressed(failure);}throw ex;}
        settle(ticket,response);return response;
    }
}
