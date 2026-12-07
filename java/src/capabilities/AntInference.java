package capabilities;

import shared.Json;
import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.*;
import java.util.*;

import static java.nio.file.StandardOpenOption.*;
import static capabilities.AntWorkspace.*;

/** Native HTTPS and a durable, bounded admission ledger. No authorization headers in archives. */
final class AntInference {
    static final String DEFAULT_MODEL="deepseek/deepseek-v4-flash";
    static final long RESERVE=10000L;
    private final Path calls,archiveRoot;
    private final HttpClient client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15))
        .followRedirects(HttpClient.Redirect.NEVER).build();
    private final String arm=UUID.randomUUID().toString();
    private final long cap;
    private final String apiKey,model;
    private long spent,reserved,callsMade,unknown;

    AntInference(Path root,Path local,String model,double budget)throws Exception{
        this.model=model;this.cap=Math.round(budget*1_000_000);this.apiKey=key(root);
        calls=local.resolve("calls");archiveRoot=root.resolve("telemetry/conversations");
        Files.createDirectories(calls);Files.createDirectories(archiveRoot);
        try(var paths=Files.list(calls)){
            for(Path p:paths.filter(x->x.getFileName().toString().endsWith(".json")).toList()){
                Map<?,?> m=readJson(p);
                if(!"known".equals(m.get("state"))){
                    unknown++;
                    if("pending".equals(m.get("state"))){
                        Map<String,Object> row=new LinkedHashMap<>();m.forEach((k,v)->row.put(String.valueOf(k),v));
                        row.put("state","unknown");json(p,row);
                    }
                }
            }
        }
        // The retired Python ledger cannot be read with standard Java. Archived
        // request/reply records are checked for uncertain legacy charges below.
        try(var paths=Files.list(archiveRoot)){
            for(Path p:paths.filter(x->x.getFileName().toString().endsWith(".jsonl")).toList()){
                if(p.getFileName().toString().startsWith("native-"))continue;
                Set<String> unresolved=new HashSet<>();
                try(var lines=Files.lines(p,StandardCharsets.UTF_8)){
                    var iterator=lines.iterator();
                    while(iterator.hasNext()){
                        String line=iterator.next();
                        try{
                            Map<?,?> event=map(Json.read(line));Object id=event.get("request_id");
                            if(!(id instanceof String rid))continue;
                            if("request".equals(event.get("event")))unresolved.add(rid);
                            if("response".equals(event.get("event"))&&cost(event.get("response"))!=null)unresolved.remove(rid);
                        }catch(RuntimeException ignored){/* interrupted or legacy record */}
                    }
                }
                unknown+=unresolved.size();
            }
        }
    }
    static String key(Path root)throws IOException{
        String env=System.getenv("OPENROUTER_API_KEY");if(env!=null&&!env.isBlank())return env.strip();
        // Read the existing [llm] key_file setting, with the repo's default.
        // No general TOML parser needed for the supported simple string setting.
        String filename="openrouter.key";Path cfg=root.resolve("config.toml");
        if(Files.isRegularFile(cfg)){
            boolean section=false;
            for(String line:utf8(bounded(cfg,256000)).split("\\R")){
                line=line.strip();if(line.startsWith("[")){section=line.equals("[llm]");continue;}
                if(section&&line.matches("key_file\\s*=.*")){
                    var matcher=java.util.regex.Pattern.compile("key_file\\s*=\\s*(['\"])(.*?)\\1\\s*(?:#.*)?").matcher(line);
                    if(!matcher.matches())throw new IOException("Unsupported llm.key_file syntax");
                    filename=matcher.group(2);break;
                }
            }
        }
        Path file=root.resolve(filename).normalize();
        return Files.isRegularFile(file)?utf8(bounded(file,8192)).strip():"";
    }
    synchronized Map<String,Object> metrics(){return Map.of("calls",callsMade,"spent",spent,"reserved",reserved,"unknown",unknown,"cap",cap);}
    synchronized boolean available(){return !apiKey.isBlank()&&unknown==0&&callsMade<128&&spent+reserved+RESERVE<=cap;}
    String unavailable(){
        synchronized(this){if(apiKey.isBlank())return "Configure existing OpenRouter key";if(unknown>0)return "Unknown charge; paid work paused";return "Estimated run allowance exhausted";}
    }
    synchronized String reserve(String job)throws Exception{
        if(!available())throw new IOException(unavailable());
        String id=UUID.randomUUID().toString();
        json(calls.resolve(id+".json"),Map.of("id",id,"job",job,"arm",arm,"state","pending","reserve",RESERVE));
        reserved+=RESERVE;callsMade++;return id;
    }
    static Long cost(Object raw){
        if(!(raw instanceof Map<?,?> response)||!(response.get("usage") instanceof Map<?,?> usage)||!(usage.get("cost") instanceof Number n))return null;
        double v=n.doubleValue();if(!Double.isFinite(v)||v<0||v>1000000)return null;return (long)Math.ceil(v*1_000_000);
    }
    synchronized void settle(String id,Long cost)throws Exception{
        Path p=calls.resolve(id+".json");
        Map<?,?> prior=readJson(p);
        if(!"pending".equals(prior.get("state")))return;
        Map<String,Object> row=new LinkedHashMap<>();prior.forEach((k,v)->row.put(String.valueOf(k),v));
        row.put("state",cost==null?"unknown":"known");if(cost!=null)row.put("cost",cost);
        json(p,row);reserved-=RESERVE;
        if(cost==null)unknown++;else spent+=cost;
    }
    Path archive(String attempt){return archiveRoot.resolve("native-"+attempt+".jsonl");}
    static void append(Path path,Map<String,?> data)throws IOException{
        Files.createDirectories(path.getParent());
        Map<String,Object> row=new LinkedHashMap<>();row.put("utc",Instant.now().toString());row.putAll(data);
        byte[] bytes=(Json.write(row)+"\n").getBytes(StandardCharsets.UTF_8);
        try(FileChannel c=FileChannel.open(path,CREATE,WRITE,APPEND)){ByteBuffer b=ByteBuffer.wrap(bytes);while(b.hasRemaining())c.write(b);c.force(true);}
    }
    Map<?,?> call(String job,Path archive,List<Map<String,String>> messages)throws Exception{
        Map<String,Object> request=Map.of("model",model,"messages",messages,"max_tokens",4096,"temperature",.2,
            "usage",Map.of("include",true),"response_format",Map.of("type","json_object"));
        String id=reserve(job);
        boolean dispatched=false,settled=false;
        try{
            append(archive,Map.of("event","request","request_id",id,"body",request));
            HttpRequest http=HttpRequest.newBuilder(URI.create("https://openrouter.ai/api/v1/chat/completions"))
                .timeout(Duration.ofSeconds(90)).header("Authorization","Bearer "+apiKey).header("Content-Type","application/json")
                .header("X-Title","forbanTearny Worker Ant").POST(HttpRequest.BodyPublishers.ofString(Json.write(request))).build();
            dispatched=true;
            HttpResponse<String> reply=client.send(http,HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            // Preserve the entire returned body, even if invalid JSON or HTTP error.
            append(archive,Map.of("event","response","request_id",id,"http_status",reply.statusCode(),"raw",reply.body()));
            Map<?,?> response=map(Json.read(reply.body()));
            Long charge=cost(response);settle(id,charge);settled=true;
            if(charge==null)throw new IOException("Provider did not report cost; paid work paused");
            if(reply.statusCode()<200||reply.statusCode()>=300||response.containsKey("error"))throw new IOException("Provider rejected request");
            return response;
        }catch(Exception e){
            try{append(archive,Map.of("event","request_error","request_id",id,"type",e.getClass().getSimpleName(),
                "message",String.valueOf(e.getMessage()).replace(apiKey,"<redacted>")));}
            finally{if(!settled)settle(id,dispatched?null:0L);}
            throw e;
        }
    }
    static String content(Map<?,?> response){
        List<?> choices=list(response.get("choices"));if(choices.isEmpty())throw new IllegalArgumentException("No model choice");
        Map<?,?> message=map(map(choices.get(0)).get("message"));return text(message.get("content"));
    }
}
