package builder;

import java.io.PrintStream;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

/** Runtime-only port counters. No payloads, network, or Swing dependencies. */
public final class PortTrace implements AutoCloseable {
    public static final String PREFIX = "BUILDER_TRACE";
    public enum Kind { PRODUCED, SENT, ACCEPTED, FAILED, DROPPED, COMPLETED, QUEUED }
    public record Snapshot(String id, Kind kind, long count, long lastNanos,long durationNanos,long maxDurationNanos) {}
    public static final class Port {
        private final String id;
        private final Kind kind;
        private final AtomicLong count = new AtomicLong(), last = new AtomicLong();
        private final long origin;
        private final boolean enabled;
        private final AtomicLong duration=new AtomicLong(-1),maxDuration=new AtomicLong(-1);
        private Port(String id, Kind kind, long origin, boolean enabled) {
            this.id=id; this.kind=kind; this.origin=origin; this.enabled=enabled;
        }
        public void activity() {
            if (!enabled) return;
            last.accumulateAndGet(System.nanoTime()-origin, Math::max);
            count.incrementAndGet();
        }
        /** Timed completion of an operation; last and max duration are aggregate observations. */
        public void completed(long elapsedNanos){
            if(!enabled)return;
            long elapsed=Math.max(0,elapsedNanos);
            duration.set(elapsed);maxDuration.accumulateAndGet(elapsed,Math::max);activity();
        }
        public Snapshot snapshot() { return new Snapshot(id,kind,count.get(),last.get(),duration.get(),maxDuration.get()); }
    }
    private final Map<String,Port> ports = new LinkedHashMap<>();
    private final String token;
    private final PrintStream stream;
    private final long origin = System.nanoTime();
    private volatile boolean running;
    private boolean started;
    private Thread reporter;
    private long sequence;
    public PortTrace(String token, PrintStream stream) {
        this.token=token==null?"":token;
        if (!this.token.isEmpty() && !this.token.matches("[a-f0-9]{32}"))
            throw new IllegalArgumentException("Invalid trace token");
        this.stream=Objects.requireNonNull(stream);
    }
    public static PortTrace fromEnvironment() {
        return new PortTrace(System.getenv("PLAYGROUND_BUILDER_TRACE"),System.out);
    }
    public synchronized Port port(String id, Kind kind) {
        Objects.requireNonNull(kind);
        if (started || !id.matches("[A-Za-z0-9_.:/-]{1,120}") || ports.size()>=2048 || ports.containsKey(id))
            throw new IllegalArgumentException("Invalid, duplicate or late port: "+id);
        Port p=new Port(id,kind,origin,!token.isEmpty()); ports.put(id,p); return p;
    }
    public synchronized void start() {
        if (started) throw new IllegalStateException("Already started");
        started=true;
        if (token.isEmpty()) return;
        Port[] list=ports.values().toArray(Port[]::new);
        running=true;
        reporter=new Thread(()->report(list),"builder-trace-reporter");
        reporter.setDaemon(true); reporter.start();
    }
    private void report(Port[] list) {
        long[] previous=new long[list.length]; Arrays.fill(previous,-1);
        try {
            while (running) {
                emit(list,previous);
                Thread.sleep(40);
            }
        } catch (InterruptedException ignored) {
            // Close wakes the reporter for a final snapshot.
        } finally { emit(list,previous); }
    }
    private void emit(Port[] list,long[] previous) {
        for(int i=0;i<list.length;i++) {
            Snapshot s=list[i].snapshot();
            if(s.count()==previous[i]) continue;
            previous[i]=s.count();
            stream.println(PREFIX+" "+token+" "+(++sequence)+" "+s.id()+" "+s.kind()+" "+s.count()+" "+s.lastNanos()+" "+s.durationNanos()+" "+s.maxDurationNanos());
        }
        stream.flush();
    }
    @Override public synchronized void close() {
        running=false;
        if(reporter!=null) reporter.interrupt();
    }
    /** Wait only from non-real-time, non-EDT owners. */
    public void await(long millis) throws InterruptedException {
        Thread r=reporter;
        if(r!=null) r.join(millis);
    }
}
