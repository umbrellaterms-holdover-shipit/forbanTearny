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
        ExecutorService cancelThread=Executors.newSingleThreadExecutor();
        ScheduledExecutorService heapSampler=Executors.newSingleThreadScheduledExecutor();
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
            // Phase 1: Writer-only uncontended indexing on fresh index path
            Path writerIndex=temp.resolve("writer-index");
            NativeCorpus writer=new NativeCorpus(writerIndex);
            long initialHeap=heap();
            AtomicLong writerFinishNanos=new AtomicLong();
            AtomicLong peakHeap=new AtomicLong(initialHeap);
            heapSampler.scheduleAtFixedRate(()->{
                long h=heap();
                long cur=peakHeap.get();
                while(h>cur&&!peakHeap.compareAndSet(cur,h)){cur=peakHeap.get();}
            },0,50,TimeUnit.MILLISECONDS);
            long uncontendedStart=System.nanoTime();
            Future<?> writerFuture=scanThread.submit(()->{
                try{writer.scan(input,m->{},()->Thread.currentThread().isInterrupted());}
                catch(Exception ex){throw new CompletionException(ex);}
                finally{writerFinishNanos.set(System.nanoTime());}
            });
            writerFuture.get(120,TimeUnit.SECONDS);
            long uncontendedNs=writerFinishNanos.get()-uncontendedStart;
            check(((Number)writer.stats().get("files")).intValue()==FILES,"source count");
            // Phase 2: Concurrent indexing on separate fresh index path
            Path concurrentIndex=temp.resolve("concurrent-index");
            NativeCorpus concurrentWriter=new NativeCorpus(concurrentIndex);
            NativeCorpus concurrentReader=new NativeCorpus(concurrentIndex);
            AtomicLong concurrentWriterFinishNanos=new AtomicLong();
            long concurrentStart=System.nanoTime();
            Future<?> concurrentFuture=scanThread.submit(()->{
                try{concurrentWriter.scan(input,m->{},()->Thread.currentThread().isInterrupted());}
                catch(Exception ex){throw new CompletionException(ex);}
                finally{concurrentWriterFinishNanos.set(System.nanoTime());}
            });
            List<Long> concurrent=new ArrayList<>();
            int probes=0;
            while(!concurrentFuture.isDone()&&probes++<100){
                long q=System.nanoTime();concurrentReader.search(marker(0),10);
                concurrent.add(System.nanoTime()-q);
                Thread.sleep(20);
            }
            concurrentFuture.get(120,TimeUnit.SECONDS);
            long concurrentWriterNs=concurrentWriterFinishNanos.get()-concurrentStart;
            // Warm query latency on concurrent index
            List<Long> first=new ArrayList<>(),warm=new ArrayList<>();
            for(int i=1;i<=QUERIES;i++){
                String query=marker(i)+" river";
                long q=System.nanoTime();var a=concurrentReader.search(query,10);first.add(System.nanoTime()-q);
                check(!a.isEmpty(),"expected hit "+i);
                q=System.nanoTime();var b=concurrentReader.search(query,10);warm.add(System.nanoTime()-q);
                check(a.equals(b),"cached results differ");
                check(concurrentReader.passage(a.get(0).get("id")).get("body").toString().contains(marker(i)),"provenance");
            }
            check(concurrentReader.search("nonexistentzzmarker",10).isEmpty(),"absent term");
            // Cancellation measurement with processing-start barrier
            long cancelLatencyNs=-1;
            String cancelOutcome="not attempted";
            try{
                Path cancelIndex=temp.resolve("cancel-index");
                NativeCorpus cancelCorpus=new NativeCorpus(cancelIndex);
                CountDownLatch processingStarted=new CountDownLatch(1);
                AtomicBoolean cancelFlag=new AtomicBoolean(false);
                long cancelStart=System.nanoTime();
                Future<?> cancelFuture=cancelThread.submit(()->{
                    try{
                        cancelCorpus.scan(input,m->{},()->{
                            processingStarted.countDown();
                            return cancelFlag.get()||Thread.currentThread().isInterrupted();
                        });
                    }catch(CancellationException ce){
                        // expected cancellation
                    }catch(Exception e){
                        throw new CompletionException(e);
                    }
                });
                if(!processingStarted.await(10,TimeUnit.SECONDS)){
                    cancelOutcome="timeout waiting for processing start";
                }else{
                    cancelFlag.set(true);
                    try{
                        cancelFuture.get(5,TimeUnit.SECONDS);
                        cancelLatencyNs=System.nanoTime()-cancelStart;
                        cancelOutcome="cancelled";
                    }catch(TimeoutException te){
                        cancelOutcome="timeout";
                    }catch(CancellationException ce){
                        cancelLatencyNs=System.nanoTime()-cancelStart;
                        cancelOutcome="cancelled";
                    }catch(ExecutionException ee){
                        cancelOutcome="unexpected failure: "+ee.getCause().getClass().getName();
                    }
                }
            }catch(Exception e){
                cancelOutcome="unexpected failure: "+e.getClass().getName();
            }
            // Output metrics
            System.out.printf(Locale.ROOT,"files=%d input_paragraphs=%d%n",FILES,FILES*PARAGRAPHS);
            System.out.printf("uncontended_ms=%d concurrent_writer_ms=%d concurrent_queries=%d concurrent_p95_ns=%d%n",
                ms(uncontendedNs),ms(concurrentWriterNs),concurrent.size(),percentile(concurrent,.95));
            System.out.printf("first_query_p50_us=%.1f first_query_p95_us=%.1f warm_p50_us=%.1f warm_p95_us=%.1f%n",
                us(percentile(first,.50)),us(percentile(first,.95)),us(percentile(warm,.50)),us(percentile(warm,.95)));
            System.out.printf("edt_samples=%d edt_p95_ns=%d heap_peak_delta_bytes=%d%n",
                beats.size(),percentile(beats,.95),peakHeap.get()-initialHeap);
            System.out.printf("cancel_latency_ns=%d cancel_outcome=%s%n",cancelLatencyNs,cancelOutcome);
            System.out.println("First-query measurements are not OS-cache-cold; they reflect first invocation.");
            System.out.println("NativeCorpusBenchmark completed; compare identical fixture and environment before/after.");
        }finally{
            // Shut down all executors with bounded timeout
            ticker.shutdownNow();
            scanThread.shutdownNow();
            cancelThread.shutdownNow();
            heapSampler.shutdownNow();
            SwingUtilities.invokeAndWait(()->{});
            List<ExecutorService> executors=List.of(ticker,scanThread,cancelThread,heapSampler);
            for(ExecutorService es:executors){
                try{es.awaitTermination(5,TimeUnit.SECONDS);}catch(InterruptedException ie){Thread.currentThread().interrupt();}
            }
            // Clean up temp directory after all executors terminated
            try(var paths=Files.walk(temp)){
                for(Path path:paths.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(path);
            }catch(Exception e){
                System.err.println("Temp cleanup failed: "+e.getMessage());
            }
        }
    }
}
