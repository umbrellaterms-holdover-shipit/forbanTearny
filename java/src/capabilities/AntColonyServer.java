package capabilities;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import shared.Json;
import shared.RepositoryRoot;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;

/** Headless controller for the existing colony, not a second scheduler or inference gateway.
 * Bind only to loopback: use an authenticated SSH tunnel or a separately reviewed TLS proxy.
 * Oxygen's remote-control pattern: explicit commands, instance binding, bounded replies,
 * and idempotency within the bound server lifetime. No implicit Wake on launch. */
public final class AntColonyServer implements AutoCloseable {
    static final int MAX_BODY=8192, MAX_RECEIPTS=4096;
    static final Set<String> CONTROLS=Set.of("wake","pause","resume","drain","retry","limit");
    static final Set<String> STATES=Set.of("idle","starting","running","paused","draining","blocked","failed","ready","sleeping","stopped","error","waiting");
    interface Backend {
        Map<String,Object> snapshot();
        void command(String action,Map<?,?> body)throws Exception;
    }
    record Reply(int status,byte[] body){}
    record Receipt(String fingerprint,Reply reply){}
    private final HttpServer server;
    private final ExecutorService executor;
    private final Backend backend;
    private final byte[] token;
    private final String instance=UUID.randomUUID().toString();
    private final Map<String,Receipt> receipts=new HashMap<>();
    private final Runnable shutdown;

    AntColonyServer(int port,String token,Backend backend,Runnable shutdown)throws IOException{
        if(token==null||!token.matches("[0-9a-f]{64}"))throw new IllegalArgumentException("Set FORBAN_CONTROL_TOKEN to 64 lowercase hex characters");
        this.token=token.getBytes(StandardCharsets.US_ASCII);this.backend=backend;this.shutdown=shutdown;
        server=HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"),port),16);
        executor=Executors.newFixedThreadPool(4);
        server.setExecutor(executor);server.createContext("/v1/",this::handle);
    }
    void start(){server.start();}
    int port(){return server.getAddress().getPort();}
    String instance(){return instance;}
    static Map<String,Object> project(Map<String,Object> source){
        Map<String,Object> result=new LinkedHashMap<>();
        result.put("state",AntManagementReport.pick(source.get("state"),STATES));
        result.put("revision",AntManagementReport.revisionId(source.get("revision")));
        result.put("paused",Boolean.TRUE.equals(source.get("paused")));
        result.putAll(AntManagementReport.nums(source,List.of("limit","inference_active","compiler_limit","compiler_active","output_tokens")));
        Map<String,Long> counts=new TreeMap<>();
        for(Object raw:AntManagementReport.arr(source.get("jobs"))){
            Map<?,?> job=AntManagementReport.obj(raw);
            counts.merge(AntManagementReport.pick(job.get("status"),AntManagementReport.STATES),1L,Long::sum);
        }
        result.put("jobs",counts);
        List<Map<String,Object>> active=new ArrayList<>();
        for(Object raw:AntManagementReport.arr(source.get("active"))){
            Map<?,?> job=AntManagementReport.obj(raw);
            String id=AntManagementReport.str(job.get("id"));
            if(!id.matches("[a-z0-9][a-z0-9-]{0,63}")||active.size()>=16)continue;
            Map<String,Object> item=new LinkedHashMap<>();
            item.put("id",id);item.put("phase",AntManagementReport.pick(job.get("phase"),AntManagementReport.PHASES));
            item.putAll(AntManagementReport.nums(job,List.of("calls")));active.add(item);
        }
        active.sort(Comparator.comparing(x->(String)x.get("id")));
        result.put("active",active);
        result.put("budget",AntManagementReport.nums(AntManagementReport.obj(source.get("budget")),
                List.of("calls","spent","reserved","unknown","prior_unknown","estimated","reconciled","cap")));
        return result;
    }
    private static Reply json(int status,Map<String,?> body){return new Reply(status,Json.write(body).getBytes(StandardCharsets.UTF_8));}
    private static Reply error(int status,String code){return json(status,Map.of("error",code));}
    private Reply status(){return json(200,Map.of("instance",instance,"status",project(backend.snapshot())));}
    private static boolean authorized(HttpExchange exchange,byte[] token){
        String header=exchange.getRequestHeaders().getFirst("Authorization");
        return header!=null&&header.startsWith("Bearer ")&&
            MessageDigest.isEqual(header.substring(7).getBytes(StandardCharsets.UTF_8),token);
    }
    private static boolean uuid(String value){
        try{return value!=null&&UUID.fromString(value).toString().equals(value);}catch(IllegalArgumentException ex){return false;}
    }
    private synchronized Reply command(String action,String key,byte[] body){
        String fingerprint=AntWorkspace.digestText(action+"\n"+Base64.getEncoder().encodeToString(body));
        Receipt prior=receipts.get(key);
        if(prior!=null)return prior.fingerprint().equals(fingerprint)?prior.reply():error(409,"idempotency_conflict");
        if(receipts.size()>=MAX_RECEIPTS)return error(503,"receipt_capacity");
        Reply reply;
        try{
            Map<?,?> payload=AntWorkspace.map(Json.read(AntWorkspace.utf8(body)));
            validate(action,payload);
            backend.command(action,payload);
            reply=json(200,Map.of("instance",instance,"accepted",true));
        }catch(IllegalArgumentException ex){reply=error(400,"invalid_command");}
        catch(Exception ex){reply=error(409,"command_failed_or_uncertain");}
        receipts.put(key,new Receipt(fingerprint,reply));return reply;
    }
    static void validate(String action,Map<?,?> body){
        Set<String> expected=switch(action){
            case "wake"->Set.of("authorize","workers","model","budget","apply","compilers","output_tokens","native_writing","writer_reasoning","execute_acceptance");
            case "limit"->Set.of("workers");
            default->Set.of();
        };
        if(!body.keySet().equals(expected))throw new IllegalArgumentException("Unexpected command fields");
        if(action.equals("wake")||action.equals("limit"))integer(body,"workers");
        if(action.equals("wake")){
            if(!Boolean.TRUE.equals(body.get("authorize")))throw new IllegalArgumentException("Explicit Wake authorization required");
            AntWorkspace.text(body,"model");
            if(!(body.get("budget") instanceof Number n)||!Double.isFinite(n.doubleValue()))throw new IllegalArgumentException("Invalid budget");
            integer(body,"compilers");integer(body,"output_tokens");
            for(String field:List.of("apply","native_writing","writer_reasoning","execute_acceptance"))
                if(!(body.get(field) instanceof Boolean))throw new IllegalArgumentException("Boolean required");
        }
    }
    static int integer(Map<?,?> body,String key){
        if(!(body.get(key) instanceof Number n)||n.doubleValue()!=n.intValue())throw new IllegalArgumentException("Integer required");
        return n.intValue();
    }
    private void handle(HttpExchange exchange)throws IOException{
        try{
            Reply reply;
            String path=exchange.getRequestURI().getRawPath(),method=exchange.getRequestMethod();
            boolean statusRoute=path.equals("/v1/status");
            if(!authorized(exchange,token))reply=error(401,"unauthorized");
            else if(exchange.getRequestURI().getRawQuery()!=null)reply=error(400,"unexpected_query");
            else if(statusRoute&&method.equals("GET"))reply=status();
            else if(method.equals("POST")&&path.startsWith("/v1/")&&CONTROLS.contains(path.substring(4))){
                if(!instance.equals(exchange.getRequestHeaders().getFirst("X-Forban-Instance")))reply=error(409,"instance_changed");
                else{
                    String key=exchange.getRequestHeaders().getFirst("Idempotency-Key");
                    String type=exchange.getRequestHeaders().getFirst("Content-Type");
                    if(!uuid(key)||!"application/json".equalsIgnoreCase(type))reply=error(400,"invalid_headers");
                    else{
                        byte[] body=exchange.getRequestBody().readNBytes(MAX_BODY+1);
                        reply=body.length>MAX_BODY?error(413,"body_limit"):command(path.substring(4),key,body);
                    }
                }
            }else reply=error(404,"unknown_route");
            exchange.getResponseHeaders().set("Cache-Control","no-store");
            if(statusRoute&&reply.status()==200){
                String etag="\""+AntWorkspace.sha(reply.body())+"\"";
                exchange.getResponseHeaders().set("ETag",etag);
                if(etag.equals(exchange.getRequestHeaders().getFirst("If-None-Match"))){
                    exchange.sendResponseHeaders(304,-1);return;
                }
            }
            exchange.getResponseHeaders().set("Content-Type","application/json; charset=utf-8");
            exchange.sendResponseHeaders(reply.status(),reply.body().length);
            exchange.getResponseBody().write(reply.body());
        }finally{exchange.close();}
    }
    @Override public void close(){server.stop(0);executor.shutdownNow();shutdown.run();}
    public static void main(String[] args)throws Exception{
        String token=System.getenv("FORBAN_CONTROL_TOKEN");
        if(token==null||!token.matches("[0-9a-f]{64}"))throw new IllegalArgumentException("Set FORBAN_CONTROL_TOKEN before starting");
        int port=Integer.parseInt(System.getenv().getOrDefault("FORBAN_CONTROL_PORT","8741"));
        var colony=new AntColony(RepositoryRoot.find(),e->System.err.println("Colony error: "+e.getClass().getSimpleName()),(op,ok)->{});
        var backend=new Backend(){
            public Map<String,Object> snapshot(){return colony.snapshot();}
            public void command(String action,Map<?,?> b)throws Exception{
                switch(action){
                    case "wake"->colony.start(integer(b,"workers"),AntWorkspace.text(b,"model"),((Number)b.get("budget")).doubleValue(),
                            Boolean.TRUE.equals(b.get("apply")),"",integer(b,"compilers"),integer(b,"output_tokens"),
                            Boolean.TRUE.equals(b.get("native_writing")),Boolean.TRUE.equals(b.get("writer_reasoning")),Boolean.TRUE.equals(b.get("execute_acceptance")));
                    case "pause"->colony.pause();case "resume"->colony.resume();case "drain"->colony.stop();
                    case "retry"->colony.retryUnfinished();case "limit"->colony.limit(integer(b,"workers"));
                    default->throw new IllegalArgumentException("Unknown command");
                }
            }
        };
        var server=new AntColonyServer(port,token,backend,colony::requestClose);
        Runtime.getRuntime().addShutdownHook(new Thread(server::close,"ant-server-shutdown"));
        server.start();
        System.out.println("Ant colony controller listening on loopback:"+server.port()+"; idle until explicit Wake.");
    }
}
