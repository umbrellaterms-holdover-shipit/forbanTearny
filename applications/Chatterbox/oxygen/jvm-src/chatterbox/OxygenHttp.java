package chatterbox;

import com.sun.net.httpserver.*;
import java.io.*;
import java.net.*;
import java.nio.charset.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
import static chatterbox.Json.*;
import static chatterbox.ApiRequests.*;
import static chatterbox.OxygenResources.*;

/** Versioned loopback boundary. No GUI or provider transport lives here. */
final class OxygenHttp implements AutoCloseable {
    private final OxygenResources resources;
    private final byte[] authorization;
    private final HttpServer server;
    private final ThreadPoolExecutor workers;
    OxygenHttp(OxygenRuntime runtime,int port,String token)throws IOException{
        if(port<0||port>65535||!token.matches("[0-9a-f]{64}"))throw new IllegalArgumentException("Invalid local API configuration");
        resources=runtime.resources();
        authorization=("Bearer "+token).getBytes(StandardCharsets.US_ASCII);
        server=HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"),port),32);
        workers=new ThreadPoolExecutor(8,8,0,TimeUnit.SECONDS,new ArrayBlockingQueue<>(64),
                Thread.ofVirtual().name("oxygen-http-",0).factory(),new ThreadPoolExecutor.AbortPolicy());
        server.setExecutor(workers);server.createContext("/",this::handle);
        try{server.start();}catch(RuntimeException ex){server.stop(0);workers.shutdownNow();throw ex;}
    }
    int port(){return server.getAddress().getPort();}
    String instance(){return resources.instance();}
    private boolean authenticated(HttpExchange x){
        var values=x.getRequestHeaders().get("Authorization");
        return values!=null&&values.size()==1&&MessageDigest.isEqual(authorization,values.getFirst().getBytes(StandardCharsets.UTF_8));
    }
    private boolean localHost(HttpExchange x){
        var values=x.getRequestHeaders().get("Host");
        if(values==null||values.size()!=1)return false;
        String host=values.getFirst().toLowerCase(Locale.ROOT);
        return host.equals("127.0.0.1:"+port())||host.equals("localhost:"+port());
    }
    private static String decode(String raw)throws Problem{
        try{return URLDecoder.decode(raw,StandardCharsets.UTF_8);}
        catch(IllegalArgumentException ex){throw bad("Malformed query encoding");}
    }
    private static Map<String,Object> query(URI uri)throws Problem{
        var out=obj();String raw=uri.getRawQuery();
        if(raw==null||raw.isEmpty())return out;
        if(raw.length()>8192)throw bad("Query too long");
        for(String item:raw.split("&",-1)){
            String[] pair=item.split("=",2);
            if(pair.length!=2)throw bad("Expected query key=value");
            String key=decode(pair[0]);
            if(out.putIfAbsent(key,decode(pair[1]))!=null)throw bad("Duplicate query parameter");
        }
        return out;
    }
    private static String body(HttpExchange x)throws IOException{
        String type=x.getRequestHeaders().getFirst("Content-Type");
        if(type==null||!type.split(";",2)[0].strip().equalsIgnoreCase("application/json"))throw new Problem(415,"unsupported_media_type","Expected application/json");
        return decodeBody(x.getRequestBody().readNBytes(MAX_BODY+1));
    }
    private void handle(HttpExchange x){
        try{
            Reply reply;
            try{
                if(!x.getRemoteAddress().getAddress().isLoopbackAddress()||!localHost(x))
                    throw new Problem(403,"local_only","Local API accepts loopback host only");
                if(BrowserAssets.serve(x))return;
                if(!authenticated(x))throw new Problem(401,"unauthorized","A valid API bearer token is required");
                var expected=x.getRequestHeaders().get("X-Oxygen-Stream");
                if(expected!=null&&expected.size()!=1)throw new Problem(409,"vault_identity_changed","Client vault identity no longer matches");
                String stream=expected==null?null:expected.getFirst();
                URI uri=x.getRequestURI();String route=uri.getRawPath(),method=x.getRequestMethod();
                validateRoute(route);
                if(method.equals("GET")&&route.equals("/v1/speech/audio")){audio(x,query(uri),stream);return;}
                if(method.equals("GET"))reply=resources.dispatch(method,route,query(uri),null,null,stream);
                else if(method.equals("POST")||method.equals("PUT")){
                    if(uri.getRawQuery()!=null)throw bad("Write requests do not accept query parameters");
                    String raw=body(x);var id=x.getRequestHeaders().get("Idempotency-Key");
                    if(id==null||id.size()!=1)throw bad("Write requires one Idempotency-Key header");
                    reply=resources.dispatch(method,route,Map.of(),raw,id.getFirst(),stream);
                }else reply=resources.dispatch(method,route,Map.of(),null,null,stream);
            }catch(IOException|RuntimeException ex){reply=failure(ex);}
            send(x,reply);
        }catch(IOException ignored){/* A disconnected client is not a cancellation command. */}
        finally{x.close();}
    }
    private void send(HttpExchange x,Reply reply)throws IOException{
        byte[] bytes=stringify(reply.body()).getBytes(StandardCharsets.UTF_8);
        var h=x.getResponseHeaders();h.set("Content-Type","application/json; charset=utf-8");
        h.set("Cache-Control","no-store");h.set("X-Content-Type-Options","nosniff");
        if(reply.status()==401)h.set("WWW-Authenticate","Bearer");
        x.sendResponseHeaders(reply.status(),bytes.length);x.getResponseBody().write(bytes);
    }
    private void audio(HttpExchange x,Map<String,Object> query,String stream)throws IOException{
        byte[] wav=resources.audio(query,stream);
        var h=x.getResponseHeaders();h.set("Content-Type","audio/wav");h.set("Cache-Control","no-store");
        h.set("X-Content-Type-Options","nosniff");x.sendResponseHeaders(200,wav.length);x.getResponseBody().write(wav);
    }
    private boolean closed;
    @Override public synchronized void close(){
        if(closed)return;server.stop(1);Shutdown.drain(workers,10,"HTTP handlers");closed=true;
    }
}
