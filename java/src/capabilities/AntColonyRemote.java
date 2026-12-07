package capabilities;

import shared.Json;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.Flow;
import java.nio.ByteBuffer;
import java.io.IOException;

/** Thin control transport derived from Chatterbox OxygenClient's bounded JDK HTTP
 * pattern (oxygen-refactor 5808ecf948683b6f65b8dc8b4074eb99fd03c4ea).
 * Use a loopback SSH forward or HTTPS. Never send source or provider credentials. */
public final class AntColonyRemote {
    public static final int MAX_RESPONSE=16384;
    private final URI base;
    private final String token;
    private final HttpClient http;
    private String instance,etag;
    private Map<String,Object> cached;
    public record Command(String action,String instance,String key,String body){}
    public AntColonyRemote(URI endpoint,String token){
        String host=endpoint.getHost(),scheme=endpoint.getScheme(),path=endpoint.getRawPath();
        if(host==null||endpoint.getUserInfo()!=null||endpoint.getQuery()!=null||endpoint.getFragment()!=null||
                !("https".equalsIgnoreCase(scheme)||("http".equalsIgnoreCase(scheme)&&"127.0.0.1".equals(host)))||
                !(path.isEmpty()||path.equals("/")))
            throw new IllegalArgumentException("Use HTTPS or an explicit IPv4 loopback SSH forward");
        if(token==null||!token.matches("[0-9a-f]{64}"))throw new IllegalArgumentException("Expected 64 lowercase hex control token");
        this.token=token;this.base=URI.create(endpoint.toString().endsWith("/")?endpoint.toString():endpoint+"/");
        http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).followRedirects(HttpClient.Redirect.NEVER)
                .proxy(ProxySelector.of(null)).build();
    }
    private static final class Limited implements HttpResponse.BodySubscriber<byte[]> {
        private final HttpResponse.BodySubscriber<byte[]> delegate=HttpResponse.BodySubscribers.ofByteArray();
        private Flow.Subscription subscription;private long count;
        public CompletionStage<byte[]> getBody(){return delegate.getBody();}
        public void onSubscribe(Flow.Subscription s){subscription=s;delegate.onSubscribe(s);}
        public void onNext(List<ByteBuffer> buffers){
            for(ByteBuffer b:buffers)count+=b.remaining();
            if(count>MAX_RESPONSE){subscription.cancel();delegate.onError(new IOException("Colony response exceeds limit"));return;}
            delegate.onNext(buffers);
        }
        public void onError(Throwable t){delegate.onError(t);}
        public void onComplete(){delegate.onComplete();}
    }
    private HttpRequest.Builder request(String action){
        return HttpRequest.newBuilder(base.resolve("v1/"+action)).timeout(Duration.ofSeconds(15))
                .header("Authorization","Bearer "+token).header("Accept","application/json");
    }
    private HttpResponse<byte[]> send(HttpRequest request)throws IOException,InterruptedException{
        var future=http.sendAsync(request,info->new Limited());
        try{return future.get(20,TimeUnit.SECONDS);}
        catch(TimeoutException e){future.cancel(true);throw new IOException("Colony request timed out",e);}
        catch(InterruptedException e){future.cancel(true);throw e;}
        catch(ExecutionException e){throw new IOException("Colony connection failed",e.getCause());}
    }
    private static Map<String,Object> object(byte[] bytes)throws IOException{
        try{
            Map<?,?> raw=AntWorkspace.map(Json.read(AntWorkspace.utf8(bytes)));
            Map<String,Object> result=new LinkedHashMap<>();
            raw.forEach((k,v)->result.put(String.valueOf(k),v));return Collections.unmodifiableMap(result);
        }catch(IllegalArgumentException e){throw new IOException("Invalid colony reply",e);}
    }
    public synchronized Map<String,Object> refresh()throws IOException,InterruptedException{
        var builder=request("status");if(etag!=null)builder.header("If-None-Match",etag);
        var response=send(builder.GET().build());
        if(response.statusCode()==304&&cached!=null)return cached;
        if(response.statusCode()!=200)throw new IOException("Colony status HTTP "+response.statusCode());
        var row=object(response.body());String next=AntWorkspace.text(row,"instance");
        if(!UUID.fromString(next).toString().equals(next))throw new IOException("Invalid server instance");
        if(!(row.get("status") instanceof Map<?,?>))throw new IOException("Invalid status");
        instance=next;etag=response.headers().firstValue("ETag").orElse(null);cached=row;
        return row;
    }
    public synchronized Command prepare(String action,Map<String,Object> payload){
        if(instance==null)throw new IllegalStateException("Connect to colony first");
        if(!AntColonyServer.CONTROLS.contains(action))throw new IllegalArgumentException("Unknown colony action");
        AntColonyServer.validate(action,payload);
        String body=Json.write(payload);
        if(body.getBytes(StandardCharsets.UTF_8).length>AntColonyServer.MAX_BODY)throw new IllegalArgumentException("Command too large");
        return new Command(action,instance,UUID.randomUUID().toString(),body);
    }
    /** Caller retains the same Command after ambiguous network errors; never
     * create a fresh key automatically or replay against a changed instance. */
    public synchronized void execute(Command command)throws IOException,InterruptedException{
        if(!Objects.equals(instance,command.instance()))throw new IOException("Server instance changed; reconcile before reauthorizing");
        if(!AntColonyServer.CONTROLS.contains(command.action())||!UUID.fromString(command.key()).toString().equals(command.key()))
            throw new IllegalArgumentException("Invalid command");
        var response=send(request(command.action()).header("X-Forban-Instance",command.instance())
                .header("Idempotency-Key",command.key()).header("Content-Type","application/json")
                .POST(HttpRequest.BodyPublishers.ofString(command.body(),StandardCharsets.UTF_8)).build());
        if(response.statusCode()!=200)throw new IOException("Colony command HTTP "+response.statusCode());
        var row=object(response.body());
        if(!command.instance().equals(row.get("instance"))||!Boolean.TRUE.equals(row.get("accepted")))
            throw new IOException("Command outcome not confirmed");
    }
}
