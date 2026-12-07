package chatterbox;

import java.io.IOException;
import java.net.URI;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import static chatterbox.Json.*;

final class ModelCatalog {
    record Model(String id,String name,Double input,Double output) {
        public String toString(){return id+"  |  "+price(input)+" in / "+price(output)+" out";}
    }
    static String price(Double d){return d==null?"?":String.format(Locale.ROOT,"$%.4f",d).replaceFirst("0+$","").replaceFirst("\\.$","");}
    static Double number(Object x){try{double d=Double.parseDouble(String.valueOf(x));return Double.isFinite(d)&&d>=0?d:null;}catch(Exception e){return null;}}
    static Double perMillion(Object x){Double d=number(x);return d==null?null:d*1_000_000;}
    record Capabilities(Set<String> parameters, boolean optionalReasoning, boolean mandatoryReasoning) {}
    volatile Map<String,Capabilities> capabilities=Map.of();
    final Path cache; volatile Map<String,Model> entries=Map.of(); volatile String updated="Not loaded";
    ModelCatalog(Path cache){this.cache=cache;try{if(Files.isRegularFile(cache)){var c=Json.read(cache);load(c);updated=s(c,"fetched_at","Cached catalog");}}catch(Exception ignored){}}
    static boolean family(String id,String name){String x=(id+" "+name).toLowerCase(Locale.ROOT);return id.startsWith("deepseek/")||id.startsWith("anthropic/")||id.startsWith("openai/")||id.startsWith("moonshotai/")||x.contains("deepseek")||x.contains("claude")||x.contains("chatgpt")||x.contains("kimi");}
    void load(Map<String,Object> response){var models=new TreeMap<String,Model>();var caps=new HashMap<String,Capabilities>();for(Object item:list(response.get("data"))){var m=map(item);String id=s(m,"id"),name=s(m,"name",id);if(id.isBlank())continue;
        if(m.get("architecture") instanceof Map<?,?>){var a=map(m.get("architecture"));if(a.get("output_modalities") instanceof List<?> outputs&&!outputs.contains("text"))continue;}
        var params=new HashSet<String>();if(m.get("supported_parameters") instanceof List<?> a)for(Object x:a)if(x instanceof String v)params.add(v);
        var reasoning=m.get("reasoning") instanceof Map<?,?>?map(m.get("reasoning")):obj();
        boolean mandatory=b(reasoning,"mandatory");boolean optional=Boolean.FALSE.equals(reasoning.get("mandatory"))||reasoning.get("supported_efforts") instanceof List<?> a&&a.contains("none");
        caps.put(id,new Capabilities(Set.copyOf(params),optional,mandatory));
        var p=m.get("pricing") instanceof Map<?,?>?map(m.get("pricing")):obj();models.put(id,new Model(id,name,perMillion(p.get("prompt")),perMillion(p.get("completion"))));}
        entries=Collections.unmodifiableMap(models);capabilities=Map.copyOf(caps);
    }
    void refresh(ProviderTransport http)throws Exception{if(!http.available())throw new IOException("Provider unavailable in offline host mode");var res=http.prepare(URI.create("https://openrouter.ai/api/v1/models"),Duration.ofSeconds(25),Map.of(),null).text();if(res.statusCode()!=200)throw new IOException("Catalog HTTP "+res.statusCode());var data=map(parse(res.body()));data.put("fetched_at",Instant.now().toString());load(data);if(entries.isEmpty())throw new IOException("Empty text model catalog");Json.write(cache,data);updated=s(data,"fetched_at");}
    boolean jsonMode(String id){var c=capabilities.get(id);return c!=null&&(c.parameters().contains("response_format")||c.parameters().contains("structured_outputs"))||id.startsWith("deepseek/deepseek-v4-flash");}
    boolean reasoningOff(String id){var c=capabilities.get(id);return (c==null||!c.mandatoryReasoning())&&(id.startsWith("deepseek/deepseek-v4-flash")||c!=null&&c.optionalReasoning());}
    Model model(String id){return entries.getOrDefault(id,new Model(id,id,null,null));}
    List<Model> choices(String current){var out=new ArrayList<Model>();for(var m:entries.values())if(family(m.id(),m.name())||m.id().equals(current))out.add(m);if(!current.isBlank()&&!entries.containsKey(current))out.add(model(current));return out;}
}
