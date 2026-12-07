import capabilities.NativeCorpus;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.SwingUtilities;

/** Synthetic-only repeatable baseline. Run main in IDEA; no private corpus or network. */
public final class NativeCorpusBenchmark {
    static final int FILES=96, PARAGRAPHS=48, QUERIES=24;
    static long ms(long ns){return TimeUnit.NANOSECONDS.toMillis(ns);}
    static String marker(int n){return "marker"+(char)('a'+n/26)+(char)('a'+n%26);}
    static long percentile(List<Long> values,double p){
        if(values.isEmpty())return -1;
        var sorted=new ArrayList<>(values);Collections.sort(sorted);
        return sorted.get(Math.max(0,(int)Math.ceil(p*sorted.size())-1));
    }
    static void check(boolean b,String reason){if(!b)throw new AssertionError(reason);}
    static long heap(){Runtime r=Runtime.getRuntime();return r.totalMemory()-r.freeMemory();}
    public static void main(String[] args)throws Exception{
        Path temp=Files.createTempDirectory("corpus-benchmark");
        ScheduledExecutorService ticker=Executors.newSingleThreadScheduledExecutor();
        ExecutorService scanThread=Executors.newSingleThreadExecutor();
        AtomicBoolean pending=new AtomicBoolean();
        List<Long> beats=Collections.synchronizedList(new ArrayList<>());
        try{
            Path input=Files.createDirectory(temp.resolve("texts"));
            for(int i=0;i<FILES;i++){
                StringBuilder b=new StringBuilder();
                for(int j=0;j<PARAGRAPHS;j++){
                    b.append(marker(i)).append(" river garden water passage ")
                     .append(j).append(" synthetic benchmark repeated terms.\n\n");
                }
                Files.writeString(input.resolve("note-"+i+".md"),b);
            }
            SwingUtilities.invokeAndWait(()->{});
            ticker.scheduleAtFixedRate(()->{
                if(pending.compareAndSet(false,true)){
                    long start=System.nanoTime();
                    SwingUtilities.invokeLater(()->{
                        beats.add(System.nanoTime()-start);pending.set(false);
                    });
                }
            },0,20,TimeUnit.MILLISECONDS);
            NativeCorpus writer=new NativeCorpus(temp.resolve("index"));
            NativeCorpus reader=new NativeCorpus(temp.resolve("index"));
            long initialHeap=heap(),start=System.nanoTime();
            Future<?> scan=scanThread.submit(()->{
                try{writer.scan(input,m->{},()->Thread.currentThread().isInterrupted());}
                catch(Exception ex){throw new CompletionException(ex);}
            });
            List<Long> concurrent=new ArrayList<>();
            int probes=0;
            while(!scan.isDone()&&probes++<100){
                long q=System.nanoTime();reader.search(marker(0),10);
                concurrent.add(System.nanoTime()-q);
                Thread.sleep(20);
            }
            scan.get(120,TimeUnit.SECONDS);
            long indexNs=System.nanoTime()-start;
            ticker.shutdownNow();
            SwingUtilities.invokeAndWait(()->{});
            check(((Number)writer.stats().get("files")).intValue()==FILES,"source count");
            List<Long> first=new ArrayList<>(),warm=new ArrayList<>();
            for(int i=1;i<=QUERIES;i++){
                String query=marker(i)+" river";
                long q=System.nanoTime();var a=reader.search(query,10);first.add(System.nanoTime()-q);
                check(!a.isEmpty(),"expected hit "+i);
                q=System.nanoTime();var b=reader.search(query,10);warm.add(System.nanoTime()-q);
                check(a.equals(b),"cached results differ");
                check(reader.passage(a.get(0).get("id")).get("body").toString().contains(marker(i)),"provenance");
            }
            check(reader.search("nonexistentzzmarker",10).isEmpty(),"absent term");
            System.out.printf(Locale.ROOT,"files=%d input_paragraphs=%d index_ms=%d files_per_second=%.2f%n",
                FILES,FILES*PARAGRAPHS,ms(indexNs),FILES*1e9/indexNs);
            System.out.printf("first_query_p50_ms=%d first_query_p95_ms=%d warm_p95_ms=%d%n",
                ms(percentile(first,.50)),ms(percentile(first,.95)),ms(percentile(warm,.95)));
            System.out.printf("concurrent_queries=%d concurrent_p95_ns=%d edt_samples=%d edt_p95_ns=%d heap_delta_bytes=%d%n",
                concurrent.size(),percentile(concurrent,.95),beats.size(),percentile(beats,.95),heap()-initialHeap);
            System.out.println("First-query measurements are not OS-cache-cold; heap delta is not peak memory.");
            System.out.println("NativeCorpusBenchmark completed; compare identical fixture and environment before/after.");
        }finally{
            ticker.shutdownNow();scanThread.shutdownNow();
            if(!scanThread.awaitTermination(10,TimeUnit.SECONDS)){
                System.err.println("Scan still stopping; synthetic temporary directory retained.");
            }else try(var paths=Files.walk(temp)){
                for(Path path:paths.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(path);
            }
        }
    }
}
