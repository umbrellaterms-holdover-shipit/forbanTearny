package tests;

import capabilities.NativeCorpus;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/** Supervisor acceptance: preserve observable indexing behavior during optimization. */
public final class SupervisorCorpusIndexIoTest {
    private static final int COUNT=12;
    private static void check(boolean condition,String detail){
        if(!condition)throw new AssertionError(detail);
    }
    private static long count(Map<String,Object> report,String key){
        return ((Number)report.get(key)).longValue();
    }
    private static Map<String,Object> scan(NativeCorpus corpus,Path source)throws Exception{
        var last=new AtomicReference<Map<String,Object>>();
        corpus.scan(source,last::set,()->false);
        var result=last.get();
        check(result!=null&&Boolean.FALSE.equals(result.get("running")),"Missing terminal scan report");
        check(count(result,"errors")==0,"Scan error: "+result);
        return result;
    }
    private static String word(int i){return "orchard"+(char)('a'+i);}
    public static void main(String[] args)throws Exception{
        Path root=Files.createTempDirectory("supervisor-corpus-");
        try{
            Path input=Files.createDirectory(root.resolve("notes")),index=root.resolve("index");
            for(int i=0;i<COUNT;i++)Files.writeString(input.resolve("note"+i+".txt"),
                word(i)+" apple river stone. A sufficiently long synthetic passage for the index.\n");
            var corpus=new NativeCorpus(index);
            check(count(scan(corpus,input),"indexed")==COUNT,"Initial scan must index every source");
            // Warm the real catalog cache before measuring unchanged work.
            check(count(corpus.stats(),"files")==COUNT,"Incorrect initial catalog");
            Path manifests=index.resolve("sources").toAbsolutePath().normalize();
            List<Path> files;
            try(var stream=Files.list(manifests)){files=stream.filter(p->p.toString().endsWith(".json")).sorted().toList();}
            check(files.size()==COUNT,"Fixture manifest count");
            byte[] revision=Files.readAllBytes(index.resolve("revision"));
            Map<Path,byte[]> before=new LinkedHashMap<>();
            for(Path p:files)before.put(p,Files.readAllBytes(p));
            Map<String,Object> report=scan(corpus,input);
            check(count(report,"unchanged")==COUNT&&count(report,"indexed")==0,"Unchanged rescan did not skip all sources");
            check(Arrays.equals(revision,Files.readAllBytes(index.resolve("revision"))),"Unchanged rescan published a new revision");
            for(var entry:before.entrySet())check(Arrays.equals(entry.getValue(),Files.readAllBytes(entry.getKey())),"Unchanged source manifest modified");
            // Existing results must survive the optimization.
            for(int i=0;i<COUNT;i++)check(!corpus.search(word(i),10).isEmpty(),"Lost existing source "+i);
            Path changed=input.resolve("note0.txt");
            Files.writeString(changed,"replacementviolet amber lake. A new and longer synthetic passage to replace the old source entirely.\n");
            check(count(scan(corpus,input),"indexed")==1,"One modified file must be reindexed");
            check(corpus.search(word(0),10).isEmpty(),"Old source still searchable after replacement");
            check(!corpus.search("replacementviolet",10).isEmpty(),"Replacement not searchable");
            var reopen=new NativeCorpus(index);
            check(count(reopen.stats(),"files")==COUNT,"Reopened catalog incorrect");
            check(!reopen.search("replacementviolet",10).isEmpty(),"Replacement not visible from second instance");
            // Cancel before importing a new file. Published results must remain.
            Path extra=input.resolve("extra.txt");
            Files.writeString(extra,"cancelledturquoise pond. A synthetic passage that must not be published.");
            AtomicBoolean cancel=new AtomicBoolean();
            reopen.scan(extra,p->{if(count(p,"found")>0)cancel.set(true);},cancel::get);
            check(reopen.search("cancelledturquoise",10).isEmpty(),"Cancelled source was published");
            check(!reopen.search("replacementviolet",10).isEmpty(),"Cancellation lost prior source");
            System.out.println("Supervisor corpus acceptance passed; rescan, replacement and cancellation");
        }finally{
            try(var stream=Files.walk(root)){for(Path p:stream.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(p);}
        }
    }
}
