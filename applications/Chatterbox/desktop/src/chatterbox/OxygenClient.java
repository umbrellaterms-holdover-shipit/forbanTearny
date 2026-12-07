package chatterbox;

import java.io.*;
import java.net.*;
import java.net.http.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.Flow;
import java.util.function.Consumer;
import static chatterbox.Json.*;

/** JDK-only client. No Engine, Vault or provider credential access. */
final class OxygenClient implements AutoCloseable {
    static final int MAX_RESPONSE=8*1024*1024;
    static final class Failure extends IOException {
        final int status;final String code;
        Failure(int status,String code,String message){super(message);this.status=status;this.code=code;}
    }
    record Command(String method,String route,String key,String body){
        Command{
            if(!Set.of("POST","PUT").contains(method)||!route.matches("/v1/[a-z0-9/-]+")||route.contains("//")||
                !UUID.fromString(key).toString().equals(key)||body.getBytes(StandardCharsets.UTF_8).length>2*1024*1024)
                throw new IllegalArgumentException("Invalid Oxygen command");
        }
        @Override public String toString(){return method+" "+route+" ("+key+")";}
        static Command create(String method,String route,Map<String,Object> data){
            return new Command(method,route,UUID.randomUUID().toString(),stringify(data));
        }
    }
    private final URI base;
    private final String token;
    private final HttpClient http;
    private volatile boolean closed;
    private volatile String boundStream;
    private final boolean localSession;
    private record Placement(ExecutionPlacement.Profile profile,java.util.function.Supplier<ExecutionPlacement.Conditions> conditions,KnowledgeDispatch.Endpoint endpoint){}
    private volatile Placement placement;
    OxygenClient(URI endpoint,String token){this(endpoint,token,false);}
    /** Only LocalOxygen's validated child-process session may select the local IPC adapter. */
    OxygenClient(URI endpoint,String token,boolean localSession){
        base=validate(endpoint);
        if(localSession&&(!"http".equalsIgnoreCase(base.getScheme())||!"127.0.0.1".equals(base.getHost())))
            throw new IllegalArgumentException("Local process adapter requires explicit IPv4 loopback");
        this.localSession=localSession;
        if(token==null||!token.matches("[0-9a-f]{64}"))throw new IllegalArgumentException("Expected Oxygen API token (64 lowercase hex characters)");
        this.token=token;
        http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).followRedirects(HttpClient.Redirect.NEVER).proxy(ProxySelector.of(null)).build();
    }
    static URI validate(URI endpoint){
        String scheme=endpoint.getScheme(),host=endpoint.getHost();
        if(host==null||endpoint.getUserInfo()!=null||endpoint.getQuery()!=null||endpoint.getFragment()!=null||
            endpoint.getPort()>65535||(!"https".equalsIgnoreCase(scheme)&&
            !("http".equalsIgnoreCase(scheme)&&Set.of("localhost","127.0.0.1","[::1]","::1").contains(host.toLowerCase(Locale.ROOT)))))
            throw new IllegalArgumentException("Use HTTPS for remote Oxygen or HTTP on loopback");
        String path=endpoint.getRawPath();
        if(path==null||!path.matches("(/[A-Za-z0-9_-]+)*/?"))throw new IllegalArgumentException("Invalid endpoint base path");
        String value=endpoint.toString();return URI.create(value.endsWith("/")?value:value+"/");
    }
    URI endpoint(){return base;}
    private URI route(String path,Map<String,?> query){
        if(!path.matches("/v1/[a-z0-9/-]+")||path.contains("//"))throw new IllegalArgumentException("Invalid API route");
        var url=new StringBuilder(base.toString()).append(path.substring(1));boolean first=true;
        for(var e:query.entrySet()){
            url.append(first?'?':'&');first=false;
            url.append(URLEncoder.encode(e.getKey(),StandardCharsets.UTF_8)).append('=')
               .append(URLEncoder.encode(String.valueOf(e.getValue()),StandardCharsets.UTF_8));
        }
        return URI.create(url.toString());
    }
    private static final class Limited implements HttpResponse.BodySubscriber<byte[]> {
        private final HttpResponse.BodySubscriber<byte[]> delegate=HttpResponse.BodySubscribers.ofByteArray();
        private final int max;
        Limited(int max){this.max=max;}
        private Flow.Subscription subscription;private long count;
        public CompletionStage<byte[]> getBody(){return delegate.getBody();}
        public void onSubscribe(Flow.Subscription s){subscription=s;delegate.onSubscribe(s);}
        public void onNext(List<ByteBuffer> buffers){
            for(var buffer:buffers)count+=buffer.remaining();
            if(count>max){subscription.cancel();delegate.onError(new IOException("Oxygen response exceeds client limit"));return;}
            delegate.onNext(buffers);
        }
        public void onError(Throwable t){delegate.onError(t);}
        public void onComplete(){delegate.onComplete();}
    }
    private HttpResponse<byte[]> request(String method,String path,Map<String,?> query,Command command)throws IOException,InterruptedException{
        return request(method,path,query,command,path.equals("/v1/speech/audio")?16*1024*1024:MAX_RESPONSE);
    }
    private HttpResponse<byte[]> request(String method,String path,Map<String,?> query,Command command,int maxResponse)throws IOException,InterruptedException{
        if(closed)throw new IOException("Oxygen client disconnected");
        var b=HttpRequest.newBuilder(route(path,query)).timeout(Duration.ofSeconds(30))
            .header("Authorization","Bearer "+token).header("Accept",path.equals("/v1/speech/audio")?"audio/wav":"application/json");
        String expected=boundStream;if(expected!=null)b.header("X-Oxygen-Stream",expected);
        if(command==null)b.GET();
        else b.header("Content-Type","application/json").header("Idempotency-Key",command.key())
            .method(method,HttpRequest.BodyPublishers.ofString(command.body(),StandardCharsets.UTF_8));
        var future=http.sendAsync(b.build(),info->new Limited(maxResponse));
        try{return future.get(35,TimeUnit.SECONDS);}
        catch(TimeoutException ex){future.cancel(true);throw new IOException("Oxygen request timed out",ex);}
        catch(InterruptedException ex){future.cancel(true);throw ex;}
        catch(ExecutionException ex){throw new IOException("Oxygen connection failed",ex.getCause());}
    }
    private Map<String,Object> json(HttpResponse<byte[]> response)throws IOException{
        Map<String,Object> data;
        try{data=map(parse(new String(response.body(),StandardCharsets.UTF_8)));}
        catch(IllegalArgumentException ex){throw new Failure(response.statusCode(),"invalid_response","Oxygen returned an invalid JSON response");}
        if(response.statusCode()<200||response.statusCode()>=300){
            String code=data.get("error") instanceof Map<?,?>?s(map(data.get("error")),"code","http_error"):"http_error";
            // Do not surface arbitrary server text or response body in logs.
            if(!code.matches("[a-z0-9_]{1,80}"))code="http_error";
            throw new Failure(response.statusCode(),code,"Oxygen HTTP "+response.statusCode()+" ("+code+")");
        }
        return data;
    }
    String voiceScope()throws IOException{
        String stream=boundStream;if(stream==null)throw new IOException("Connect and bind vault before caching");
        return PortableHost.sha256(base.toString()+"\n"+stream);
    }
    VoiceArtifact voiceArtifact(Map<String,Object> meta,String text)throws IOException,InterruptedException{
        String id=s(meta,"id"),revision=s(meta,"revision"),key=s(meta,"cache_key");
        if(boundStream==null||!b(meta,"ready")||!UUID.fromString(id).toString().equals(id)||!revision.matches("[0-9a-f]{64}")||!key.matches("[0-9a-f]{64}"))
            throw new IOException("Refresh ready audio metadata first");
        var query=Map.of("id",id,"revision",revision,"cache_key",key);
        var current=placement;
        Map<String,Object> row;
        if(current==null)row=get("/v1/speech/artifact",query);
        else{
            var binding=current.endpoint().binding();
            if(!binding.stream().equals(boundStream))throw new IOException("Audio replica binding changed");
            Object size=meta.get("bytes");
            if(!(size instanceof Number n)||n.doubleValue()!=n.longValue())throw new IOException("Voice size not known");
            var env=current.conditions().get();
            KnowledgeDispatch.audioAllowance(current.profile(),env,binding,query,n.longValue());
            KnowledgeDispatch.authorizeSelected(current.profile(),env,binding,
                new KnowledgeDispatch.CommandRule(ExecutionPlacement.Capability.CATALOG,false,false),
                "/v1/speech/artifact",query,null,RemoteVoiceReuse.METADATA_LIMIT);
            row=json(request("GET","/v1/speech/artifact",query,null,RemoteVoiceReuse.METADATA_LIMIT));
        }
        var artifact=VoiceArtifact.from(row);
        if(!id.equals(s(row,"question_id"))||!revision.equals(s(row,"revision"))||!key.equals(s(row,"cache_key"))||
            !artifact.textHash().equals(PortableHost.sha256(text)))throw new IOException("Voice source changed");
        return artifact;
    }
    byte[] audio(Map<String,Object> meta)throws IOException,InterruptedException{
        String id=s(meta,"id"),revision=s(meta,"revision"),key=s(meta,"cache_key");
        if(boundStream==null||!b(meta,"ready")||!UUID.fromString(id).toString().equals(id)||!revision.matches("[0-9a-f]{64}")||!key.matches("[0-9a-f]{64}"))throw new IOException("Refresh ready audio metadata first");
        var query=Map.of("id",id,"revision",revision,"cache_key",key);
        var current=placement;
        int limit=VoiceArtifact.MAX_BYTES;
        if(current!=null){
            var binding=current.endpoint().binding();
            if(!binding.stream().equals(boundStream))throw new IOException("Audio replica binding changed");
            Object size=meta.get("bytes");
            if(!(size instanceof Number n)||n.doubleValue()!=n.longValue())throw new IOException("Voice size not known");
            limit=KnowledgeDispatch.audioAllowance(current.profile(),current.conditions().get(),binding,query,n.longValue());
        }
        var response=request("GET","/v1/speech/audio",query,null,limit);
        if(response.statusCode()!=200){json(response);throw new IOException("Unexpected audio status");}
        byte[] bytes=response.body();
        if(!response.headers().firstValue("Content-Type").orElse("").equalsIgnoreCase("audio/wav")||bytes.length<12||bytes[0]!='R'||bytes[1]!='I'||bytes[2]!='F'||bytes[3]!='F'||bytes[8]!='W'||bytes[9]!='A'||bytes[10]!='V'||bytes[11]!='E')throw new IOException("Invalid WAV response");
        return bytes;
    }
    private Map<String,Object> knowledgeOrDirect(String method,String route,Map<String,?> query,Command command)throws IOException,InterruptedException{
        var current=placement;
        if(command!=null&&!("PUT".equals(method)&&"/v1/note".equals(route))){
            if(current==null)return json(request(method,route,query,command));
            var binding=current.endpoint().binding();
            if(!binding.stream().equals(boundStream))throw new IOException("Command replica binding changed");
            KnowledgeDispatch.CommandRule rule;
            try{rule=KnowledgeDispatch.commandRule(method,route);}catch(IllegalArgumentException unknown){throw new KnowledgeDispatch.Refused("Placement unavailable: unclassified command",unknown);}
            int limit=localSession?MAX_RESPONSE:64*1024;
            KnowledgeDispatch.authorizeSelected(current.profile(),current.conditions().get(),binding,rule,route,query,command.body(),limit);
            return json(request(method,route,query,command,limit));
        }
        ExecutionPlacement.Capability capability;
        try{capability=KnowledgeDispatch.capability(route);}
        catch(IllegalArgumentException unsupported){
            if(current!=null)throw new KnowledgeDispatch.Refused("Placement unavailable: unclassified or upstream-dependent read",unsupported);
            return json(request(method,route,query,command));
        }
        if(current==null)return json(request(method,route,query,command));
        var endpoint=current.endpoint();var binding=endpoint.binding();
        if(!binding.stream().equals(boundStream))throw new IOException("Selected replica binding changed");
        var rule=current.profile().rules().get(capability);
        int ceiling=localSession?MAX_RESPONSE:(int)Math.max(1,Math.min(512L*1024,rule.limits().maxTransferBytes()));
        var req=new KnowledgeDispatch.Request(method,route,query,command==null?null:command.body(),command==null?null:command.key(),binding,ceiling);
        return KnowledgeDispatch.dispatch(current.profile(),current.conditions().get(),binding.vault(),req,
            localSession?endpoint:null,localSession?null:endpoint).reply().body();
    }
    Map<String,Object> get(String route,Map<String,?> query)throws IOException,InterruptedException{return knowledgeOrDirect("GET",route,query,null);}
    Map<String,Object> get(String route)throws IOException,InterruptedException{return get(route,Map.of());}
    Map<String,Object> send(Command command)throws IOException,InterruptedException{
        // A caller retries the same immutable command, never a freshly generated key.
        return knowledgeOrDirect(command.method(),command.route(),Map.of(),command);
    }
    /** Configure after the explicit connection handshake; never probe during placement selection. */
    void configureKnowledgePlacement(ExecutionPlacement.Profile profile,java.util.function.Supplier<ExecutionPlacement.Conditions> conditions,
            Map<String,Object> verifiedIdentity)throws IOException{
        placement=new Placement(Objects.requireNonNull(profile),Objects.requireNonNull(conditions),knowledgeEndpoint(verifiedIdentity));
    }
    void updateKnowledgePlacement(ExecutionPlacement.Profile profile)throws IOException{
        var old=placement;
        if(old==null||closed)throw new IOException("No active placement binding");
        placement=new Placement(Objects.requireNonNull(profile),old.conditions(),old.endpoint());
    }
    void requireLocalAudio(ExecutionPlacement.Capability capability,long memory)throws IOException{
        var current=placement;
        if(current!=null){
            AudioPlacement.requireLocal(current.profile(),capability,current.conditions().get(),memory);
        }else{
            // Legacy/explicit offline callers may compute locally but do not acquire remote permission here.
            Runtime vm=Runtime.getRuntime();
            AudioPlacement.requireLocal(ExecutionPlacement.profile(ExecutionPlacement.Preset.INDEPENDENT),capability,
                new ExecutionPlacement.Conditions(ExecutionPlacement.Link.DISCONNECTED,true,false,false,
                    Math.max(0,vm.maxMemory()-vm.totalMemory()+vm.freeMemory())),memory);
        }
    }
    Map<String,Object> effectivePlacement(){
        var p=placement;if(p==null)return obj("version",1,"configured",false,"dispatch_authorized",false);
        var binding=p.endpoint().binding();
        return KnowledgeDispatch.effectiveSession(p.profile(),p.conditions().get(),
            !closed&&binding.stream().equals(boundStream)?binding:null);
    }
    boolean audioTransferConfigured(){return !closed&&placement!=null;}
    ExecutionPlacement.Site placementSite(){return placement==null||closed?null:placement.endpoint().binding().site();}
    /** Build only from identity already returned by the authenticated /v1/identity call. No probing. */
    KnowledgeDispatch.Endpoint knowledgeEndpoint(Map<String,Object> verifiedIdentity)throws IOException{
        String stream=boundStream;
        if(stream==null||!stream.equals(s(verifiedIdentity,"event_stream")))throw new IOException("Bind the authenticated identity first");
        var binding=new KnowledgeDispatch.Binding(s(verifiedIdentity,"vault_id"),s(verifiedIdentity,"replica_id"),stream,localSession?ExecutionPlacement.Site.LOCAL:ExecutionPlacement.Site.SERVER);
        return new KnowledgeDispatch.Endpoint(){
            public KnowledgeDispatch.Binding binding(){return binding;}
            public ExecutionPlacement.Estimate estimate(){return new ExecutionPlacement.Estimate(new ExecutionPlacement.Candidate(!closed,!localSession,false,"client disconnected"),0,localSession?16L*1024*1024:0,false);}
            public ApiRequests.Reply invoke(KnowledgeDispatch.Request r)throws IOException,InterruptedException{
                if(!binding.stream().equals(boundStream))throw new IOException("Remote binding changed");
                Command command=r.key()==null?null:new Command(r.method(),r.route(),r.key(),r.body());
                var response=request(r.method(),r.route(),r.query(),command,r.maxResponseBytes());
                return new ApiRequests.Reply(response.statusCode(),json(response));
            }
        };
    }
    record Handshake(Map<String,Object> status,Cursor cursor){}
    /** Explicit selected remote session only. No request before policy admission. */
    Handshake connectSelected(ExecutionPlacement.Profile profile,java.util.function.Supplier<ExecutionPlacement.Conditions> conditions,boolean consent)throws IOException,InterruptedException{
        if(localSession||closed||boundStream!=null||placement!=null)throw new IOException("Expected fresh selected remote session");
        var status=handshakeRead(profile,conditions,consent,"/v1/status");
        if(n(status,"api_version",0)!=1)throw new IOException("Unsupported Oxygen API version");
        var row=handshakeRead(profile,conditions,consent,"/v1/events/cursor");
        var cursor=new Cursor(s(row,"stream"),sequence(row,"cursor"));
        synchronized(this){boundStream=cursor.stream();}
        var identity=handshakeRead(profile,conditions,consent,"/v1/identity");
        if(!cursor.stream().equals(s(identity,"event_stream"))||!s(status,"vault_id").equals(s(identity,"vault_id"))||
           !s(status,"replica_id").equals(s(identity,"replica_id")))throw new IOException("Vault identity changed during connection");
        configureKnowledgePlacement(profile,conditions,identity);
        return new Handshake(status,cursor);
    }
    private Map<String,Object> handshakeRead(ExecutionPlacement.Profile profile,java.util.function.Supplier<ExecutionPlacement.Conditions> conditions,boolean consent,String route)throws IOException,InterruptedException{
        KnowledgeDispatch.authorizeHandshake(profile,conditions.get(),ExecutionPlacement.Site.SERVER,consent);
        return json(request("GET",route,Map.of(),null,KnowledgeDispatch.HANDSHAKE_RESPONSE_BYTES));
    }
    Map<String,Object> connect()throws IOException,InterruptedException{
        var status=get("/v1/status");
        if(n(status,"api_version",0)!=1)throw new IOException("Unsupported Oxygen API version");
        return status;
    }
    record Cursor(String stream,long sequence){
        Cursor{if(!UUID.fromString(stream).toString().equals(stream)||sequence<0)throw new IllegalArgumentException("Invalid cursor");}
    }
    private static long sequence(Map<String,Object> row,String key)throws IOException{
        if(!(row.get(key) instanceof Number value)||value.longValue()<0||value.doubleValue()!=value.longValue())throw new IOException("Invalid event sequence");
        return value.longValue();
    }
    Cursor cursor()throws IOException,InterruptedException{
        var row=get("/v1/events/cursor");var next=new Cursor(s(row,"stream"),sequence(row,"cursor"));
        synchronized(this){if(boundStream!=null&&!boundStream.equals(next.stream()))throw new Failure(409,"vault_identity_changed","Oxygen vault identity changed");boundStream=next.stream();}
        return next;
    }
    /** Deliver in order. Caller keeps original cursor on callback failure; consumers must deduplicate. */
    Cursor events(Cursor previous,Consumer<Map<String,Object>> consumer)throws IOException,InterruptedException{
        var page=get("/v1/events",Map.of("stream",previous.stream(),"after",previous.sequence(),"limit",100));
        if(!s(page,"stream").equals(previous.stream()))throw new IOException("Event stream changed");
        long next=previous.sequence();var rows=list(page.get("events"));
        for(Object item:rows){var row=map(item);if(!s(row,"stream").equals(previous.stream())||sequence(row,"sequence")!=++next)throw new IOException("Discontinuous event feed");}
        if(sequence(page,"cursor")!=next)throw new IOException("Event cursor mismatch");
        for(Object item:rows)consumer.accept(map(item));
        return new Cursor(previous.stream(),next);
    }
    @Override public void close(){closed=true;http.shutdownNow();}
}
