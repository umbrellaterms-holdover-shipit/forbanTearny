package chatterbox;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import static chatterbox.Json.*;

/** Immutable, content-addressed intellectual dispositions, not execution capabilities.
    Versions are owner-local files; lifecycle flags are separate from immutable content. */
final class AgentGenomes {
    static final int MAX_VERSIONS=256,MAX_BYTES=32768;
    static final Set<String> TRAITS=Set.of("ordinary","generated","synthesis","long_source","code");
    private final Vault vault;
    private final Path root;
    AgentGenomes(Vault vault){this.vault=vault;root=vault.meta.resolve("agent-work").resolve("genomes");}
    record Genome(String id,String name,String parent,String prompt,Map<String,Integer> tendencies){
        Map<String,Object> body(){return obj("version",1,"name",name,"parent",parent,"prompt",prompt,"tendencies",new TreeMap<>(tendencies));}
        Map<String,Object> snapshot(){return obj("id",id,"body",body());}
        String guidance(){return prompt;}
        int preference(String path){
            String kind=path.startsWith("Guidebooks/Precipitated-")?"synthesis":path.startsWith("Nests/")||path.startsWith("Guidebooks/")||path.startsWith("Investigations/")?"generated":
                path.startsWith("Imported/")?"long_source":path.endsWith(".md")?"ordinary":"code";
            return tendencies.getOrDefault(kind,0);
        }
        double weight(String path){return Math.pow(1.35,preference(path));}
        List<String> order(Collection<String> paths){
            // Stable preference within existing eligible ordering; never add or exclude a resource.
            return paths.stream().sorted(Comparator.comparingInt(this::preference).reversed()).toList();
        }
    }
    private static String field(Map<String,Object> row,String key,int max,boolean blank)throws IOException{
        if(!(row.get(key) instanceof String t)||t.length()>max||(!blank&&t.isBlank()))throw new IOException("Invalid genome "+key);
        return t;
    }
    static Genome decode(Map<String,Object> body)throws IOException{
        if(!body.keySet().equals(Set.of("version","name","parent","prompt","tendencies"))||n(body,"version",0)!=1)throw new IOException("Unknown genome schema or authority field");
        String name=field(body,"name",80,false),parent=field(body,"parent",64,true),prompt=field(body,"prompt",1200,false);
        if(name.contains("\n")||name.contains("\r")||(!parent.isBlank()&&!parent.matches("[0-9a-f]{64}")))throw new IOException("Invalid genome identity");
        if(!(body.get("tendencies") instanceof Map<?,?>))throw new IOException("Invalid tendencies");
        var weights=new TreeMap<String,Integer>();
        for(var e:map(body.get("tendencies")).entrySet()){
            if(!TRAITS.contains(e.getKey())||!(e.getValue() instanceof Number value)||value.doubleValue()!=value.intValue()||value.intValue()<-4||value.intValue()>4)
                throw new IOException("Invalid bounded intellectual preference");
            weights.put(e.getKey(),value.intValue());
        }
        var canonical=obj("version",1,"name",name,"parent",parent,"prompt",prompt,"tendencies",weights);
        return new Genome(Vault.hash(stringify(canonical)),name,parent,prompt,Collections.unmodifiableMap(weights));
    }
    static Genome snapshot(Object raw)throws IOException{
        if(!(raw instanceof Map<?,?>))throw new IOException("Missing genome snapshot");
        var row=map(raw);var g=decode(map(row.get("body")));
        if(!g.id().equals(s(row,"id")))throw new IOException("Genome snapshot checksum mismatch");
        return g;
    }
    private Path safe(Path path)throws IOException{
        if(!path.normalize().startsWith(root))throw new IOException("Genome path outside storage");
        for(Path p=path;!p.equals(vault.root);p=p.getParent())if(Files.isSymbolicLink(p))throw new IOException("Linked genome storage excluded");
        return path;
    }
    private static String id(String id)throws IOException{if(!id.matches("[0-9a-f]{64}"))throw new IOException("Invalid genome ID");return id;}
    private Path version(String id)throws IOException{return safe(root.resolve(id(id)+".json"));}
    private Path flags()throws IOException{return safe(root.resolve("lifecycle.json"));}
    private static Map<String,Object> readBounded(Path p)throws IOException{
        if(!Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS)||Files.size(p)>MAX_BYTES)throw new IOException("Genome record missing or oversized");
        try(var in=Files.newInputStream(p,LinkOption.NOFOLLOW_LINKS)){
            byte[] bytes=in.readNBytes(MAX_BYTES+1);if(bytes.length>MAX_BYTES)throw new IOException("Genome record too large");
            return map(parse(java.nio.charset.StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString()));
        }catch(IllegalArgumentException ex){throw new IOException("Malformed genome",ex);}
    }
    boolean exists(String id)throws IOException{return Files.exists(version(id),LinkOption.NOFOLLOW_LINKS);}
    Genome get(String id)throws IOException{
        var g=snapshot(readBounded(version(id)));if(!g.id().equals(id))throw new IOException("Genome filename checksum mismatch");return g;
    }
    private Map<String,Object> lifecycle()throws IOException{
        Path path=flags();if(!Files.exists(path,LinkOption.NOFOLLOW_LINKS))return obj();
        var data=readBounded(path);
        if(n(data,"version",0)!=1||!(data.get("flags") instanceof Map<?,?>))throw new IOException("Invalid genome lifecycle");
        var rows=map(data.get("flags"));
        if(rows.size()>MAX_VERSIONS)throw new IOException("Genome lifecycle bound exceeded");
        for(var e:rows.entrySet())if(!e.getKey().matches("[0-9a-f]{64}")||!Set.of("disabled","retired").contains(e.getValue()))throw new IOException("Invalid genome lifecycle flag");
        return rows;
    }
    Genome enabled(String id)throws IOException{
        synchronized(vault){var g=get(id);if(lifecycle().containsKey(id))throw new IOException("Genome disabled or retired for new work");return g;}
    }
    /** Trusted host-only creation; no model action exposes this method yet. */
    Genome register(Map<String,Object> body)throws IOException{
        synchronized(vault){
            var g=decode(body);if(!g.parent().isBlank())get(g.parent());
            Path path=version(g.id());if(Files.exists(path,LinkOption.NOFOLLOW_LINKS))return get(g.id());
            Path dir=safe(root);
            if(Files.isDirectory(dir,LinkOption.NOFOLLOW_LINKS))try(var stream=Files.newDirectoryStream(dir,"*.json")){
                int count=0;for(Path p:stream)if(!p.getFileName().toString().equals("lifecycle.json")&&++count>=MAX_VERSIONS)throw new IOException("Genome capacity reached");
            }
            write(path,g.snapshot());return g;
        }
    }
    void setStatus(String id,String status)throws IOException{
        synchronized(vault){
            get(id);var rows=lifecycle();
            if(!Set.of("enabled","disabled","retired").contains(status))throw new IOException("Unknown genome status");
            if("retired".equals(rows.get(id))&&!status.equals("retired"))throw new IOException("Retired genome is historical only");
            if(status.equals("enabled"))rows.remove(id);else rows.put(id,status);
            write(flags(),obj("version",1,"flags",rows));
        }
    }
    static Map<String,Object> body(String name,String parent,String prompt,Map<String,Object> tendencies){
        return obj("version",1,"name",name,"parent",parent,"prompt",prompt,"tendencies",tendencies);
    }
    List<Genome> activeBootstrap()throws IOException{
        synchronized(vault){var all=bootstrap();var flags=lifecycle();return all.stream().filter(g->!flags.containsKey(g.id())).toList();}
    }
    private static List<Map<String,Object>> bootstrapBodies(){
        return List.of(
            body("Explorer","","Favor unexpected connections and unexplored sources. Preserve uncertainty.",obj("ordinary",2,"long_source",3,"synthesis",-1)),
            body("Challenger","","Examine conclusions for both supporting and contrary evidence. A sound conclusion is a valid result.",obj("synthesis",4,"generated",2)),
            body("Consolidator","","Connect distinct findings, retain contradictions, and look for coherent synthesis without unnecessary publication.",obj("generated",4,"synthesis",3,"ordinary",1)),
            body("Observer","","Notice overlooked concrete details and distinguish observation from inference.",obj("ordinary",3,"long_source",2)));
    }
    List<Genome> bootstrap()throws IOException{
        var result=new ArrayList<Genome>();for(var body:bootstrapBodies())result.add(register(body));return List.copyOf(result);
    }
    List<Object> bootstrapCatalog()throws IOException{
        synchronized(vault){var result=arr();var flags=lifecycle();for(var body:bootstrapBodies()){
            var genome=decode(body);if(exists(genome.id())){get(genome.id());result.add(obj("id",genome.id(),"name",genome.name(),"status",flags.getOrDefault(genome.id(),"enabled"),"tendencies",genome.tendencies()));}
        }return result;}
    }
    static boolean managed(String reference){return reference.matches("[0-9a-f]{64}");}
}
