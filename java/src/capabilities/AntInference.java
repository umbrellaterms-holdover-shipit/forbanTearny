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
    static final int DEFAULT_OUTPUT_TOKENS=8192,MAX_OUTPUT_TOKENS=131072;
    private final int outputTokens;
    private long spent,reserved,callsMade,unknown,priorUnknown,estimated,reconciled;

    AntInference(Path root,Path local,String model,double budget)throws Exception{
        this(root,local,model,budget,DEFAULT_OUTPUT_TOKENS);
    }
    AntInference(Path root,Path local,String model,double budget,int outputTokens)throws Exception{
        if(outputTokens<512||outputTokens>MAX_OUTPUT_TOKENS)throw new IllegalArgumentException("Output token allowance must be 512–131072");
        this.outputTokens=outputTokens;
        this.model=model;this.cap=Math.round(budget*1_000_000);this.apiKey=key(root);
        calls=local.resolve("calls");archiveRoot=root.resolve("telemetry/conversations");
        Files.createDirectories(calls);Files.createDirectories(archiveRoot);
        Map<String,Path> unsettled=new HashMap<>();
        try(var paths=Files.list(calls)){
            for(Path p:paths.filter(x->x.getFileName().toString().endsWith(".json")).toList()){
                Map<?,?> m=readJson(p);
                if(!"known".equals(m.get("state")))unsettled.put(text(m,"id"),p);
            }
        }
        // The provider response is archived before settlement. An interrupted
        // write can therefore leave a valid charge in the archive but no receipt.
        Map<String,Long> recovered=new HashMap<>();Set<String> inconsistent=new HashSet<>();
        Set<String> legacyUnresolved=new HashSet<>();
        try(var paths=Files.list(archiveRoot)){
            for(Path p:paths.filter(x->x.getFileName().toString().endsWith(".jsonl")&&
                Files.isRegularFile(x,LinkOption.NOFOLLOW_LINKS)).toList()){
                boolean nativeLog=p.getFileName().toString().startsWith("native-");
                if(nativeLog&&unsettled.isEmpty())continue;
                // Archives are never pruned. Oversized logs remain unresolved,
                // rather than risking unbounded recovery memory on startup.
                if(Files.size(p)>32L*1024*1024)continue;
                Set<String> pending=new HashSet<>();
                try(var lines=Files.lines(p,StandardCharsets.UTF_8)){
                    var iterator=lines.iterator();
                    while(iterator.hasNext()){
                        try{
                            Map<?,?> event=map(Json.read(iterator.next()));Object id=event.get("request_id");
                            if(!(id instanceof String rid))continue;
                            if(!nativeLog&&"request".equals(event.get("event")))pending.add(rid);
                            if(!"response".equals(event.get("event")))continue;
                            Long charge=archivedCost(event);
                            if(charge==null)continue;
                            pending.remove(rid);
                            if(unsettled.containsKey(rid)){
                                Long previous=recovered.putIfAbsent(rid,charge);
                                if(previous!=null&&!previous.equals(charge))inconsistent.add(rid);
                            }
                        }catch(IllegalArgumentException ignored){/* incomplete or invalid archive line */}
                    }
                }catch(java.io.UncheckedIOException ignored){/* preserve unresolved state */}
                if(!nativeLog)legacyUnresolved.addAll(pending);
            }
        }
        for(var e:unsettled.entrySet()){
            Map<?,?> old=readJson(e.getValue());
            Map<String,Object> row=new LinkedHashMap<>();old.forEach((k,v)->row.put(String.valueOf(k),v));
            Long charge=inconsistent.contains(e.getKey())?null:recovered.get(e.getKey());
            if(charge!=null){
                row.put("state","known");row.put("cost",charge);row.put("reconciled_from","conversation_archive");reconciled++;
            }else{
                row.put("state","unknown");priorUnknown++;
            }
            json(e.getValue(),row);
        }
        legacyUnresolved.removeAll(unsettled.keySet());priorUnknown+=legacyUnresolved.size();
    }
    static Long archivedCost(Map<?,?> event){
        Object raw=event.get("raw");
        if(raw instanceof String body){
            try{return cost(Json.read(body));}catch(IllegalArgumentException ex){return null;}
        }
        return cost(event.get("response"));
    }
    static String key(Path root)throws IOException{return shared.PlaygroundCredentials.openRouterKey(root);}
    synchronized Map<String,Object> metrics(){return Map.of("calls",callsMade,"spent",spent,"reserved",reserved,"unknown",unknown,"prior_unknown",priorUnknown,"estimated",estimated,"reconciled",reconciled,"cap",cap);}
    synchronized boolean available(){return !apiKey.isBlank()&&spent+estimated+reserved+RESERVE<=cap;}
    String unavailable(){
        synchronized(this){if(apiKey.isBlank())return "Set your OpenRouter key in Playground Settings, then Drain and Wake again";return "Estimated run allowance exhausted (including unpriced requests)";}
    }
    String reportArm(){return arm;}
    synchronized String reserve(String job)throws Exception{return reserve(job,"");}
    synchronized String reserve(String job,String attempt)throws Exception{
        if(!available())throw new IOException(unavailable());
        String id=UUID.randomUUID().toString();
        Map<String,Object> row=new LinkedHashMap<>(Map.of("id",id,"job",job,"arm",arm,"state","pending","reserve",RESERVE));
        if(AntManagementReport.attemptId(attempt))row.put("attempt",attempt);
        json(calls.resolve(id+".json"),row);
        reserved+=RESERVE;callsMade++;return id;
    }
    static Long cost(Object raw){
        if(!(raw instanceof Map<?,?> response)||!(response.get("usage") instanceof Map<?,?> usage)||!(usage.get("cost") instanceof Number n))return null;
        double v=n.doubleValue();if(!Double.isFinite(v)||v<0||v>1000000)return null;return (long)Math.ceil(v*1_000_000);
    }
    synchronized void settle(String id,Long cost)throws Exception{settle(id,cost,null);}
    synchronized void settle(String id,Long cost,Integer httpStatus)throws Exception{
        Path p=calls.resolve(id+".json");
        Map<?,?> prior=readJson(p);
        if(!"pending".equals(prior.get("state")))return;
        Map<String,Object> row=new LinkedHashMap<>();prior.forEach((k,v)->row.put(String.valueOf(k),v));
        row.put("state",cost==null?"unknown":"known");if(cost!=null)row.put("cost",cost);
        if(httpStatus!=null&&httpStatus>=100&&httpStatus<=599)row.put("http_status",httpStatus);
        json(p,row);reserved-=RESERVE;
        if(cost==null){unknown++;estimated+=RESERVE;}else spent+=cost;
    }
    Path archive(String attempt){return archiveRoot.resolve("native-"+attempt+".jsonl");}
    static void append(Path path,Map<String,?> data)throws IOException{
        Files.createDirectories(path.getParent());
        Map<String,Object> row=new LinkedHashMap<>();row.put("utc",Instant.now().toString());row.putAll(data);
        byte[] bytes=(Json.write(row)+"\n").getBytes(StandardCharsets.UTF_8);
        try(FileChannel c=FileChannel.open(path,CREATE,WRITE,APPEND)){ByteBuffer b=ByteBuffer.wrap(bytes);while(b.hasRemaining())c.write(b);c.force(true);}
    }
    static Map<String,Object> requestBody(String model,List<Map<String,String>> messages,int outputTokens,boolean nativeSource){
        return requestBody(model,messages,outputTokens,nativeSource,true);
    }
    static Map<String,Object> requestBody(String model,List<Map<String,String>> messages,int outputTokens,boolean nativeSource,boolean reasoning){
        Map<String,Object> request=new LinkedHashMap<>();
        request.put("model",model);request.put("messages",messages);request.put("max_tokens",outputTokens);
        request.put("temperature",.2);request.put("reasoning",reasoning?Map.of("effort","low"):Map.of("enabled",false));
        request.put("usage",Map.of("include",true));
        if(!nativeSource)request.put("response_format",Map.of("type","json_object"));
        return request;
    }
    Map<?,?> call(String job,Path archive,List<Map<String,String>> messages)throws Exception{
        return call(job,archive,messages,false);
    }
    Map<?,?> call(String job,Path archive,List<Map<String,String>> messages,boolean nativeSource)throws Exception{
        return call(job,archive,messages,nativeSource,true);
    }
    Map<?,?> call(String job,Path archive,List<Map<String,String>> messages,boolean nativeSource,boolean reasoning)throws Exception{
        Map<String,Object> request=requestBody(model,messages,outputTokens,nativeSource,reasoning);
        String name=archive.getFileName().toString();
        String attempt=name.startsWith("native-")&&name.endsWith(".jsonl")?name.substring(7,name.length()-6):"";
        String id=reserve(job,attempt);
        boolean dispatched=false,settled=false;
        try{
            append(archive,Map.of("event","request","request_id",id,"body",request));
            HttpRequest http=HttpRequest.newBuilder(URI.create("https://openrouter.ai/api/v1/chat/completions"))
                .timeout(Duration.ofSeconds(outputTokens>8192?300:90)).header("Authorization","Bearer "+apiKey).header("Content-Type","application/json")
                .header("X-Title","forbanTearny Worker Ant").POST(HttpRequest.BodyPublishers.ofString(Json.write(request))).build();
            dispatched=true;
            HttpResponse<String> reply=client.send(http,HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            // Preserve the entire returned body, even if invalid JSON or HTTP error.
            append(archive,Map.of("event","response","request_id",id,"http_status",reply.statusCode(),"raw",reply.body()));
            Map<?,?> response=map(Json.read(reply.body()));
            Long charge=cost(response);settle(id,charge,reply.statusCode());settled=true;
            // Missing cost is estimated against this arm; a usable reply is
            // still usable. Never claim an estimated charge is provider-confirmed.
            if(reply.statusCode()<200||reply.statusCode()>=300||response.containsKey("error"))throw new IOException("Provider rejected request");
            return response;
        }catch(Exception e){
            try{append(archive,Map.of("event","request_error","request_id",id,"type",e.getClass().getSimpleName(),
                "message",String.valueOf(e.getMessage()).replace(apiKey,"<redacted>")));}
            finally{if(!settled)settle(id,dispatched?null:0L);}
            throw e;
        }
    }
    static String finishReason(Map<?,?> response){
        Object choices=response.get("choices");if(choices instanceof List<?> l&&!l.isEmpty()&&l.get(0) instanceof Map<?,?> m)return String.valueOf(m.get("finish_reason"));
        return "unknown";
    }
    static String content(Map<?,?> response){
        List<?> choices=list(response.get("choices"));if(choices.isEmpty())throw new IllegalArgumentException("No model choice");
        Map<?,?> message=map(map(choices.get(0)).get("message"));return text(message.get("content"));
    }
}
