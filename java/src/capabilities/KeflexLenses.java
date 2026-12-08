package capabilities;

import java.util.Arrays;

/** Read-only, independently evaluated views of one Keflex specimen.
 * Distribution lenses are mathematical transforms, not claims of IID randomness. */
public final class KeflexLenses {
    private KeflexLenses(){}
    public enum Kind { LINE, BARS, GRID, COLOR, POINTS, PATH, TREE }
    public enum Lens {
        BYTES("Unsigned bytes"), SIGNED("Signed bytes"), BITS("Bit stream"), NIBBLES("Nibbles"),
        POPCOUNT("Population count"), WORD_LE("16-bit little endian"), WORD_BE("16-bit big endian"),
        INTEGER("32-bit unsigned"), HISTOGRAM("Byte histogram"), RUNS("Equal-byte runs"),
        PLANES("Bit planes"), TRANSITIONS("Byte transitions"), GRAY("Grayscale mosaic"), RGB("RGB mosaic"),
        UNIFORM("Uniform stream"), DICE("Dice"), NORMAL("Normal transform"), EXPONENTIAL("Exponential transform"),
        TRIANGULAR("Triangular transform"), WALK("Cumulative walk"), DELTA("First difference"),
        LAG("Lag plot"), PAIRS("Paired draws"), POLAR("Polar scatter"), TURTLE("Turtle path"),
        COMPLEX("Complex walk"), SPECTRUM("Fourier magnitude"), PHASE("Fourier phase"),
        AUTOCORRELATION("Autocorrelation"), ENTROPY("Local byte entropy"), MATRIX("Scalar matrix"),
        AUTOMATON("Elementary automaton"), VECTOR("Text-conditioned vector"), WORDS("Word distances"),
        FUNCTION("Text-indexed function"), ANATOMY("File Creature anatomy"), FLOAT64("IEEE float64 little endian"), FLOAT32("IEEE float32 little endian"), SIGNED_WORD("Signed 16-bit"), BERNOULLI("Bernoulli draws"), LOGISTIC("Logistic transform"), SHUFFLE("Fisher–Yates order"), NETWORK("Dense neural response"), BIFURCATION("Logistic map orbit"), WORD_FIELD("Word constellation"), SPACE_WALK("Spatial walk"), SPACE_CLOUD("Spatial constellation"), HEIGHT_FIELD("Height field"), VOXEL_FIELD("Voxel density");
        public final String title;
        Lens(String title){this.title=title;}
        @Override public String toString(){return title;}
    }
    public record View(Kind kind,double[] y,double[] x,int columns,int[] parents,String note){}
    private static View view(Kind kind,double[] y,String note){return new View(kind,y,new double[0],0,new int[0],note);}
    private static View grid(Kind kind,double[] y,int columns,String note){return new View(kind,y,new double[0],columns,new int[0],note);}
    private static View xy(Kind kind,double[] y,double[] x,String note){return new View(kind,y,x,0,new int[0],note);}
    private static double u(KeflexBits b,byte[] g){return Math.scalb((double)b.next(g,53),-53);}
    private static double positive(KeflexBits b,byte[] g){return Math.max(0x1.0p-53,u(b,g));}
    public static View evaluate(Lens lens,byte[] g,int offset,int n,String text){
        if(lens==null||g==null||g.length==0||offset<0||offset>=g.length||n<16||n>512||text==null)
            throw new IllegalArgumentException("Invalid lens input");
        KeflexBits b=new KeflexBits(offset);
        double[] a=new double[n],x=new double[n];
        switch(lens){
            case BYTES,SIGNED,BITS,NIBBLES,POPCOUNT,WORD_LE,WORD_BE,INTEGER -> {
                for(int i=0;i<n;i++)a[i]=switch(lens){
                    case BYTES->b.next(g,8);case SIGNED->(byte)b.next(g,8);
                    case BITS->b.next(g,1);case NIBBLES->b.next(g,4);
                    case POPCOUNT->Long.bitCount(b.next(g,8));
                    case WORD_LE->b.next(g,16);
                    case WORD_BE->Short.toUnsignedInt(Short.reverseBytes((short)b.next(g,16)));
                    case INTEGER->b.next(g,32);default->throw new AssertionError();
                };
                return view(Kind.LINE,a,"Consecutive values, starting at the specimen offset");
            }
            case HISTOGRAM -> {
                double[] h=new double[256];for(int i=0;i<n;i++)h[(int)b.next(g,8)]++;
                return view(Kind.BARS,h,"Counts for byte values 0–255");
            }
            case RUNS -> {
                int last=-1,k=0;for(int i=0;i<n;i++){int v=(int)b.next(g,8);if(v!=last){a[k++]=1;last=v;}else a[k-1]++;}
                return view(Kind.BARS,Arrays.copyOf(a,k),"Consecutive identical-byte run lengths");
            }
            case PLANES -> {
                double[] h=new double[n*8];for(int i=0;i<n;i++){long v=b.next(g,8);for(int k=0;k<8;k++)h[k*n+i]=(v>>>k)&1;}
                return grid(Kind.GRID,h,n,"One byte per column; least significant bit at top");
            }
            case TRANSITIONS -> {
                double[] h=new double[256];int prev=(int)b.next(g,8)>>>4;
                for(int i=1;i<n;i++){int v=(int)b.next(g,8)>>>4;h[prev*16+v]++;prev=v;}
                return grid(Kind.GRID,h,16,"Preceding × following high nibble counts");
            }
            case GRAY,RGB -> {
                for(int i=0;i<n;i++){
                    int r=(int)b.next(g,8),green=lens==Lens.RGB?(int)b.next(g,8):r,blue=lens==Lens.RGB?(int)b.next(g,8):r;
                    a[i]=(r<<16)|(green<<8)|blue;
                }
                return grid(Kind.COLOR,a,(int)Math.ceil(Math.sqrt(n)),"Raw bytes as pixel channels");
            }
            case UNIFORM,DICE,NORMAL,EXPONENTIAL,TRIANGULAR,WALK,DELTA -> {
                double total=0,prev=0;
                for(int i=0;i<n;i++){
                    double v=u(b,g);a[i]=switch(lens){
                        case UNIFORM->v;case DICE->1+(int)(v*6);
                        case NORMAL->Math.sqrt(-2*Math.log(Math.max(0x1.0p-53,v)))*Math.cos(2*Math.PI*u(b,g));
                        case EXPONENTIAL->-Math.log(Math.max(0x1.0p-53,v));
                        case TRIANGULAR->(v+u(b,g))/2;
                        case WALK->total+=2*v-1;case DELTA->i==0?0:v-prev;default->throw new AssertionError();
                    };prev=v;
                }
                return view(Kind.LINE,a,"53-bit Keflex draws; transforms do not imply independent randomness");
            }
            case LAG,PAIRS,POLAR,TURTLE,COMPLEX -> {
                double prev=lens==Lens.LAG?u(b,g):0,px=0,py=0,heading=0;
                for(int i=0;i<n;i++){
                    double p=lens==Lens.LAG?prev:u(b,g),q=u(b,g);
                    switch(lens){
                        case LAG,PAIRS->{x[i]=p;a[i]=q;}
                        case POLAR->{x[i]=q*Math.cos(2*Math.PI*p);a[i]=q*Math.sin(2*Math.PI*p);}
                        case TURTLE->{heading+=(p-.5)*Math.PI;px+=q*Math.cos(heading);py+=q*Math.sin(heading);x[i]=px;a[i]=py;}
                        case COMPLEX->{px+=2*p-1;py+=2*q-1;x[i]=px;a[i]=py;}
                        default->throw new AssertionError();
                    }prev=q;
                }
                return xy(lens==Lens.TURTLE||lens==Lens.COMPLEX?Kind.PATH:Kind.POINTS,a,x,"Two-dimensional coordinates from the stream");
            }
            case SPECTRUM,PHASE,AUTOCORRELATION -> {
                double[] raw=new double[n];double mean=0;
                for(int i=0;i<n;i++){raw[i]=u(b,g);mean+=raw[i]/n;}
                double energy=0;for(int i=0;i<n;i++){raw[i]-=mean;energy+=raw[i]*raw[i];}
                double[] h=new double[n/2];
                for(int k=0;k<h.length;k++){
                    double re=0,im=0;
                    for(int i=0;i<(lens==Lens.AUTOCORRELATION?n-k:n);i++){
                        if(lens==Lens.AUTOCORRELATION)re+=raw[i]*raw[i+k];
                        else{double angle=-2*Math.PI*k*i/n;re+=raw[i]*Math.cos(angle);im+=raw[i]*Math.sin(angle);}
                    }
                    h[k]=lens==Lens.AUTOCORRELATION?(energy==0?0:re/energy):lens==Lens.PHASE?Math.atan2(im,re):Math.hypot(re,im)/n;
                }
                return view(Kind.LINE,h,"Mean-centered draw sequence; horizontal axis is "+(lens==Lens.AUTOCORRELATION?"lag":"frequency bin"));
            }
            case ENTROPY -> {
                int[] raw=new int[n];for(int i=0;i<n;i++)raw[i]=(int)b.next(g,8);
                for(int i=0;i<n;i++){int start=Math.max(0,i-15),end=Math.min(n,i+17);int[] counts=new int[256];for(int j=start;j<end;j++)counts[raw[j]]++;
                    for(int c:counts)if(c>0){double p=c/(double)(end-start);a[i]-=p*Math.log(p)/Math.log(2);}}
                return view(Kind.LINE,a,"Shannon entropy in a clipped 32-byte window (bits)");
            }
            case MATRIX -> {
                for(int i=0;i<n;i++)a[i]=u(b,g);
                return grid(Kind.GRID,a,(int)Math.ceil(Math.sqrt(n)),"Row-major scalar draws");
            }
            case AUTOMATON -> {
                int rule=(int)b.next(g,8),w=48,rows=48;double[] h=new double[w*rows];
                for(int i=0;i<w;i++)h[i]=b.next(g,1);
                for(int r=1;r<rows;r++)for(int i=0;i<w;i++){
                    int p=(r-1)*w,code=4*(int)h[p+(i+w-1)%w]+2*(int)h[p+i]+(int)h[p+(i+1)%w];
                    h[r*w+i]=(rule>>>code)&1;
                }
                return grid(Kind.GRID,h,w,"Rule "+rule+"; initial row from next 48 bits, wrapping edges");
            }
            case VECTOR -> {
                return view(Kind.LINE,NativeKeflex.vector(g,text,n,offset),"Existing NativeKeflex text-conditioned vector");
            }
            case WORDS -> {
                String[] words=text.strip().split("\\s+");int count=Math.min(24,words.length);
                double[][] vectors=new double[count][];
                for(int i=0;i<count;i++)vectors[i]=NativeKeflex.vector(g,words[i],Math.min(n,128),offset);
                double[] h=new double[count*count];
                for(int i=0;i<count;i++)for(int j=0;j<count;j++){double d=0;for(int k=0;k<vectors[i].length;k++){double z=vectors[i][k]-vectors[j][k];d+=z*z;}h[i*count+j]=Math.sqrt(d);}
                return grid(Kind.GRID,h,count,"Euclidean distances in input word order (first 24 words)");
            }
            case FUNCTION -> {
                for(int i=0;i<n;i++)a[i]=NativeKeflex.vector(g,text+":"+i,1,offset)[0];
                return view(Kind.LINE,a,"f(i) = first Keflex vector component conditioned on text:i");
            }
            case FLOAT64,FLOAT32,SIGNED_WORD -> {
                int nonfinite=0;
                for(int i=0;i<n;i++){
                    double v;
                    if(lens==Lens.FLOAT64){long low=b.next(g,32),high=b.next(g,32);v=Double.longBitsToDouble(low|(high<<32));}
                    else if(lens==Lens.FLOAT32)v=Float.intBitsToFloat((int)b.next(g,32));
                    else v=(short)b.next(g,16);
                    if(!Double.isFinite(v)){nonfinite++;v=0;}a[i]=v;
                }
                return view(Kind.LINE,a,"Raw little endian numeric decoding; "+nonfinite+" nonfinite values shown as zero");
            }
            case BERNOULLI,LOGISTIC -> {
                for(int i=0;i<n;i++){double v=u(b,g);a[i]=lens==Lens.BERNOULLI?(v<.5?1:0):Math.log(Math.max(0x1.0p-53,v)/Math.max(0x1.0p-53,1-v));}
                return view(Kind.LINE,a,"Independent read of stream, p = 0.5 or inverse logistic CDF");
            }
            case SHUFFLE -> {
                for(int i=0;i<n;i++)a[i]=i;
                for(int i=n-1;i>0;i--){int j=(int)(u(b,g)*(i+1));double q=a[j];a[j]=a[i];a[i]=q;}
                return view(Kind.LINE,a,"Fisher–Yates order driven by Keflex draws");
            }
            case NETWORK -> {
                double[] w=new double[8],bias=new double[8],out=new double[8];
                for(int k=0;k<8;k++){w[k]=8*u(b,g)-4;bias[k]=4*u(b,g)-2;out[k]=2*u(b,g)-1;}
                for(int i=0;i<n;i++){x[i]=2*i/(double)(n-1)-1;for(int k=0;k<8;k++)a[i]+=Math.tanh(w[k]*x[i]+bias[k])*out[k];}
                return xy(Kind.PATH,a,x,"New 1→8 tanh→1 dense function; weights drawn from Keflex (not a Ganglion graph)");
            }
            case BIFURCATION -> {
                double r=2.8+1.2*u(b,g),state=u(b,g);
                for(int i=0;i<n;i++){state=r*state*(1-state);a[i]=state;}
                return view(Kind.LINE,a,"Logistic orbit, r = "+String.format(java.util.Locale.ROOT,"%.5f",r));
            }
            case WORD_FIELD -> {
                String[] words=text.strip().split("\\s+");int size=Math.min(24,words.length);double[] wx=new double[size],wy=new double[size];
                for(int i=0;i<size;i++){double[] v=NativeKeflex.vector(g,words[i],2,offset);wx[i]=v[0];wy[i]=v[1];}
                return xy(Kind.POINTS,wy,wx,"First two native vector dimensions, input word order; not semantic similarity");
            }
            case SPACE_WALK,SPACE_CLOUD,HEIGHT_FIELD,VOXEL_FIELD -> {
                var shape=switch(lens){case SPACE_WALK->AtlasSpatial.Shape.WALK;case SPACE_CLOUD->AtlasSpatial.Shape.CLOUD;case HEIGHT_FIELD->AtlasSpatial.Shape.TERRAIN;case VOXEL_FIELD->AtlasSpatial.Shape.VOLUME;default->throw new AssertionError();};
                var field=AtlasSpatial.generate(shape,g,offset,n);
                return grid(Kind.GRID,field.values(),field.side(),shape==AtlasSpatial.Shape.WALK||shape==AtlasSpatial.Shape.CLOUD?"Interleaved x,y,z coordinates · one point per row":shape==AtlasSpatial.Shape.TERRAIN?"Row-major heights · "+field.side()+"²":"X-fast density field · "+field.side()+"³");
            }
            case ANATOMY -> {
                var body=FileCreature.grow(g,offset,FileCreature.MAX_NODES);
                var motion=new FileCreature.Motion(body);int[] parents=new int[body.organs().size()];
                for(int i=0;i<parents.length;i++)parents[i]=body.organs().get(i).parent();
                return new View(Kind.TREE,motion.y.clone(),motion.x.clone(),0,parents,parents.length+" organs; existing File Creature interpretation");
            }
        }
        throw new AssertionError(lens);
    }
}
