package capabilities;

import shared.RepositoryRoot;
import shared.Json;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;

public final class NativeResources {
    private static final Map<String,String> DEFAULTS;
    static {
        Map<String,String> d=new LinkedHashMap<>();
        d.put("assets","assets");d.put("models","apex-ignore/models");d.put("data","apex-ignore/data");
        d.put("runtime","apex-ignore/runtime");d.put("ipc","apex-ignore/runtime/ipc");
        d.put("workspace","apex-ignore/data/workspace");d.put("cache","apex-ignore/cache");d.put("secrets","apex-ignore/secrets");
        DEFAULTS=Collections.unmodifiableMap(d);
    }
    public record Inventory(Path root,Map<String,Path> paths,List<Map<String,Object>> models){}
    private Path explicit;
    public void setRoot(Path root)throws IOException{
        if(!Files.isDirectory(root))throw new IOException("Choose an existing directory");
        explicit=root.toRealPath();
    }
    private static Path expand(String path){
        if(path.equals("~"))return Path.of(System.getProperty("user.home"));
        if(path.startsWith("~/")||path.startsWith("~\\"))return Path.of(System.getProperty("user.home")).resolve(path.substring(2));
        return Path.of(path);
    }
    public Path root()throws IOException{
        if(explicit!=null)return explicit;
        String env=System.getenv("FORBANTEARNY_ROOT");
        if(env!=null&&!env.isBlank())return expand(env).toAbsolutePath().normalize();
        for(Path p=Path.of("").toAbsolutePath().normalize();p!=null;p=p.getParent())
            if(Files.isRegularFile(p.resolve("config.toml")))return p;
        return RepositoryRoot.find();
    }
    // Deliberately narrow TOML reader for the shared [paths] section.
    // Other tables are ignored; unsupported path syntax fails rather than guessing.
    public static Map<String,String> readPaths(Path config)throws IOException{
        if(!Files.exists(config))return Map.of();
        if(Files.size(config)>1024*1024)throw new IOException("Configuration exceeds 1 MiB");
        Map<String,String> result=new LinkedHashMap<>();boolean paths=false;
        Pattern header=Pattern.compile("^\\s*\\[\\s*paths\\s*]\\s*(?:#.*)?$");
        Pattern entry=Pattern.compile("^\\s*([A-Za-z0-9_-]+)\\s*=\\s*('(?:[^'\\r\\n])*'|\"(?:[^\"\\\\\\r\\n]|\\\\.)*\")\\s*(?:#.*)?$");
        for(String raw:Files.readAllLines(config)){
            String line=raw.strip();
            if(line.isEmpty()||line.startsWith("#"))continue;
            if(line.startsWith("[")){paths=header.matcher(line).matches();continue;}
            if(!paths)continue;
            Matcher m=entry.matcher(line);if(!m.matches())throw new IOException("Unsupported path assignment in config.toml [paths]");
            String key=m.group(1),quoted=m.group(2);
            String value;
            try{value=quoted.startsWith("'")?quoted.substring(1,quoted.length()-1):(String)Json.read(quoted);}
            catch(RuntimeException ex){throw new IOException("Invalid quoted path in config.toml",ex);}
            if(result.putIfAbsent(key,value)!=null)throw new IOException("Duplicate path: "+key);
        }
        return result;
    }
    public static Map<String,Path> resolve(Path root,Map<String,String> env)throws IOException{
        Map<String,String> config=readPaths(root.resolve("config.toml"));
        Map<String,Path> paths=new LinkedHashMap<>();
        for(var e:DEFAULTS.entrySet()){
            String key=e.getKey(),value=env.getOrDefault("FORBANTEARNY_"+key.toUpperCase(Locale.ROOT),config.getOrDefault(key,e.getValue()));
            if(value.isBlank())throw new IOException("Empty resource path: "+key);
            Path path=root.resolve(expand(value)).toAbsolutePath().normalize();
            if(Files.exists(path))path=path.toRealPath();
            paths.put(key,path);
        }return paths;
    }
    private static void asset(List<Map<String,Object>> rows,String engine,String model,Path... required){
        List<String> missing=new ArrayList<>();
        for(Path p:required)try{if(!Files.isRegularFile(p)||Files.size(p)==0)missing.add(p.toString());}
        catch(IOException e){missing.add(p.toString()+" (unreadable)");}
        rows.add(Map.of("engine",engine,"model",model,"available",missing.isEmpty()?"Yes":"No","missing",missing));
    }
    public static List<Map<String,Object>> models(Path dir){
        List<Map<String,Object>> rows=new ArrayList<>();
        for(String name:List.of("tiny.en","base.en","small.en","medium.en","large-v3","large-v3-turbo")){
            Path p=dir.resolve("whisper-"+name+"-ct2");asset(rows,"whisper",name,p.resolve("model.bin"),p.resolve("config.json"),p.resolve("tokenizer.json"));
        }
        for(String name:List.of("vosk-model-small-en-us-0.15","vosk-model-en-us-0.22-lgraph","vosk-model-en-us-0.22","vosk-model-en-us-0.42-gigaspeech")){
            Path p=dir.resolve(name);asset(rows,"vosk",name,p.resolve("am/final.mdl"),p.resolve("conf/model.conf"));
        }
        for(String precision:List.of("fp32","fp16","int8"))
            asset(rows,"kokoro",precision,dir.resolve("kokoro-v1.0"+(precision.equals("fp32")?"":"."+precision)+".onnx"),dir.resolve("voices-v1.0.bin"));
        for(String quality:List.of("low","medium","high")){
            String name="en_US-lessac-"+quality+".onnx";asset(rows,"piper",quality,dir.resolve(name),dir.resolve(name+".json"));
        }
        for(String name:List.of("en_core_web_sm","en_core_web_md","en_core_web_lg","en_core_web_trf"))
            rows.add(Map.of("engine","spacy","model",name,"available","Not checked","missing",List.of("Python package; native inspector does not import it")));
        return rows;
    }
    public Inventory inspect()throws IOException{
        Path r=root();Map<String,Path> p=resolve(r,System.getenv());return new Inventory(r,p,models(p.get("models")));
    }
}
