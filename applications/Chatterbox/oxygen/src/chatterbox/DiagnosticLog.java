package chatterbox;

import java.io.IOException;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import static chatterbox.Json.*;

/** Persistent, per-session diagnostics. Private note text is opt-in. */
final class DiagnosticLog {
    final Path file;
    volatile boolean detailed,containsPrivateContent;
    volatile String secret="",failure="";
    DiagnosticLog(Path dir,boolean detailed)throws IOException{
        this.detailed=detailed;this.containsPrivateContent=detailed;Files.createDirectories(dir);
        file=Files.createTempFile(dir,"wander-", ".jsonl");
    }
    String redact(String text){String key=secret;return (key.isBlank()?text:text.replace(key,"[REDACTED]")).replaceAll("(?i)sk-or-[a-z0-9_-]+","[REDACTED]");}
    synchronized void write(String event,Object... fields){
        if(detailed)containsPrivateContent=true;var row=obj(fields);row.put("time",Instant.now().toString());row.put("event",event);
        try{PortableFiles.writeString(file,redact(stringify(row))+"\n",StandardOpenOption.APPEND);}
        catch(IOException ex){failure="Diagnostic log write failed: "+ex.getClass().getSimpleName();System.err.println(failure);}
    }
    void trace(String wander,String kind,String title,String detail,long millis){
        // Titles may contain note names, queries or generated questions.
        write("trace","wander",wander,"kind",kind,"elapsed_ms",millis,"detail_chars",detail.length(),"title",detailed?title:null,"detail",detailed?detail:null);
    }
    void exception(String where,Throwable ex){
        write("exception","where",where,"class",ex.getClass().getName(),"stack",Arrays.stream(ex.getStackTrace()).limit(40).map(StackTraceElement::toString).toList(),"message",detailed?ex.getMessage():null);
    }
    /** A bounded, content-free report, even when detailed logging is enabled. */
    synchronized String safeReport()throws IOException{
        var allowed=Set.of("event","time","wander","mode","model","navigation_model","novelty_model","java","os","key_present","http_status","valid","elapsed_ms","phase","attempt","calls","paused","kind","detail_chars","input_chars","system_chars","max_tokens","json_mode","reasoning_disabled_requested","reasoning_tokens","content_chars","finish_reason","reason","retry","generation_id","response_chars","where","class","stack","start","end","document_chars","sample_chars","accepted","compared","action","target_hash","candidate_hash","disable_reasoning","max_output_tokens","retry_invalid_reply","retry_output_tokens");
        var lines=new ArrayDeque<String>();
        try(var reader=Files.newBufferedReader(file)){String line;while((line=reader.readLine())!=null){try{var row=map(parse(line));var clean=new LinkedHashMap<String,Object>();for(var e:row.entrySet())if(allowed.contains(e.getKey()))clean.put(e.getKey(),e.getValue());
            if(row.get("usage") instanceof Map<?,?>){var usage=map(row.get("usage"));var totals=obj();for(String k:List.of("prompt_tokens","completion_tokens","total_tokens","cost"))if(usage.get(k) instanceof Number)totals.put(k,usage.get(k));if(usage.get("completion_tokens_details") instanceof Map<?,?>){var details=map(usage.get("completion_tokens_details"));if(details.get("reasoning_tokens") instanceof Number)totals.put("reasoning_tokens",details.get("reasoning_tokens"));}clean.put("usage",totals);}
            lines.addLast(redact(stringify(clean)));while(lines.size()>200)lines.removeFirst();}catch(RuntimeException ignored){}}}
        return String.join("\n",lines)+"\n";
    }
    synchronized void export(Path destination)throws IOException{Files.copy(file,destination,StandardCopyOption.REPLACE_EXISTING);}
}
