package chatterbox;

import java.util.*;

/** Bounded spatial activity renderer, independent of JavaFX and native audio. */
final class OceanMotion {
    static final int MAX_WIDTH=96,MAX_HEIGHT=64,MAX_EMITTERS=64;
    record Signal(String key,double x,double y,double energy){}
    private static final class Glow {double x,y,energy,phase;}
    private final LinkedHashMap<String,Glow> glows=new LinkedHashMap<>();
    private float[] activity=new float[0];
    private int[] pixels=new int[0];
    private int background,low,high;
    private Appearance.Ocean palette;
    private final int[] gradient=new int[256];
    static float[] envelope(float[] pcm,int rate){
        int block=Math.max(1,rate/25),length=(pcm.length+block-1)/block;
        float[] output=new float[length];
        for(int i=0;i<length;i++){int a=i*block,b=Math.min(pcm.length,a+block);double sum=0;
            for(int j=a;j<b;j++){float f=pcm[j];if(Float.isFinite(f))sum+=(double)f*f;}
            output[i]=(float)Math.min(1,Math.sqrt(sum/Math.max(1,b-a))*3);
        }
        return output;
    }
    static double sample(float[] envelope,double elapsed){
        if(envelope.length==0||elapsed<0)return 0;
        double x=elapsed*25;if(x>=envelope.length)return 0;
        int i=(int)x;double f=x-i;return envelope[i]*(1-f)+(i+1<envelope.length?envelope[i+1]:0)*f;
    }
    void clear(){glows.clear();}
    private void colors(Appearance.Ocean next){
        if(next.equals(palette))return;palette=next;background=Appearance.rgb(next.background());low=Appearance.rgb(next.low());high=Appearance.rgb(next.high());
        for(int i=0;i<256;i++){double a=i/255.;gradient[i]=0xff000000|(a<.5?blend(background,low,a*2):blend(low,high,(a-.5)*2));}
    }
    private static int blend(int a,int b,double amount){
        int r=(int)(((a>>16)&255)*(1-amount)+((b>>16)&255)*amount),g=(int)(((a>>8)&255)*(1-amount)+((b>>8)&255)*amount),bl=(int)((a&255)*(1-amount)+(b&255)*amount);
        return (r<<16)|(g<<8)|bl;
    }
    /** Caller owns returned array only until the next render. Positions are in world coordinates. */
    int[] render(int w,int h,double centerX,double centerY,double worldW,double worldH,double dt,double intensity,Appearance.Ocean colors,List<Signal> signals){
        if(w<1||h<1||w>MAX_WIDTH||h>MAX_HEIGHT||!Double.isFinite(worldW)||!Double.isFinite(worldH)||worldW<=0||worldH<=0)throw new IllegalArgumentException("Invalid ocean dimensions");
        colors(colors);int length=w*h;
        if(activity.length!=length){activity=new float[length];pixels=new int[length];}
        Arrays.fill(activity,0);dt=Math.max(0,Math.min(.25,dt));intensity=Math.max(0,Math.min(1,intensity));
        if(intensity==0){clear();Arrays.fill(pixels,gradient[0]);return pixels;}
        var seen=new HashSet<String>();double rise=1-Math.exp(-dt*12),decay=Math.exp(-dt*2.5);
        for(Signal signal:signals){
            if(!Double.isFinite(signal.energy())||!Double.isFinite(signal.x())||!Double.isFinite(signal.y()))continue;
            if(!seen.add(signal.key()))continue;
            Glow glow=glows.get(signal.key());if(glow==null){if(glows.size()>=MAX_EMITTERS)continue;glow=new Glow();glows.put(signal.key(),glow);}
            glow.x=signal.x();glow.y=signal.y();
            double target=Math.max(0,Math.min(1,signal.energy()));
            glow.energy=target>=glow.energy?glow.energy+(target-glow.energy)*rise:Math.max(target,glow.energy*decay);
        }
        var it=glows.entrySet().iterator();
        while(it.hasNext()){
            var entry=it.next();Glow g=entry.getValue();
            if(!seen.contains(entry.getKey()))g.energy*=decay;
            if(!seen.contains(entry.getKey())&&g.energy<.006){it.remove();continue;}
            g.phase=(g.phase+dt*.65)%1;
            if(g.energy<.001)continue;
            // A broad soft emission and expanding ring, with no fluid solver or full-resolution effects.
            double px=(g.x-centerX)/worldW*w+w*.5,py=(g.y-centerY)/worldH*h+h*.5;
            double rx=10/worldW*w,ry=10/worldH*h;
            int left=Math.max(0,(int)Math.floor(px-rx)),right=Math.min(w-1,(int)Math.ceil(px+rx));
            int top=Math.max(0,(int)Math.floor(py-ry)),bottom=Math.min(h-1,(int)Math.ceil(py+ry));
            double ring=.18+.68*g.phase,energy=g.energy*intensity;
            for(int y=top;y<=bottom;y++){double dy=(y+.5-py)/ry;for(int x=left;x<=right;x++){
                double dx=(x+.5-px)/rx,d2=dx*dx+dy*dy;if(d2>=1)continue;
                double core=(1-d2);core*=core;double distance=Math.sqrt(d2);
                double wave=Math.max(0,1-Math.abs(distance-ring)*7);wave*=wave;
                activity[y*w+x]+=(float)(energy*(.65*core+.35*wave*(1-distance)));
            }}
        }
        for(int i=0;i<length;i++){double a=activity[i];int index=(int)(255*a/(.5+a));pixels[i]=gradient[Math.max(0,Math.min(255,index))];}
        return pixels;
    }
}
