package capabilities;

import shared.Json;
import java.io.*;
import java.net.*;
import java.net.http.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.Flow;
import java.util.function.BooleanSupplier;

/** Read-only client of an explicitly chosen existing local Oxygen session.
 * No new index, runtime, writer lease, model call, or persisted credentials. */
public final class OxygenKnowledge implements KnowledgeSearch {
    private static final int MAX_RESPONSE=512*1024,MAX_SESSIONS=256;
    private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3))
        .followRedirects(HttpClient.Redirect.NEVER).proxy(ProxySelector.of(null)).build();
    private final URI base;
    private final String token;
    private final String instance,vault,replica,stream;
    public record Session(Path directory,Path config,long pid,int port,String instance,String started,String label){
        @Override public String toString(){return label;}
    }
    private static Map<?,?> object(Object raw)throws IOException{
        if(raw instanceof Map<?,?> m)return m;throw new IOException("Invalid Oxygen object");
    }
    private static String string(Map<?,?> m,String key)throws IOException{
        if(m.get(key) instanceof String text)return text;throw new IOException("Missing Oxygen field: "+key);
    }
    private static int integer(Map<?,?> m,String key)throws IOException{
        if(m.get(key) instanceof Number n&&n.doubleValue()==n.intValue())return n.intValue();
        throw new IOException("Invalid Oxygen integer: "+key);
    }
    private static String uuid(Map<?,?> m,String key)throws IOException{
        String text=string(m,key);
        try{if(UUID.fromString(text).toString().equals(text))return text;}catch(IllegalArgumentException ignored){}
        throw new IOException("Invalid Oxygen identity");
    }
    private static Map<?,?> file(Path path,int max)throws IOException{
        if(!Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS)||Files.size(path)>max)throw new IOException("Unavailable Oxygen session record");
        try(var in=Files.newInputStream(path,LinkOption.NOFOLLOW_LINKS)){
            byte[] data=in.readNBytes(max+1);if(data.length>max)throw new IOException("Oversized session record");
            try{return object(Json.read(new String(data,StandardCharsets.UTF_8)));}catch(RuntimeException ex){throw new IOException("Invalid Oxygen session record");}
        }
    }
    public static Path sessionRoot(){return Path.of(System.getProperty("user.home"),".chatterbox-client","sessions");}
    public static List<Session> discover(Path root)throws IOException{
        if(!Files.isDirectory(root,LinkOption.NOFOLLOW_LINKS))return List.of();
        var out=new ArrayList<Session>();
        try(var dirs=Files.list(root)){
            for(Path dir:dirs.limit(MAX_SESSIONS).toList()){
                try{
                    if(!Files.isDirectory(dir,LinkOption.NOFOLLOW_LINKS))continue;
                    var row=file(dir.resolve("ready.json"),4096);
                    if(integer(row,"version")!=1||!(row.get("pid") instanceof Number n)||n.longValue()<=0)continue;
                    long pid=n.longValue();int port=integer(row,"port");if(port<1||port>65535)continue;
                    String started=string(row,"started");if(!running(pid,started))continue;
                    Path config=Path.of(string(row,"config")).toRealPath();
                    var cfg=file(config,128*1024);
                    Path path=config.getParent().resolve(string(cfg,"vault")).normalize();
                    out.add(new Session(dir.toRealPath(),config,pid,port,uuid(row,"instance"),started,path.toString()+"  (port "+port+")"));
                }catch(IOException|RuntimeException ignored){/* Stale/unavailable session: not a candidate. */}
            }
        }
        out.sort(Comparator.comparing(Session::label));return List.copyOf(out);
    }
    private static boolean running(long pid,String started){
        return !started.isBlank()&&ProcessHandle.of(pid).filter(ProcessHandle::isAlive)
            .filter(p->p.info().startInstant().map(Object::toString).orElse("").equals(started)).isPresent();
    }
    public static OxygenKnowledge connect(Session session,BooleanSupplier cancelled)throws IOException{
        if(!running(session.pid(),session.started()))throw new IOException("Oxygen session is no longer running");
        var row=file(session.directory().resolve("ready.json"),4096);
        if(!session.instance().equals(uuid(row,"instance"))||session.port()!=integer(row,"port")
            ||!session.config().toString().equals(string(row,"config"))
            ||!(row.get("pid") instanceof Number n)||n.longValue()!=session.pid()
            ||!session.started().equals(string(row,"started")))throw new IOException("Selected Oxygen session changed");
        var config=file(session.config(),128*1024);
        Object profile=config.get("profile");
        Path dir=session.config().getParent().resolve(profile instanceof String p?p:Path.of(System.getProperty("user.home"),".oxygen").toString()).normalize();
        Path key=dir.resolve("oxygen-api.key");
        if(!Files.isRegularFile(key,LinkOption.NOFOLLOW_LINKS)||Files.size(key)>128)throw new IOException("Local Oxygen API credential unavailable");
        String token;
        try(var in=Files.newInputStream(key,LinkOption.NOFOLLOW_LINKS)){
            byte[] bytes=in.readNBytes(129);if(bytes.length>128)throw new IOException("Invalid Oxygen credential");
            token=new String(bytes,StandardCharsets.US_ASCII).strip();
        }
        return connect(session.port(),token,session.instance(),cancelled);
    }
    /** Explicit IPv4 loopback only; no arbitrary endpoint or remote fallback. */
    public static OxygenKnowledge connect(int port,String token,String expectedInstance,BooleanSupplier cancelled)throws IOException{
        if(port<1||port>65535||token==null||!token.matches("[0-9a-f]{64}"))throw new IOException("Invalid local Oxygen connection");
        return new OxygenKnowledge(port,token,expectedInstance,cancelled);
    }
    private OxygenKnowledge(int port,String token,String expectedInstance,BooleanSupplier cancelled)throws IOException{
        this.base=URI.create("http://127.0.0.1:"+port+"/");this.token=token;
        var status=get("v1/status",null,cancelled);
        if(integer(status,"api_version")!=1)throw new IOException("Unsupported Oxygen API");
        instance=uuid(status,"server_instance");
        if(expectedInstance!=null&&!instance.equals(expectedInstance))throw new IOException("Selected Oxygen process changed");
        vault=uuid(status,"vault_id");replica=uuid(status,"replica_id");
        var identity=get("v1/identity",null,cancelled);
        if(!instance.equals(uuid(identity,"runtime_instance"))||!vault.equals(uuid(identity,"vault_id"))||
            !replica.equals(uuid(identity,"replica_id")))throw new IOException("Oxygen vault changed during connection");
        stream=uuid(identity,"event_stream");
    }
    public String vaultId(){return vault;}
    private static void check(BooleanSupplier cancelled){
        if(Thread.currentThread().isInterrupted()||(cancelled!=null&&cancelled.getAsBoolean()))throw new CancellationException();
    }
    private Map<?,?> get(String route,String bound,BooleanSupplier cancelled)throws IOException{
        check(cancelled);
        var request=HttpRequest.newBuilder(base.resolve(route)).timeout(Duration.ofSeconds(12))
            .header("Authorization","Bearer "+token).header("Accept","application/json");
        if(bound!=null)request.header("X-Oxygen-Stream",bound);
        var future=http.sendAsync(request.GET().build(),info->new Limited());
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(12);
        try{
            HttpResponse<byte[]> response;
            for(;;){
                check(cancelled);
                if(System.nanoTime()>=deadline)throw new IOException("Oxygen search timed out");
                try{response=future.get(100,TimeUnit.MILLISECONDS);break;}catch(TimeoutException retry){}
            }
            if(response.statusCode()!=200)throw new IOException("Oxygen read failed (HTTP "+response.statusCode()+")");
            try{return object(Json.read(new String(response.body(),StandardCharsets.UTF_8)));}
            catch(RuntimeException ex){throw new IOException("Invalid Oxygen response");}
        }catch(InterruptedException ex){Thread.currentThread().interrupt();throw new CancellationException();}
        catch(ExecutionException ex){throw new IOException("Oxygen read unavailable",ex.getCause());}
        finally{if(!future.isDone())future.cancel(true);}
    }
    private static final class Limited implements HttpResponse.BodySubscriber<byte[]> {
        final CompletableFuture<byte[]> body=new CompletableFuture<>();
        final ByteArrayOutputStream bytes=new ByteArrayOutputStream();Flow.Subscription subscription;
        public CompletionStage<byte[]> getBody(){return body;}
        public void onSubscribe(Flow.Subscription s){subscription=s;s.request(1);}
        public void onNext(List<ByteBuffer> data){
            for(ByteBuffer b:data){
                if(b.remaining()>MAX_RESPONSE-bytes.size()){subscription.cancel();body.completeExceptionally(new IOException("Oxygen response exceeds limit"));return;}
                byte[] part=new byte[b.remaining()];b.get(part);bytes.writeBytes(part);
            }
            subscription.request(1);
        }
        public void onError(Throwable error){body.completeExceptionally(error);}
        public void onComplete(){body.complete(bytes.toByteArray());}
    }
    @Override public Map<String,Object> read(Map<String,Object> hit,BooleanSupplier cancelled)throws IOException{
        check(cancelled);
        if(!vault.equals(hit.get("vault_id"))||!replica.equals(hit.get("replica_id")))throw new IOException("Passage belongs to a different vault session");
        // Search already supplied an exact revision-bound snapshot, not a current-note claim.
        return KnowledgeSearch.super.read(hit,cancelled);
    }
    @Override public List<Map<String,Object>> search(String query,int limit,BooleanSupplier cancelled)throws IOException{
        check(cancelled);
        if(query.isBlank()||limit<=0)return List.of();
        if(query.length()>300)throw new IOException("Chatterbox query limit is 300 characters");
        int cap=Math.min(50,limit);
        var response=get("v1/search?q="+URLEncoder.encode(query,StandardCharsets.UTF_8)+"&limit="+cap,stream,cancelled);
        if(!(response.get("items") instanceof List<?> rows)||rows.size()>cap)throw new IOException("Invalid Oxygen search results");
        var out=new ArrayList<Map<String,Object>>();
        for(Object row:rows){
            check(cancelled);
            var item=object(row);var evidence=object(item.get("evidence"));
            String path=string(evidence,"path"),revision=string(evidence,"revision"),text=string(evidence,"text");
            int start=integer(evidence,"start"),end=integer(evidence,"end"),total=integer(evidence,"total");
            if(path.isBlank()||!revision.matches("[0-9a-f]{64}")||start<0||end<start||end>total||end-start!=text.length()||text.length()>1000)
                throw new IOException("Invalid Oxygen evidence");
            if(!(item.get("score") instanceof Number score)||!Double.isFinite(score.doubleValue()))throw new IOException("Invalid Oxygen score");
            String id=TextIdentity.sha256(Json.write(List.of(vault,path,revision,start,end)));
            var hit=new LinkedHashMap<String,Object>();
            hit.put("id",id);hit.put("source","chatterbox:"+vault+"/"+path);hit.put("path",path);
            hit.put("locator","Chatterbox · "+start+"–"+end+" / "+total+" · "+revision);
            hit.put("preview",text);hit.put("body",text);hit.put("text",text);hit.put("revisionDigest",revision);
            hit.put("vault_id",vault);hit.put("replica_id",replica);hit.put("start",start);hit.put("end",end);hit.put("total",total);
            hit.put("score",score.doubleValue());out.add(Map.copyOf(hit));
        }
        return List.copyOf(out);
    }
}
