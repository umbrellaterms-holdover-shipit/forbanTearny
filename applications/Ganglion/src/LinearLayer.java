import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.util.*;

/** Local float32 linear layers using Keras kernel and bias order. */
final class LinearLayer {
    static final long MAX_WEIGHTS=4_000_000,LOCAL_OPS=8_000_000;
    final String kind;final int channels,units,taps,kernelSize;final float[] weights;
    record Spec(String kind,int channels,int units,int rows,int[] shape){
        int taps(){return kind.equals("Conv1D")?3:1;}
        long operations(){return (long)rows*channels*units*taps();}
        String key(){return kind+","+units+",linear,"+channels;}
        int count(){return (channels*taps()+1)*units;}
    }
    static Spec spec(Engine.Node n,float[] in,int[] shape)throws IOException{
        Engine.validateShape(shape,in.length);
        int channels,rows;int[] out;
        if(n.kind().equals("Conv1D")){
            if(shape.length>2)throw new IOException("Conv1D needs [time, channels]");
            channels=shape.length==1?1:shape[1];rows=shape[0];out=new int[]{rows,n.units()};
        }else if(n.kind().equals("Dense")){
            channels=shape[shape.length-1];rows=in.length/channels;out=shape.clone();out[out.length-1]=n.units();
        }else throw new IOException("Unsupported local layer");
        if(n.units()<1||n.units()>1024||(long)rows*n.units()>262144||(long)(channels*(n.kind().equals("Conv1D")?3:1)+1)*n.units()>MAX_WEIGHTS)throw new IOException("Linear layer exceeds output or parameter budget");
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
        double limit=Math.sqrt(6.0/(spec.taps()*(spec.channels()+spec.units())));
        for(int i=0;i<data.length-spec.units();i++)data[i]=(float)((2*random.nextDouble()-1)*limit);
        return new LinearLayer(spec,data);
    }
    String key(){return kind+","+units+",linear,"+channels;}
    boolean matches(Spec spec){return key().equals(spec.key());}
    Engine.Tensor evaluate(float[] input,Spec spec)throws IOException{
        if(!matches(spec)||input.length!=spec.rows()*channels)throw new IOException("Incompatible linear input");
        int rows=spec.rows(),width=units,features=channels;float[] out=new float[rows*width],w=weights;
        for(int row=0;row<rows;row++){
            int dest=row*width;
            for(int tap=0;tap<taps;tap++){
                int source=taps==1?row:row+tap-1;if(source<0||source>=rows)continue;
                int src=source*features,base=tap*features*width;
                for(int channel=0;channel<features;channel++){
                    float value=input[src+channel];int kernel=base+channel*width;
                    for(int j=0;j<width;j++)out[dest+j]+=value*w[kernel+j];
                }
            }
            for(int j=0;j<width;j++)out[dest+j]+=w[kernelSize+j];
        }
        for(float v:out)if(!Float.isFinite(v))throw new IOException("Nonfinite linear output");
        return new Engine.Tensor(out,spec.shape());
    }
    record Sample(int start,float[] values){}
    Sample sample(Random random){int count=Math.min(128,weights.length),start=random.nextInt(weights.length-count+1);return new Sample(start,Arrays.copyOfRange(weights,start,start+count));}
    void apply(int start,float[] delta)throws IOException{
        if(start<0||delta.length<1||delta.length>128||start>weights.length-delta.length)throw new IOException("Invalid weight mutation");
        for(int i=0;i<delta.length;i++)if(!Float.isFinite(weights[start+i]+delta[i]))throw new IOException("Nonfinite weight mutation");
        for(int i=0;i<delta.length;i++)weights[start+i]+=delta[i];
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
