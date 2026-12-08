package maritime;

import capabilities.AudioMath;
import capabilities.Pcm16;
import java.util.*;

/** Continuous musical wind. Deterministic resonators, no files or devices. */
final class Wind05 {
    static final int RATE=22050, TABLE=2048, MAX_VOICES=6, MAX_FADING=12;
    static final double SMOOTH=1-Math.exp(-1./(RATE*.28));
    static final double[] SCALE={1,9./8,5./4,3./2,5./3};
    record Profile(double hz,float[] wave,double swellHz,double depth){}
    record Voice(String hash,Profile profile,double gain,double pan){}
    static double field(String hash,int offset){return Integer.parseInt(hash.substring(offset,offset+4),16)/65535.;}
    static Profile profile(String hash){
        int note=Math.min(9,(int)(field(hash,24)*10));
        double hz=110*SCALE[note%5]*(note<5?1:2);
        double brightness=field(hash,28),hollow=field(hash,32);
        double[] weights={1,.38*brightness,.28*hollow,.12*brightness,.09*hollow,.05*brightness};
        double sum=0;for(double w:weights)sum+=w;
        var wave=new float[TABLE];
        for(int i=0;i<TABLE;i++){
            double theta=2*Math.PI*i/TABLE,value=0;
            for(int j=0;j<weights.length;j++)value+=weights[j]*Math.sin(theta*(j+1));
            wave[i]=(float)(value/sum);
        }
        return new Profile(hz,wave,.07+.19*field(hash,36),.12+.22*field(hash,40));
    }
    static final class Channel {
        final Profile profile;
        double phase,swellPhase,left,right,targetL,targetR;
        Channel(Voice v){
            profile=v.profile;
            phase=(v.hash.hashCode()&65535)/65536.*TABLE;
            swellPhase=(v.hash.hashCode()>>>16)/65536.*TABLE;
        }
        float sample(){
            int i=(int)phase;double f=phase-i;
            float[] w=profile.wave;
            double x=w[i]+(w[(i+1)&(TABLE-1)]-w[i])*f;
            phase+=profile.hz*TABLE/RATE;if(phase>=TABLE)phase-=TABLE;
            // A slow triangular-phase sinusoidal swell, evaluated via a shared table.
            double swell=1-profile.depth*(.5+.5*SWELL[(int)swellPhase]);
            swellPhase+=profile.swellHz*TABLE/RATE;if(swellPhase>=TABLE)swellPhase-=TABLE;
            left+=(targetL-left)*SMOOTH;right+=(targetR-right)*SMOOTH;
            return (float)(x*swell);
        }
    }
    static final float[] SWELL=new float[TABLE];
    static{for(int i=0;i<TABLE;i++)SWELL[i]=(float)Math.sin(2*Math.PI*i/TABLE);}
    static final class Mixer {
        final LinkedHashMap<String,Channel> channels=new LinkedHashMap<>();
        void targets(List<Voice> voices){
            for(var c:channels.values()){c.targetL=0;c.targetR=0;}
            int n=0;
            for(var v:voices){
                if(n++>=MAX_VOICES)break;
                var c=channels.get(v.hash);
                if(c==null){
                    if(channels.size()>=MAX_FADING)continue;
                    c=new Channel(v);channels.put(v.hash,c);
                }
                double pan=Math.max(-1,Math.min(1,v.pan)),gain=Math.max(0,Math.min(.25,v.gain));
                c.targetL=AudioMath.powerLeft(gain,pan);c.targetR=AudioMath.powerRight(gain,pan);
            }
        }
        void render(byte[] pcm){
            if(pcm.length%4!=0)throw new IllegalArgumentException("Stereo PCM requires whole frames");
            channels.values().removeIf(c->c.targetL==0&&c.targetR==0&&c.left+c.right<.00005);
            var voices=channels.values().toArray(Channel[]::new);
            for(int i=0;i<pcm.length;i+=4){
                double l=0,r=0;
                for(var c:voices){float x=c.sample();l+=x*c.left;r+=x*c.right;}
                write(pcm,i,l);write(pcm,i+2,r);
            }
        }
        static void write(byte[] pcm,int i,double value){
            int x=(int)(32767*value/(1+Math.abs(value)));
            Pcm16.write(pcm,i,x);
        }
    }
}
