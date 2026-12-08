package ganglion;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/** One local capture process per camera index. Each graph block sees one immutable RGB snapshot. */
final class Webcam implements AutoCloseable {
    static final List<String> CHANNELS=List.of("Luminance","Red","Green","Blue","RGB interleaved");
    static final List<String> SCANS=List.of("Rows","Columns","Serpentine");
    record Config(int index,String channel,String scan){
        Config{if(index<0||index>63||!CHANNELS.contains(channel)||!SCANS.contains(scan))throw new IllegalArgumentException("Invalid webcam configuration");}
        static Config parse(String text){
            if(text==null||text.isBlank())return new Config(0,"Luminance","Rows");
            String[] p=text.split("\\|",-1);if(p.length!=3)throw new IllegalArgumentException("Invalid webcam settings");
            return new Config(Integer.parseInt(p[0]),p[1],p[2]);
        }
        String encode(){return index+"|"+channel+"|"+scan;}
        String label(){return "Camera "+index+" · "+channel+" · "+scan;}
    }
    record Frame(int width,int height,byte[] rgb,long capturedNanos){}
    final int index;final String root,python;
    volatile Frame latest;volatile String failure;volatile boolean closed;
    volatile String backend="Starting";
    private final ArrayDeque<String> log=new ArrayDeque<>();
    private Process process;
    static List<String> backends(boolean windows){return windows?List.of("DSHOW","MSMF","ANY"):List.of("ANY");}
    Webcam(int index,String root,String python){this.index=index;this.root=root;this.python=python;Thread reader=new Thread(this::read,"webcam-"+index);reader.setDaemon(true);reader.start();}
    synchronized void note(String line){
        if(line==null||line.isBlank())return;
        log.addLast(line.substring(0,Math.min(1500,line.length())));
        while(log.size()>48)log.removeFirst();
    }
    synchronized String diagnostics(){return String.join("\n",log);}
    record Dimensions(int width,int height){}
    static Dimensions readDimensions(InputStream in)throws IOException{
        String header=AudioFile.readHeader(in);
        if(!header.startsWith("OK\t"))throw new IOException(header.startsWith("ERR\t")?header.substring(4):"Invalid camera header: "+header);
        String[] fields=header.trim().split("\t");
        if(fields.length!=3)throw new IOException("Invalid camera dimensions");
        try{
            int w=Integer.parseInt(fields[1]),h=Integer.parseInt(fields[2]);
            if(w<1||h<1||w>640||h>480)throw new IOException("Camera frame too large");
            return new Dimensions(w,h);
        }catch(NumberFormatException ex){throw new IOException("Invalid camera dimensions",ex);}
    }
    static Frame readFrame(InputStream in,Dimensions size)throws IOException{
        byte[] rgb=in.readNBytes(size.width()*size.height()*3);
        if(rgb.length!=size.width()*size.height()*3)throw new EOFException("Camera capture stopped");
        return new Frame(size.width(),size.height(),rgb,System.nanoTime());
    }
    private void read(){
        try{
            Path dir=Path.of(root).toAbsolutePath().normalize(),script=dir.resolve("apps/ganglion/camera_stream.py");
            if(!Files.isRegularFile(script))throw new IOException("Pull forbanTearny: missing camera_stream.py");
            Path exe=Engine.detectPython(dir,python);
            note("Interpreter: "+exe);note("Helper: "+script);
            ArrayList<String> reasons=new ArrayList<>();
            for(String choice:backends(System.getProperty("os.name","").toLowerCase(Locale.ROOT).startsWith("windows"))){
                if(closed)return;backend=choice;latest=null;note("Trying "+choice+" on camera "+index);
                try{capture(dir,exe,script,choice);}
                catch(Exception ex){String reason=Objects.toString(ex.getMessage(),ex.toString());note(choice+": "+reason);reasons.add(choice+": "+reason);}
                if(closed)return;
            }
            throw new IOException(String.join("; ",reasons)+". Check camera index, Windows camera privacy (desktop apps), and other camera applications.");
        }catch(Exception ex){if(!closed){failure=Objects.toString(ex.getMessage(),ex.toString());note(failure);latest=null;}}
    }
    private void capture(Path dir,Path exe,Path script,String choice)throws Exception{
        ProcessBuilder pb=new ProcessBuilder(exe.toString(),"-u",script.toString()).directory(dir.toFile());
        Map<String,String> env=pb.environment();env.remove("PYTHONHOME");env.remove("PYTHONPATH");env.put("VIRTUAL_ENV",exe.getParent().getParent().toString());
        String pathKey=env.keySet().stream().filter(k->k.equalsIgnoreCase("PATH")).findFirst().orElse("PATH");
        env.put(pathKey,exe.getParent()+File.pathSeparator+env.getOrDefault(pathKey,""));
        env.put("GANGLION_CAMERA_INDEX",Integer.toString(index));env.put("GANGLION_CAMERA_BACKEND",choice);
        final Process local;
        synchronized(this){if(closed)return;local=pb.start();process=local;}
        final long start=System.nanoTime();
        var lastFrame=new java.util.concurrent.atomic.AtomicLong(0);
        var timeout=new java.util.concurrent.atomic.AtomicReference<String>();
        Thread stderr=new Thread(()->{
            try(BufferedReader reader=new BufferedReader(new InputStreamReader(local.getErrorStream(),java.nio.charset.StandardCharsets.UTF_8))){
                for(String line;(line=reader.readLine())!=null;)note(line);
            }catch(IOException ignored){}
        },"camera-diagnostics-"+index);
        stderr.setDaemon(true);stderr.start();
        Thread watchdog=new Thread(()->{
            try{
                while(!closed&&local.isAlive()){
                    long last=lastFrame.get(),now=System.nanoTime();
                    if(last==0?now-start>10_000_000_000L:now-last>4_000_000_000L){
                        timeout.set(last==0?"Timed out waiting for first image (10 s)":"Capture stalled (4 s without a frame)");
                        local.destroyForcibly();break;
                    }
                    Thread.sleep(150);
                }
            }catch(InterruptedException ignored){Thread.currentThread().interrupt();}
        },"camera-watchdog-"+index);
        watchdog.setDaemon(true);watchdog.start();
        try(InputStream in=new BufferedInputStream(local.getInputStream())){
            Dimensions dims=readDimensions(in);
            while(!closed){
                Frame next=readFrame(in,dims);if(closed)break;
                if(lastFrame.get()==0)note("Live "+choice+" · "+dims.width()+" × "+dims.height());
                lastFrame.set(next.capturedNanos());latest=next;
            }
        }catch(IOException ex){
            if(timeout.get()!=null)throw new IOException(timeout.get(),ex);
            throw ex;
        }finally{
            watchdog.interrupt();local.destroyForcibly();
            try{local.waitFor(750,java.util.concurrent.TimeUnit.MILLISECONDS);stderr.join(250);}catch(InterruptedException ex){Thread.currentThread().interrupt();}
            synchronized(this){if(process==local)process=null;}
        }
    }
    Frame frame()throws IOException{
        if(failure!=null)throw new IOException("Camera "+index+": "+failure);
        if(closed)throw new IOException("Camera "+index+" closed");
        Frame frame=latest;
        if(frame==null)throw new IOException("Opening camera "+index+" · "+backend+"…");
        if(System.nanoTime()-frame.capturedNanos()>4_000_000_000L)throw new IOException("Camera "+index+" waiting for fresh frames · "+backend);
        return frame;
    }
    String status(){try{Frame f=frame();return "Live · "+backend+" · "+f.width()+" × "+f.height();}catch(IOException ex){return ex.getMessage();}}
    /** Spatial samples, not a microphone recording. The scan cursor advances at the audio clock. */
    static float[] audio(Frame frame,Config config,long position,int frames){
        int w=frame.width(),h=frame.height(),pixels=w*h;
        if(w<1||h<1||frame.rgb().length!=pixels*3||frames<1)throw new IllegalArgumentException("Invalid camera frame");
        boolean rgb=config.channel().equals("RGB interleaved");int period=pixels*(rgb?3:1);
        float[] out=new float[frames];
        for(int i=0;i<frames;i++){
            int at=(int)Math.floorMod(position+i,(long)period),p=rgb?at/3:at,x,y;
            if(config.scan().equals("Columns")){x=p/h;y=p%h;}
            else{y=p/w;x=p%w;if(config.scan().equals("Serpentine")&&(y&1)==1)x=w-1-x;}
            int base=(y*w+x)*3;byte[] b=frame.rgb();double value=switch(config.channel()){
                case "Red" -> b[base]&255;case "Green" -> b[base+1]&255;case "Blue" -> b[base+2]&255;
                case "RGB interleaved" -> b[base+at%3]&255;
                default -> .2126*(b[base]&255)+.7152*(b[base+1]&255)+.0722*(b[base+2]&255);
            };
            out[i]=(float)(value/127.5-1);
        }
        return out;
    }
    public synchronized void close(){closed=true;latest=null;if(process!=null)process.destroyForcibly();}
}
