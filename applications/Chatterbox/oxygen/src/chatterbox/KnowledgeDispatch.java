package chatterbox;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static chatterbox.ExecutionPlacement.*;
import static chatterbox.Json.*;

/** Opt-in shared client dispatch for bounded knowledge operations.
 * Adapters are established without probes during policy selection; identity is pinned at dispatch.
 */
final class KnowledgeDispatch {
    record Binding(String vault,String replica,String stream,Site site){
        Binding{ReplicaTransaction.uuid(vault);ReplicaTransaction.uuid(replica);ReplicaTransaction.uuid(stream);Objects.requireNonNull(site);}
    }
    record Request(String method,String route,Map<String,?> query,String body,String key,Binding pinned,int maxResponseBytes){
        Request{
            query=Map.copyOf(query);
            if(maxResponseBytes<1||maxResponseBytes>8*1024*1024)throw new IllegalArgumentException("Invalid response allowance");
            if("GET".equals(method)){
                if(body!=null||key!=null)throw new IllegalArgumentException("Read cannot carry command");
            }else if("PUT".equals(method)&&"/v1/note".equals(route)){
                if(pinned==null||body==null||!query.isEmpty()||body.getBytes(StandardCharsets.UTF_8).length>OxygenResources.MAX_BODY)
                    throw new IllegalArgumentException("Write requires original replica binding and bounded command");
                ReplicaTransaction.uuid(key);
            }else throw new IllegalArgumentException("Unsupported knowledge method");
            capability(route);
        }
        long requestBytes(){
            // Conservative URL encoding bound (each UTF-8 byte may become three ASCII bytes).
            long n=route.length()+4096L;
            for(var e:query.entrySet())n+=3L*(e.getKey().getBytes(StandardCharsets.UTF_8).length+String.valueOf(e.getValue()).getBytes(StandardCharsets.UTF_8).length)+2;
            if(body!=null)n+=body.getBytes(StandardCharsets.UTF_8).length;
            return n;
        }
    }
    record Result(Binding binding,Decision placement,ApiRequests.Reply reply){}
    interface Endpoint {
        Binding binding();
        /** Already-known status, no network or process start. */
        Estimate estimate();
        ApiRequests.Reply invoke(Request request)throws IOException,InterruptedException;
    }
    private KnowledgeDispatch(){}
    static Capability capability(String route){
        return switch(route){
            case "/v1/vault","/v1/notes","/v1/note","/v1/navigation/start",
                 "/v1/status","/v1/identity","/v1/events","/v1/events/cursor","/v1/settings"->Capability.KNOWLEDGE;
            case "/v1/sync/status","/v1/sync/conflicts","/v1/sync/conflict","/v1/sync/conflict/passage","/v1/sync/conflict/resolution-status"->Capability.SYNC;
            case "/v1/search"->Capability.SEARCH;
            case "/v1/links","/v1/graph","/v1/graph/frame","/v1/graph/delta","/v1/telemetry"->Capability.GRAPH;
            case "/v1/catalog","/v1/question","/v1/speech","/v1/speech/artifact"->Capability.CATALOG;
            case "/v1/listen/catalog"->Capability.FIELD;
            case "/v1/evidence/list","/v1/evidence","/v1/chats","/v1/chat","/v1/chat/attachment","/v1/chat/message","/v1/chat/correction/preview",
                 "/v1/investigations","/v1/investigation","/v1/activities","/v1/activity","/v1/activity/detail",
                 "/v1/agents","/v1/agent","/v1/agent-activities","/v1/agent-activity","/v1/genomes","/v1/ants","/v1/unattended"->Capability.EVIDENCE;
            default->throw new IllegalArgumentException("Unsupported knowledge route");
        };
    }
    /** Commands are intentionally separate from read routing. A potentially paid start is never
     * authorized merely because it is a POST, or because the selected server is already running. */
    /** This attempt was refused before calling any adapter; not proof about earlier attempts. */
    static final class Refused extends IOException{
        Refused(String message){super(message);}
        Refused(String message,Throwable cause){super(message,cause);}
    }
    record CommandRule(Capability capability,boolean maySpend,boolean upstreamUnknown){}
    static CommandRule commandRule(String method,String route){
        if(method.equals("PUT")&&route.equals("/v1/note"))return new CommandRule(Capability.KNOWLEDGE,false,false);
        if(!method.equals("POST"))throw new IllegalArgumentException("Unsupported command");
        return switch(route){
            case "/v1/sync/conflict/preview","/v1/sync/conflict/apply","/v1/sync/prepare","/v1/sync/reanchor"->new CommandRule(Capability.SYNC,false,false);
            case "/v1/chat/create","/v1/chat/context","/v1/chat/correction/approve","/v1/investigation/promote"->new CommandRule(Capability.EVIDENCE,false,false);
            case "/v1/question/edit","/v1/question/enable"->new CommandRule(Capability.CATALOG,false,false);
            case "/v1/graph/forces","/v1/graph/reset","/v1/graph/arrange"->new CommandRule(Capability.GRAPH,false,false);
            case "/v1/ants/resize","/v1/ants/speed"->new CommandRule(Capability.DETERMINISTIC_AGENT,false,false);
            // Stop/control commands use the selected session's knowledge/control access, not spending permission.
            case "/v1/runtime/pause","/v1/runtime/resume","/v1/activity/cancel","/v1/ants/pause","/v1/unattended/pause"->new CommandRule(Capability.KNOWLEDGE,false,false);
            case "/v1/chat/send"->new CommandRule(Capability.INFERENCE,true,true);
            case "/v1/wander/start","/v1/wander/resume","/v1/investigation/start","/v1/investigation/resume","/v1/ants/remodel"->new CommandRule(Capability.DELIBERATION,true,true);
            case "/v1/ants/start","/v1/unattended/arm"->new CommandRule(Capability.UNATTENDED,true,true);
            // Host-specific speech engines may use an external service; no verified offline descriptor yet.
            case "/v1/speech/render"->new CommandRule(Capability.SYNTHESIS,false,true);
            default->throw new IllegalArgumentException("Unclassified command");
        };
    }
    /** A selected session may not switch adapter to fulfill a command. Bound request and response
     * payload estimates include conservative header/URL allowance; no implicit wake or fallback.
     */
    static int authorizeSelected(Profile profile,Conditions env,Binding binding,CommandRule command,
            String route,Map<String,?> query,String body,int responseBytes)throws IOException{
        if(binding==null||responseBytes<1||responseBytes>VoiceArtifact.MAX_BYTES)throw new Refused("No valid selected request binding");
        long bytes=route.length()+4096L+responseBytes;
        for(var e:query.entrySet())bytes+=3L*(e.getKey().getBytes(StandardCharsets.UTF_8).length+String.valueOf(e.getValue()).getBytes(StandardCharsets.UTF_8).length)+2;
        if(body!=null)bytes+=body.getBytes(StandardCharsets.UTF_8).length;
        // Unknown upstream usage cannot be covered by a bounded request estimate.
        if(command.upstreamUnknown())throw new Refused("Placement unavailable: upstream resource/spending estimate is not established");
        boolean remote=binding.site()==Site.SERVER;
        var current=new Estimate(new Candidate(true,remote,command.maySpend(),""),remote?bytes:0,
            remote?0:16L*1024*1024,false);
        var absent=new Estimate(Candidate.unavailable("no selected adapter at this site"),0,0,false);
        var decision=choose(profile.rules().get(command.capability()),env,remote?absent:current,remote?current:absent);
        if(!decision.available()||decision.site()!=binding.site())throw new Refused("Placement unavailable: "+decision.reason());
        return responseBytes;
    }
    static int audioAllowance(Profile profile,Conditions env,Binding binding,Map<String,?> query,long knownBytes)throws IOException{
        if(knownBytes<44||knownBytes>VoiceArtifact.MAX_BYTES)throw new Refused("Voice size unknown or exceeds supported limit");
        return authorizeSelected(profile,env,binding,new CommandRule(Capability.AUDIO_ARTIFACT,false,false),
            "/v1/speech/audio",query,null,(int)knownBytes);
    }
    private static Estimate eligible(Endpoint endpoint,Site site,String vault,Request request){
        if(endpoint==null)return new Estimate(Candidate.unavailable("adapter not configured"),0,0,false);
        var binding=endpoint.binding();
        if(binding.site()!=site||!binding.vault().equals(vault)||request.pinned()!=null&&!request.pinned().equals(binding))
            return new Estimate(Candidate.unavailable("replica binding mismatch"),0,0,false);
        var e=endpoint.estimate();
        long transfer=site==Site.SERVER||e.candidate().usesNetwork()?request.requestBytes()+request.maxResponseBytes():0;
        if(e.transferBytes()<0)transfer=-1;else if(transfer>=0)transfer=Math.max(transfer,e.transferBytes());
        return new Estimate(e.candidate(),transfer,e.memoryBytes(),e.wakeRequired());
    }
    /** Pre-handshake selected-site admission, not authorization for later commands.
     * Three bounded status/cursor/identity exchanges. Caller must explicitly select
     * the transport, enforce response limits and verify the returned identities. */
    static final int HANDSHAKE_RESPONSE_BYTES=16384;
    static void authorizeHandshake(Profile profile,Conditions env,Site site,boolean consent)throws IOException{
        if(!consent||site==null)throw new Refused("Explicit connection consent required");
        var absent=new Estimate(Candidate.unavailable("no selected adapter at this site"),0,0,false);
        boolean remote=site==Site.SERVER;
        var selected=new Estimate(new Candidate(true,remote,false,""),remote?3L*(4096+HANDSHAKE_RESPONSE_BYTES+256):0,
            remote?0:16L*1024*1024,false);
        var passive=new Conditions(env.link(),env.foreground(),false,false,env.availableLocalMemory());
        var decision=choose(profile.rules().get(Capability.KNOWLEDGE),passive,remote?absent:selected,remote?selected:absent);
        if(decision.site()!=site)throw new Refused("Connection refused: "+decision.reason());
    }
    /** Passive selected-session projection, not reachability or dispatch permission. */
    static Map<String,Object> effectiveSession(Profile profile,Conditions env,Binding binding){
        var rows=obj();
        var passive=new Conditions(env.link(),env.foreground(),false,false,env.availableLocalMemory());
        var absent=new Estimate(Candidate.unavailable("no selected adapter at this site"),0,0,false);
        for(var capability:Capability.values()){
            boolean read=Set.of(Capability.KNOWLEDGE,Capability.SEARCH,Capability.GRAPH,Capability.CATALOG,
                Capability.FIELD,Capability.EVIDENCE,Capability.SYNC).contains(capability);
            var local=new Estimate(new Candidate(true,false,false,""),0,16L*1024*1024,false);
            var server=new Estimate(new Candidate(true,true,false,""),4096L+16384+256,0,false);
            var row=ExecutionPlacement.effective(profile,capability,passive,
                read&&binding!=null&&binding.site()==Site.LOCAL?local:absent,
                read&&binding!=null&&binding.site()==Site.SERVER?server:absent);
            if(!read)row.put("reason",sessionStatus(profile,capability,passive,binding==null?null:binding.site()));
            row.put("representative_read",read);row.put("dispatch_authorized",false);
            row.put("requires_operation_facts",!read);
            rows.put(capability.name(),row);
        }
        return obj("version",1,"passive",true,"reachability_verified",false,"dispatch_authorized",false,
            "link",env.link().name(),"foreground",env.foreground(),"binding",binding==null?null:
                obj("vault_id",binding.vault(),"replica_id",binding.replica(),"stream",binding.stream(),"site",binding.site().name()),
            "representative_response_bytes",16384,"capabilities",rows);
    }
    /** Representative bounded read only. No invocation, probing or claim of all-route availability. */
    static String sessionStatus(Profile profile,Capability capability,Conditions env,Site selected){
        if(Set.of(Capability.INFERENCE,Capability.DELIBERATION,Capability.UNATTENDED,Capability.SYNTHESIS).contains(capability))
            return "Start commands guarded; upstream execution estimates and explicit dispatch authorization not yet wired.";
        if(capability==Capability.SYNC)return "Synchronization inventory and conflict review reads guarded; pairing and transfer not enabled.";
        if(capability==Capability.MIX)return "Audio session admission available; actual mixer wiring requires the selected audio adapter.";
        if(capability==Capability.AUDIO_ARTIFACT)return "Exact voice downloads have independent placement and byte guards; cache hits need no transfer.";
        if(capability==Capability.DETERMINISTIC_AGENT)return "Selected-session resize/speed commands guarded; agent placement not yet wired.";
        if(!Set.of(Capability.KNOWLEDGE,Capability.SEARCH,Capability.GRAPH,Capability.CATALOG,Capability.FIELD,Capability.EVIDENCE).contains(capability))
            return "Policy stored; enforcement for this capability is not wired yet.";
        if(selected==null)return "No selected replica. Connect explicitly.";
        var rule=profile.rules().get(capability);
        var absent=new Estimate(Candidate.unavailable("no selected adapter at this site"),0,0,false);
        int ceiling=(int)Math.max(1,Math.min(512L*1024,rule.limits().maxTransferBytes()));
        var local=new Estimate(new Candidate(true,false,false,""),0,16L*1024*1024,false);
        var server=new Estimate(new Candidate(true,true,false,""),4096L+ceiling+256,0,false);
        var d=choose(rule,env,selected==Site.LOCAL?local:absent,selected==Site.SERVER?server:absent);
        return (d.available()?"Representative read: "+d.site().name():"Unavailable: "+d.reason())+
            ". Actual requests are checked against their own size and binding.";
    }
    static Result dispatch(Profile profile,Conditions env,String vault,Request request,Endpoint local,Endpoint server)throws IOException,InterruptedException{
        ReplicaTransaction.uuid(vault);
        var rule=profile.rules().get(capability(request.route()));
        var decision=choose(rule,env,eligible(local,Site.LOCAL,vault,request),eligible(server,Site.SERVER,vault,request));
        if(!decision.available())throw new Refused("Placement unavailable: "+decision.reason());
        Endpoint selected=decision.site()==Site.LOCAL?local:server;
        // Never retry on an alternate endpoint after dispatch, even for reads.
        var result=selected.invoke(request);
        if(stringify(result.body()).getBytes(StandardCharsets.UTF_8).length>request.maxResponseBytes())
            throw new IOException("Knowledge response exceeded allowance; command outcome may require reconciliation");
        return new Result(selected.binding(),decision,result);
    }
}
