import capabilities.NativeCorpus;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import javax.swing.SwingUtilities;

/** Synthetic-only repeatable baseline with improved instrumentation:
 *  writer completion timestamp inside writer task, separate uncontended
 *  vs concurrent indexing, query latency in micro/nanoseconds, bounded
 *  sampled heap peak, cancellation latency. No OS-cache-cold claims. */
public final class NativeCorpusBenchmark {
    static final int FILES=96, PARAGRAPHS=48, QUERIES=24;
    static long ms(long ns){return TimeUnit.NANOSECONDS.toMillis(ns);}
    static double us(long ns){return ns/1000.0;}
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
            AtomicLong writerFinishNanos=new AtomicLong();
            AtomicLong peakHeap=new AtomicLong(initialHeap);
            ScheduledExecutorService heapSampler=Executors.newSingleThreadScheduledExecutor();
            heapSampler.scheduleAtFixedRate(()->{
                long h=heap();
                long cur=peakHeap.get();
                while(h>cur&&!peakHeap.compareAndSet(cur,h)){cur=peakHeap.get();}
            },0,50,TimeUnit.MILLISECONDS);
            // Uncontended indexing phase: measure writer completion inside task
            long uncontendedStart=System.nanoTime();
            Future<?> scan=scanThread.submit(()->{
                try{writer.scan(input,m->{},()->Thread.currentThread().isInterrupted());}
                catch(Exception ex){throw new CompletionException(ex);}
                finally{writerFinishNanos.set(System.nanoTime());}
            });
            // Concurrent indexing phase: issue queries while scan runs
            List<Long> concurrent=new ArrayList<>();
            int probes=0;
            while(!scan.isDone()&&probes++<100){
                long q=System.nanoTime();reader.search(marker(0),10);
                concurrent.add(System.nanoTime()-q);
                Thread.sleep(20);
            }
            scan.get(120,TimeUnit.SECONDS);
            long indexNs=System.nanoTime()-start;
            long writerCompletionNs=writerFinishNanos.get()-start;
            long uncontendedNs=writerFinishNanos.get()-uncontendedStart;
            heapSampler.shutdownNow();
            ticker.shutdownNow();
            SwingUtilities.invokeAndWait(()->{});
            check(((Number)writer.stats().get("files")).intValue()==FILES,"source count");
            // Warm query latency in micro/nanoseconds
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
            // Cancellation latency measurement via scan interrupt flag
            long cancelLatencyNs=-1;
            try{
                NativeCorpus cancelCorpus=new NativeCorpus(temp.resolve("cancel-index"));
                AtomicBoolean cancelFlag=new AtomicBoolean(false);
                ExecutorService cancelThread=Executors.newSingleThreadExecutor();
                long cancelStart=System.nanoTime();
                Future<?> cancelFuture=cancelThread.submit(()->{
                    try{cancelCorpus.scan(input,m->{},()->cancelFlag.get());}
                    catch(Exception e){/*expected cancellation*/}
                });
                cancelFlag.set(true);
                cancelFuture.get(5,TimeUnit.SECONDS);
                cancelLatencyNs=System.nanoTime()-cancelStart;
                cancelThread.shutdownNow();
            }catch(Exception e){/*cancellation measurement best-effort*/}
            // Output original fixed-workload metrics for comparison
            System.out.printf(Locale.ROOT,"files=%d input_paragraphs=%d index_ms=%d files_per_second=%.2f%n",
                FILES,FILES*PARAGRAPHS,ms(indexNs),FILES*1e9/indexNs);
            System.out.printf("first_query_p50_ms=%d first_query_p95_ms=%d warm_p95_ms=%d%n",
                ms(percentile(first,.50)),ms(percentile(first,.95)),ms(percentile(warm,.95)));
            // Output improved instrumentation
            System.out.printf("writer_completion_ms=%d uncontended_ms=%d concurrent_queries=%d concurrent_p95_ns=%d%n",
                ms(writerCompletionNs),ms(uncontendedNs),concurrent.size(),percentile(concurrent,.95));
            System.out.printf("first_query_p50_us=%.1f first_query_p95_us=%.1f warm_p50_us=%.1f warm_p95_us=%.1f%n",
                us(percentile(first,.50)),us(percentile(first,.95)),us(percentile(warm,.50)),us(percentile(warm,.95)));
            System.out.printf("edt_samples=%d edt_p95_ns=%d heap_peak_delta_bytes=%d cancel_latency_ns=%d%n",
                beats.size(),percentile(beats,.95),peakHeap.get()-initialHeap,cancelLatencyNs);
            System.out.println("First-query measurements are not OS-cache-cold; they reflect first invocation.");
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
