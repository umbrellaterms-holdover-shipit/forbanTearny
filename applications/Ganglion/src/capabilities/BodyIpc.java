package capabilities;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;

/** Shared Genefall/Ganglion live control protocol v1 on NativeFileChannel.
 * Each connection has a fresh namespace; no abandoned slot is reclaimed.
 * The game owner publishes snapshots, never performs filesystem I/O. */
public final class BodyIpc {
    static final int MAGIC=0x47424931,SLOTS=4,BLOCK=4096;
    static final long DEADLINE=600_000_000L;
    public static Path root(){return Path.of(System.getProperty("genefall.ipc.root",Path.of(System.getProperty("user.home"),".genefall","ipc").toString())).toAbsolutePath().normalize();}
    public record Request(long sequence,int muscles,float[] sensors){}
    public record Reply(long sequence,float[] muscles){}
    static void floats(DataOutputStream out,float[] v)throws IOException{for(float f:v){if(!Float.isFinite(f))throw new IOException("Nonfinite signal");out.writeFloat(f);}}
    static float[] floats(DataInputStream in,int n)throws IOException{float[] v=new float[n];for(int i=0;i<n;i++){v[i]=in.readFloat();if(!Float.isFinite(v[i]))throw new IOException("Nonfinite signal");}return v;}
    static byte[] request(Request r)throws IOException{if(r.sensors.length<1||r.sensors.length>256||r.muscles<1||r.muscles>64)throw new IOException("Body dimensions");var buf=new ByteArrayOutputStream();try(var out=new DataOutputStream(buf)){out.writeInt(MAGIC);out.writeLong(r.sequence);out.writeInt(r.sensors.length);out.writeInt(r.muscles);floats(out,r.sensors);}return buf.toByteArray();}
    static Request request(byte[] data)throws IOException{try(var in=new DataInputStream(new ByteArrayInputStream(data))){if(in.readInt()!=MAGIC)throw new IOException("Body protocol");long seq=in.readLong();int n=in.readInt(),m=in.readInt();if(seq<1||n<1||n>256||m<1||m>64||data.length!=20+n*4)throw new IOException("Body packet");return new Request(seq,m,floats(in,n));}}
    static byte[] reply(Reply r)throws IOException{var buf=new ByteArrayOutputStream();try(var out=new DataOutputStream(buf)){out.writeInt(MAGIC);out.writeLong(r.sequence);out.writeInt(r.muscles.length);floats(out,r.muscles);}return buf.toByteArray();}
    static Reply reply(byte[] data)throws IOException{try(var in=new DataInputStream(new ByteArrayInputStream(data))){if(in.readInt()!=MAGIC)throw new IOException("Body protocol");long seq=in.readLong();int n=in.readInt();if(seq<1||n<1||n>64||data.length!=16+n*4)throw new IOException("Motor packet");return new Reply(seq,floats(in,n));}}
    static NativeFileChannel queue(Path root,String session,String direction)throws IOException{return new NativeFileChannel(root,"body_"+session+"_"+direction,SLOTS,BLOCK);}
    static boolean empty(IOException e){return "FileChannel empty".equals(e.getMessage());}
    static boolean full(IOException e){return "FileChannel full".equals(e.getMessage());}
    public static final class Client implements AutoCloseable{
        record Sample(float[] sensors,int muscles){}
        record Received(Reply reply,long sent){}
        final Path root;final String session=UUID.randomUUID().toString().replace("-","");
        final AtomicReference<Sample> newest=new AtomicReference<>();volatile Received received;volatile String status="Connecting";volatile boolean closed;
        final Thread thread;
        public Client(Path root){this.root=root;thread=new Thread(this::run,"genefall-ganglion-ipc");thread.setDaemon(true);thread.start();}
        public String status(){Received r=received;return r!=null&&System.nanoTime()-r.sent>DEADLINE?"Waiting for fresh Ganglion response":status;}
        public void exchange(float[] sensors,float[] motors){newest.set(new Sample(sensors.clone(),motors.length));Received r=received;Arrays.fill(motors,0);if(r!=null&&System.nanoTime()-r.sent<=DEADLINE&&r.reply.muscles.length==motors.length){for(int i=0;i<motors.length;i++)motors[i]=Math.max(0,Math.min(1,r.reply.muscles[i]));}}
        void run(){
            Path descriptor=root.resolve("active-body");Path temp=root.resolve("active-"+session+".tmp");
            try{
                Files.createDirectories(root);var tx=queue(root,session,"sensors");var rx=queue(root,session,"motors");
                Files.writeString(temp,session,StandardOpenOption.CREATE_NEW);Files.move(temp,descriptor,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
                long seq=0,pending=0,sent=0;int expected=0;
                while(!closed){
                    long now=System.nanoTime();
                    try{var block=rx.read();try{Reply reply=reply(block.data());if(reply.sequence==pending&&reply.muscles.length==expected&&now-sent<=DEADLINE){received=new Received(reply,sent);pending=0;status="Ganglion controlling body";}}finally{block.ack();}}catch(IOException ex){if(!empty(ex))status="IPC read unavailable";}
                    if(pending!=0&&now-sent>DEADLINE){pending=0;received=null;status="Waiting for Ganglion";}
                    if(pending==0){Sample s=newest.getAndSet(null);if(s!=null){long id=++seq;try{tx.write(request(new Request(id,s.muscles,s.sensors)));pending=id;sent=now;expected=s.muscles;}catch(IOException ex){status=full(ex)?"Waiting for Ganglion to drain queue":"IPC write unavailable";}}}
                    Thread.sleep(5);
                }
            }catch(InterruptedException ignored){Thread.currentThread().interrupt();}catch(IOException|RuntimeException ex){status="IPC unavailable";received=null;}
            finally{try{Files.deleteIfExists(temp);}catch(IOException ignored){}}
            // Descriptor deliberately left intact: deleting after a check could race
            // with a new session's atomic replacement. New connection supersedes it.
        }
        public void close(){closed=true;received=null;thread.interrupt();}
    }
    public static final class Server{
        final Path root;String session="";NativeFileChannel rx,tx;long last;public String status="Waiting for Genefall";
        public Server(Path root){this.root=root;}
        public String session(){return session;}
        public Request poll()throws IOException{
            Path descriptor=root.resolve("active-body");if(!Files.isRegularFile(descriptor)||Files.size(descriptor)>64)return null;
            String id=Files.readString(descriptor).trim();if(!id.matches("[a-f0-9]{32}"))return null;
            if(!id.equals(session)){rx=queue(root,id,"sensors");tx=queue(root,id,"motors");session=id;last=0;}
            Request latest=null;
            for(int i=0;i<SLOTS;i++){NativeFileChannel.Block block;try{block=rx.read();}catch(IOException ex){if(empty(ex))break;throw ex;}
                try{Request r=request(block.data());if(r.sequence>last&&(latest==null||r.sequence>latest.sequence))latest=r;}finally{block.ack();}
            }
            if(latest!=null){last=latest.sequence;status="Genefall connected";}return latest;
        }
        public void respond(Request r,float[] muscles)throws IOException{if(r.sequence!=last||muscles.length!=r.muscles)throw new IOException("Motor response mismatch");try{tx.write(reply(new Reply(r.sequence,muscles)));}catch(IOException ex){if(!full(ex))throw ex;status="Motor queue full";}}
    }
}
