package capabilities;

import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

/** Loopback only, no real colony, repository, model calls or provider credentials. */
public final class AntColonyServerTest {
    static void check(boolean condition,String message){if(!condition)throw new AssertionError(message);}
    public static void main(String[] args)throws Exception{
        String token="a".repeat(64);
        AtomicInteger calls=new AtomicInteger();
        var backend=new AntColonyServer.Backend(){
            public Map<String,Object> snapshot(){
                return Map.of("state","running","revision","1".repeat(40),"limit",16,
                    "jobs",List.of(Map.of("status","applied","objective","PRIVATE_SOURCE")),
                    "active",List.of(Map.of("id","example","phase","thinking","calls",3,"detail","PRIVATE_DETAIL")),
                    "budget",Map.of("spent",12,"secret","PRIVATE_TOKEN"),"waiting_reason","PRIVATE_PATH");
            }
            public void command(String action,Map<?,?> payload){calls.incrementAndGet();}
        };
        try(var server=new AntColonyServer(0,token,backend,()->{})){
            server.start();
            URI endpoint=URI.create("http://127.0.0.1:"+server.port());
            var remote=new AntColonyRemote(endpoint,token);
            var status=remote.refresh();
            check(!shared.Json.write(status).contains("PRIVATE_"),"Status leaks raw source");
            check(remote.refresh()==status,"Unchanged status should reuse cached response");
            check(calls.get()==0,"Status never starts work");
            var cmd=remote.prepare("pause",Map.of());
            remote.execute(cmd);remote.execute(cmd);
            check(calls.get()==1,"Same command must execute once");
            HttpClient http=HttpClient.newHttpClient();
            var unauthorized=http.send(HttpRequest.newBuilder(endpoint.resolve("/v1/status")).GET().build(),HttpResponse.BodyHandlers.ofString());
            check(unauthorized.statusCode()==401,"Token required");
            var conflict=http.send(HttpRequest.newBuilder(endpoint.resolve("/v1/resume"))
                    .header("Authorization","Bearer "+token).header("X-Forban-Instance",cmd.instance())
                    .header("Idempotency-Key",cmd.key()).header("Content-Type","application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("{}")).build(),HttpResponse.BodyHandlers.ofString());
            check(conflict.statusCode()==409&&calls.get()==1,"Conflicting reuse must be refused");
            var stale=http.send(HttpRequest.newBuilder(endpoint.resolve("/v1/pause"))
                    .header("Authorization","Bearer "+token).header("X-Forban-Instance",UUID.randomUUID().toString())
                    .header("Idempotency-Key",UUID.randomUUID().toString()).header("Content-Type","application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("{}")).build(),HttpResponse.BodyHandlers.ofString());
            check(stale.statusCode()==409&&calls.get()==1,"Stale server binding");
            try{remote.prepare("wake",Map.of());throw new AssertionError("Wake missing explicit settings accepted");}
            catch(IllegalArgumentException expected){}
            try{new AntColonyRemote(URI.create("http://example.org"),token);throw new AssertionError("Cleartext remote accepted");}
            catch(IllegalArgumentException expected){}
        }
        System.out.println("AntColonyServerTest passed");
    }
}
