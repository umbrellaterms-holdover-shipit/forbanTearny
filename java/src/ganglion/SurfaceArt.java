package ganglion;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.*;
import java.io.IOException;

/** Persistent display settings are independent of weights and canvas dimensions. */
final class SurfaceArt {
    enum Mode { RGB, HSV, GRAYSCALE, HEATMAP, PALETTE }
    enum Range { AUTO, FIXED }
    enum Palette { SPECTRUM, EMBER, OCEAN, ORCHID, EARTH, NEON }
    record Config(int width,int height,Mode mode,Range range,Palette palette,int channel,double gain,double bias,double gamma,boolean smooth){
        Config{
            if(width<1||height<1||channel<0||!Double.isFinite(gain)||!Double.isFinite(bias)||!Double.isFinite(gamma)||gamma<=0)throw new IllegalArgumentException("Invalid surface settings");
        }
        static Config defaults(){return new Config(64,16,Mode.RGB,Range.AUTO,Palette.SPECTRUM,0,1,0,1,false);}
        static Config parse(String s){
            if(s==null||s.isBlank())return defaults();
            if(!s.startsWith("surface:"))throw new IllegalArgumentException("Invalid surface settings");
            String[] p=s.substring(8).split(",",-1);if(p.length!=10)throw new IllegalArgumentException("Invalid surface settings");
            return new Config(Integer.parseInt(p[0]),Integer.parseInt(p[1]),Mode.valueOf(p[2]),Range.valueOf(p[3]),Palette.valueOf(p[4]),Integer.parseInt(p[5]),Double.parseDouble(p[6]),Double.parseDouble(p[7]),Double.parseDouble(p[8]),Boolean.parseBoolean(p[9]));
        }
        String encode(){return "surface:"+width+","+height+","+mode+","+range+","+palette+","+channel+","+gain+","+bias+","+gamma+","+smooth;}
        void validate(int filters,int channels)throws IOException{
            Engine.arrayLength(width,height,filters);Engine.arrayLength(width,height,channels);LinearLayer.weightCount(channels,filters,9);
        }
    }
    static Config config(Engine.Node n){return n!=null&&n.kind().equals("Conv2D")?Config.parse(n.file()):Config.defaults();}
    static final int[][] PALETTES={
        {0x160b30,0x4437a8,0x20c9e1,0x8fed58,0xffc85c,0xf44279},
        {0x170d20,0x6d1f45,0xc43d36,0xffa341,0xfff2bd},
        {0x081b38,0x19406e,0x1d8eaa,0x6ce2ca,0xe3fbf5},
        {0x12091f,0x512b81,0xaa46a8,0xf496bd,0xffeed7},
        {0x181923,0x4b5140,0x938458,0xc39c76,0xf8dfb4},
        {0x16062d,0x7721e4,0x04f7d6,0xf3ff32,0xff30b5}
    };
    static double clamp(double x){return Math.max(0,Math.min(1,x));}
    static int byteValue(double x){return (int)Math.round(255*clamp(x));}
    static int rgb(double r,double g,double b){return byteValue(r)<<16|byteValue(g)<<8|byteValue(b);}
    static int palette(Palette palette,double t){
        int[] a=PALETTES[palette.ordinal()];double x=clamp(t)*(a.length-1);int i=(int)x,j=Math.min(a.length-1,i+1);double u=x-i;int result=0;
        for(int shift=0;shift<=16;shift+=8)result|=(int)Math.round(((a[i]>>shift)&255)*(1-u)+((a[j]>>shift)&255)*u)<<shift;
        return result;
    }
    static BufferedImage image(float[] values,int[] shape,Config c){return preview(values,shape,c,Integer.MAX_VALUE,Integer.MAX_VALUE);}
    static BufferedImage preview(float[] values,int[] shape,Config c,int maxWidth,int maxHeight){
        if(shape==null||shape.length!=3||values==null)return null;
        int h=shape[0],w=shape[1],channels=shape[2];if(h<1||w<1||channels<1||(long)w*h*channels!=values.length)return null;
        int selected=Math.min(c.channel(),channels-1);boolean multi=c.mode()==Mode.RGB||c.mode()==Mode.HSV;int count=multi?Math.min(channels,3):1;double[] lo=new double[count],hi=new double[count];Arrays.fill(lo,-1);Arrays.fill(hi,1);
        if(c.range()==Range.AUTO){
            Arrays.fill(lo,Double.POSITIVE_INFINITY);Arrays.fill(hi,Double.NEGATIVE_INFINITY);
            for(int pos=0;pos<values.length;pos+=channels)for(int ch=0;ch<count;ch++){float v=values[pos+(multi?ch:selected)];lo[ch]=Math.min(lo[ch],v);hi[ch]=Math.max(hi[ch],v);}
            for(int j=0;j<count;j++)if(hi[j]-lo[j]<1e-8){lo[j]=-1;hi[j]=1;}
        }
        double scale=Math.min(1,Math.min((double)Math.max(1,maxWidth)/w,(double)Math.max(1,maxHeight)/h));int pw=Math.max(1,(int)Math.round(w*scale)),ph=Math.max(1,(int)Math.round(h*scale));BufferedImage result=new BufferedImage(pw,ph,BufferedImage.TYPE_INT_RGB);
        int[] pixels=((java.awt.image.DataBufferInt)result.getRaster().getDataBuffer()).getData();
        for(int y=0;y<ph;y++)for(int x=0;x<pw;x++){
            int i=y*pw+x;int sy=(int)(((long)y*h+h/2)/ph),sx=(int)(((long)x*w+w/2)/pw);int pos=(Math.min(h-1,sy)*w+Math.min(w-1,sx))*channels;double t=multi?0:normalized(values[pos+selected],lo[0],hi[0],c);
            pixels[i]=switch(c.mode()){
                case RGB -> {double r=normalized(values[pos],lo[0],hi[0],c),g=channels>1?normalized(values[pos+1],lo[1],hi[1],c):r,b=channels>2?normalized(values[pos+2],lo[2],hi[2],c):r;yield rgb(r,g,b);}
                case HSV -> {double hue=normalized(values[pos],lo[0],hi[0],c),s=channels>1?normalized(values[pos+1],lo[1],hi[1],c):1,v=channels>2?normalized(values[pos+2],lo[2],hi[2],c):1;yield Color.HSBtoRGB((float)hue,(float)s,(float)v);}
                case GRAYSCALE -> rgb(t,t,t);
                case HEATMAP -> t<.5?rgb(.15,.08+.55*t,.35+.9*t):rgb(.1,.25+1.3*(t-.5),.35+(t-.5));
                case PALETTE -> palette(c.palette(),t);
            };
        }
        return result;
    }
    static double normalized(float v,double lo,double hi,Config c){double t=clamp(((v-lo)/(hi-lo)-.5)*c.gain()+.5+c.bias());return c.gamma()==1?t:Math.pow(t,1/c.gamma());}
    static void draw(Graphics2D g,BufferedImage image,Config c,int x,int y,int w,int h){
        if(image==null||w<1||h<1)return;
        double scale=Math.min((double)w/image.getWidth(),(double)h/image.getHeight());int iw=Math.max(1,(int)Math.round(image.getWidth()*scale)),ih=Math.max(1,(int)Math.round(image.getHeight()*scale));
        Graphics2D copy=(Graphics2D)g.create();copy.setColor(new Color(0x10151f));copy.fillRect(x,y,w,h);copy.setRenderingHint(RenderingHints.KEY_INTERPOLATION,c.smooth()?RenderingHints.VALUE_INTERPOLATION_BILINEAR:RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);copy.drawImage(image,x+(w-iw)/2,y+(h-ih)/2,iw,ih,null);copy.dispose();
    }
}
