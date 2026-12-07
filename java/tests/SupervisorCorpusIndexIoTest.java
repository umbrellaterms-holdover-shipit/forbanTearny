package tests;

import capabilities.NativeCorpus;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import jdk.jfr.Recording;
import jdk.jfr.consumer.RecordingFile;

/** Supervisor acceptance: measure filesystem work, not an implementation-owned counter. */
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
    private static long reads(Path recording,Path manifests)throws Exception{
        long total=0;
        try(var file=new RecordingFile(recording)){
            while(file.hasMoreEvents()){
                var e=file.readEvent();
                if(!e.getEventType().getName().equals("jdk.FileRead"))continue;
                String path=e.getString("path");
                if(path==null)continue;
                Path p=Path.of(path).toAbsolutePath().normalize();
                if(p.startsWith(manifests)&&p.toString().endsWith(".json")&&e.getLong("bytesRead")>0)total++;
            }
        }
        return total;
    }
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
            Path control=root.resolve("control.jfr"),measurement=root.resolve("measurement.jfr");
            try(Recording record=new Recording()){
                record.enable("jdk.FileRead").withThreshold(Duration.ZERO);
                record.start();
                for(Path p:files)Files.readString(p);
                record.stop();record.dump(control);
            }
            check(reads(control,manifests)>=COUNT,"File-read measurement unavailable; cannot certify improvement");
            byte[] revision=Files.readAllBytes(index.resolve("revision"));
            try(Recording record=new Recording()){
                record.enable("jdk.FileRead").withThreshold(Duration.ZERO);
                record.start();
                Map<String,Object> report=scan(corpus,input);
                record.stop();record.dump(measurement);
                check(count(report,"unchanged")==COUNT&&count(report,"indexed")==0,"Unchanged rescan did not skip all sources");
            }
            long actual=reads(measurement,manifests);
            check(Arrays.equals(revision,Files.readAllBytes(index.resolve("revision"))),"Unchanged rescan published a new revision");
            check(actual<=2,"Warm unchanged rescan performed "+actual+" manifest reads for "+COUNT+" files; expected at most 2");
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
            System.out.println("Supervisor corpus acceptance passed; warm manifest read events="+actual);
        }finally{
            try(var stream=Files.walk(root)){for(Path p:stream.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(p);}
        }
    }
}
