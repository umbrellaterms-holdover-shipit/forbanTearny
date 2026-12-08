package maritime;

import java.util.*;

public final class Wind06Test {
    static void check(boolean b,String why){if(!b)throw new AssertionError(why);}
    static double energy(byte[] pcm,int channel){
        double sum=0;
        for(int i=channel*2;i<pcm.length;i+=4){double x=(short)((pcm[i]&255)|(pcm[i+1]<<8));sum+=x*x;}
        return sum;
    }
    static double spectrum(byte[] pcm,int channel,double hz){
        double re=0,im=0;
        for(int i=channel*2,j=0;i<pcm.length;i+=4,j++){
            double x=(short)((pcm[i]&255)|(pcm[i+1]<<8));
            double a=2*Math.PI*hz*j/Wind05.RATE;re+=x*Math.cos(a);im+=x*Math.sin(a);
        }
        return Math.hypot(re,im);
    }
    public static void main(String[] args){
        String a="0".repeat(64),b="f".repeat(64);
        var low=Wind05.profile(a);var high=Wind05.profile(b);
        check(low.hz()==110&&Math.abs(high.hz()-1100./3)<1e-8,"shared tuning range");
        check(Arrays.equals(low.wave(),Wind05.profile(a).wave()),"deterministic waveform");
        check(!Arrays.equals(low.wave(),high.wave()),"distinct harmonic timbres");
        var m=new Wind05.Mixer();var pcm=new byte[Wind05.RATE*4];
        m.targets(List.of(new Wind05.Voice(a,low,.2,-1)));
        for(int i=0;i<3;i++)m.render(pcm);
        check(energy(pcm,0)>0&&energy(pcm,1)==0,"left pan");
        check(spectrum(pcm,0,110)>100*spectrum(pcm,0,137),"tonal fundamental");
        m.targets(List.of(new Wind05.Voice(b,high,.2,1)));
        for(int i=0;i<5;i++)m.render(pcm);
        check(energy(pcm,1)>1e4*energy(pcm,0),"crossfade to right");
        check(spectrum(pcm,1,high.hz())>10*spectrum(pcm,1,413),"new material pitch");
        m.targets(List.of());for(int i=0;i<5;i++)m.render(pcm);
        check(energy(pcm,0)+energy(pcm,1)==0&&m.channels.isEmpty(),"fade to silence");
        var many=new ArrayList<Wind05.Voice>();
        for(int i=0;i<30;i++)many.add(new Wind05.Voice("m"+i,low,.25,0));
        m.targets(many);m.render(pcm);check(m.channels.size()==Wind05.MAX_VOICES,"voice cap");
        check(energy(pcm,0)>0&&energy(pcm,1)>0,"stereo mix");
        System.out.println("Wind06: tuning, timbre, spectral peaks, pan, fades, silence and voice cap passed.");
    }
}
