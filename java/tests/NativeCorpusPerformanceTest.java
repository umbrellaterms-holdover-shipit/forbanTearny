import capabilities.NativeCorpus;
import shared.Json;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CancellationException;

/** Correctness checks for optimized and legacy metadata plus a local timing probe. */
public final class NativeCorpusPerformanceTest {
    static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
    static void time(String name,long start){System.out.printf(Locale.ROOT,"%s: %.1f ms%n",name,(System.nanoTime()-start)/1e6);}
    static Set<String> ids(List<Map<String,Object>> hits){
        Set<String> result=new HashSet<>();for(var hit:hits)result.add(String.valueOf(hit.get("id")));return result;
    }
    @SuppressWarnings("unchecked")
    static void removeAccelerators(Path index)throws Exception{
        try(var files=Files.list(index.resolve("sources"))){
            for(Path file:files.filter(p->p.toString().endsWith(".json")).toList()){
                Map<String,Object> manifest=(Map<String,Object>)Json.read(Files.readString(file));
                for(Object value:(List<?>)manifest.get("segments")){
                    Map<String,Object> segment=(Map<String,Object>)value;
                    segment.remove("route");segment.remove("lengths");
                }
                Files.writeString(file,Json.write(manifest));
            }
        }
        Files.writeString(index.resolve("revision"),UUID.randomUUID().toString());
    }
    public static void main(String[] args)throws Exception{
        Path temp=Files.createTempDirectory("native-corpus-performance");
        try{
            Path source=Files.createDirectory(temp.resolve("notes")),index=temp.resolve("index");
            for(int i=0;i<300;i++)Files.writeString(source.resolve("note-"+i+".txt"),
                i<9?"Water travels toward the ocean. Sapphire roots. note "+i:"A garden of leaves and stones. note "+i);
            // Force multiple segment flushes with a synthetic, repeated text source.
            Files.writeString(source.resolve("large.txt"),("A flowering garden beside a stone path. ".repeat(145)+"\n").repeat(540));
            NativeCorpus repo=new NativeCorpus(index);
            long start=System.nanoTime();repo.scan(source,m->{},()->false);time("Index synthetic corpus",start);
            check(((Number)repo.stats().get("files")).intValue()==301,"all files indexed");
            start=System.nanoTime();var first=repo.search("sapphire",40);time("First rare query",start);
            check(first.size()==9,"route has no false negatives");
            start=System.nanoTime();check(ids(repo.search("sapphire",40)).equals(ids(first)),"warm results");time("Repeated query",start);
            check(repo.search("\"sapphire roots\"",40).size()==9,"phrase unchanged");
            check(repo.search("\"roots sapphire\"",40).isEmpty(),"phrase order");
            start=System.nanoTime();check(!repo.search("garden",40).isEmpty(),"common term");time("Common query",start);
            removeAccelerators(index);
            var old=repo.search("sapphire",40);
            check(ids(old).equals(ids(first)),"legacy manifest fallback");
            start=System.nanoTime();repo.optimize(m->{},()->false);time("Optimize existing index",start);
            check(ids(repo.search("sapphire",40)).equals(ids(first)),"optimization preserves passage ids");
            check(repo.passage(first.get(0).get("id")).get("body").toString().contains("Sapphire roots"),"provenance");
            try{repo.search("sapphire",40,()->true);throw new AssertionError("cancelled query ran");}catch(CancellationException expected){}
            NativeCorpus second=new NativeCorpus(index);
            Files.writeString(source.resolve("note-0.txt"),"New turquoise mountain.");
            second.scan(source,m->{},()->false);
            check(repo.search("sapphire",40).size()==8&&repo.search("turquoise",40).size()==1,"shared cache invalidation");
            second.forget(source.toRealPath().toString());
            check(repo.search("sapphire",40).isEmpty()&&Files.exists(source.resolve("note-0.txt")),"forget invalidates without deleting originals");
            System.out.println("Corpus performance and compatibility checks passed.");
        }finally{try(var files=Files.walk(temp)){for(Path p:files.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(p);}}
    }
}
