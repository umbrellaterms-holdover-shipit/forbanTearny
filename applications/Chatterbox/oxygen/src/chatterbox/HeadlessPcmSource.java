package chatterbox;

/** Narrow adapter: a stream owns exactly one admitted listener, not a vault or provider. */
final class HeadlessPcmSource implements PcmStream.Source {
    private final HeadlessListeners host;
    private final HeadlessListeners.Handle listener;
    private boolean closed;
    private HeadlessPcmSource(HeadlessListeners host,HeadlessListeners.Handle listener){
        this.host=host;this.listener=listener;
    }
    static PcmStream.Opened open(HeadlessListeners host,String principal,String id,long seed,FieldFilter filter,
                                 long now,long lifetime,long budget){
        if(PcmStream.RATE!=VoiceMixer.RATE||PcmStream.FRAMES!=VoiceMixer.BLOCK_FRAMES)
            throw new IllegalStateException("PCM protocol and reference mixer format differ");
        var source=new HeadlessPcmSource(host,host.open(id,seed,filter));
        try{return PcmStream.open(principal,now,lifetime,budget,source);}
        catch(RuntimeException e){source.close();throw e;}
    }
    @Override public synchronized PcmStream.Frame tick(){
        if(closed)throw new IllegalStateException("Listener closed");
        host.tick(listener);var packet=host.poll(listener);
        return packet==null?null:new PcmStream.Frame(packet.sequence(),packet.pcm());
    }
    @Override public synchronized void move(double x,double y,double speed){
        if(closed)throw new IllegalStateException("Listener closed");
        host.move(listener,x,y,speed);
    }
    @Override public synchronized void filter(String scope,String query,String folder,java.util.Set<String> ids){
        if(closed)throw new IllegalStateException("Listener closed");
        if(!java.util.Set.of(FieldFilter.ALL,FieldFilter.LINKED,FieldFilter.IMPORTED).contains(scope))
            throw new IllegalArgumentException("Unknown filter scope");
        host.filter(listener,new FieldFilter(scope,query,folder,ids));
    }
    @Override public synchronized void close(){
        if(!closed){closed=true;host.cancel(listener);}
    }
}
