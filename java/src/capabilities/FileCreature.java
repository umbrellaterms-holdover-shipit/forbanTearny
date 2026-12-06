package capabilities;

import java.util.ArrayList;
import java.util.List;

/** Native, bounded anatomical interpretation of Keflex's little-endian cyclic bitstream.
 * Bit reader adapted from Ganglion Engine.Keflex (user-owned); no Python ingest equivalence claimed.
 */
public final class FileCreature {
    public static final int MAX_NODES=96, MAX_DEPTH=7;
    private FileCreature(){}
    public static final class Bits {
        private final byte[] genome;
        private int pointer,bits;
        private long buffer;
        public Bits(byte[] genome,int offset){
            if(genome.length==0||offset<0||offset>=genome.length)throw new IllegalArgumentException("Invalid genome or offset");
            this.genome=genome;pointer=offset;
        }
        public int pointer(){return pointer;}
        public long next(int k){
            if(k<1||k>53)throw new IllegalArgumentException("Bit width must be 1–53");
            while(bits<k){buffer|=(long)(genome[pointer]&255)<<bits;bits+=8;if(++pointer==genome.length)pointer=0;}
            long v=buffer&((1L<<k)-1);buffer>>>=k;bits-=k;return v;
        }
    }
    public record Organ(int parent,int depth,int slot,int siblings,int address,int children,int angle,
                        int length,int thickness,int contraction,int frequency,int conductivity,int decay){}
    public record Body(List<Organ> organs,int nextByte,boolean truncated){}
    private record Bud(int parent,int depth,int slot,int siblings){}
    public static Body grow(byte[] genome,int offset,int limit){
        if(limit<1||limit>MAX_NODES)throw new IllegalArgumentException("Invalid organ limit");
        Bits b=new Bits(genome,offset);
        ArrayList<Organ> organs=new ArrayList<>();
        ArrayList<Bud> queue=new ArrayList<>();queue.add(new Bud(-1,0,0,1));
        boolean truncated=false;
        for(int i=0;i<queue.size()&&i<limit;i++){
            Bud bud=queue.get(i);int at=b.pointer();
            int children=(int)b.next(2),angle=(int)b.next(6);
            Organ organ=new Organ(bud.parent,bud.depth,bud.slot,bud.siblings,at,children,angle,
                (int)b.next(4),(int)b.next(4),(int)b.next(4),(int)b.next(4),(int)b.next(4),(int)b.next(4));
            organs.add(organ);
            if(bud.depth<MAX_DEPTH){
                for(int child=0;child<children;child++){
                    if(queue.size()<limit)queue.add(new Bud(i,bud.depth+1,child,children));else truncated=true;
                }
            }else if(children>0)truncated=true;
        }
        return new Body(List.copyOf(organs),b.pointer(),truncated);
    }
    public static byte[] sample(){
        // Explicit synthetic fixture: open branches, then terminal organs.
        return new byte[]{(byte)0xab,0x76,0x57,0x4f,(byte)0x9a,0x65,0x39,0x3e,
            (byte)0xc2,0x56,0x66,0x2d,(byte)0x81,0x47,0x48,0x4c,
            (byte)0x84,0x35,0x58,0x4b,(byte)0x84,0x45,0x78,0x3d,
            (byte)0x84,0x45,0x38,0x3f,(byte)0x84,0x65,0x58,0x5e,
            (byte)0x84,0x45,0x18,0x4c,(byte)0x84,0x45,0x38,0x3d};
    }
    public static int address(Organ o,int field,int size){
        if(field<0||field>3||size<1)throw new IllegalArgumentException("Invalid byte selection");
        return (int)(((long)o.address+field)%size);
    }
    public static void flip(byte[] genome,int address,int bit){
        if(bit<0||bit>7)throw new IllegalArgumentException("Bit must be 0–7");
        genome[address]^=(byte)(1<<bit);
    }
    public static final class Motion {
        public final Body body;
        public final double[] energy,x,y;
        private final double[] next,heading;
        public double time;
        public boolean alive;
        public Motion(Body body){
            this.body=body;int n=body.organs.size();
            energy=new double[n];next=new double[n];x=new double[n];y=new double[n];heading=new double[n];
            pose();
        }
        public void poke(int i){energy[i]=1;}
        public void step(){
            var nodes=body.organs;
            for(int i=0;i<energy.length;i++)next[i]=energy[i]*(.995-.035*nodes.get(i).decay/15.0);
            for(int i=1;i<energy.length;i++){
                Organ o=nodes.get(i);int p=o.parent;
                double flow=(energy[p]-energy[i])*.08*Math.min(o.conductivity,nodes.get(p).conductivity)/15.0;
                next[p]-=flow;next[i]+=flow;
            }
            for(int i=0;i<energy.length;i++)energy[i]=Math.max(0,Math.min(1,next[i]));
            time+=1.0/60;pose();
        }
        public void pose(){
            var nodes=body.organs;heading[0]=-Math.PI/2;x[0]=y[0]=0;
            for(int i=1;i<nodes.size();i++){
                Organ o=nodes.get(i),p=nodes.get(o.parent);
                double spread=Math.toRadians(p.angle*160.0/63);
                double turn=o.siblings==1?0:spread*(o.slot/(double)(o.siblings-1)-.5);
                double wave=Math.sin(time*(.35+o.frequency*.13)*2*Math.PI+o.depth*.8+(alive?o.slot*1.17+i*.11:0));
                double flex=o.contraction/15.0*(alive?.36+.64*energy[i]:energy[i])*wave;
                heading[i]=heading[o.parent]+turn+flex*.45;
                double length=(16+o.length*3)*(1+flex*.18);
                x[i]=x[o.parent]+Math.cos(heading[i])*length;
                y[i]=y[o.parent]+Math.sin(heading[i])*length;
            }
        }
        public Motion copy(){
            Motion m=new Motion(body);System.arraycopy(energy,0,m.energy,0,energy.length);m.time=time;m.alive=alive;m.pose();return m;
        }
        /** One second of explicitly triggered oscillator sonification of the current pulse.
         * Not a Ganglion neural graph or a recording of the room. */
        public byte[] audition(int selected){
            Motion m=copy();m.poke(selected);
            int rate=24000;byte[] pcm=new byte[rate*2];double[] phase=new double[energy.length];
            for(int t=0;t<rate;t++){
                if(t%400==0)m.step();
                double mix=0;
                for(int i=0;i<phase.length;i++){
                    Organ o=body.organs.get(i);
                    phase[i]+=2*Math.PI*(110+o.frequency*27+o.length*5)/rate;
                    mix+=Math.sin(phase[i])*m.energy[i];
                }
                double envelope=Math.min(1,Math.min(t/240.0,(rate-1-t)/600.0));
                int v=(int)(32767*.32*envelope*mix/Math.max(1,Math.sqrt(phase.length)));
                v=Math.max(-32768,Math.min(32767,v));pcm[2*t]=(byte)v;pcm[2*t+1]=(byte)(v>>8);
            }
            return pcm;
        }
    }
}
