package capabilities;

import shared.Json;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import static capabilities.AntWorkspace.*;

/** Private continuation evidence; only the normal writer may propose source. */
final class AntNativeHistory {
    static final String FILE="native-history.json";
    static final int MAX_RECORDS=24, MAX_BYTES=3*1024*1024, PROMPT_CHARS=32000;
    private final Path folder;
    private final Set<String> destinations;
    private final List<Map<String,Object>> entries=new ArrayList<>();

    AntNativeHistory(Path folder,List<String> destinations)throws IOException{
        this.folder=folder;this.destinations=Set.copyOf(destinations);
        Path file=folder.resolve(FILE);
        if(Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)){
            for(Object item:list(readJson(file).get("entries"))){
                Map<?,?> raw=map(item);
                if(!(raw.get("destination") instanceof String p)||!allowed(p))continue;
                var row=new LinkedHashMap<String,Object>();
                for(String key:List.of("destination","kind","reason","source","source_sha256","reasoning","reasoning_tokens","finish_reason","max_output_tokens","diagnostics","candidate"))
                    if(raw.get(key) instanceof String||raw.get(key) instanceof Number)row.put(key,raw.get(key));
                if(row.containsKey("kind"))entries.add(row);
            }
            trim();
        }
    }
    private boolean allowed(String path){return path.isEmpty()||destinations.contains(path);}
    static void carry(Path prior,Path folder)throws IOException{
        Path file=prior.resolve(FILE);
        if(Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS))
            atomic(folder.resolve(FILE),bounded(file,MAX_BYTES));
    }
    private void trim(){
        while(entries.size()>MAX_RECORDS)entries.remove(0);
        while(!entries.isEmpty()&&Json.write(Map.of("entries",entries)).getBytes(StandardCharsets.UTF_8).length+1>MAX_BYTES)
            entries.remove(0);
    }
    private void save()throws IOException{trim();json(folder.resolve(FILE),Map.of("entries",entries));}
    private void add(Map<String,Object> row){
        if(!allowed(value(row.get("destination"))))return;
        entries.removeIf(old->old.equals(row));
        entries.add(row);if(entries.size()>MAX_RECORDS)entries.remove(0);
    }
    private static String value(Object o){return o instanceof String s?s:"";}
    static String excerpt(String s,int cap){
        if(s.length()<=cap)return s;
        if(cap<40)return s.substring(0,Math.max(0,cap));
        String marker="\n[... excerpt omitted ...]\n";
        int n=cap-marker.length(),first=n/3;
        return s.substring(0,first)+marker+s.substring(s.length()-(n-first));
    }
    static String reasoning(Map<?,?> response){
        if(!(response.get("choices") instanceof List<?> choices)||choices.isEmpty()||
            !(choices.get(0) instanceof Map<?,?> choice)||!(choice.get("message") instanceof Map<?,?> message))return "";
        String result=value(message.get("reasoning"));
        if(result.isBlank())result=value(message.get("reasoning_content"));
        if(!result.isBlank())return result;
        // Encrypted provider state is not readable prose. Keep it in the
        // original archive, not in a subsequent model's source context.
        StringBuilder out=new StringBuilder();
        if(message.get("reasoning_details") instanceof List<?> details)for(Object item:details){
            if(!(item instanceof Map<?,?> detail))continue;
            if(value(detail.get("type")).toLowerCase(Locale.ROOT).contains("encrypted"))continue;
            String text=value(detail.get("text"));if(text.isBlank())text=value(detail.get("summary"));
            if(!text.isBlank())out.append(text).append('\n');
        }
        return out.toString();
    }
    static Long reasoningTokens(Map<?,?> response){
        if(!(response.get("usage") instanceof Map<?,?> usage))return null;
        if(usage.get("completion_tokens_details") instanceof Map<?,?> details&&details.get("reasoning_tokens") instanceof Number n)
            return Math.max(0,n.longValue());
        return usage.get("reasoning_tokens") instanceof Number n?Math.max(0,n.longValue()):null;
    }
    private static String visible(Map<?,?> response){
        try{return AntInference.content(response);}catch(IllegalArgumentException ignored){return "";}
    }
    private static Map<String,Object> row(String path,String kind,String reason,String source){
        var out=new LinkedHashMap<String,Object>();
        out.put("destination",path);out.put("kind",kind);out.put("reason",excerpt(reason,2000));
        out.put("source_sha256",digestText(source));out.put("source",excerpt(source,256000));
        return out;
    }
    private static Map<String,Object> responseRow(String target,Map<?,?> response,String kind,String reason,int allowance){
        var out=row(target,kind,reason,visible(response));
        out.put("finish_reason",AntInference.finishReason(response));out.put("max_output_tokens",allowance);
        out.put("reasoning",excerpt(reasoning(response),256000));
        Long tokens=reasoningTokens(response);if(tokens!=null)out.put("reasoning_tokens",tokens);
        return out;
    }
    void response(String target,Map<?,?> response,String kind,String reason,int allowance)throws IOException{
        add(responseRow(target,response,kind,reason,allowance));save();
    }
    void compiled(AntWorkspace ws,Map<?,?> feedback,String phase)throws Exception{
        if(!"failed".equals(feedback.get("status")))return;
        String candidate=ws.changeFingerprint();
        String diagnostics=excerpt(value(feedback.get("diagnostics")),12000);
        // Diagnostics concern the combined candidate, not necessarily each
        // individual file. Record the precise versions present at failure.
        for(String path:new TreeSet<>(destinations)){
            if(!ws.changes.containsKey(path))continue;
            byte[] data=ws.current(path);if(data==null)continue;
            var out=row(path,"compiler_failure",phase+" candidate failed compilation",utf8(data));
            out.put("diagnostics",diagnostics);out.put("candidate",candidate);add(out);
        }
        save();
    }
    boolean hasCheckpoint(){return Files.isRegularFile(folder.resolve(FILE),LinkOption.NOFOLLOW_LINKS);}
    /**
     * Recover prior paid conversations once when upgrading. Only follow the
     * existing job's continuation chain; never search unrelated user logs.
     */
    void recoverPrior(Path prior,Path attempts,Path archiveDir,String jobId)throws IOException{
        if(hasCheckpoint()||prior==null)return;
        var chain=new ArrayList<Path>();var seen=new HashSet<Path>();
        Path p=prior;
        while(p!=null&&chain.size()<6&&seen.add(p)){
            chain.add(p);
            Path link=p.resolve("continuation.json");
            if(!Files.isRegularFile(link,LinkOption.NOFOLLOW_LINKS))break;
            String prev=value(readJson(link).get("previous_attempt"));
            if(prev.isBlank())break;
            try{p=AntContinuation.prior(attempts,prev);}catch(IOException e){break;}
        }
        Collections.reverse(chain);
        for(Path attempt:chain){
            Path archive=archiveDir.resolve("native-"+attempt.getFileName()+".jsonl");
            if(Files.isRegularFile(archive,LinkOption.NOFOLLOW_LINKS)&&Files.size(archive)<=32L*1024*1024)
                recoverArchive(archive,jobId);
        }
        save();
    }
    void recoverArchive(Path archive,String jobId)throws IOException{
        boolean sameJob=false;String target="";int allowance=0;
        Map<String,Object> pending=null;
        try(BufferedReader reader=Files.newBufferedReader(archive,StandardCharsets.UTF_8)){
            String line;
            while((line=reader.readLine())!=null){
                if(line.length()>8*1024*1024)continue;
                Map<?,?> event;
                try{event=map(Json.read(line));}catch(IllegalArgumentException malformed){continue;}
                String type=value(event.get("event"));
                if(type.equals("job_start")){
                    if(event.get("job") instanceof Map<?,?> job)sameJob=jobId.equals(job.get("id"));
                    continue;
                }
                if(!sameJob)continue;
                if(type.equals("native_assignment")){
                    if(pending!=null){add(pending);pending=null;}
                    target=value(event.get("destination"));
                }else if(type.equals("request")){
                    if(pending!=null){add(pending);pending=null;}
                    if(event.get("body") instanceof Map<?,?> body)allowance=(int)num(body.get("max_tokens"));
                }else if(type.equals("response")&&allowed(target)){
                    if(pending!=null){add(pending);pending=null;}
                    try{
                        var reply=map(Json.read(value(event.get("raw"))));
                        pending=responseRow(target,reply,target.isEmpty()?"legacy_response":"prior_response",
                            "Recovered paid response; acceptance not inferred",allowance);
                    }catch(IllegalArgumentException ignored){}
                }else if(pending!=null&&type.equals("invalid_native_source")){
                    pending.put("kind","output_rejection");
                    pending.put("reason",excerpt(value(event.get("reason")),2000));
                }else if(pending!=null&&type.equals("native_source_staged")){
                    pending.put("kind","source_staged");
                    pending.put("reason","Previously staged source; not proof of successful compilation");
                }else if(pending!=null&&type.equals("verification")&&event.get("result") instanceof Map<?,?> result&&"failed".equals(result.get("status"))){
                    pending.put("diagnostics",excerpt(value(result.get("diagnostics")),12000));
                    pending.put("candidate",value(event.get("fingerprint")));
                    // Recorded diagnostic belongs to the entire candidate.
                }
            }
        }
        if(pending!=null)add(pending);
    }
    String prompt(String target){
        if(entries.isEmpty())return "";
        List<Map<String,Object>> selected=new ArrayList<>();
        // Prefer the same destination, then include relevant companion and
        // legacy attempts. Keep source and reasoning excerpts independently
        // bounded so one failed response cannot consume the entire prompt.
        for(int pass=0;pass<2;pass++)for(int i=entries.size()-1;i>=0&&selected.size()<6;i--){
            var row=entries.get(i);
            if(target.equals(row.get("destination"))==(pass==0))selected.add(row);
        }
        StringBuilder out=new StringBuilder();
        for(var row:selected){
            String metadata="\n--- Earlier attempt: "+value(row.get("destination"))+" / "+value(row.get("kind"))+" ---\n"+
                "Outcome: "+excerpt(value(row.get("reason")),800)+"\nFinish: "+value(row.get("finish_reason"))+
                "\nProvider reasoning tokens: "+row.getOrDefault("reasoning_tokens","not reported")+
                "\nOutput allowance: "+row.getOrDefault("max_output_tokens","not recorded")+"\n";
            if(out.length()+metadata.length()>PROMPT_CHARS)break;
            int room=Math.min(9000,PROMPT_CHARS-out.length()-metadata.length());
            if(room<400)break;
            out.append(metadata);
            String diagnostics=value(row.get("diagnostics")),source=value(row.get("source")),reasoning=value(row.get("reasoning"));
            int share=Math.max(0,room-150);
            int diagnosticBudget=diagnostics.isBlank()?0:Math.min(1800,share/4);
            int available=share-diagnosticBudget;
            int sourceBudget=source.isBlank()?0:reasoning.isBlank()?available:available/2;
            int reasoningBudget=available-sourceBudget;
            if(!diagnostics.isBlank())out.append("Candidate compiler diagnostics:\n").append(excerpt(diagnostics,diagnosticBudget)).append('\n');
            if(!source.isBlank())out.append("Earlier visible output (may be rejected or incomplete):\n").append(excerpt(source,sourceBudget)).append('\n');
            if(!reasoning.isBlank())out.append("Provider-returned reasoning (unverified working notes):\n").append(excerpt(reasoning,reasoningBudget)).append('\n');
        }
        return excerpt(out.toString(),PROMPT_CHARS);
    }
}
