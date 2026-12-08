package overtone;

import javax.sound.sampled.*;
import javax.swing.SwingWorker;
import java.io.*;
import java.util.*;

final class AudioSources {
    static final int SECONDS=10, HISTORY_SECONDS=51;
    final Map<String,Source> entries=new LinkedHashMap<>();
    AudioSources(){entries.put("default",new Source("Default microphone",(Mixer.Info)null));discover();}
    Source defaultMic(){return entries.get("default");}
    void discover(){for(Mixer.Info info:AudioSystem.getMixerInfo()){try{Mixer mixer=AudioSystem.getMixer(info);boolean capture=false;for(Line.Info line:mixer.getTargetLineInfo())if(TargetDataLine.class.isAssignableFrom(line.getLineClass()))capture=true;if(capture)entries.compute("mic:"+info.toString()+"|"+info.getVendor()+"|"+info.getVersion(),(k,existing)->existing==null||!existing.live?new Source(info.getName(),info):existing);}catch(Exception ignored){}}}
    List<Source> available(){return new ArrayList<>(entries.values());}
    Source wav(File file){String key="wav:"+file.getAbsolutePath();Source existing=entries.get(key);if(existing!=null&&!existing.status.startsWith("Could not"))return existing;Source s=new Source(file.getName(),file);entries.put(key,s);s.load(file);return s;}
    void refresh(){for(Source s:entries.values())if(s.live&&s.users>0)s.snapshot();}
    void close(){for(Source s:entries.values())s.stop();}
    Source mixOutput(String name){return processorOutput(name,"stereo mix (mono view)");}
    Source processorOutput(String name,String description){Source s=new Source(name,(Mixer.Info)null);s.derived=true;s.ring=new float[48000*HISTORY_SECONDS];s.status=name+" · "+description;entries.put("processor:"+name,s);return s;}
    // Routing topology is edited on the Swing event thread, not on audio workers.
    static boolean canRoute(Source destination,Source input){return input==null||(!input.retired&&!reaches(input,destination,Collections.newSetFromMap(new IdentityHashMap<>())));}
    private static boolean reaches(Source from,Source destination,Set<Source> seen){if(from==destination)return true;if(!seen.add(from))return false;for(Source s:from.dependencies)if(reaches(s,destination,seen))return true;return false;}
    void removeMix(Source s){entries.values().remove(s);s.retired=true;s.dependencies.clear();s.status="Processor closed";synchronized(s){Arrays.fill(s.ring,0);s.count=s.write=0;s.totalSamples=0;s.generation++;s.revision++;s.snapshot();}}
    static final class Source {
        final String name;final boolean live;boolean derived;volatile boolean retired;final Set<Source> dependencies=Collections.newSetFromMap(new IdentityHashMap<>());final Mixer.Info device;
        int users;volatile int generation;volatile TargetDataLine input;volatile String status;volatile float rate=48000;
        float[] ring=new float[0];volatile float[] frame=new float[0];int write,count;long revision,shown=-1,totalSamples;
        Source(String name,Mixer.Info device){this.name=name;this.device=device;live=true;status="Microphone idle";}
        Source(String name,File file){this.name=name;device=null;live=false;status="Loading "+name;}
        void retain(){if(users++==0&&live&&!derived)start();}
        void release(){if(users>0&&--users==0&&live&&!derived)stop();}
        void restart(){if(live&&!derived&&users>0){stop();start();}}
        synchronized void append(byte[] b,int n){for(int i=0;i+1<n;i+=2){ring[write]=(short)((b[i]&255)|(b[i+1]<<8))/32768f;write=(write+1)%ring.length;if(count<ring.length)count++;totalSamples++;}revision++;}
        synchronized void snapshot(){if(shown==revision||ring.length==0)return;int size=Math.min(ring.length,Math.round(rate*SECONDS)),available=Math.min(count,size);float[] out=frame.length==size?frame:new float[size];int missing=size-available;Arrays.fill(out,0,missing,0);int start=(write-available+ring.length)%ring.length,first=Math.min(available,ring.length-start);System.arraycopy(ring,start,out,missing,first);System.arraycopy(ring,0,out,missing+first,available-first);frame=out;shown=revision;}
        synchronized long samplePosition(){return live?totalSamples:frame.length;}
        synchronized float[] copyRange(long start,int length){
            if(start<0||length<1)return null;
            if(!live){float[] data=frame;if(start+length>data.length)return null;return Arrays.copyOfRange(data,(int)start,(int)start+length);}
            if(ring.length==0||start<totalSamples-count||start+length>totalSamples)return null;
            float[] result=new float[length];int index=(int)Math.floorMod((long)write-(totalSamples-start),ring.length),first=Math.min(length,ring.length-index);
            System.arraycopy(ring,index,result,0,first);System.arraycopy(ring,0,result,first,length-first);return result;
        }
        synchronized long earliestSample(){return live?totalSamples-count:0;}
        synchronized float[] circularPeaks(long end,int length,int bins){
            if(length<1||bins<1||end<length)return null;
            if(live){if(end>totalSamples||end-length<totalSamples-count||ring.length==0)return null;int start=(int)Math.floorMod((long)write-(totalSamples-end)-length,ring.length);return Sidewinder.peaks(ring,start,length,bins);}
            float[] samples=frame;if(end>samples.length)return null;return Sidewinder.peaks(samples,(int)end-length,length,bins);
        }
        synchronized void clearHistory(){Arrays.fill(ring,0);count=write=0;totalSamples=0;generation++;revision++;snapshot();}
        synchronized void appendMix(float[] l,float[] r){for(int i=0;i<l.length;i++){ring[write]=(l[i]+r[i])*.5f;write=(write+1)%ring.length;if(count<ring.length)count++;}totalSamples+=l.length;revision++;}
        void start(){final int ticket; synchronized(this){ticket=++generation;status="Starting microphone…";frame=new float[0];ring=new float[0];count=write=0;totalSamples=0;revision++;}Thread worker=new Thread(()->capture(ticket),"capture-"+name);worker.setDaemon(true);worker.start();}
        void capture(int ticket){TargetDataLine line=null;try{Exception failure=null;for(int hz:new int[]{48000,44100}){if(ticket!=generation)return;try{AudioFormat format=new AudioFormat(hz,16,1,true,false);DataLine.Info info=new DataLine.Info(TargetDataLine.class,format);line=(TargetDataLine)(device==null?AudioSystem.getLine(info):AudioSystem.getMixer(device).getLine(info));line.open(format,4096);break;}catch(Exception ex){failure=ex;if(line!=null)line.close();line=null;}}if(line==null)throw new IOException("No supported capture format",failure);
                synchronized(this){if(ticket!=generation)return;rate=line.getFormat().getSampleRate();ring=new float[Math.round(rate*HISTORY_SECONDS)];revision++;write=count=0;input=line;line.start();status=name+" · "+String.format(Locale.ROOT,"%.1f kHz",rate/1000);}
                byte[] buffer=new byte[2048];while(ticket==generation){int n=line.read(buffer,0,buffer.length);if(n<=0)break;synchronized(this){if(ticket==generation)append(buffer,n);}}if(ticket==generation)status="Microphone stopped";
            }catch(Exception ex){if(ticket==generation)status="Microphone unavailable · "+name;}finally{if(line!=null)line.close();synchronized(this){if(input==line)input=null;}}}
        void stop(){if(derived)return;TargetDataLine old;synchronized(this){generation++;old=input;input=null;status="Microphone idle";}if(old!=null){Thread closer=new Thread(old::close,"close-microphone");closer.setDaemon(true);closer.start();}}
        void load(File selected){new SwingWorker<float[],Void>(){float decodedRate;protected float[] doInBackground()throws Exception{try(AudioInputStream original=AudioSystem.getAudioInputStream(selected)){AudioFormat src=original.getFormat();decodedRate=src.getSampleRate();int channels=src.getChannels();if(!Float.isFinite(decodedRate)||decodedRate<=0||channels<1||channels>32)throw new IOException("Unsupported audio format");AudioFormat pcm=new AudioFormat(decodedRate,16,channels,true,false);try(AudioInputStream in=AudioSystem.getAudioInputStream(pcm,original)){int stride=channels*2,max=30_000_000,size=0;float[] data=new float[65536];byte[] b=new byte[stride*4096];for(int n;(n=in.read(b))!=-1;){for(int i=0;i+stride<=n;i+=stride){if(size==max)throw new IOException("File exceeds 30 million frames");if(size==data.length)data=Arrays.copyOf(data,Math.min(max,data.length*2));float sum=0;for(int c=0;c<channels;c++){int j=i+2*c;sum+=(short)((b[j]&255)|(b[j+1]<<8))/32768f;}data[size++]=sum/channels;}}if(size==0)throw new IOException("Empty file");return Arrays.copyOf(data,size);}}}protected void done(){try{float[] data=get();rate=decodedRate;frame=data;status=selected.getName()+" · "+String.format(Locale.ROOT,"%.1f kHz",rate/1000);}catch(Exception e){status="Could not open WAV · "+(e.getCause()==null?e.getMessage():e.getCause().getMessage());}}}.execute();}
        @Override public String toString(){return name;}
    }
}
