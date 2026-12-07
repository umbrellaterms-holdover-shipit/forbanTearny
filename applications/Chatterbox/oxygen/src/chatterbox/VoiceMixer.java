package chatterbox;

import java.io.IOException;
import java.util.*;

/** Host-independent bounded stereo mixer. Audio thread owns the clock, not the scene. */
final class VoiceMixer {
    static final int RATE=PortablePcm.RATE,MAX_VOICES=8,MAX_FIELDS=4,BLOCK_FRAMES=480;
    static final int MAX_SAMPLE_BYTES=16*1024*1024,MAX_CLIP_FRAMES=RATE*120;
    static final float HEADROOM=.90f;
    record Stats(int voices,int fields,int sampleBytes,long renderedFrames){}
    static final class Clip {
        private final float[] mono;
        private Clip(float[] mono){this.mono=mono;}
        int frames(){return mono.length;}
    }
    static Clip decode(VoiceArtifact artifact,byte[] bytes)throws IOException{
        artifact.verify(bytes);
        var format=VoiceArtifact.inspect(bytes);
        long frames=Math.round(format.frames()*(double)RATE/format.rate());
        if(frames<1||frames>MAX_CLIP_FRAMES)throw new IOException("Voice duration exceeds native mixer limit");
        return new Clip(PortablePcm.mono16(Arrays.copyOfRange(bytes,format.offset(),format.offset()+format.length()),
            format.channels(),format.rate()));
    }
    private static final class Voice {
        final String field,id;final Clip clip;int position;
        float left,right,targetLeft,targetRight;
        Voice(String field,String id,Clip clip){this.field=field;this.id=id;this.clip=clip;}
    }
    private final ArrayList<Voice> voices=new ArrayList<>(MAX_VOICES);
    private final float[] mix=new float[BLOCK_FRAMES*2];
    private long rendered;
    private static void key(String value){
        if(value==null||value.isBlank()||value.length()>128)throw new IllegalArgumentException("Invalid voice or field identity");
    }
    private static float bounded(double v,double lo,double hi){
        if(!Double.isFinite(v))throw new IllegalArgumentException("Invalid mix parameter");
        return (float)Math.max(lo,Math.min(hi,v));
    }
    private static void target(Voice v,double gain,double pan){
        float g=bounded(gain,0,1),p=bounded(pan,-1,1);
        // Linear balance preserves level on the nearer channel.
        v.targetLeft=g*(1-Math.max(0,p));v.targetRight=g*(1+Math.min(0,p));
    }
    private Voice find(String field,String id){
        for(Voice v:voices)if(v.field.equals(field)&&v.id.equals(id))return v;
        return null;
    }
    private int sampleBytes(){
        int bytes=0;
        for(int i=0;i<voices.size();i++){
            Clip c=voices.get(i).clip;boolean first=true;
            for(int j=0;j<i;j++)if(voices.get(j).clip==c){first=false;break;}
            if(first)bytes+=c.frames()*Float.BYTES;
        }
        return bytes;
    }
    private int fields(){
        int count=0;for(int i=0;i<voices.size();i++){
            boolean first=true;for(int j=0;j<i;j++)if(voices.get(i).field.equals(voices.get(j).field)){first=false;break;}
            if(first)count++;
        }return count;
    }
    synchronized boolean start(String field,String id,Clip clip,double gain,double pan){
        key(field);key(id);Objects.requireNonNull(clip);
        var existing=find(field,id);if(existing!=null){target(existing,gain,pan);return true;}
        if(voices.size()>=MAX_VOICES)return false;
        boolean knownField=false,knownClip=false;for(Voice v:voices){knownField|=v.field.equals(field);knownClip|=v.clip==clip;}
        if(!knownField&&fields()>=MAX_FIELDS||!knownClip&&(long)sampleBytes()+clip.frames()*Float.BYTES>MAX_SAMPLE_BYTES)return false;
        var v=new Voice(field,id,clip);target(v,gain,pan);voices.add(v);return true;
    }
    synchronized boolean update(String field,String id,double gain,double pan){
        var v=find(field,id);if(v==null)return false;target(v,gain,pan);return true;
    }
    synchronized void stop(String field,String id){voices.removeIf(v->v.field.equals(field)&&v.id.equals(id));}
    synchronized void stopField(String field){voices.removeIf(v->v.field.equals(field));}
    synchronized void clear(){voices.clear();}
    synchronized Stats stats(){return new Stats(voices.size(),fields(),sampleBytes(),rendered);}
    /** Write a complete block, including silence, with no per-frame allocation or I/O. */
    synchronized void render(short[] stereo,int frames){
        if(frames<1||frames>BLOCK_FRAMES||stereo.length<2*frames)throw new IllegalArgumentException("Invalid output block");
        Arrays.fill(mix,0,frames*2,0);
        float peakLeft=0,peakRight=0;
        for(Voice v:voices){
            peakLeft+=Math.max(v.left,v.targetLeft);peakRight+=Math.max(v.right,v.targetRight);
        }
        float scale=HEADROOM/Math.max(HEADROOM,Math.max(peakLeft,peakRight));
        for(Voice v:voices){
            int count=Math.min(frames,v.clip.frames()-v.position);
            float dl=(v.targetLeft-v.left)/frames,dr=(v.targetRight-v.right)/frames;
            for(int i=0;i<count;i++){
                v.left+=dl;v.right+=dr;
                // Short tail taper avoids a hard edge when a recording ends.
                float tail=Math.min(1,(v.clip.frames()-v.position)/120f);
                float value=v.clip.mono[v.position++]*tail;
                mix[2*i]+=value*v.left*scale;mix[2*i+1]+=value*v.right*scale;
            }
            v.left=v.targetLeft;v.right=v.targetRight;
        }
        for(int i=voices.size()-1;i>=0;i--)if(voices.get(i).position>=voices.get(i).clip.frames())voices.remove(i);
        for(int i=0;i<frames*2;i++)stereo[i]=(short)Math.round(Math.max(-HEADROOM,Math.min(HEADROOM,mix[i]))*32767);
        rendered+=frames;
    }
}
