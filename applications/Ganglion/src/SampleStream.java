import java.util.*;
/** A bounded FIFO with an observable overrun counter. Read is destructive, never a window snapshot. */
final class SampleStream {
    static final int RATE=48000;
    final float[] ring;
    int read,size;long dropped,written,consumed;
    SampleStream(int capacity){if(capacity<1)throw new IllegalArgumentException();ring=new float[capacity];}
    synchronized void append(double value){
        if(size==ring.length){read=(read+1)%ring.length;size--;dropped++;}
        ring[(read+size)%ring.length]=(float)value;size++;written++;
    }
    synchronized void append(float[] values){for(float value:values)append(value);}
    synchronized int available(){return size;}
    synchronized long dropped(){return dropped;}
    synchronized long head(){return written-size;}
    record Read(long firstSample,float[] samples){}
    synchronized Read takeStamped(int n){long first=head();float[] values=take(n);return values==null?null:new Read(first,values);}
    synchronized float[] take(int n){
        if(n<1||n>size)return null;
        float[] out=new float[n];for(int i=0;i<n;i++)out[i]=ring[(read+i)%ring.length];
        read=(read+n)%ring.length;size-=n;consumed+=n;return out;
    }
    synchronized void clear(){read=size=0;written=consumed=dropped=0;}
    record Stamp(long sequence,long firstSample,int frames,int sampleRate){
        double durationMs(){return frames*1000.0/sampleRate;}
    }
    static float[] mono(float[] in,int[] shape){
        if(shape==null||shape.length!=2)return in;
        int channels=shape[1];float[] result=new float[in.length/channels];
        for(int i=0;i<result.length;i++){double sum=0;for(int c=0;c<channels;c++)sum+=in[i*channels+c];result[i]=(float)(sum/channels);}
        return result;
    }
    static float[] sonify(float[] in,int[] shape,int frames){return fit(mono(in,shape),frames);}
    static float[] fit(float[] in,int frames){
        if(in.length==0||frames<1)throw new IllegalArgumentException("Empty audio block");
        if(in.length==frames)return in;
        float[] out=new float[frames];
        for(int i=0;i<frames;i++){double pos=(double)i*(in.length-1)/Math.max(1,frames-1);int a=(int)pos,b=Math.min(a+1,in.length-1);out[i]=(float)(in[a]*(1-(pos-a))+in[b]*(pos-a));}
        return out;
    }
}
