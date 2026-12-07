package chatterbox;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import static chatterbox.Json.*;

/** Explicit headless configuration. Machine files and secrets are not vault data. */
record OxygenConfig(Path vault,Path profile,Map<String,Object> settings) {
    private static final Set<String> ENGINE=Set.of(
        "mock","detailed_logs","inference_concurrency","activity_workers","activity_capacity","model","navigation_model","novelty_model","turn_limit",
        "fast_wander","fast_turn_limit","note_context_chars","max_calls_per_job",
        "max_output_tokens","retry_invalid_reply","retry_output_tokens","request_context_chars",
        "disable_reasoning","short_question_percent","shorten_overlong_questions");
    private static final Set<String> SPEECH=Set.of("tts_engine","models_dir","piper_exe",
        "piper_model","sherpa_exe","kokoro_bundle","kokoro_model","speaker_id",
        "sapi_voice","piper_speaker","bundled_audio");
    OxygenConfig{
        settings=Map.copyOf(settings);
    }
    private static Path canonical(Path path)throws IOException{
        Path absolute=path.toAbsolutePath().normalize();
        if(Files.exists(absolute,LinkOption.NOFOLLOW_LINKS))return absolute.toRealPath();
        Path parent=absolute.getParent();
        return parent==null?absolute:canonical(parent).resolve(absolute.getFileName());
    }
    private static Path resolve(Path base,String value)throws IOException{
        return canonical(base.resolve(value));
    }
    private static void collect(Map<String,Object> out,Object value,Set<String> allowed,String name)throws IOException{
        if(value==null)return;
        if(!(value instanceof Map<?,?>))throw new IOException("Expected object: "+name);
        for(var e:map(value).entrySet()){
            if(!allowed.contains(e.getKey()))throw new IOException("Unsupported "+name+" setting: "+e.getKey());
            if(!(e.getValue() instanceof String||e.getValue() instanceof Boolean||e.getValue() instanceof Number))
                throw new IOException("Invalid "+name+" setting: "+e.getKey());
            out.put(e.getKey(),e.getValue());
        }
    }
    static OxygenConfig load(Path file)throws IOException{
        Path config=canonical(file);
        Map<String,Object> raw;
        try{raw=read(config);}catch(IllegalArgumentException ex){throw new IOException("Invalid Oxygen configuration JSON",ex);}
        return validate(config,raw);
    }
    static OxygenConfig validate(Path file,Map<String,Object> raw)throws IOException{
        Path config=canonical(file);
        if(!Set.of("vault","profile","engine","speech").containsAll(raw.keySet()))
            throw new IOException("Only vault, profile, engine and speech are allowed in Oxygen configuration; keep API keys in the machine credential file or environment");
        if(s(raw,"vault").isBlank())throw new IOException("Set vault to an explicit path in oxygen.json");
        Path base=config.getParent(),vault=resolve(base,s(raw,"vault"));
        Path profile=resolve(base,s(raw,"profile",Path.of(System.getProperty("user.home"),".oxygen").toString()));
        if(profile.startsWith(vault)||config.startsWith(vault))
            throw new IOException("Oxygen configuration and machine profile must be outside the vault");
        var settings=obj();
        collect(settings,raw.get("engine"),ENGINE,"engine");
        collect(settings,raw.get("speech"),SPEECH,"speech");
        try{ConcurrencySettings.from(settings);}catch(IllegalArgumentException ex){throw new IOException("Invalid concurrency settings: "+ex.getMessage(),ex);}
        // Legacy AppDefaults also adds presentation defaults; they are not accepted in this file.
        return new OxygenConfig(vault,profile,settings);
    }
    Credentials credentials()throws IOException{
        Path key=canonical(profile.resolve("openrouter.key"));
        if(key.startsWith(vault))throw new IOException("Credential must be outside vault");
        return new Credentials(key);
    }
}
