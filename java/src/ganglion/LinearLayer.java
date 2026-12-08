package ganglion;

import capabilities.NeuralKernels;
import capabilities.NeuralWeights;
import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.util.*;

/** Local float32 linear layers using Keras kernel and bias order. */
final class LinearLayer {
    static final long MAX_WEIGHTS=4_000_000,LOCAL_OPS=8_000_000;
    final String kind;final int channels,units,taps,kernelSize;final float[] weights;
    record Spec(String kind,int channels,int units,int rows,int[] shape){
        int taps(){return kind.equals("Conv2D")?9:kind.equals("Conv1D")?3:1;}
        long operations(){return (long)rows*channels*units*taps();}
        String key(){return kind+","+units+",linear,"+channels;}
        int count(){return Math.toIntExact((9L==taps()?9L*channels+1:(long)channels*taps()+1)*units);}
    }
    static int weightCount(int channels,int units,int taps)throws IOException{return Engine.arrayLength((long)channels*taps+1,units);}
    static Spec spec(Engine.Node n,float[] in,int[] shape)throws IOException{
        Engine.validateShape(shape,in.length);
        int channels,rows;int[] out;
        if(n.kind().equals("Conv2D")){if(shape.length!=3||shape[0]!=SurfaceArt.config(n).height()||shape[1]!=SurfaceArt.config(n).width())throw new IOException("Invalid surface dimensions");channels=shape[2];rows=shape[0]*shape[1];out=new int[]{shape[0],shape[1],n.units()};}else if(n.kind().equals("Conv1D")){
            if(shape.length>2)throw new IOException("Conv1D needs [time, channels]");
            channels=shape.length==1?1:shape[1];rows=shape[0];out=new int[]{rows,n.units()};
        }else if(n.kind().equals("Dense")){
            channels=shape[shape.length-1];rows=in.length/channels;out=shape.clone();out[out.length-1]=n.units();
        }else throw new IOException("Unsupported local layer");
        Engine.arrayLength(rows,n.units());weightCount(channels,n.units(),n.kind().equals("Conv2D")?9:n.kind().equals("Conv1D")?3:1);
        return new Spec(n.kind(),channels,n.units(),rows,out);
    }
    LinearLayer(Spec spec,float[] weights)throws IOException{
        kind=spec.kind();channels=spec.channels();units=spec.units();taps=spec.taps();kernelSize=channels*units*taps;
        if(weights.length!=spec.count())throw new IOException("Invalid linear weight count");
        for(float value:weights)if(!Float.isFinite(value))throw new IOException("Nonfinite linear weight");
        this.weights=weights;
    }
    static LinearLayer fresh(Spec spec,Random random)throws IOException{
        float[] data=new float[spec.count()];
        double limit=Math.sqrt(6.0/(spec.taps()*((double)spec.channels()+spec.units())));
        NeuralWeights.initialize(data,0,data.length-spec.units(),limit,random::nextDouble);
        return new LinearLayer(spec,data);
    }
    String key(){return kind+","+units+",linear,"+channels;}
    boolean matches(Spec spec){return key().equals(spec.key());}
    Engine.Tensor evaluate(float[] input,Spec spec)throws IOException{
        if(!matches(spec)||input.length!=spec.rows()*channels)throw new IOException("Incompatible linear input");
        float[] out=new float[spec.rows()*units];
        if(kind.equals("Conv2D"))SignalSurface.convolution(input,spec.shape()[0],spec.shape()[1],channels,units,weights,out);else NeuralKernels.centered(input,spec.rows(),channels,units,taps,weights,0,out);
        for(float v:out)if(!Float.isFinite(v))throw new IOException("Nonfinite linear output");
        return new Engine.Tensor(out,spec.shape());
    }
    record Sample(int start,float[] values){}
    Sample sample(Random random){int count=Math.min(128,weights.length),start=random.nextInt(weights.length-count+1);return new Sample(start,Arrays.copyOfRange(weights,start,start+count));}
    void apply(int start,float[] delta)throws IOException{
        if(start<0||delta.length<1||delta.length>128||start>weights.length-delta.length)throw new IOException("Invalid weight mutation");
        if(!NeuralWeights.addFinite(weights,start,delta))throw new IOException("Nonfinite weight mutation");
    }
    Engine.Tensor trial(float[] input,Spec spec,int start,float[] delta)throws IOException{
        if(start<0||delta.length<1||delta.length>128||start>weights.length-delta.length)throw new IOException("Invalid trial");
        float[] original=Arrays.copyOfRange(weights,start,start+delta.length);
        try{apply(start,delta);return evaluate(input,spec);}finally{System.arraycopy(original,0,weights,start,original.length);}
    }
    void write(Path path)throws IOException{Files.write(path,Engine.bytes(weights));}
    static LinearLayer read(Path path,Spec spec)throws IOException{
        if(Files.size(path)!=(long)spec.count()*4)throw new IOException("Invalid linear weight file size");
        float[] values=new float[spec.count()];
        ByteBuffer.wrap(Files.readAllBytes(path)).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(values);
        return new LinearLayer(spec,values);
    }
}
